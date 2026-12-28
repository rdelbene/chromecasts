package com.casa.controltv;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lo que sabemos de la red del teléfono, y una búsqueda que no depende de los anuncios mDNS. */
final class Lan implements Net.Binder {
    private static final int SCAN_THREADS = 32, SCAN_TIMEOUT_MS = 1200;

    private final ConnectivityManager cm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService scan;

    Lan(Context c) {
        cm = (ConnectivityManager) c.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    private Network wifi() {
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities c = cm.getNetworkCapabilities(n);
            if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return n;
        }
        return null;
    }

    @Override public void bind(Socket s) throws IOException {
        Network n = wifi();
        if (n != null) n.bindSocket(s);
    }

    /** La VPN está prendida y alcanza a esta app. */
    boolean vpn() {
        NetworkCapabilities c = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    /** IP del teléfono en el WiFi, o null si no está conectado. */
    String wifiIp() {
        Network n = wifi();
        LinkProperties p = n == null ? null : cm.getLinkProperties(n);
        if (p == null) return null;
        for (LinkAddress a : p.getLinkAddresses()) {
            if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
        }
        return null;
    }

    /** Los tres primeros números de una IP, con el punto final. */
    static String prefix(String ip) {
        return ip.substring(0, ip.lastIndexOf('.') + 1);
    }

    /** Prueba las 254 direcciones de la red del teléfono. Avisa en el hilo principal. */
    void startScan(final Discovery.Listener l) {
        stopScan();
        String ip = wifiIp();
        if (ip == null) return;
        final ExecutorService mine = Executors.newFixedThreadPool(SCAN_THREADS);
        scan = mine;
        for (int i = 1; i < 255; i++) {
            final String host = prefix(ip) + i;
            if (host.equals(ip)) continue;
            mine.execute(new Runnable() {
                @Override public void run() {
                    if (!answers(host)) return;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (scan == mine) l.onFound(new Tv("", "Tele", host));
                        }
                    });
                }
            });
        }
        mine.shutdown();
    }

    void stopScan() {
        if (scan != null) scan.shutdownNow();
        scan = null;
    }

    private static boolean answers(String host) {
        Socket s = new Socket();
        try {
            Net.preferWifi(s);
            s.connect(new InetSocketAddress(host, RemoteConnection.PORT), SCAN_TIMEOUT_MS);
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }
}
