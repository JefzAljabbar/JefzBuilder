package com.jefz.builder;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import java.util.concurrent.*;

// hanya hidup selama ada proses, lalu berhenti sendiri
public class BuildService extends Service {
    ScheduledExecutorService ex;

    @Override public int onStartCommand(Intent i, int flags, int id) {
        Watch.channels(this);
        startForeground(Watch.PROGRESS_ID, Watch.progress(this, "Proses berjalan", "Memeriksa..."));
        if (ex == null) {
            ex = Executors.newSingleThreadScheduledExecutor();
            ex.scheduleWithFixedDelay(() -> {
                try { Watch.poll(this); } catch (Exception ignored) { }
                if (Watch.busy == 0) { stopForeground(true); stopSelf(); }
            }, 0, 20, TimeUnit.SECONDS);
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { if (ex != null) ex.shutdownNow(); ex = null; }

    @Override public IBinder onBind(Intent i) { return null; }
}
