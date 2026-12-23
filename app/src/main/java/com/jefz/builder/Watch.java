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

    // dipanggil tiap 5 detik: proses aktif dicek langsung, pengecekan penuh tiap 30 detik
    static synchronized void step(Context c) {
        boolean full = System.currentTimeMillis() - last >= 30000;
        if (!full && items != null)
            for (Monitor.Item i : items) {
                if (!i.live) continue;
                try { full |= new Monitor(c, i.token, s -> {}).finished(i); } catch (Exception ignored) { }
            }
        if (full) poll(c);
    }

    static synchronized void poll(Context c) {
        String saved = c.getSharedPreferences("MainActivity", MODE_PRIVATE).getString("token", "").trim();
        if (saved.isEmpty()) return;
        List<Monitor.Item> all = new ArrayList<>(); String failed = null;
        for (String t : saved.split("\\s+")) // tiap token = satu akun
            try { all.addAll(new Monitor(c, t, s -> {}).latest()); } catch (Exception e) { failed = e.getMessage(); }
        all.sort((a, b) -> a.busy != b.busy ? (a.busy ? -1 : 1) : b.pushed.compareTo(a.pushed));
        error = failed;
        if (all.isEmpty() && failed != null) return;
        items = all;
        last = System.currentTimeMillis();
        Snapshot.save(c, "items", all);
        channels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        SharedPreferences seen = c.getSharedPreferences("seen", MODE_PRIVATE);
        boolean first = seen.getAll().isEmpty();
        SharedPreferences.Editor edit = seen.edit();
        String young = java.time.Instant.now().minusSeconds(45).toString();
        StringBuilder running = new StringBuilder(); int n = 0;
        for (Monitor.Item x : all) {
            String state = x.text.split("\n")[0];
            if (x.busy) { n++; running.append(x.repo).append(": ").append(state).append('\n'); }
            else if (x.pushed.compareTo(young) > 0 || x.text.startsWith("⚠")) continue; // workflow mungkin belum muncul
            String sig = x.busy ? "busy" : x.pushed + x.runId + state;
            String old = seen.getString(x.repo, null);
            edit.putString(x.repo, sig);
            if (x.busy || first || sig.equals(old)) continue;
            nm.notify(x.repo.hashCode(), new Notification.Builder(c, "selesai").setSmallIcon(android.R.drawable.ic_menu_manage)
                    .setContentTitle(x.repo).setContentText(state).setContentIntent(open(c, x.repo)).setAutoCancel(true).build());
        }
        edit.apply();
        busy = n;
        if (n > 0) nm.notify(PROGRESS_ID, progress(c, n + " proses berjalan", running.toString().trim()));
        else nm.cancel(PROGRESS_ID);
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
