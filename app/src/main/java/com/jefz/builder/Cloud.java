package com.jefz.builder;

import android.content.Context;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.json.*;

// build lewat GitHub Actions (Kotlin, AndroidX, dependency Maven)
class Cloud {
    static final String API = "https://api.github.com", REPO = "jefzbuilder-work";
    final Context c; final Builder.Log log; final String token; String base;
    Cloud(Context c, String token, Builder.Log log) { this.c = c; this.token = token; this.log = log; }

    File build(InputStream zip) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        for (int n; (n = zip.read(buf)) > 0; ) {
            bo.write(buf, 0, n);
            if (bo.size() > 50 * 1024 * 1024) throw new Exception("ZIP lebih dari 50 MB, hapus folder build/ dan .gradle/");
        }

        log.add("[1/4] Siapkan repo...");
        String user = json("GET", API + "/user", null).getString("login");
        base = API + "/repos/" + user + "/" + REPO;
        JSONObject repo;
        try { repo = json("GET", base, null); }
        catch (FileNotFoundException e) {
            json("POST", API + "/user/repos", new JSONObject().put("name", REPO).put("private", true).put("auto_init", true));
            Thread.sleep(3000);
            repo = json("GET", base, null);
        }
        String branch = repo.getString("default_branch");

        log.add("[2/4] Upload ZIP (" + bo.size() / 1024 + " KB)...");
        String head = json("GET", base + "/git/ref/heads/" + branch, null).getJSONObject("object").getString("sha");
        String baseTree = json("GET", base + "/git/commits/" + head, null).getJSONObject("tree").getString("sha");
        ByteArrayOutputStream yml = new ByteArrayOutputStream();
        try (InputStream in = c.getAssets().open("jefz.yml")) { Builder.copy(in, yml); }
        JSONArray items = new JSONArray()
                .put(item("project.zip", bo.toByteArray()))
                .put(item(".github/workflows/jefz.yml", yml.toByteArray()));
        String tree = json("POST", base + "/git/trees", new JSONObject().put("base_tree", baseTree).put("tree", items)).getString("sha");
        // commit tanpa parent agar ZIP lama tidak menumpuk di repo
        String sha = json("POST", base + "/git/commits", new JSONObject().put("message", "build " + System.currentTimeMillis())
                .put("tree", tree).put("parents", new JSONArray())).getString("sha");
        json("PATCH", base + "/git/refs/heads/" + branch, new JSONObject().put("sha", sha).put("force", true));

        log.add("[3/4] Build di GitHub...");
        long start = System.currentTimeMillis();
        String last = "", lastStep = "";
        JSONObject run;
        while (true) {
            Thread.sleep(5000);
            long sec = (System.currentTimeMillis() - start) / 1000;
            if (sec > 30 * 60) throw new Exception("Lebih dari 30 menit, cek tab Actions");
            JSONArray runs;
            try { runs = json("GET", base + "/actions/runs?head_sha=" + sha, null).getJSONArray("workflow_runs"); }
            catch (FileNotFoundException e) { throw e; }
            catch (IOException e) { log.add("Koneksi putus, coba lagi..."); continue; }
            if (runs.length() == 0) {
                if (sec > 90) throw new Exception("Build tidak mulai. Cek apakah Actions aktif di repo " + REPO);
                continue;
            }
            run = runs.getJSONObject(0);
            String st = run.getString("status");
            if (!st.equals(last)) { log.add("Status: " + st + " (" + sec + " dtk)"); last = st; }
            if (st.equals("completed")) break;
            String now = current(run.getLong("id"));
            if (!now.isEmpty() && !now.equals(lastStep)) { log.step(now); lastStep = now; }
        }
        long id = run.getLong("id");
        if (!run.getString("conclusion").equals("success")) throw new Exception("Build error:\n" + errors(id));

