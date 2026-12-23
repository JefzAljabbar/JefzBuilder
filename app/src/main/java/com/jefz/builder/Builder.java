package com.jefz.builder;

import java.io.*;
import java.util.*;

// alat bantu file (tidak ada proses build di aplikasi)
class Builder {
    interface Log { void add(String s); default void step(String s) {} }

    static void walk(File d, String ext, List<File> out) {
        File[] l = d.listFiles();
        if (l == null) return;
        for (File f : l) if (f.isDirectory()) walk(f, ext, out); else if (f.getName().endsWith(ext)) out.add(f);
    }
    static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) delete(x);
        f.delete();
    }
    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
    }

    static String read(File f) throws IOException { return new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"); }
    static void write(File f, String s) throws IOException { java.nio.file.Files.write(f.toPath(), s.getBytes("UTF-8")); }
}
