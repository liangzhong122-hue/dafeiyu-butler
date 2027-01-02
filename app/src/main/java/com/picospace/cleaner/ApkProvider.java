package com.picospace.cleaner;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Minimal read-only provider exposing a backed-up APK on the USB drive to the system installer. */
public final class ApkProvider extends ContentProvider {
    static final String AUTHORITY = "com.picospace.cleaner.apks";

    static Uri uriFor(String recordId, int apkIndex) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath(recordId).appendPath(String.valueOf(apkIndex)).build();
    }

    private File resolve(Uri uri) {
        if (uri == null) return null;
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.size() < 2) return null;
        String id = segments.get(0);
        int index;
        try { index = Integer.parseInt(segments.get(1)); } catch (Throwable t) { return null; }
        Context context = getContext();
        if (context == null) return null;
        TransferManager.TransferRecord target = null;
        for (TransferManager.TransferRecord rec : TransferManager.loadRecords(context)) {
            if (id.equals(rec.id)) { target = rec; break; }
        }
        if (target == null || !target.isApp()) return null;
        TransferManager.ExtVolume vol = TransferManager.findExactVolume(context, target.volumeUuid);
        if (vol == null) return null;
        List<File> apks = TransferManager.listBackupApks(vol, target);
        if (index < 0 || index >= apks.size()) return null;
        return apks.get(index);
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file = resolve(uri);
        if (file == null || !file.isFile()) return null;
        String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = "base.apk";
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = file.length();
            else row[i] = null;
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(uri);
        if (file == null || !file.isFile()) throw new FileNotFoundException("APK not found");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
