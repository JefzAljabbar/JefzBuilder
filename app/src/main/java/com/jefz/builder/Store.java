package com.jefz.builder;

import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.*;
import java.util.*;

// riwayat: files/apps/<package>/<nama>_v<versi>_<waktu>.apk
class Store {
    static final String MIME = "application/vnd.android.package-archive";
    static class Info { String label = "?", version = "?"; int code; Drawable icon; }

    static Info info(Context c, File f) {
        Info i = new Info();
        PackageManager pm = c.getPackageManager();
        PackageInfo p = pm.getPackageArchiveInfo(f.getPath(), 0);
        if (p == null) return i;
        p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = f.getPath();
        i.label = p.applicationInfo.loadLabel(pm).toString();
        i.icon = p.applicationInfo.loadIcon(pm);
        i.version = String.valueOf(p.versionName); i.code = p.versionCode;
        return i;
    }

    static String safe(String s) { return s.replaceAll("[^A-Za-z0-9._ -]", "_").trim(); }

    static File add(Context c, File apk) throws Exception {
        PackageInfo p = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        if (p == null) throw new Exception("APK tidak valid");
        Info i = info(c, apk);
        File dir = new File(c.getFilesDir(), "apps/" + p.packageName);
        dir.mkdirs();
        String time = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File out = new File(dir, safe(i.label + "_v" + i.version + "_" + time) + ".apk");
        try (InputStream in = new FileInputStream(apk); OutputStream o = new FileOutputStream(out)) { Builder.copy(in, o); }
        apk.delete();
        return out;
    }

    static List<File> apps(Context c) {
        List<File> l = new ArrayList<>();
        File[] d = new File(c.getFilesDir(), "apps").listFiles();
        if (d != null) for (File f : d) if (!versions(f).isEmpty()) l.add(f);
        l.sort((a, b) -> Long.compare(versions(b).get(0).lastModified(), versions(a).get(0).lastModified()));
        return l;
    }

    static List<File> versions(File dir) {
        List<File> l = new ArrayList<>();
        Builder.walk(dir, ".apk", l);
        l.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return l;
    }

    // salinan ke Download/JefzBuilder/<nama aplikasi>/ (Android 10+)
    static String export(Context c, File f) { return save(c, f, "Download/JefzBuilder/" + safe(info(c, f).label), MIME); }

    static String save(Context c, File f, String folder, String mime) {
        if (Build.VERSION.SDK_INT < 29) return null;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
            Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            try (InputStream in = new FileInputStream(f); OutputStream o = c.getContentResolver().openOutputStream(u)) { Builder.copy(in, o); }
            return folder;
        } catch (Exception e) { return null; }
    }
}
