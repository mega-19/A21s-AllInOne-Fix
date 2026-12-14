package com.a21s.fm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

/** Keeps the radio alive while the app is in the background. */
public class FmService extends Service {

    static final String CH = "fm";
    static final String ACTION_STOP = "com.a21s.fm.STOP";
    /** broadcast to MainActivity: notification stop also closes the app UI */
    static final String ACTION_CLOSE = "com.a21s.fm.CLOSE";

    private Fm.Listener listener;
    private boolean foreground;

    static void start(Context c) {
        Intent i = new Intent(c, FmService.class);
        c.startForegroundService(i);
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, FmService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "FM Radio",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        listener = s -> updateNotification(s);
        Fm.get().addListener(listener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            // remove the notification instantly; radio cleanup continues in background
            foreground = false;
            try { stopForeground(Service.STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            Fm.get().stop();
            // close the app UI too (MainActivity listens for this broadcast)
            try {
                sendBroadcast(new Intent(ACTION_CLOSE).setPackage(getPackageName()));
            } catch (Throwable ignored) { }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!foreground) {
            startForeground(1, build(Fm.get().snapshot()));
            foreground = true;
        }
        return START_STICKY;
    }

    private Notification build(Fm.State s) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, FmService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = String.format(java.util.Locale.US, "FM %s MHz", fmt(s.freq));
        String text = (s.msg != null && !s.msg.isEmpty()) ? s.msg : (s.running ? "شغّال" : "متوقف");
        return new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                        "إغلاق", stop).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private static String fmt(double f) {
        return String.format(java.util.Locale.US, "%.1f", f);
    }

    private void updateNotification(Fm.State s) {
        if (!foreground) return;
        try {
            getSystemService(NotificationManager.class).notify(1, build(s));
        } catch (Throwable ignored) { }
    }

    @Override
    public void onDestroy() {
        foreground = false;
        try { stopForeground(Service.STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
        if (listener != null) Fm.get().removeListener(listener);
        Fm.get().stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
