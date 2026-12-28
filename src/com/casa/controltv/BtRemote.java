package com.casa.controltv;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.Arrays;
import java.util.concurrent.Executor;

/**
 * El teléfono como control Bluetooth (Android 9+). Android solo lo permite con la app en primer plano (ver BtService).
 * Todo corre en el hilo principal. Requiere los permisos de Bluetooth ya otorgados.
 */
final class BtRemote {
    interface Listener {
        void onBtState(BtRemote b, RemoteConnection.State s);
        /** Se conectó un aparato mientras no había ninguno elegido. */
        void onBtNewHost(BtRemote b, String address, String name);
        void onBtUnavailable(BtRemote b);
    }

    private static final int HID_DEVICE = 19; // BluetoothProfile.HID_DEVICE
    private static final int TICK_MS = 2500, REGISTER_TRIES = 4, CONNECT_TRIES = 4;
    private static final byte SUBCLASS_COMBO = (byte) 0xC0;

    private final Context context;
    private final BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private BluetoothHidDevice hid;
    private BluetoothDevice host; // conectado y elegido
    private String target;
    private boolean bond, registered, closed, covered;
    private int registerTries, connectTries;
    private RemoteConnection.State last;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (closed) return;
            try {
                step();
            } catch (SecurityException e) {
                Diag.add("bluetooth: sin permiso");
                unavailable();
                return;
            }
            main.postDelayed(this, TICK_MS);
        }
    };

    /** target: dirección del Chromecast, o vacío para esperar a que se vincule uno. */
    BtRemote(Context c, String target, Listener l) {
        context = c.getApplicationContext();
        this.target = target;
        listener = l;
    }

    void start() {
        notifyState(target.isEmpty() ? RemoteConnection.State.NEEDS_PAIRING : RemoteConnection.State.CONNECTING);
        boolean ok = adapter.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                if (closed) {
                    adapter.closeProfileProxy(HID_DEVICE, proxy);
                    return;
                }
                hid = (BluetoothHidDevice) proxy;
                again();
            }

            @Override public void onServiceDisconnected(int profile) {
                hid = null;
                registered = false;
                host = null;
            }
        }, HID_DEVICE);
        Diag.add("bluetooth: perfil de control " + (ok ? "pedido" : "no disponible"));
        if (!ok) unavailable();
        else main.postDelayed(tick, TICK_MS);
    }

    /** Elige el aparato. Si createBond, inicia la vinculación desde el teléfono. */
    void setTarget(String address, boolean createBond) {
        target = address;
        bond = createBond;
        connectTries = 0;
        notifyState(RemoteConnection.State.CONNECTING);
        again();
    }

    void close() {
        closed = true;
        main.removeCallbacks(tick);
        if (hid == null) return;
        try {
            if (host != null) hid.disconnect(host);
            hid.unregisterApp();
        } catch (SecurityException ignored) {
        }
        adapter.closeProfileProxy(HID_DEVICE, hid);
        hid = null;
        host = null;
    }

    boolean ready() {
        return host != null;
    }

    String target() {
        return target;
    }

    void key(int code, int direction) {
        byte[] down = HidReports.pressed(code);
        if (down == null || host == null || hid == null) return;
        try {
            byte[] data = Arrays.copyOfRange(down, 1, down.length);
            boolean ok = true;
            if (direction != RemoteConnection.END_LONG) ok = hid.sendReport(host, down[0], data);
            if (direction != RemoteConnection.START_LONG) ok &= hid.sendReport(host, down[0], new byte[data.length]);
            Diag.add("bluetooth: tecla " + code + (ok ? "" : " no enviada"));
        } catch (SecurityException e) {
            unavailable();
        }
    }

    private void again() {
        main.removeCallbacks(tick);
        main.post(tick);
    }

    /** La app quedó detrás de otra pantalla: ahí Android puede rechazar el registro sin que sea una falla. */
    void setCovered(boolean c) {
        covered = c;
        registerTries = 0;
        if (!c) again();
    }

    private void step() {
        if (covered && !registered) return;
        if (hid == null) {
            if (++registerTries > REGISTER_TRIES) unavailable();
            return;
        }
        if (!registered) {
            if (++registerTries > REGISTER_TRIES) {
                unavailable();
                return;
            }
            boolean ok = hid.registerApp(new BluetoothHidDeviceAppSdpSettings("Control TV", "Control remoto",
                    "Control TV", SUBCLASS_COMBO, HidReports.DESCRIPTOR), null, null, new Executor() {
                @Override public void execute(Runnable r) {
                    main.post(r);
                }
            }, new Events());
            Diag.add("bluetooth: registro " + (ok ? "pedido" : "rechazado"));
            return;
        }
        if (target.isEmpty()) {
            notifyState(RemoteConnection.State.NEEDS_PAIRING);
            return;
        }
        BluetoothDevice d = adapter.getRemoteDevice(target);
        for (BluetoothDevice other : hid.getConnectedDevices()) {
            if (!other.equals(d)) hid.disconnect(other); // solo se puede manejar una tele por vez
        }
        int s = hid.getConnectionState(d);
        if (s == BluetoothProfile.STATE_CONNECTED) {
            connected(d);
            return;
        }
        host = null;
        if (d.getBondState() == BluetoothDevice.BOND_NONE) {
            if (bond) {
                bond = false;
                Diag.add("bluetooth: vinculación " + (d.createBond() ? "pedida" : "rechazada"));
            } else {
                notifyState(RemoteConnection.State.NEEDS_PAIRING);
            }
        } else if (d.getBondState() == BluetoothDevice.BOND_BONDED && s == BluetoothProfile.STATE_DISCONNECTED) {
            boolean ok = hid.connect(d);
            if (connectTries == 0) Diag.add("bluetooth: conexión " + (ok ? "pedida" : "rechazada"));
            notifyState(++connectTries > CONNECT_TRIES
                    ? RemoteConnection.State.OFFLINE : RemoteConnection.State.CONNECTING);
        }
    }

    private void connected(BluetoothDevice d) {
        host = d;
        connectTries = 0;
        notifyState(RemoteConnection.State.READY);
    }

    private void notifyState(RemoteConnection.State s) {
        if (closed || s == last) return;
        last = s;
        Diag.add("bluetooth: estado " + s);
        listener.onBtState(this, s);
    }

    private void unavailable() {
        if (closed) return;
        listener.onBtUnavailable(this);
    }

    private final class Events extends BluetoothHidDevice.Callback {
        @Override public void onAppStatusChanged(BluetoothDevice plugged, boolean on) {
            if (closed) return;
            Diag.add("bluetooth: control " + (on ? "activo" : "inactivo"));
            registered = on;
            registerTries = 0;
            if (on) again();
            else host = null;
        }

        @Override public void onConnectionStateChanged(BluetoothDevice d, int s) {
            if (closed || hid == null) return;
            Diag.add("bluetooth: conexión " + s);
            if (d.getAddress().equals(target)) {
                if (s == BluetoothProfile.STATE_CONNECTED) {
                    connected(d);
                } else if (s == BluetoothProfile.STATE_DISCONNECTED) {
                    if (host != null) notifyState(RemoteConnection.State.CONNECTING);
                    host = null;
                }
            } else if (target.isEmpty() && s == BluetoothProfile.STATE_CONNECTED) {
                String name = d.getName();
                listener.onBtNewHost(BtRemote.this, d.getAddress(), name == null ? d.getAddress() : name);
            }
        }

        @Override public void onGetReport(BluetoothDevice d, byte type, byte id, int size) {
            if (hid != null) hid.replyReport(d, type, id, new byte[HidReports.size(id)]);
        }

        @Override public void onSetReport(BluetoothDevice d, byte type, byte id, byte[] data) {
            if (hid != null) hid.reportError(d, (byte) 0); // recibido
        }
    }
}
