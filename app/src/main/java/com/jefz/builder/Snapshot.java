package com.jefz.builder;

import android.content.Context;
import java.io.File;
import java.util.*;
import org.json.*;

// simpan kondisi terakhir agar langsung tampil saat aplikasi dibuka (token tidak ikut disimpan)
class Snapshot {
    static synchronized void save(Context c, String name, List<Monitor.Item> list) {
        try {
            JSONArray all = new JSONArray();
            for (Monitor.Item i : list) {
                JSONArray apks = new JSONArray();
                for (Gh.Apk a : i.apks) apks.put(new JSONObject().put("name", a.name).put("info", a.info).put("date", a.date)
                        .put("url", a.url).put("accept", a.accept).put("zipped", a.zipped).put("size", a.size));
                all.put(new JSONObject().put("repo", i.repo).put("text", i.text).put("url", i.url).put("owner", i.token.hashCode())
                        .put("pushed", i.pushed).put("done", i.done).put("ver", i.ver).put("busy", i.busy).put("live", i.live)
                        .put("run", i.runId).put("began", i.began).put("estimate", i.estimate).put("took", i.took)
                        .put("links", new JSONObject(i.links)).put("apks", apks));
            }
            Builder.write(new File(c.getFilesDir(), name + ".json"), all.toString());
        } catch (Exception ignored) { }
    }

    static List<Monitor.Item> load(Context c, String name, List<String> tokens) {
        try {
            JSONArray all = new JSONArray(Builder.read(new File(c.getFilesDir(), name + ".json")));
            List<Monitor.Item> list = new ArrayList<>();
            for (int k = 0; k < all.length(); k++) {
                JSONObject o = all.getJSONObject(k);
                Monitor.Item i = new Monitor.Item();
                for (String t : tokens) if (t.hashCode() == o.getInt("owner")) i.token = t;
                if (i.token == null) continue;
                i.repo = o.getString("repo"); i.text = o.getString("text"); i.url = o.optString("url", null);
                i.pushed = o.getString("pushed"); i.done = o.optString("done"); i.ver = o.optString("ver");
                i.busy = o.optBoolean("busy"); i.live = o.optBoolean("live"); i.runId = o.optLong("run");
                i.began = o.optLong("began"); i.estimate = o.optLong("estimate"); i.took = o.optLong("took");
                JSONObject links = o.getJSONObject("links");
                for (Iterator<String> n = links.keys(); n.hasNext(); ) { String u = n.next(); i.links.put(u, links.getString(u)); }
                JSONArray apks = o.getJSONArray("apks");
                for (int m = 0; m < apks.length(); m++) {
                    JSONObject x = apks.getJSONObject(m);
                    Gh.add(i.apks, x.getString("name"), x.getString("info"), x.getString("date"), x.getString("url"),
                            x.getString("accept"), x.getBoolean("zipped"), x.getLong("size"));
                }
                i.icon = android.graphics.BitmapFactory.decodeFile(Monitor.iconFile(c, i.repo).getPath());
                list.add(i);
            }
            return list;
        } catch (Exception e) { return null; }
    }
}
