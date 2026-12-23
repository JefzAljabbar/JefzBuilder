package com.jefz.builder;

import android.app.*;
import android.app.job.*;
import android.content.*;
import java.util.*;

// satu pengecekan untuk aplikasi, service, dan jadwal latar belakang
public class Watch extends JobService {
    static final int PROGRESS_ID = 1, PERIODIC = 10, SOON = 11;
    static volatile List<Monitor.Item> items;
    static volatile String error;
    static volatile int busy;
    static volatile long last;

    static volatile boolean dirty; // ada upload baru, cek sekarang
    static volatile long expect;   // tetap memantau sampai waktu ini setelah upload
    static final Map<String, String> heads = new HashMap<>();

    static String[] tokens(Context c) {
        String saved = c.getSharedPreferences("MainActivity", MODE_PRIVATE).getString("token", "").trim();
        return saved.isEmpty() ? new String[0] : saved.split("\\s+"); // tiap token = satu akun
    }

    // kondisi upload yang lebih baru daripada hasil pantauan penuh
    static class Up { int inflight; long last, checked; Monitor.Item item; }
    static final Map<String, Up> ups = new HashMap<>(); // kunci: owner/repo huruf kecil
    static final Object view = new Object();
    static volatile Runnable listener; // layar diperbarui seketika

    static boolean uploading(Up u) {
        long quiet = System.currentTimeMillis() - u.last;
        return u.item.uploading && (quiet < 3000 || u.inflight > 0 && quiet < 300000);
    }

    // tulisan ke GitHub mulai / selesai: langsung tampil, tanpa menunggu API
    static void upload(Context c, String repo, boolean begin) {
        String[] tokens = tokens(c);
        if (tokens.length == 0) return;
        synchronized (view) {
            String key = repo.toLowerCase(Locale.US);
            Up u = ups.get(key);
            if (u == null) ups.put(key, u = new Up());
            u.inflight = Math.max(0, u.inflight + (begin ? 1 : -1));
            u.last = System.currentTimeMillis();
            if (u.item == null || !u.item.uploading) {
                Monitor.Item i = new Monitor.Item();
                i.repo = repo; i.token = tokens[0]; i.url = "https://github.com/" + repo;
                i.busy = i.uploading = true; i.text = "🟡 Mengupload...";
                i.pushed = i.done = java.time.Instant.now().toString(); i.began = u.last;
                i.icon = android.graphics.BitmapFactory.decodeFile(Monitor.iconFile(c, repo).getPath());
                u.item = i;
            }
            publish(c, merge(items, 0));
        }
    }

    // ambil kondisi asli satu repo
    static void refresh(Context c, String repo) {
        for (String t : tokens(c))
            try {
                Monitor.Item i = new Monitor(c, t, s -> {}).one(repo);
                synchronized (view) {
                    String key = repo.toLowerCase(Locale.US);
                    Up u = ups.get(key);
                    if (u == null) ups.put(key, u = new Up());
                    else if (uploading(u)) return; // upload masih berlanjut
                    u.item = i; u.checked = System.currentTimeMillis();
                    publish(c, merge(items, 0));
                }
                return;
            } catch (Exception ignored) { }
    }

    // upload yang sudah selesai & proses yang belum muncul: cek repo itu saja
    static void follow(Context c) {
        Set<String> repos = new HashSet<>();
        synchronized (view) {
            for (Up u : ups.values()) if (u.item.uploading && !uploading(u)) repos.add(u.item.repo);
            if (items != null) for (Monitor.Item i : items) if (i.waiting) repos.add(i.repo);
        }
        for (String r : repos) refresh(c, r);
    }

    static List<Monitor.Item> merge(List<Monitor.Item> base, long started) {
        List<Monitor.Item> out = new ArrayList<>();
        if (base != null) out.addAll(base);
        for (Iterator<Up> it = ups.values().iterator(); it.hasNext(); ) {
            Up u = it.next();
            // placeholder upload bertahan sampai repo itu sudah dicek (cadangan: 30 detik)
            boolean checked = !u.item.uploading || System.currentTimeMillis() - u.last > 30000;
            if (!uploading(u) && checked && Math.max(u.last, u.checked) < started) { it.remove(); continue; }
            out.removeIf(x -> x.repo.equalsIgnoreCase(u.item.repo));
            out.add(u.item);
        }
        out.sort((a, b) -> a.busy != b.busy ? (a.busy ? -1 : 1) : b.pushed.compareTo(a.pushed));
        return out;
    }

    // notifikasi proses & layar selalu dari daftar yang sama
    static void publish(Context c, List<Monitor.Item> list) {
        items = list;
        int n = 0;
        for (Monitor.Item i : list) if (i.busy) n++;
        busy = n;
        channels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (n > 0) nm.notify(PROGRESS_ID, running(c));
        else nm.cancel(PROGRESS_ID);
        Runnable r = listener;
        if (r != null) r.run();
    }

