package com.casa.controltv;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;

/** Busca Chromecasts con Google TV en la red WiFi (mDNS). Usar desde el hilo principal. */
final class Discovery {
    interface Listener {
        void onFound(Tv tv);
    }

    private static final String TYPE = "_androidtvremote2._tcp.";

    private final NsdManager nsd;
    private final WifiManager.MulticastLock multicast;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final ArrayDeque<NsdServiceInfo> pending = new ArrayDeque<NsdServiceInfo>();
    private NsdManager.DiscoveryListener session;
    private boolean resolving;

    Discovery(Context c, Listener l) {
        Context app = c.getApplicationContext();
        nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        multicast = ((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).createMulticastLock("controltv");
        multicast.setReferenceCounted(false);
        listener = l;
    }

    void start() {
        if (session != null) return;
        multicast.acquire();
        session = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(final NsdServiceInfo s) {
                main.post(new Runnable() {
                    @Override public void run() {
                        pending.add(s);
                        resolveNext();
                    }
                });
            }

            @Override public void onStartDiscoveryFailed(String t, int e) {
                final NsdManager.DiscoveryListener me = this;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (session == me) session = null;
                    }
                });
            }

            @Override public void onServiceLost(NsdServiceInfo s) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
        };
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, session);
        } catch (RuntimeException e) {
            session = null;
        }
    }

    void stop() {
        if (session != null) {
            try {
                nsd.stopServiceDiscovery(session);
            } catch (RuntimeException ignored) {
                // la búsqueda no había llegado a arrancar
            }
            session = null;
        }
        pending.clear();
        if (multicast.isHeld()) multicast.release();
    }

    /** Android resuelve de a un servicio por vez. */
    private void resolveNext() {
        if (resolving || pending.isEmpty()) return;
        resolving = true;
        try {
            nsd.resolveService(pending.remove(), new NsdManager.ResolveListener() {
                @Override public void onServiceResolved(NsdServiceInfo s) {
                    done(s);
                }

                @Override public void onResolveFailed(NsdServiceInfo s, int e) {
                    done(null);
                }
            });
        } catch (RuntimeException e) {
            resolving = false;
        }
    }

    /** Prefiere IPv4. Desde Android 14 un servicio puede traer varias direcciones. */
    private static InetAddress address(NsdServiceInfo s) {
        try {
            for (Object a : (List<?>) NsdServiceInfo.class.getMethod("getHostAddresses").invoke(s)) {
                if (a instanceof Inet4Address) return (InetAddress) a;
            }
        } catch (Exception ignored) {
            // Android anterior a 14
        }
        return s.getHost();
    }

    private void done(final NsdServiceInfo s) {
        main.post(new Runnable() {
            @Override public void run() {
                resolving = false;
                if (session != null && s != null && address(s) != null) {
                    Map<String, byte[]> attrs = s.getAttributes();
                    byte[] mac = attrs == null ? null : attrs.get("bt");
                    String id = mac == null ? s.getServiceName() : new String(mac);
                    listener.onFound(new Tv(id, s.getServiceName(), address(s).getHostAddress()));
                }
                resolveNext();
            }
        });
    }
}
