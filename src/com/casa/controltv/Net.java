package com.casa.controltv;

import java.io.IOException;
import java.net.Socket;

/** Punto único para atar las conexiones al WiFi (lo completa Lan; en las pruebas queda vacío). */
final class Net {
    interface Binder {
        void bind(Socket s) throws IOException;
    }

    static volatile Binder binder;

    /** Llamar antes de conectar. Si la VPN no permite esquivarla, sigue por la ruta normal. */
    static void preferWifi(Socket s) {
        Binder b = binder;
        if (b == null) return;
        try {
            b.bind(s);
        } catch (IOException ignored) {
        }
    }

    private Net() { }
}
