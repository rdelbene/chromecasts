package com.casa.controltv;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

import java.io.OutputStream;

/** Le pasa el APK al instalador de Android y recibe el resultado. */
public final class InstallReceiver extends BroadcastReceiver {
    private static final int FLAG_MUTABLE = 0x02000000; // PendingIntent.FLAG_MUTABLE, desde Android 12

    /** Descarga y lanza la instalación. Fuera del hilo principal. */
    static void install(Context c, Update u, Update.Progress progress) throws Exception {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        params.setSize(u.size);
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        try {
            OutputStream out = session.openWrite("ControlTV.apk", 0, u.size);
            try {
                u.download(out, progress);
                session.fsync(out);
            } finally {
                out.close();
            }
            // El instalador completa este intent con el resultado, por eso tiene que ser mutable.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? FLAG_MUTABLE : 0);
            Intent result = new Intent(c, InstallReceiver.class);
            session.commit(PendingIntent.getBroadcast(c, id, result, flags).getIntentSender());
        } catch (Exception e) {
            session.abandon();
            throw e;
        } finally {
            session.close();
        }
    }

    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status != PackageInstaller.STATUS_SUCCESS
                && status != PackageInstaller.STATUS_FAILURE_ABORTED) { // abortada: la canceló la persona
            Toast.makeText(c, "Android no pudo instalar la actualización (error " + status + ").",
                    Toast.LENGTH_LONG).show();
        }
    }
}
