package com.jefz.builder;

import android.content.Context;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

// daftar & unduh APK dari semua repo (Releases, Artifacts, file .apk)
class Gh extends Cloud {
    static class Apk { String name, info, date, url, accept; boolean zipped; long size; }
    int skipped;
    Gh(Context c, String token, Builder.Log log) { super(c, token, log); }

    Map<String, List<Apk>> scan() throws Exception {
        Map<String, List<Apk>> map = new LinkedHashMap<>();
        for (int page = 1; page <= 10; page++) {
            JSONArray repos = new JSONArray(text(API + "/user/repos?per_page=100&affiliation=owner&sort=pushed&page=" + page));
            for (int i = 0; i < repos.length(); i++) {
                JSONObject r = repos.getJSONObject(i);
                String full = r.getString("full_name"), name = r.getString("name");
                if (name.equals(REPO)) continue; // hasil builder ada di tab Hasil
                log.add("Memeriksa " + name + "...");
                List<Apk> l = new ArrayList<>();
                releases(full, l);
                artifacts(full, l);
                files(full, r.optString("default_branch", "main"), l);
                if (!l.isEmpty()) {
                    l.sort((a, b) -> b.date.compareTo(a.date));
                    map.put(name, l);
                }
            }
            if (repos.length() < 100) break;
        }
        return map;
    }

    void releases(String repo, List<Apk> l) {
        try {
            JSONArray rel = new JSONArray(text(API + "/repos/" + repo + "/releases?per_page=30"));
            for (int i = 0; i < rel.length(); i++) {
                JSONObject r = rel.getJSONObject(i);
                JSONArray as = r.getJSONArray("assets");
                for (int k = 0; k < as.length(); k++) {
                    JSONObject x = as.getJSONObject(k);
                    if (!x.getString("name").toLowerCase(Locale.US).endsWith(".apk")) continue;
                    add(l, x.getString("name"), "Release " + r.getString("tag_name"), x.getString("created_at"),
                            x.getString("url"), "application/octet-stream", false, x.getLong("size"));
                }
            }
        } catch (Exception e) { skipped++; }
    }

    void artifacts(String repo, List<Apk> l) {
        try {
            JSONArray as = json("GET", API + "/repos/" + repo + "/actions/artifacts?per_page=30", null).getJSONArray("artifacts");
            for (int i = 0; i < as.length(); i++) {
                JSONObject x = as.getJSONObject(i);
                if (x.getBoolean("expired")) continue;
                add(l, x.getString("name"), "Artifact Actions", x.getString("created_at"),
                        x.getString("archive_download_url"), "application/vnd.github+json", true, x.getLong("size_in_bytes"));
            }
        } catch (Exception e) { skipped++; }
    }

    void files(String repo, String branch, List<Apk> l) {
        try {
            JSONArray t = json("GET", API + "/repos/" + repo + "/git/trees/" + android.net.Uri.encode(branch) + "?recursive=1", null).getJSONArray("tree");
            for (int i = 0; i < t.length(); i++) {
                JSONObject x = t.getJSONObject(i);
                String p = x.getString("path");
                if (!p.toLowerCase(Locale.US).endsWith(".apk") || !x.getString("type").equals("blob")) continue;
                add(l, new File(p).getName(), "File di repo", "", x.getString("url"), "application/vnd.github.raw+json", false, x.optLong("size"));
            }
        } catch (Exception ignored) { } // repo kosong
    }

    static void add(List<Apk> l, String name, String info, String date, String url, String accept, boolean zipped, long size) {
        Apk a = new Apk();
        a.name = name; a.info = info; a.date = date; a.url = url; a.accept = accept; a.zipped = zipped; a.size = size;
        l.add(a);
    }

    String text(String url) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (InputStream in = open("GET", url, null)) { Builder.copy(in, o); }
        return o.toString("UTF-8");
    }

    File download(Apk a) throws Exception {
        File dir = new File(c.getCacheDir(), "github");
        Builder.delete(dir); dir.mkdirs();
        try (InputStream in = open("GET", a.url, null, a.accept)) {
            if (!a.zipped) {
                File f = new File(dir, Store.safe(a.name));
                try (OutputStream o = new FileOutputStream(f)) { Builder.copy(in, o); }
                return f;
            }
            try (ZipInputStream z = new ZipInputStream(in)) {
                for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                    String n = new File(e.getName()).getName();
                    if (!n.endsWith(".apk")) continue;
                    File f = new File(dir, Store.safe(n));
                    try (OutputStream o = new FileOutputStream(f)) { Builder.copy(z, o); }
                    return f;
                }
            }
        }
        throw new Exception("Tidak ada APK di dalam artifact ini");
    }
}
