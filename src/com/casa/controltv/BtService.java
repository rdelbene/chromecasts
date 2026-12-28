package com.casa.controltv;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Mantiene la app en primer plano mientras se usa Bluetooth. Sin esto, Android desactiva el control
 * apenas aparece otro cartel encima, como el que pide confirmar la vinculación.
 */
public final class BtService extends Service {
    private static final String CHANNEL = "bluetooth";

    @Override public int onStartCommand(Intent i, int flags, int id) {
        try {
            startForeground(1, notification());
        } catch (Exception e) {
            Diag.add("bluetooth: sin servicio, " + e.getClass().getSimpleName());
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) {
        return null;
    }

    private Notification notification() throws Exception {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) { // canales: no existen en la API contra la que se compila
            Class<?> type = Class.forName("android.app.NotificationChannel");
            Object channel = type.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CHANNEL, "Control por Bluetooth", 2 /* IMPORTANCE_LOW */);
            NotificationManager.class.getMethod("createNotificationChannel", type)
                    .invoke(getSystemService(Context.NOTIFICATION_SERVICE), channel);
            b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        return b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Control TV por Bluetooth").build();
    }
}
