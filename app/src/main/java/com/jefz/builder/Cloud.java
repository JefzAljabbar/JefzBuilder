package com.jefz.builder;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

// akses API GitHub (hanya membaca)
class Cloud {
    static final String API = "https://api.github.com", REPO = "jefzbuilder-work";
    final Context c; final Builder.Log log; final String token; String base;
    Cloud(Context c, String token, Builder.Log log) { this.c = c; this.token = token; this.log = log; }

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
