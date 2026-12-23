package com.jefz.builder;

import android.app.*;
import android.content.*;
import android.os.IBinder;

// menjaga proses build tetap hidup saat membuka aplikasi lain
public class BuildService extends Service {
    static final String PROGRESS = "proses", STOP = "stop";
    static final int ID = 1;

    static Notification make(Context c, String text) {
        PendingIntent pi = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, PROGRESS).setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("Sedang membangun")
                .setContentText(text).setProgress(0, 0, true).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pi).build();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(ID, make(this, "Menyiapkan..."));
        if (i == null || STOP.equals(i.getAction())) { stopForeground(true); stopSelf(); }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
