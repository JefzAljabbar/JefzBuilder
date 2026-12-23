package com.jefz.builder;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import java.util.*;
import java.util.concurrent.*;

// pemantau latar belakang: cek semua akun tiap 30 detik, notifikasi saat selesai
public class BuildService extends Service {
    static final String PROGRESS = "proses";
    static final int ID = 1;
    static volatile List<Monitor.Item> items;
    static volatile String error;
    static volatile Runnable listener;
    final Map<String, String> seen = new HashMap<>();
    boolean first = true;
    ScheduledExecutorService ex;

    PendingIntent openApp(String repo) {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (repo != null) i.putExtra("repo", repo);
        return PendingIntent.getActivity(this, repo == null ? 0 : repo.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    Notification make(String text) {
        return new Notification.Builder(this, PROGRESS).setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("JefzBuilder")
                .setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openApp(null)).build();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(ID, make("Memantau GitHub"));
        if (ex == null) {
            ex = Executors.newSingleThreadScheduledExecutor();
            ex.scheduleWithFixedDelay(this::poll, 0, 30, TimeUnit.SECONDS);
        }
        return START_STICKY;
    }

    void poll() {
        try {
            String saved = getSharedPreferences("MainActivity", MODE_PRIVATE).getString("token", "").trim();
            if (saved.isEmpty()) return;
            List<Monitor.Item> all = new ArrayList<>(); String failed = null;
            for (String t : saved.split("\\s+")) // tiap token = satu akun
                try { all.addAll(new Monitor(this, t, s -> {}).latest()); } catch (Exception e) { failed = e.getMessage(); }
            all.sort((a, b) -> a.busy != b.busy ? (a.busy ? -1 : 1) : b.pushed.compareTo(a.pushed));
            error = failed;
            if (!all.isEmpty() || failed == null) items = all;
            NotificationManager nm = getSystemService(NotificationManager.class);
            String young = java.time.Instant.now().minusSeconds(45).toString();
            int busy = 0;
            for (Monitor.Item x : all) {
                if (x.busy) busy++;
                else if (x.pushed.compareTo(young) > 0 || x.text.startsWith("⚠")) continue; // workflow mungkin belum muncul
                String state = x.text.split("\n")[0], sig = x.busy ? "busy" : x.pushed + x.runId + state;
                String old = seen.put(x.repo, sig);
                if (x.busy || first || sig.equals(old)) continue;
                nm.notify(x.repo.hashCode(), new Notification.Builder(this, "hasil").setSmallIcon(android.R.drawable.ic_menu_manage)
                        .setContentTitle(x.repo).setContentText(state).setContentIntent(openApp(x.repo)).setAutoCancel(true).build());
            }
            if (failed == null) first = false;
            nm.notify(ID, make(busy > 0 ? busy + " proses berjalan" : "Memantau GitHub"));
            Runnable l = listener;
            if (l != null) l.run();
        } catch (Exception e) { error = e.getMessage(); }
    }

    @Override public void onDestroy() { if (ex != null) ex.shutdownNow(); }

    @Override public IBinder onBind(Intent i) { return null; }
}
