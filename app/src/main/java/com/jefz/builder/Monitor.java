package com.jefz.builder;

import android.content.Context;
import java.util.*;
import org.json.*;

// pantau semua repo yang di-push 24 jam terakhir (hanya membaca)
class Monitor extends Gh {
    static class Item { String repo, text, url, token, pushed; boolean busy; List<Apk> apks = new ArrayList<>(); }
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
        if (run != null && "failure".equals(run.optString("conclusion"))) {
            i.url = run.getString("html_url");
            i.text = "🔴 Gagal, ketuk untuk lihat log";
        } else {
            releases(full, i.apks);
            artifacts(full, i.apks);
            files(full, r.optString("default_branch", "main"), i.apks);
            i.apks.sort((a, b) -> b.date.compareTo(a.date));
            if (!i.apks.isEmpty()) i.text = "🟢 " + i.apks.size() + " APK, ketuk untuk download";
            else if (r.optBoolean("has_pages")) {
                String user = r.getJSONObject("owner").getString("login"), name = r.getString("name");
                i.url = name.equalsIgnoreCase(user + ".github.io") ? "https://" + name : "https://" + user + ".github.io/" + name + "/";
                i.text = "🌐 Web aktif, ketuk untuk buka";
            } else i.text = "✅ Upload berhasil";
        }
        cache.put(key, i);
        return i;
    }
}
