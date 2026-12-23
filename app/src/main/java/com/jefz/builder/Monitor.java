package com.jefz.builder;

import android.content.Context;
import java.util.*;
import org.json.*;

// pantau semua repo yang di-push 24 jam terakhir (hanya membaca)
class Monitor extends Gh {
    static class Item { String repo, text, url, token, pushed, done = "", ver = ""; boolean busy, live, waiting, uploading; String event = ""; long runId, began, estimate, took; android.graphics.Bitmap icon; Map<String, String> links = new LinkedHashMap<>(); List<Apk> apks = new ArrayList<>(); }
    // hasil yang tidak berubah tidak diambil ulang, agar hemat kuota API
    static final Map<String, Item> cache = new java.util.concurrent.ConcurrentHashMap<>();
    Monitor(Context c, String token, Builder.Log log) { super(c, token, log); }

    List<Item> latest() throws Exception { return latest(false); }

    // all = semua repo, selain itu hanya yang di-push 24 jam terakhir
    List<Item> latest(boolean all) throws Exception {
        List<Item> out = new ArrayList<>();
        String since = java.time.Instant.now().minusSeconds(86400).toString();
        List<JSONObject> repos = new ArrayList<>();
        for (int page = 1; page <= (all ? 10 : 1); page++) {
            log.add("Mengambil daftar repo (halaman " + page + ")...");
            JSONArray a = new JSONArray(text(API + "/user/repos?per_page=50&sort=pushed&page=" + page));
            for (int k = 0; k < a.length(); k++) repos.add(a.getJSONObject(k));
            if (a.length() < 50) break;
        }
        for (int k = 0; k < repos.size(); k++) {
            JSONObject r = repos.get(k);
            String pushed = r.optString("pushed_at");
            if (!all && k >= 10 && pushed.compareTo(since) < 0) break;
            if (r.getString("name").equals(REPO)) continue;
            log.add("Memeriksa repo " + (k + 1) + "/" + repos.size() + "\n" + r.getString("full_name"));
            try { out.add(check(r, pushed)); }
            catch (Exception e) {
                Item i = new Item();
                i.repo = r.getString("full_name"); i.pushed = pushed; i.token = token; i.text = "⚠️ Gagal dicek (izin Actions: read / kuota API)";
                out.add(i);
            }
        }
        return out;
    }

