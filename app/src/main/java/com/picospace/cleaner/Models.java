package com.picospace.cleaner;

import android.graphics.drawable.Drawable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

final class AppStat {
    String packageName;
    String label;
    Drawable icon;
    int uid;
    long firstInstallTime;
    long appBytes;
    long dataBytes;
    long cacheBytes;
    long totalBytes;
    boolean userApp;
    boolean statsAvailable;
}

final class FileItem {
    File file;
    String name;
    String path;
    String parent;
    long size;
    long modified;
    int kind;
    String apkLabel;
    String apkPackage;
    String apkVersion;
}

final class ScanResult {
    final List<FileItem> apks = new ArrayList<>();
    final List<FileItem> videos = new ArrayList<>();
    final List<FileItem> images = new ArrayList<>();
    final List<FileItem> musics = new ArrayList<>();
    final List<FileItem> otherBig = new ArrayList<>();
    int unreadableDirs;
    long elapsedMs;

    List<FileItem> listFor(int kind) {
        if (kind == StorageScanner.KIND_APK) return apks;
        if (kind == StorageScanner.KIND_VIDEO) return videos;
        if (kind == StorageScanner.KIND_IMAGE) return images;
        if (kind == StorageScanner.KIND_MUSIC) return musics;
        return otherBig;
    }

    long totalBytes(int kind) {
        long sum = 0;
        for (FileItem item : listFor(kind)) sum += item.size;
        return sum;
    }
}
