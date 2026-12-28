package com.casa.controltv;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import javax.net.ssl.SSLSocket;

/** Conexión de control (puerto 6466). Se reconecta sola hasta que se llama a close(). */
final class RemoteConnection {
    static final int PORT = 6466;

    static final int SHORT = 3, START_LONG = 1, END_LONG = 2;

    enum State { CONNECTING, READY, OFFLINE, NEEDS_PAIRING }

    /** Se llama desde hilos internos. */
    interface Listener {
        void onState(RemoteConnection c, State s);
    }

    // ping, teclas, encendido, abrir apps
    private static final int FEATURES = 1 | 2 | 32 | 512;
    private static final int READ_TIMEOUT_MS = 16000; // el Chromecast manda un ping cada 5 s
    private static final int QUEUE_TTL_MS = 5000;

    private static final class Queued {
        final byte[] data;
        final long at = System.nanoTime();

        Queued(byte[] data) {
            this.data = data;
        }
    }

    private final Identity id;
    private final int port;
    private final Listener listener;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final ArrayDeque<Queued> queue = new ArrayDeque<Queued>(); // solo en el hilo writer
    private final Object lock = new Object();

    private volatile String host;
    private volatile boolean closed;
    private volatile boolean ready;
    private volatile Socket raw;
    private volatile SSLSocket ssl;
    private int active;

    RemoteConnection(Identity id, String host, int port, Listener listener) {
        this.id = id;
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    void start() {
        Thread t = new Thread("tv-remote") {
            @Override public void run() {
                loop();
            }
        };
        t.setDaemon(true);
        t.start();
    }

    /** Cambia la IP (por ejemplo si el router le dio otra) y reintenta ya. */
    void setHost(String newHost) {
        host = newHost;
        retryNow();
    }

    String host() {
        return host;
    }

    void retryNow() {
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    void close() {
        closed = true;
        ready = false;
        retryNow();
        writer.shutdown();
        closeSocket();
    }

    private void closeSocket() {
        final Socket s = raw;
        if (s == null) return;
        // Android no permite tocar la red desde el hilo principal, ni siquiera para cerrar.
        new Thread("tv-close") {
            @Override public void run() {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            }
        }.start();
    }

    private void loop() {
        long delay = 300;
        int authFailures = 0;
        while (!closed) {
            boolean wasReady = false;
            boolean reached = false; // hubo conexión, pero todavía ningún mensaje
            try {
                notifyState(State.CONNECTING);
                Socket s = new Socket();
                raw = s;
                Net.preferWifi(s);
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(host, port), 3000);
                reached = true;
                s.setSoTimeout(READ_TIMEOUT_MS);
                SSLSocket t = (SSLSocket) id.socketFactory().createSocket(s, host, port, true);
                t.startHandshake();
                ssl = t;
                active = FEATURES;
                InputStream in = t.getInputStream();
                while (!closed) {
                    Pb.Reader m = Pb.readFramed(in);
                    reached = false;
                    handle(m);
                    if (ready) {
                        wasReady = true;
                        authFailures = 0;
                    }
                }
            } catch (SocketTimeoutException e) {
                // no contesta: se reintenta abajo
                Diag.add("sin respuesta de " + host);
            } catch (Exception e) {
                // Si no conoce el certificado, corta sin mandar nada (y no siempre con un error TLS).
                if (reached) authFailures++;
                if (!closed) Diag.add("corte: " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
            ready = false;
            closeSocket();
            if (closed) return;
            // Tres rechazos seguidos: el Chromecast no conoce este teléfono.
            if (authFailures >= 3) {
                notifyState(State.NEEDS_PAIRING);
                return;
            }
            if (wasReady) delay = 300;
            else if (authFailures == 0) notifyState(State.OFFLINE);
            synchronized (lock) {
                try {
                    if (!closed) lock.wait(delay);
                } catch (InterruptedException ignored) {
                }
            }
            delay = Math.min(delay * 2, 4000);
        }
    }

    private void notifyState(State s) {
        if (closed) return;
        Diag.add("estado " + s);
        listener.onState(this, s);
    }

    private void handle(Pb.Reader m) throws IOException {
        if (m.has(1)) { // configuración
            active = FEATURES & m.msg(1).num(1);
            Diag.add("funciones del Chromecast " + m.msg(1).num(1) + ", en uso " + active);
            Pb info = new Pb().num(3, 1).str(4, "1").str(5, "atvremote").str(6, "1.0.0");
            writeNow(new Pb().msg(1, new Pb().num(1, active).msg(2, info)));
        } else if (m.has(2)) {
            writeNow(new Pb().msg(2, new Pb().num(1, active)));
        } else if (m.has(8)) { // ping
            writeNow(new Pb().msg(9, new Pb().num(1, m.msg(8).num(1))));
        } else if (m.has(40)) { // listo para recibir teclas
            if (!ready) {
                ready = true;
                notifyState(State.READY);
                submit(null);
            }
        } else if (m.has(3)) {
            Diag.add("el Chromecast rechazó un mensaje");
        }
    }

    void key(int code, int direction) {
        Diag.add("tecla " + code + (direction == SHORT ? "" : " larga " + direction));
        submit(new Pb().msg(10, new Pb().num(1, code).num(2, direction)));
    }

    void openApp(String link) {
        Diag.add("abrir " + link);
        submit(new Pb().msg(90, new Pb().str(1, link)));
    }

    /** Encola un mensaje; lo tocado mientras se conecta sale apenas hay conexión. */
    private void submit(Pb m) {
        final byte[] data = m == null ? null : m.framed();
        if (closed) return;
        try {
            writer.execute(new Runnable() {
                @Override public void run() {
                    if (data != null) queue.add(new Queued(data));
                    flush();
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void flush() {
        while (!queue.isEmpty()) {
            Queued q = queue.peek();
            if (System.nanoTime() - q.at > QUEUE_TTL_MS * 1000000L) {
                queue.remove();
                continue;
            }
            if (!ready) return;
            queue.remove();
            try {
                write(q.data);
            } catch (IOException e) {
                closeSocket(); // el lector lo nota y reconecta
                return;
            }
        }
    }

    private void writeNow(Pb m) throws IOException {
        write(m.framed());
    }

    private void write(byte[] data) throws IOException {
        SSLSocket s = ssl;
        if (s == null) throw new IOException("sin conexión");
        synchronized (s) {
            s.getOutputStream().write(data);
            s.getOutputStream().flush();
        }
    }
}