    // cek super ringan: berubah berarti ada push baru
    String head() throws Exception {
        JSONArray a = new JSONArray(text(API + "/user/repos?per_page=10&sort=pushed"));
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < a.length(); k++) {
            JSONObject r = a.getJSONObject(k);
            if (!r.getString("name").equals(REPO)) b.append(r.getString("full_name")).append(r.optString("pushed_at"));
        }
        return b.toString();
    }

    // cek satu repo saja, jauh lebih cepat daripada semua repo
    Item one(String full) throws Exception {
        JSONObject r = json("GET", API + "/repos/" + full, null);
        return check(r, r.optString("pushed_at"));
    }

    Item check(JSONObject r, String pushed) throws Exception {
        String full = r.getString("full_name");
        JSONArray runs = json("GET", API + "/repos/" + full + "/actions/runs?per_page=10", null).getJSONArray("workflow_runs");
        JSONObject run = runs.optJSONObject(0);
        for (int k = 0; k < runs.length(); k++) // utamakan yang masih berjalan
            if (!runs.getJSONObject(k).getString("status").equals("completed")) { run = runs.getJSONObject(k); break; }
        boolean busy = run != null && !run.getString("status").equals("completed");
        // hasil tiap workflow untuk commit terbaru
        String sha = run == null ? "" : run.optString("head_sha");
        Set<Long> flows = new HashSet<>();
        StringBuilder ids = new StringBuilder();
        JSONObject bad = null; boolean ok = false, cancelled = false; long ended = 0;
        for (int k = 0; !busy && k < runs.length(); k++) {
            JSONObject x = runs.getJSONObject(k);
            if (!x.optString("head_sha").equals(sha) || !flows.add(x.optLong("workflow_id"))) continue;
            ids.append(x.getLong("id")).append('.').append(x.optInt("run_attempt")).append(' ');
            ended = Math.max(ended, millis(x.optString("updated_at")));
            String end = x.optString("conclusion");
            if (end.equals("failure") || end.equals("timed_out") || end.equals("startup_failure")) bad = x;
            else if (end.equals("cancelled")) cancelled = true;
            else if (end.equals("success")) ok = true;
        }
        String key = token.hashCode() + full + pushed + ids;
        Item i = busy ? null : cache.get(key);
        if (i != null) return i;
        i = new Item();
        i.runId = run == null ? 0 : run.getLong("id"); i.repo = full; i.pushed = pushed; i.token = token; i.busy = busy; i.url = r.getString("html_url");
        if (busy) {
            base = API + "/repos/" + full;
            i.url = run.getString("html_url");
            i.ver = "Build #" + run.optInt("run_number"); i.done = run.optString("updated_at");
            i.live = true; i.began = millis(run.optString("run_started_at"));
            i.estimate = average(full, run.optLong("workflow_id"));
            i.text = "🟡 Proses: " + current(run.getLong("id"));
            i.icon = saved(full);
            return i;
        }
        // push yang lebih baru dari run terakhir: run-nya belum muncul / memang tidak ada
        boolean newPush = run == null || millis(pushed) - ended > 5000;
        boolean waiting = newPush && System.currentTimeMillis() - millis(pushed) < 45000;
        boolean failed = !newPush && bad != null;
        boolean stopped = !newPush && bad == null && cancelled && !ok;
        if (failed) i.url = bad.getString("html_url");
        String home = r.isNull("homepage") ? "" : r.optString("homepage").trim();
        if (!home.isEmpty()) i.links.put(home.startsWith("http") ? home : "https://" + home, "Website");
        if (r.optBoolean("has_pages")) i.links.put(pages(r), "GitHub Pages");
        String deploy = deployments(full, i.links);
        boolean recent = System.currentTimeMillis() - millis(pushed) < 3600000;
        if (recent && (deploy.equals("busy") || pending(full, r.optString("default_branch", "main")))) i.busy = true;
        if (waiting && !i.busy) i.busy = i.waiting = true;
        int before = skipped;
        releases(full, i.apks);
        artifacts(full, i.apks);
        files(full, r.optString("default_branch", "main"), i.apks);
        i.apks.sort((x, y) -> y.date.compareTo(x.date));
        if (i.waiting) i.text = "🟡 Upload diterima, menunggu proses";
        else if (i.busy) i.text = "🟡 Sedang deploy";
        else if (failed || deploy.equals("failed")) i.text = "🔴 Gagal, ketuk untuk lihat";
        else if (stopped) i.text = "⚪ Dibatalkan";
        else if (!i.apks.isEmpty()) i.text = "🟢 " + i.apks.size() + " APK siap";
        else if (!i.links.isEmpty()) i.text = "🌐 Web aktif";
        else i.text = "✅ Upload berhasil";
        i.event = (newPush ? "p" + pushed + " " : ids.toString()) + (failed || deploy.equals("failed") ? "gagal" : stopped ? "batal" : "ok");
        for (Map.Entry<String, String> l : i.links.entrySet()) i.text += "\n" + l.getValue() + ": " + l.getKey();
        i.ver = version(full, run, i.apks);
        i.done = run == null ? pushed : run.optString("updated_at");
        if (pushed.compareTo(i.done) > 0) i.done = pushed;
        if (run != null && !i.busy) i.took = millis(run.optString("updated_at")) - millis(run.optString("run_started_at"));
        if (i.busy) i.began = millis(pushed); // deploy di luar Actions
        i.icon = saved(full);
        if (i.icon == null && !i.apks.isEmpty()) i.icon = launcher(full, r.optString("default_branch", "main"));
        // jangan disimpan bila baru di-push: deploy bisa muncul belakangan
        boolean fresh = pushed.compareTo(java.time.Instant.now().minusSeconds(600).toString()) > 0;
        if (!i.busy && !fresh && skipped == before) cache.put(key, i);
        return i;
    }

    // proses di luar Actions (mis. Vercel) yang melapor lewat status commit
    boolean pending(String full, String branch) {
        try {
            JSONObject x = json("GET", API + "/repos/" + full + "/commits/" + android.net.Uri.encode(branch) + "/status", null);
            return x.optInt("total_count") > 0 && "pending".equals(x.optString("state"));
        } catch (Exception e) { return false; }
    }

    // cek ringan satu run yang sedang berjalan; true bila sudah selesai
    boolean finished(Item i) throws Exception {
        JSONObject run = json("GET", API + "/repos/" + i.repo + "/actions/runs/" + i.runId, null);
        if (run.getString("status").equals("completed")) return true;
        base = API + "/repos/" + i.repo;
        String step = current(i.runId);
        if (!step.isEmpty()) i.text = "🟡 Proses: " + step;
        return false;
    }

    static long millis(String iso) {
        try { return java.time.Instant.parse(iso).toEpochMilli(); } catch (Exception e) { return 0; }
    }

    static final Map<String, Long> averages = new java.util.concurrent.ConcurrentHashMap<>();

    // rata-rata durasi 5 build sukses terakhir dari workflow yang sama
    long average(String full, long workflow) {
        Long known = averages.get(full + workflow);
        if (known != null) return known;
        try {
            JSONArray runs = json("GET", API + "/repos/" + full + "/actions/workflows/" + workflow + "/runs?status=success&per_page=5", null).getJSONArray("workflow_runs");
            long sum = 0; int n = 0;
            for (int k = 0; k < runs.length(); k++) {
                JSONObject x = runs.getJSONObject(k);
                long d = millis(x.optString("updated_at")) - millis(x.optString("run_started_at"));
                if (d > 0) { sum += d; n++; }
            }
            long avg = n == 0 ? 0 : sum / n;
            averages.put(full + workflow, avg);
            return avg;
        } catch (Exception e) { return 0; }
    }

    // tag release, nomor build, atau kode commit
    String version(String full, JSONObject run, List<Apk> apks) {
        for (Apk a : apks) if (a.info.startsWith("Release ")) return a.info.substring(8);
        if (run != null) return "Build #" + run.optInt("run_number");
        try { return "Commit " + new JSONArray(text(API + "/repos/" + full + "/commits?per_page=1")).getJSONObject(0).getString("sha").substring(0, 7); }
        catch (Exception e) { return "-"; }
    }

    // ikon dari APK yang pernah diunduh
    static java.io.File iconFile(Context c, String repo) { return new java.io.File(c.getFilesDir(), "icon_" + Store.safe(repo) + ".png"); }
    android.graphics.Bitmap saved(String repo) { return android.graphics.BitmapFactory.decodeFile(iconFile(c, repo).getPath()); }

    // ikon launcher dari source di repo
    android.graphics.Bitmap launcher(String full, String branch) {
        try {
            JSONArray t = json("GET", API + "/repos/" + full + "/git/trees/" + android.net.Uri.encode(branch) + "?recursive=1", null).getJSONArray("tree");
            String url = null; long size = 0;
            for (int k = 0; k < t.length(); k++) {
                JSONObject x = t.getJSONObject(k);
                if (x.getString("path").matches("(?i).*(mipmap|drawable)[^/]*/ic_launcher\\.(png|webp)") && x.optLong("size") > size) {
                    size = x.optLong("size"); url = x.getString("url");
                }
            }
            if (url == null) return null;
            try (java.io.InputStream in = open("GET", url, null, "application/vnd.github.raw+json")) {
                return android.graphics.BitmapFactory.decodeStream(in);
            }
        } catch (Exception e) { return null; }
    }

    // rincian job & langkah sebuah run
    String steps(String full, long runId) throws Exception {
        JSONArray jobs = json("GET", API + "/repos/" + full + "/actions/runs/" + runId + "/jobs", null).getJSONArray("jobs");
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < jobs.length(); k++) {
            JSONObject j = jobs.getJSONObject(k);
            b.append(j.getString("name")).append('\n');
            JSONArray st = j.optJSONArray("steps");
            for (int n = 0; st != null && n < st.length(); n++) {
                JSONObject x = st.getJSONObject(n);
                String state = x.getString("status"), end = x.optString("conclusion");
                b.append(state.equals("in_progress") ? "⏳ " : !state.equals("completed") ? "○ " : end.equals("success") ? "✅ " : end.equals("skipped") ? "⏭ " : "❌ ")
                 .append(x.getString("name")).append('\n');
            }
            b.append('\n');
        }
        return b.length() == 0 ? "Menunggu server GitHub..." : b.toString().trim();
    }

    // alamat GitHub Pages, termasuk domain sendiri bila token boleh membacanya
    String pages(JSONObject r) throws Exception {
        try { return json("GET", API + "/repos/" + r.getString("full_name") + "/pages", null).getString("html_url"); }
        catch (Exception e) {
            String user = r.getJSONObject("owner").getString("login"), name = r.getString("name");
            return name.equalsIgnoreCase(user + ".github.io") ? "https://" + name : "https://" + user + ".github.io/" + name + "/";
        }
    }

    // deployment dari Vercel, Netlify, dll. Hasil: "busy", "failed", atau ""
    String deployments(String full, Map<String, String> links) {
        String result = "";
        try {
            JSONArray list = new JSONArray(text(API + "/repos/" + full + "/deployments?per_page=4"));
            Set<String> seen = new HashSet<>();
            for (int k = 0; k < list.length(); k++) {
                JSONObject d = list.getJSONObject(k);
                String env = d.optString("environment");
                if (!seen.add(env)) continue;
                JSONArray st = new JSONArray(text(API + "/repos/" + full + "/deployments/" + d.getLong("id") + "/statuses?per_page=1"));
                if (st.length() == 0) continue;
                String state = st.getJSONObject(0).optString("state"), url = st.getJSONObject(0).optString("environment_url");
                if (k == 0 && (state.equals("pending") || state.equals("queued") || state.equals("in_progress"))) result = "busy";
                if (k == 0 && (state.equals("failure") || state.equals("error"))) result = "failed";
                if (url.startsWith("http") && state.equals("success")) links.put(url, env);
            }
        } catch (Exception ignored) { } // token tanpa izin Deployments
        return result;
    }
}
