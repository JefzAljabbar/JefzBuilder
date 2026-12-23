package com.jefz.builder;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

// memberi installer Android akses baca ke APK milik aplikasi
public class ApkProvider extends ContentProvider {
    static Uri uri(File f) {
        return new Uri.Builder().scheme("content").authority("com.jefz.builder.apk").appendPath(f.getName())
                .appendQueryParameter("p", f.getAbsolutePath()).build();
    }

    File file(Uri u) throws FileNotFoundException {
        try {
            File f = new File(u.getQueryParameter("p")).getCanonicalFile();
            String p = f.getPath();
            if (p.endsWith(".apk") && (p.startsWith(getContext().getFilesDir().getCanonicalPath() + "/")
                    || p.startsWith(getContext().getCacheDir().getCanonicalPath() + "/")
                    || p.startsWith(Store.downloads().getCanonicalPath() + "/"))) return f;
        } catch (Exception ignored) { }
        throw new FileNotFoundException(u.toString());
    }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
        try {
            File f = file(u);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) { return null; }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return Store.MIME; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
