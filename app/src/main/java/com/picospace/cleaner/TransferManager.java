package com.picospace.cleaner;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.system.Os;
import android.system.OsConstants;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Local-only "space transfer" engine: moves shared-storage files/folders to a removable USB
 * volume and backs up APK files for later reinstall. Records are stored locally in
 * SharedPreferences; nothing is uploaded and no network permission is used.
 */
final class TransferManager {
    private static final String PREFS = "pico_space_transfer";
    private static final String KEY_RECORDS = "records";
    private static final String KEY_DEST = "dest_subdir";
    static final String DEFAULT_DEST = "PICO空间腾挪";
    static final String TYPE_FILE = "file";
    static final String TYPE_APP = "app";
    private static final String MANIFEST = "transfer-manifest.json";
    /** Suffix of the note file left at the original top-level location after moving. */
    static final String MARKER_SUFFIX = "_已搬到U盘.txt";

    private TransferManager() {}

    static final class ExtVolume {
        String uuid;
        String label;
        String description;
        File root;
        long freeBytes;
        long totalBytes;

        String displayName() {
            if (description != null) {
                String d = description.trim();
                if (!d.isEmpty() && !d.replace("?", "").replace("？", "").trim().isEmpty()) {
                    return d;
                }
            }
            String id = uuid == null ? "" : uuid;
            return id.length() > 6 ? "外置储存 " + id.substring(0, 6) : "外置储存";
        }
    }

    static final class MoveSource {
        File file;
        String name;
        boolean directory;
        long sizeBytes;
        long fileCount;
        int videoFiles;
        int imageFiles;
        int musicFiles;

        boolean hasVideo() { return videoFiles > 0; }
        boolean hasImage() { return imageFiles > 0; }
        boolean hasMusic() { return musicFiles > 0; }
        boolean hasMedia() { return videoFiles > 0 || imageFiles > 0 || musicFiles > 0; }
    }

    static final class TransferRecord {
        String id;
        String type;
        String name;
        String sourcePath;
        String packageName;
        String versionName;
        long versionCode;
        String destRel;
        String volumeUuid;
        long sizeBytes;
        long fileCount;
        long createdAt;

        boolean isApp() {
            return TYPE_APP.equals(type);
        }
    }

    static final class OpResult {
        TransferRecord record;
        String warning;
    }

    interface ProgressCallback {
        void onProgress(String phase, String currentName, long doneBytes, long totalBytes, int doneFiles, int totalFiles);
    }

    private static final class ProgressContext {
        final ProgressCallback callback;
        final String phase;
        final long totalBytes;
        final int totalFiles;
        long doneBytes;
        int doneFiles;
        long lastPost;
        String currentName = "";

        ProgressContext(ProgressCallback callback, String phase, long totalBytes, int totalFiles) {
            this.callback = callback;
            this.phase = phase;
            this.totalBytes = Math.max(1L, totalBytes);
            this.totalFiles = Math.max(1, totalFiles);
        }

        void report(String name) {
            currentName = name;
            long now = android.os.SystemClock.uptimeMillis();
            if (callback != null && (now - lastPost >= 180L || doneBytes >= totalBytes)) {
                lastPost = now;
                callback.onProgress(phase, currentName, Math.min(doneBytes, totalBytes), totalBytes,
                        Math.min(doneFiles, totalFiles), totalFiles);
            }
        }
    }

    // ---------------------------------------------------------------- external volumes

