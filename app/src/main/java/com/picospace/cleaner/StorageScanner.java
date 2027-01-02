package com.picospace.cleaner;

import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Environment;
import android.os.Process;
import android.os.storage.StorageManager;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class StorageScanner {
    static final int KIND_APK = 1;
    static final int KIND_VIDEO = 2;
    static final int KIND_IMAGE = 3;
    static final int KIND_MUSIC = 4;
    static final int KIND_OTHER = 5;
    static final long OTHER_MIN = 50L * 1024L * 1024L;

    private static final Set<String> VIDEO_EXT = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v",
            "mpg", "mpeg", "ts", "m2ts", "mts", "3gp", "3g2", "vob",
            "ogv", "rm", "rmvb", "asf", "f4v", "divx", "mxf"
    ));
    private static final Set<String> IMAGE_EXT = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif",
            "raw", "dng", "avif", "tif", "tiff", "svg", "jfif", "cr2", "nef", "arw"
    ));
    private static final Set<String> MUSIC_EXT = new HashSet<>(Arrays.asList(
            "mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "wma",
            "ape", "alac", "mid", "midi", "amr", "dsf", "dff", "aiff", "aif", "mka"
    ));
    private static final Set<String> APK_EXT = new HashSet<>(Arrays.asList("apk", "apks", "xapk"));

    static boolean isVideoName(String name) { return VIDEO_EXT.contains(extension(name)); }
    static boolean isImageName(String name) { return IMAGE_EXT.contains(extension(name)); }
    static boolean isMusicName(String name) { return MUSIC_EXT.contains(extension(name)); }

    private StorageScanner() {}

    static String formatBytes(long bytes) {
        if (bytes < 0) return "--";
        double gib = 1024.0 * 1024.0 * 1024.0;
        double mib = 1024.0 * 1024.0;
        double kib = 1024.0;
        if (bytes >= 1024L * 1024L * 1024L) return String.format(Locale.CHINA, "%.2f GiB", bytes / gib);
        if (bytes >= 100L * 1024L * 1024L) return String.format(Locale.CHINA, "%.1f MiB", bytes / mib);
        if (bytes >= 1024L * 1024L) return String.format(Locale.CHINA, "%.2f MiB", bytes / mib);
        if (bytes >= 1024L) return String.format(Locale.CHINA, "%.1f KiB", bytes / kib);
        return bytes + " B";
    }

    static String formatTime(long millis) {
        if (millis <= 0) return "时间未知";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
    }

    @SuppressWarnings("deprecation")
    static ArrayList<AppStat> scanApps(Context context) {
        final Context appContext = context.getApplicationContext();
        PackageManager pm = appContext.getPackageManager();
        StorageStatsManager sm = (StorageStatsManager) appContext.getSystemService(Context.STORAGE_STATS_SERVICE);
        ArrayList<AppStat> result = new ArrayList<>();
        List<ApplicationInfo> apps;
        try {
            apps = pm.getInstalledApplications(0);
        } catch (Throwable error) {
            return result;
        }
        for (ApplicationInfo ai : apps) {
            try {
                AppStat stat = new AppStat();
                stat.packageName = ai.packageName;
                stat.uid = ai.uid;
                try {
                    PackageInfo info = pm.getPackageInfo(ai.packageName, 0);
                    stat.firstInstallTime = info.firstInstallTime;
                } catch (Throwable ignored) {}
                CharSequence label = ai.loadLabel(pm);
                stat.label = label == null ? ai.packageName : label.toString().trim();
                if (stat.label.isEmpty()) stat.label = ai.packageName;
                try {
                    stat.icon = ai.loadIcon(pm);
                } catch (Throwable ignored) {}
                stat.userApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                        || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                if (sm != null) {
                    StorageStats s = null;
                    try {
                        s = sm.queryStatsForPackage(StorageManager.UUID_DEFAULT, ai.packageName, Process.myUserHandle());
                    } catch (Throwable first) {
                        try {
                            s = sm.queryStatsForUid(StorageManager.UUID_DEFAULT, ai.uid);
                        } catch (Throwable ignored) {}
                    }
                    if (s != null) {
                        stat.appBytes = Math.max(0, s.getAppBytes());
                        stat.dataBytes = Math.max(0, s.getDataBytes());
                        stat.cacheBytes = Math.max(0, s.getCacheBytes());
                        stat.totalBytes = stat.appBytes + stat.dataBytes + stat.cacheBytes;
                        stat.statsAvailable = true;
                    }
                }
                if (!stat.statsAvailable && ai.sourceDir != null) {
                    stat.appBytes = Math.max(0, new File(ai.sourceDir).length());
                    stat.totalBytes = stat.appBytes;
                }
                result.add(stat);
            } catch (Throwable ignored) {}
        }
        Collections.sort(result, new Comparator<AppStat>() {
            @Override
            public int compare(AppStat a, AppStat b) {
                int byTotal = Long.compare(b.totalBytes, a.totalBytes);
                return byTotal != 0 ? byTotal : a.label.compareToIgnoreCase(b.label);
            }
        });
        return result;
    }

    static ScanResult scanFiles(Context context) {
        final long started = System.currentTimeMillis();
        final ScanResult result = new ScanResult();
        final File rootFile = Environment.getExternalStorageDirectory();
        final Path root = rootFile.toPath().toAbsolutePath().normalize();
        final Path deniedData = root.resolve("Android/data").normalize();
        final Path deniedObb = root.resolve("Android/obb").normalize();
        final PackageManager pm = context.getApplicationContext().getPackageManager();
        if (!rootFile.exists()) return result;
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.equals(deniedData) || dir.equals(deniedObb)) return FileVisitResult.SKIP_SUBTREE;
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) {
                    if (!attrs.isRegularFile()) return FileVisitResult.CONTINUE;
                    long size = attrs.size();
                    if (size <= 0) return FileVisitResult.CONTINUE;
                    String name = path.getFileName().toString();
                    String ext = extension(name);
                    boolean isApk = APK_EXT.contains(ext);
                    boolean isVideo = VIDEO_EXT.contains(ext);
                    boolean isImage = IMAGE_EXT.contains(ext);
                    boolean isMusic = MUSIC_EXT.contains(ext);
                    if (!isApk && !isVideo && !isImage && !isMusic && size < OTHER_MIN) return FileVisitResult.CONTINUE;
                    // Pictures and music inside system folders (Android/, launcher splashes, hidden caches such as
                    // .thumbnails) are system data, not the user's media, so skip them.
                    if ((isImage || isMusic) && isSystemMediaPath(root, path)) return FileVisitResult.CONTINUE;
                    try {
                        FileItem item = new FileItem();
                        item.file = path.toFile();
                        item.name = name;
                        item.path = path.toString();
                        Path par = path.getParent();
                        item.parent = par == null ? "" : par.toString();
                        item.size = size;
                        item.modified = attrs.lastModifiedTime().toMillis();
                        if (isApk) {
                            item.kind = KIND_APK;
                            if (ext.equals("apk")) readApkInfo(item, pm);
                            result.apks.add(item);
                        } else if (isVideo) {
                            item.kind = KIND_VIDEO;
                            result.videos.add(item);
                        } else if (isImage) {
                            item.kind = KIND_IMAGE;
                            result.images.add(item);
                        } else if (isMusic) {
                            item.kind = KIND_MUSIC;
                            result.musics.add(item);
                        } else {
                            item.kind = KIND_OTHER;
                            result.otherBig.add(item);
                        }
                    } catch (Throwable ignored) {}
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    result.unreadableDirs++;
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (Throwable ignored) {}
        Comparator<FileItem> order = new Comparator<FileItem>() {
            @Override
            public int compare(FileItem a, FileItem b) {
                int bySize = Long.compare(b.size, a.size);
                return bySize != 0 ? bySize : a.name.compareToIgnoreCase(b.name);
            }
        };
        Collections.sort(result.apks, order);
        Collections.sort(result.videos, order);
        Collections.sort(result.images, order);
        Collections.sort(result.musics, order);
        Collections.sort(result.otherBig, order);
        result.elapsedMs = System.currentTimeMillis() - started;
        return result;
    }

    /** True when the file sits in Android/, AppSplash/ or any hidden directory/file (e.g. .thumbnails). */
    private static boolean isSystemMediaPath(Path root, Path file) {
        try {
            Path rel = root.relativize(file);
            int count = rel.getNameCount();
            for (int i = 0; i < count; i++) {
                String part = rel.getName(i).toString();
                if (part.isEmpty()) continue;
                if (part.startsWith(".")) return true;
                if (i == 0 && ("Android".equalsIgnoreCase(part) || "AppSplash".equalsIgnoreCase(part))) return true;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    @SuppressWarnings("deprecation")
    private static void readApkInfo(FileItem item, PackageManager pm) {
        try {
            PackageInfo info = pm.getPackageArchiveInfo(item.path, 0);
            if (info == null) return;
            if (info.applicationInfo != null) {
                ApplicationInfo ai = info.applicationInfo;
                ai.sourceDir = item.path;
                ai.publicSourceDir = item.path;
                try {
                    CharSequence label = pm.getApplicationLabel(ai);
                    if (label != null) item.apkLabel = label.toString();
                } catch (Throwable ignored) {}
            }
            item.apkPackage = info.packageName;
            item.apkVersion = info.versionName;
        } catch (Throwable ignored) {}
    }
}