    static Notification running(Context c) {
        StringBuilder b = new StringBuilder(); int n = 0;
        if (items != null) for (Monitor.Item i : items)
            if (i.busy) { n++; b.append(i.repo).append(": ").append(i.text.split("\n")[0]).append('\n'); }
        return n == 0 ? progress(c, "Proses berjalan", "Memeriksa...") : progress(c, n + " proses berjalan", b.toString().trim());
    }

    static synchronized void step(Context c) {
        follow(c);
        boolean full = dirty || System.currentTimeMillis() - last >= 30000;
        if (!full)
            for (String t : tokens(c))
                try {
                    String now = new Monitor(c, t, s -> {}).head(), old = heads.put(t, now);
                    full |= old != null && !old.equals(now);
                } catch (Exception ignored) { }
        if (!full && items != null)
            for (Monitor.Item i : items) {
                if (!i.live) continue;
                try { full |= new Monitor(c, i.token, s -> {}).finished(i); } catch (Exception ignored) { }
            }
        if (full) { dirty = false; poll(c); }
    }

    static synchronized void poll(Context c) {
        String[] tokens = tokens(c);
        if (tokens.length == 0) return;
        long started = System.currentTimeMillis();
        List<Monitor.Item> all = new ArrayList<>(), before = items; String failed = null;
        Set<Monitor.Item> stale = new HashSet<>(); // gagal dicek: pakai kondisi lama, jangan dinotif
        for (String t : tokens)
            try {
                for (Monitor.Item i : new Monitor(c, t, s -> {}).latest()) {
                    if (i.text.startsWith("⚠")) {
                        if (before != null) for (Monitor.Item o : before) if (o.token.equals(t) && o.repo.equals(i.repo)) i = o;
                        stale.add(i);
                    }
                    all.add(i);
                }
            } catch (Exception e) {
                failed = e.getMessage();
                if (before != null) for (Monitor.Item o : before) if (o.token.equals(t)) { all.add(o); stale.add(o); }
            }
        error = failed;
        if (all.isEmpty() && failed != null) return;
        synchronized (view) { all = merge(all, started); publish(c, all); }
        last = System.currentTimeMillis();
        List<Monitor.Item> keep = new ArrayList<>(all);
        keep.removeIf(x -> x.uploading);
        Snapshot.save(c, "items", keep);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        SharedPreferences seen = c.getSharedPreferences("notif", MODE_PRIVATE);
        boolean first = !seen.contains("_init");
        SharedPreferences.Editor edit = seen.edit().putBoolean("_init", true);
        for (Monitor.Item x : all) {
            String state = x.text.split("\n")[0];
            if (x.busy) continue;
            if (stale.contains(x) || x.event.isEmpty()) continue;
            String old = seen.getString(x.repo, ""), mark = "|" + x.event + "|";
            if (old.contains(mark)) continue; // sudah pernah dicatat
            String history = mark + old;
            edit.putString(x.repo, history.substring(0, Math.min(600, history.length())));
            long age = System.currentTimeMillis() - Monitor.millis(x.done);
            if (first || age > (old.isEmpty() ? 3600000L : 86400000L)) continue;
            nm.notify(x.repo.hashCode(), new Notification.Builder(c, "selesai").setSmallIcon(android.R.drawable.ic_menu_manage)
                    .setContentTitle(x.repo).setContentText(state).setContentIntent(open(c, x.repo)).setAutoCancel(true).build());
        }
        edit.apply();
    }

    static PendingIntent open(Context c, String repo) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (repo != null) i.putExtra("repo", repo);
        return PendingIntent.getActivity(c, repo == null ? 0 : repo.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static Notification progress(Context c, String title, String text) {
        return new Notification.Builder(c, "proses").setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle(title)
                .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setProgress(0, 0, true)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(c, null)).build();
    }

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("proses", "Proses build", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel done = new NotificationChannel("selesai", "Proses selesai", NotificationManager.IMPORTANCE_HIGH);
        done.enableVibration(true); done.setVibrationPattern(new long[]{0, 400, 200, 400});
        nm.createNotificationChannel(done);
    }

    // PERIODIC: tiap 15 menit; SOON: sekali, setelah aplikasi ditinggalkan
    static void schedule(Context c, int id) {
        JobInfo.Builder b = new JobInfo.Builder(id, new ComponentName(c, Watch.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        if (id == PERIODIC) b.setPeriodic(15 * 60000L).setPersisted(true);
        else b.setMinimumLatency(45000).setOverrideDeadline(90000);
        c.getSystemService(JobScheduler.class).schedule(b.build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try { poll(this); } catch (Exception ignored) { }
            jobFinished(p, false);
            if (busy > 0) schedule(this, SOON);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return false; }
}