        log.add("[4/4] Download APK...");
        JSONArray arts = json("GET", base + "/actions/runs/" + id + "/artifacts", null).getJSONArray("artifacts");
        if (arts.length() == 0) throw new Exception("APK tidak ditemukan (bukan proyek aplikasi?)");
        File dir = new File(c.getFilesDir(), "out");
        Builder.delete(dir); dir.mkdirs();
        File out = null;
        try (InputStream in = open("GET", arts.getJSONObject(0).getString("archive_download_url"), null);
             ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String name = new File(e.getName()).getName();
                if (!name.endsWith(".apk")) continue;
                // bila APK dipisah per ABI, utamakan arm64 / universal
                if (out != null && !name.contains("arm64") && !name.contains("universal")) continue;
                out = new File(dir, name);
                try (OutputStream o = new FileOutputStream(out)) { Builder.copy(z, o); }
            }
        }
        if (out == null) throw new Exception("Artifact tidak berisi APK");
        return out;
    }

    // nama langkah yang sedang berjalan di GitHub
    String current(long runId) {
        try {
            JSONArray jobs = json("GET", base + "/actions/runs/" + runId + "/jobs", null).getJSONArray("jobs");
            if (jobs.length() == 0) return "Menunggu server GitHub";
            JSONArray steps = jobs.getJSONObject(0).optJSONArray("steps");
            for (int i = 0; steps != null && i < steps.length(); i++) {
                JSONObject s = steps.getJSONObject(i);
                if (s.getString("status").equals("in_progress")) return s.getString("name");
            }
        } catch (Exception ignored) { }
        return "";
    }

    JSONObject item(String path, byte[] data) throws Exception {
        String sha = json("POST", base + "/git/blobs", new JSONObject().put("encoding", "base64")
                .put("content", Base64.encodeToString(data, Base64.NO_WRAP))).getString("sha");
        return new JSONObject().put("path", path).put("mode", "100644").put("type", "blob").put("sha", sha);
    }

    // ambil baris error + ekor log
    String errors(long runId) throws Exception {
        JSONArray jobs = json("GET", base + "/actions/runs/" + runId + "/jobs", null).getJSONArray("jobs");
        if (jobs.length() == 0) return "Tidak ada log, cek tab Actions";
        StringBuilder err = new StringBuilder();
        java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                open("GET", base + "/actions/jobs/" + jobs.getJSONObject(0).getLong("id") + "/logs", null), StandardCharsets.UTF_8))) {
            for (String s; (s = r.readLine()) != null; ) {
                s = s.replaceFirst("^\\S+Z ", "");
                if (err.length() < 8000 && (s.startsWith("e: ") || s.contains("error:") || s.contains("What went wrong"))) err.append(s).append('\n');
                tail.add(s);
                if (tail.size() > 40) tail.poll();
            }
        }
        return err + "\n--- akhir log ---\n" + String.join("\n", tail);
    }

    JSONObject json(String method, String url, JSONObject body) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (InputStream in = open(method, url, body)) { Builder.copy(in, o); }
        return new JSONObject(o.toString("UTF-8"));
    }

    InputStream open(String method, String url, JSONObject body) throws Exception {
        return open(method, url, body, "application/vnd.github+json");
    }

    InputStream open(String method, String url, JSONObject body, String accept) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(20000); h.setReadTimeout(120000);
        h.setInstanceFollowRedirects(false);
        h.setRequestProperty("Authorization", "Bearer " + token);
        h.setRequestProperty("Accept", accept);
        h.setRequestProperty("User-Agent", "JefzBuilder");
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        }
        int code = h.getResponseCode();
        if (code == 302) { // link unduhan: token tidak boleh ikut dikirim
            HttpURLConnection d = (HttpURLConnection) new URL(h.getHeaderField("Location")).openConnection();
            d.setReadTimeout(120000);
            return d.getInputStream();
        }
        if (code < 300) return h.getInputStream();
        if (code == 404 && method.equals("GET")) throw new FileNotFoundException("404 " + url);
        if (code == 401) throw new Exception("Token salah atau kedaluwarsa");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        if (h.getErrorStream() != null) Builder.copy(h.getErrorStream(), o);
        throw new Exception("GitHub " + code + " (cek scope token: repo + workflow)\n" + o.toString("UTF-8"));
    }
}