    static ArrayList<ExtVolume> externalVolumes(Context context) {
        ArrayList<ExtVolume> out = new ArrayList<>();
        try {
            StorageManager sm = context.getSystemService(StorageManager.class);
            if (sm == null) return out;
            List<StorageVolume> volumes = sm.getStorageVolumes();
            for (StorageVolume v : volumes) {
                try {
                    if (!v.isRemovable() || v.isEmulated()) continue;
                    if (!"mounted".equals(v.getState())) continue;
                    File dir = v.getDirectory();
                    if (dir == null || !dir.isDirectory() || !dir.canWrite()) continue;
                    ExtVolume ev = new ExtVolume();
                    ev.uuid = v.getUuid();
                    try {
                        ev.description = v.getDescription(context);
                    } catch (Throwable ignored) {}
                    ev.label = ev.displayName();
                    ev.root = dir;
                    try {
                        StatFs sf = new StatFs(dir.getAbsolutePath());
                        ev.freeBytes = sf.getAvailableBytes();
                        ev.totalBytes = sf.getTotalBytes();
                    } catch (Throwable ignored) {}
                    out.add(ev);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return out;
    }

    static ExtVolume findVolume(Context context, String uuid) {
        ArrayList<ExtVolume> all = externalVolumes(context);
        if (uuid != null) {
            for (ExtVolume v : all) if (uuid.equals(v.uuid)) return v;
        }
        return all.isEmpty() ? null : all.get(0);
    }

    /** Returns the mounted volume with exactly this uuid, or null (never falls back to another drive). */
    static ExtVolume findExactVolume(Context context, String uuid) {
        if (uuid == null) return null;
        for (ExtVolume v : externalVolumes(context)) {
            if (uuid.equals(v.uuid)) return v;
        }
        return null;
    }

    static boolean isVolumeMounted(Context context, String uuid) {
        if (uuid == null) return false;
        for (ExtVolume v : externalVolumes(context)) {
            if (uuid.equals(v.uuid)) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- preferences / records

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String getDestinationSubdir(Context context) {
        String v = prefs(context).getString(KEY_DEST, DEFAULT_DEST);
        return sanitizeRelative(v);
    }

    static void setDestinationSubdir(Context context, String value) {
        String clean = sanitizeRelative(value);
        prefs(context).edit().putString(KEY_DEST, clean).apply();
    }

    static ArrayList<TransferRecord> loadRecords(Context context) {
        ArrayList<TransferRecord> out = new ArrayList<>();
        String raw = prefs(context).getString(KEY_RECORDS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                TransferRecord r = new TransferRecord();
                r.id = o.optString("id");
                r.type = o.optString("type");
                r.name = o.optString("name");
                r.sourcePath = o.optString("sourcePath");
                r.packageName = o.optString("packageName");
                r.versionName = o.optString("versionName");
                r.versionCode = o.optLong("versionCode");
                r.destRel = o.optString("destRel");
                r.volumeUuid = o.optString("volumeUuid");
                r.sizeBytes = o.optLong("size");
                r.fileCount = o.optLong("fileCount");
                r.createdAt = o.optLong("createdAt");
                if (r.id == null || r.id.isEmpty() || r.destRel == null || r.destRel.isEmpty()) continue;
                out.add(r);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void saveRecords(Context context, List<TransferRecord> records) {
        JSONArray arr = new JSONArray();
        for (TransferRecord r : records) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("type", r.type);
                o.put("name", r.name);
                o.put("sourcePath", r.sourcePath);
                o.put("packageName", r.packageName);
                o.put("versionName", r.versionName);
                o.put("versionCode", r.versionCode);
                o.put("destRel", r.destRel);
                o.put("volumeUuid", r.volumeUuid);
                o.put("size", r.sizeBytes);
                o.put("fileCount", r.fileCount);
                o.put("createdAt", r.createdAt);
                arr.put(o);
            } catch (Throwable ignored) {}
        }
        prefs(context).edit().putString(KEY_RECORDS, arr.toString()).apply();
    }

    private static void addRecord(Context context, TransferRecord rec) {
        ArrayList<TransferRecord> list = loadRecords(context);
        ArrayList<TransferRecord> next = new ArrayList<>();
        next.add(rec);
        for (TransferRecord old : list) {
            if (old.id.equals(rec.id)) continue;
            if (rec.isApp() && old.isApp() && rec.packageName != null && rec.packageName.equals(old.packageName)) continue;
            next.add(old);
        }
        saveRecords(context, next);
    }

    private static void removeRecord(Context context, String id) {
        ArrayList<TransferRecord> list = loadRecords(context);
        ArrayList<TransferRecord> next = new ArrayList<>();
        for (TransferRecord old : list) if (!old.id.equals(id)) next.add(old);
        saveRecords(context, next);
    }

    // ---------------------------------------------------------------- source scanning

    static File markerFileFor(File source) {
        if (source == null || source.getName() == null) return null;
        File parent = source.getParentFile();
        return parent == null ? new File(source.getName() + MARKER_SUFFIX)
                : new File(parent, source.getName() + MARKER_SUFFIX);
    }

    static boolean isMarkerFile(File file) {
        return file != null && file.getName() != null && file.getName().endsWith(MARKER_SUFFIX);
    }

    /** Writes a human-readable note at the original location so the move stays visible on the device. */
    private static void writeMoveMarker(File source, boolean directory, TransferRecord rec, String destLabel) {
        File marker = markerFileFor(source);
        if (marker == null) return;
        try {
            String when = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(rec.createdAt));
            String kind = directory ? "文件夹" : "文件";
            String body = "此" + kind + "已由「PICO 空间清理」搬到 U 盘，本体原位置不留内容。\n\n"
                    + "名称：" + rec.name + "\n"
                    + "搬到 U 盘时间：" + when + "\n"
                    + "U 盘位置：" + destLabel + "\n"
                    + "原位置：" + rec.sourcePath + "\n"
                    + "大小：" + StorageScanner.formatBytes(rec.sizeBytes) + "\n\n"
                    + "恢复方法：打开 PICO 空间清理 → 空间腾挪 → 文件搬家 →「已搬到 U 盘」，"
                    + "插回同一块 U 盘后点「恢复到本体」。恢复后本提示文件会自动删除。\n"
                    + "本文件只是提示，可随时手动删除。\n";
            writeText(marker, body);
        } catch (Throwable ignored) {}
    }

    static ArrayList<MoveSource> scanMoveSources() {
        ArrayList<MoveSource> out = new ArrayList<>();
        File root = Environment.getExternalStorageDirectory();
        File[] children;
        try { children = root.listFiles(); } catch (Throwable t) { children = null; }
        if (children == null) return out;
        for (File child : children) {
            String name = child.getName();
            if (name == null || name.isEmpty()) continue;
            if (name.startsWith(".")) continue;
            if ("Android".equalsIgnoreCase(name)) continue;
            if (name.endsWith(MARKER_SUFFIX)) continue;
            try {
                if (isSymlink(child)) continue;
            } catch (Throwable ignored) {}
            MoveSource s = new MoveSource();
            s.file = child;
            s.name = name;
            s.directory = child.isDirectory();
            long[] acc = new long[2];
            int[] media = new int[3];
            if (s.directory) {
                walkSize(child, acc, media);
            } else if (child.isFile()) {
                acc[0] = child.length();
                acc[1] = 1;
                countMedia(child.getName(), media);
            }
            s.sizeBytes = acc[0];
            s.fileCount = acc[1];
            s.videoFiles = media[0];
            s.imageFiles = media[1];
            s.musicFiles = media[2];
            if (s.directory || s.sizeBytes > 0L) out.add(s);
        }
        // Media folders (video, then images, then music) are listed first so quick selection stays visible.
        java.util.Collections.sort(out, new java.util.Comparator<MoveSource>() {
            @Override public int compare(MoveSource a, MoveSource b) {
                int ra = mediaRank(a);
                int rb = mediaRank(b);
                if (ra != rb) return Integer.compare(ra, rb);
                int c = Long.compare(b.sizeBytes, a.sizeBytes);
                if (c != 0) return c;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private static int mediaRank(MoveSource s) {
        if (s.videoFiles > 0) return 0;
        if (s.imageFiles > 0) return 1;
        if (s.musicFiles > 0) return 2;
        return 3;
    }

    private static void countMedia(String name, int[] media) {
        if (StorageScanner.isVideoName(name)) media[0]++;
        else if (StorageScanner.isImageName(name)) media[1]++;
        else if (StorageScanner.isMusicName(name)) media[2]++;
    }

    private static void walkSize(File f, long[] acc, int[] media) {
        try {
            if (isSymlink(f)) return;
            if (f.isDirectory()) {
                File[] kids = f.listFiles();
                if (kids != null) for (File k : kids) walkSize(k, acc, media);
            } else if (f.isFile()) {
                long len = f.length();
                acc[0] = saturatedAdd(acc[0], len);
                acc[1] = saturatedAdd(acc[1], 1L);
                countMedia(f.getName(), media);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isSymlink(File f) {
        try {
            return Os.lstat(f.getAbsolutePath()).st_mode != 0
                    && (Os.lstat(f.getAbsolutePath()).st_mode & OsConstants.S_IFMT) == OsConstants.S_IFLNK;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---------------------------------------------------------------- file move / restore

    static OpResult moveToUsb(Context context, ExtVolume vol, String destSubdir, MoveSource src,
                              ProgressCallback cb) throws IOException {
        if (vol == null || vol.root == null) throw new IOException("未连接 U 盘");
        if (src == null || src.file == null || !src.file.exists()) throw new IOException("源文件已不存在");
        if (vol.freeBytes > 0 && vol.freeBytes < src.sizeBytes + 64L * 1024L * 1024L) {
            throw new IOException("U 盘剩余空间不足，至少需要 " + StorageScanner.formatBytes(src.sizeBytes + 64L * 1024L * 1024L));
        }
        long now = System.currentTimeMillis();
        String id = UUID.randomUUID().toString();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(now));
        String rel = joinRel(sanitizeRelative(destSubdir), "files",
                stamp + "_" + sanitizeFile(src.name) + "_" + id.substring(0, 6));
        File destDir = new File(vol.root, rel);
        File contentDir = new File(destDir, "content");
        if (!contentDir.mkdirs()) throw new IOException("无法在 U 盘创建目标文件夹，请检查 U 盘权限或空间");
        TransferRecord rec = new TransferRecord();
        rec.id = id;
        rec.type = TYPE_FILE;
        rec.name = src.name;
        rec.sourcePath = src.file.getAbsolutePath();
        rec.destRel = rel;
        rec.volumeUuid = vol.uuid;
        rec.sizeBytes = src.sizeBytes;
        rec.fileCount = src.fileCount;
        rec.createdAt = now;
        ProgressContext pc = new ProgressContext(cb, "正在复制到 U 盘", src.sizeBytes, (int) Math.min(Integer.MAX_VALUE, Math.max(1L, src.fileCount)));
        try {
            copyTree(src.file, new File(contentDir, src.name), pc);
            writeManifest(destDir, rec, "moved");
            addRecord(context, rec);
        } catch (Throwable t) {
            deleteRecursively(destDir);
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() == null ? "复制失败" : t.getMessage());
        }
        OpResult result = new OpResult();
        result.record = rec;
        boolean deleted = deleteRecursively(src.file);
        if (src.file.exists() || !deleted) {
            result.warning = "已备份到 U 盘，但本体部分内容未能删除，请手动检查：" + src.name;
        } else {
            writeMoveMarker(src.file, src.directory, rec, "U 盘 / " + rec.destRel);
        }
        return result;
    }

    static OpResult restoreFileToOriginal(Context context, ExtVolume vol, TransferRecord rec,
                                          boolean overwrite, ProgressCallback cb) throws IOException {
        if (vol == null || vol.root == null) throw new IOException("未连接 U 盘");
        if (rec == null || !TYPE_FILE.equals(rec.type)) throw new IOException("无效的记录");
        if (!vol.uuid.equals(rec.volumeUuid)) throw new IOException("请插回原来的 U 盘后再恢复");
        File destDir = new File(vol.root, rec.destRel);
        File contentFile = new File(new File(destDir, "content"), rec.name);
        if (!contentFile.exists()) throw new IOException("U 盘中的备份内容不存在：" + rec.destRel);
        File target = new File(rec.sourcePath);
        if (target.exists()) {
            if (!overwrite) throw new IOException("本体已存在同名内容");
            deleteRecursively(target);
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("无法创建本体目录");
        ProgressContext pc = new ProgressContext(cb, "正在恢复到本体", rec.sizeBytes,
                (int) Math.min(Integer.MAX_VALUE, Math.max(1L, rec.fileCount)));
        copyTree(contentFile, target, pc);
        OpResult result = new OpResult();
        result.record = rec;
        deleteRecursively(destDir);
        removeRecord(context, rec.id);
        File marker = markerFileFor(target);
        if (marker != null && marker.exists()) {
            try { marker.delete(); } catch (Throwable ignored) {}
        }
        try {
            MediaScannerConnection.scanFile(context.getApplicationContext(), new String[]{target.getAbsolutePath()}, null, null);
        } catch (Throwable ignored) {}
        return result;
    }

    private static void copyTree(File src, File dst, ProgressContext pc) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
        if (isSymlink(src)) return;
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("无法创建目录：" + dst.getName());
            File[] kids = src.listFiles();
            if (kids == null) throw new IOException("无法读取目录：" + src.getName());
            for (File k : kids) copyTree(k, new File(dst, k.getName()), pc);
        } else if (src.isFile()) {
            copyOneFile(src, dst, pc);
        }
    }

    private static void copyOneFile(File src, File dst, ProgressContext pc) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("无法创建目录：" + parent.getName());
        File part = new File(dst.getAbsolutePath() + ".part");
        MessageDigest sourceDigest = newSha256();
        long copied = 0L;
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(src);
            out = new FileOutputStream(part);
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
                out.write(buf, 0, n);
                sourceDigest.update(buf, 0, n);
                copied += n;
                pc.doneBytes += n;
                pc.report(src.getName());
            }
            out.getFD().sync();
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
        String expected = hex(sourceDigest.digest());
        String actual = sha256(part);
        if (!expected.equals(actual)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("校验失败：" + src.getName());
        }
        if (dst.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
        }
        if (!part.renameTo(dst)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new IOException("无法写入目标文件：" + dst.getName());
        }
        //noinspection ResultOfMethodCallIgnored
        dst.setLastModified(src.lastModified());
        pc.doneFiles++;
        pc.report(src.getName());
        if (copied <= 0L) pc.doneBytes = Math.max(pc.doneBytes, 0L);
    }

    // ---------------------------------------------------------------- app APK backup / reinstall

    static TransferRecord backupApp(Context context, ExtVolume vol, String destSubdir,
                                    String packageName, String label, ProgressCallback cb) throws IOException {
        if (vol == null || vol.root == null) throw new IOException("未连接 U 盘");
        PackageManager pm = context.getPackageManager();
        ApplicationInfo ai;
        PackageInfo pi;
        try {
            ai = pm.getApplicationInfo(packageName, 0);
            pi = pm.getPackageInfo(packageName, 0);
        } catch (Throwable t) {
            throw new IOException("无法读取应用信息");
        }
        LinkedHashSet<String> apkPaths = new LinkedHashSet<>();
        if (ai.sourceDir != null) apkPaths.add(ai.sourceDir);
        if (ai.splitSourceDirs != null) for (String s : ai.splitSourceDirs) if (s != null) apkPaths.add(s);
        if (ai.splitPublicSourceDirs != null) for (String s : ai.splitPublicSourceDirs) if (s != null) apkPaths.add(s);
        if (apkPaths.isEmpty()) throw new IOException("找不到该应用的安装包");
        if (apkPaths.size() > 1) throw new IOException("该应用使用拆分安装包，暂不支持备份");
        ArrayList<File> apks = new ArrayList<>();
        long totalBytes = 0L;
        for (String p : apkPaths) {
            File f = new File(p);
            if (!f.isFile() || !f.canRead() || f.length() <= 0L) throw new IOException("无法读取该应用的安装包，暂不支持备份");
            apks.add(f);
            totalBytes = saturatedAdd(totalBytes, f.length());
        }
        if (vol.freeBytes > 0 && vol.freeBytes < totalBytes + 32L * 1024L * 1024L) {
            throw new IOException("U 盘剩余空间不足");
        }
        String versionName = pi.versionName == null ? "" : pi.versionName;
        long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? pi.getLongVersionCode() : pi.versionCode;
        long now = System.currentTimeMillis();
        String id = UUID.randomUUID().toString();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(now));
        String rel = joinRel(sanitizeRelative(destSubdir), "apps", packageName,
                (versionName.isEmpty() ? "apk" : sanitizeFile(versionName)) + "_" + versionCode + "_" + stamp);
        File destDir = new File(vol.root, rel);
        if (!destDir.exists() && !destDir.mkdirs()) throw new IOException("无法在 U 盘创建备份目录");
        TransferRecord rec = new TransferRecord();
        rec.id = id;
        rec.type = TYPE_APP;
        rec.name = label == null || label.isEmpty() ? packageName : label;
        rec.sourcePath = packageName;
        rec.packageName = packageName;
        rec.versionName = versionName;
        rec.versionCode = versionCode;
        rec.destRel = rel;
        rec.volumeUuid = vol.uuid;
        rec.sizeBytes = totalBytes;
        rec.fileCount = apks.size();
        rec.createdAt = now;
        ProgressContext pc = new ProgressContext(cb, "正在备份安装包", totalBytes, apks.size());
        ArrayList<String> copiedNames = new ArrayList<>();
        try {
            int index = 0;
            for (File apk : apks) {
                String outName;
                if (index == 0) outName = "base.apk";
                else outName = "split_" + index + "_" + sanitizeFile(apk.getName());
                File target = new File(destDir, outName);
                // copyOneFile already verifies SHA-256 and writes a temp .part first.
                copyOneFile(apk, target, pc);
                copiedNames.add(outName);
                index++;
            }
            JSONObject manifest = new JSONObject();
            manifest.put("type", TYPE_APP);
            manifest.put("packageName", packageName);
            manifest.put("label", rec.name);
            manifest.put("versionName", versionName);
            manifest.put("versionCode", versionCode);
            manifest.put("createdAt", now);
            JSONArray files = new JSONArray();
            for (String n : copiedNames) files.put(n);
            manifest.put("apks", files);
            writeText(new File(destDir, "backup.json"), manifest.toString(2));
            // Remove older backups of the same package after the new one is complete.
            ArrayList<TransferRecord> old = loadRecords(context);
            for (TransferRecord r : old) {
                if (r.isApp() && packageName.equals(r.packageName) && !r.id.equals(rec.id)
                        && !r.destRel.equals(rec.destRel)) {
                    try {
                        deleteRecursively(new File(vol.root, r.destRel));
                    } catch (Throwable ignored) {}
                }
            }
            addRecord(context, rec);
        } catch (Throwable t) {
            deleteRecursively(destDir);
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() == null ? "备份失败" : t.getMessage());
        }
        return rec;
    }

    static void deleteAppBackup(Context context, TransferRecord rec, ExtVolume vol) {
        if (vol != null && vol.root != null && rec != null && rec.destRel != null) {
            try { deleteRecursively(new File(vol.root, rec.destRel)); } catch (Throwable ignored) {}
        }
        if (rec != null) removeRecord(context, rec.id);
    }

    static ArrayList<File> listBackupApks(ExtVolume vol, TransferRecord rec) {
        ArrayList<File> out = new ArrayList<>();
        if (vol == null || vol.root == null || rec == null) return out;
        File dir = new File(vol.root, rec.destRel);
        File base = new File(dir, "base.apk");
        if (base.isFile()) out.add(base);
        File[] kids = dir.listFiles();
        if (kids != null) {
            java.util.Arrays.sort(kids, new java.util.Comparator<File>() {
                @Override public int compare(File a, File b) { return a.getName().compareToIgnoreCase(b.getName()); }
            });
            for (File k : kids) {
                if (k.isFile() && k.getName().toLowerCase(Locale.US).endsWith(".apk") && !k.getName().equals("base.apk")) out.add(k);
            }
        }
        return out;
    }

    static void installBackupApks(Context context, ExtVolume vol, TransferRecord rec) throws IOException {
        if (vol == null || vol.root == null) throw new IOException("未连接 U 盘");
        if (rec == null || !rec.isApp()) throw new IOException("无效的备份记录");
        if (!vol.uuid.equals(rec.volumeUuid)) throw new IOException("请插回原来的 U 盘");
        ArrayList<File> apks = listBackupApks(vol, rec);
        if (apks.isEmpty()) throw new IOException("备份的安装包不存在");
        long total = 0L;
        for (File f : apks) total += f.length();
        PackageManager pm = context.getPackageManager();
        if (!pm.canRequestPackageInstalls()) {
            throw new IOException("请先允许本应用安装未知应用");
        }
        PackageInstaller installer = pm.getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(total);
        int sessionId;
        PackageInstaller.Session session = null;
        try {
            sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            for (File apk : apks) {
                InputStream in = null;
                OutputStream out = null;
                try {
                    in = new FileInputStream(apk);
                    out = session.openWrite(apk.getName(), 0L, apk.length());
                    byte[] buf = new byte[256 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                } finally {
                    closeQuietly(in);
                    closeQuietly(out);
                }
            }
            android.app.PendingIntent sender = android.app.PendingIntent.getBroadcast(
                    context.getApplicationContext(), sessionId,
                    new android.content.Intent("com.picospace.cleaner.INSTALL_RESULT").setPackage(context.getPackageName()),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_MUTABLE);
            session.commit(sender.getIntentSender());
        } catch (Throwable t) {
            if (session != null) {
                try { session.abandon(); } catch (Throwable ignored) {}
            }
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException("无法启动安装：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        } finally {
            if (session != null) closeQuietlySession(session);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static void writeManifest(File dir, TransferRecord rec, String status) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", rec.id);
            o.put("type", rec.type);
            o.put("name", rec.name);
            o.put("sourcePath", rec.sourcePath);
            o.put("packageName", rec.packageName == null ? "" : rec.packageName);
            o.put("versionName", rec.versionName == null ? "" : rec.versionName);
            o.put("versionCode", rec.versionCode);
            o.put("destRel", rec.destRel);
            o.put("volumeUuid", rec.volumeUuid == null ? "" : rec.volumeUuid);
            o.put("size", rec.sizeBytes);
            o.put("fileCount", rec.fileCount);
            o.put("createdAt", rec.createdAt);
            o.put("status", status);
            writeText(new File(dir, MANIFEST), o.toString(2));
        } catch (Throwable ignored) {}
    }

    private static void writeText(File file, String text) throws IOException {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(file);
            fos.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            fos.getFD().sync();
        } finally {
            closeQuietly(fos);
        }
    }

    static boolean deleteRecursively(File file) {
        if (file == null || !file.exists()) return true;
        boolean ok = true;
        if (file.isDirectory()) {
            File[] kids = file.listFiles();
            if (kids != null) for (File k : kids) ok &= deleteRecursively(k);
        }
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            ok &= file.delete() || !file.exists();
        }
        return ok;
    }

    static String sanitizeRelative(String value) {
        if (value == null) return DEFAULT_DEST;
        String v = value.trim().replace('\\', '/');
        while (v.startsWith("/")) v = v.substring(1);
        if (v.isEmpty()) return DEFAULT_DEST;
        String[] parts = v.split("/");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null) continue;
            String t = p.trim();
            if (t.isEmpty() || ".".equals(t) || "..".equals(t)) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(t);
        }
        return sb.length() == 0 ? DEFAULT_DEST : sb.toString();
    }

    private static String sanitizeFile(String name) {
        if (name == null) return "item";
        String s = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return s.isEmpty() ? "item" : s;
    }

    private static String joinRel(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(p);
        }
        return sb.toString();
    }

    private static MessageDigest newSha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (Throwable t) { throw new RuntimeException(t); }
    }

    private static String sha256(File file) throws IOException {
        MessageDigest md = newSha256();
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return hex(md.digest());
        } finally {
            closeQuietly(in);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Throwable ignored) {}
    }

    private static void closeQuietlySession(PackageInstaller.Session s) {
        try { s.close(); } catch (Throwable ignored) {}
    }

    private static long saturatedAdd(long a, long b) {
        if (b > 0L && a > Long.MAX_VALUE - b) return Long.MAX_VALUE;
        return a + Math.max(0L, b);
    }

    static File destinationRoot(ExtVolume vol, String subdir) {
        return new File(vol.root, sanitizeRelative(subdir));
    }
}
