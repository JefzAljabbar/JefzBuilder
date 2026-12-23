package com.jefz.builder;

import android.content.Context;
import java.util.*;
import org.json.*;

// pantau semua repo yang di-push 24 jam terakhir (hanya membaca)
class Monitor extends Gh {
    static class Item { String repo, text, url, token, pushed; boolean busy; Map<String, String> links = new LinkedHashMap<>(); List<Apk> apks = new ArrayList<>(); }
    // hasil yang tidak berubah tidak diambil ulang, agar hemat kuota API
    static final Map<String, Item> cache = new java.util.concurrent.ConcurrentHashMap<>();
    Monitor(Context c, String token, Builder.Log log) { super(c, token, log); }

    List<Item> latest() throws Exception {
        List<Item> out = new ArrayList<>();
        String since = java.time.Instant.now().minusSeconds(86400).toString();
        JSONArray repos = new JSONArray(text(API + "/user/repos?per_page=50&sort=pushed"));
        for (int k = 0; k < repos.length(); k++) {
            JSONObject r = repos.getJSONObject(k);
            String pushed = r.optString("pushed_at");
            if (k >= 3 && pushed.compareTo(since) < 0) break;
            if (r.getString("name").equals(REPO)) continue;
            try { out.add(check(r, pushed)); }
            catch (Exception e) {
                Item i = new Item();
                i.repo = r.getString("full_name"); i.pushed = pushed; i.token = token; i.text = "⚠️ Gagal dicek, dicoba lagi";
                out.add(i);
            }
        }
        return out;
    }

    Item check(JSONObject r, String pushed) throws Exception {
        String full = r.getString("full_name");
        JSONObject run = json("GET", API + "/repos/" + full + "/actions/runs?per_page=1", null)
                .getJSONArray("workflow_runs").optJSONObject(0);
        boolean busy = run != null && !run.getString("status").equals("completed");
        String key = token.hashCode() + full + pushed + (run == null ? "" : run.getLong("id") + run.optString("conclusion"));
        Item i = busy ? null : cache.get(key);
        if (i != null) return i;
        i = new Item();
        i.repo = full; i.pushed = pushed; i.token = token; i.busy = busy; i.url = r.getString("html_url");
        if (busy) {
            base = API + "/repos/" + full;
            i.url = run.getString("html_url");
            i.text = "🟡 Proses: " + current(run.getLong("id"));
            return i;
        }
        boolean failed = run != null && "failure".equals(run.optString("conclusion"));
        if (failed) i.url = run.getString("html_url");
        String home = r.isNull("homepage") ? "" : r.optString("homepage").trim();
        if (!home.isEmpty()) i.links.put(home.startsWith("http") ? home : "https://" + home, "Website");
        if (r.optBoolean("has_pages")) i.links.put(pages(r), "GitHub Pages");
        String deploy = deployments(full, i.links);
        if (deploy.equals("busy")) i.busy = true;
        releases(full, i.apks);
        artifacts(full, i.apks);
        files(full, r.optString("default_branch", "main"), i.apks);
        i.apks.sort((x, y) -> y.date.compareTo(x.date));
        if (i.busy) i.text = "🟡 Sedang deploy";
        else if (failed || deploy.equals("failed")) i.text = "🔴 Gagal, ketuk untuk lihat";
        else if (!i.apks.isEmpty()) i.text = "🟢 " + i.apks.size() + " APK siap";
        else if (!i.links.isEmpty()) i.text = "🌐 Web aktif";
        else i.text = "✅ Upload berhasil";
        for (Map.Entry<String, String> l : i.links.entrySet()) i.text += "\n" + l.getValue() + ": " + l.getKey();
        // jangan disimpan bila baru di-push: deploy bisa muncul belakangan
        boolean fresh = pushed.compareTo(java.time.Instant.now().minusSeconds(600).toString()) > 0;
        if (!i.busy && !fresh) cache.put(key, i);
        return i;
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
