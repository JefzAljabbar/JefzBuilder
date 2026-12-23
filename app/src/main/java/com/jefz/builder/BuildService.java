package com.jefz.builder;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import java.util.concurrent.*;

// hanya hidup selama ada proses, lalu berhenti sendiri
public class BuildService extends Service {
    ScheduledExecutorService ex;
    android.os.PowerManager.WakeLock lock; // agar tetap memantau saat layar mati

    @Override public int onStartCommand(Intent i, int flags, int id) {
        Watch.channels(this);
        startForeground(Watch.PROGRESS_ID, Watch.progress(this, "Proses berjalan", "Memeriksa..."));
        if (ex == null) {
            lock = getSystemService(android.os.PowerManager.class).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jefz:pantau");
            lock.acquire(3600000L);
            ex = Executors.newSingleThreadScheduledExecutor();
            ex.scheduleWithFixedDelay(() -> {
                try { Watch.step(this); } catch (Exception ignored) { }
                if (Watch.busy == 0 && !Watch.dirty && System.currentTimeMillis() > Watch.expect) { stopForeground(true); stopSelf(); }
            }, 0, 5, TimeUnit.SECONDS);
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { if (ex != null) ex.shutdownNow(); ex = null; if (lock != null && lock.isHeld()) lock.release(); }

    @Override public IBinder onBind(Intent i) { return null; }
}
