package com.casa.controltv;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;

import javax.net.ssl.SSLSocket;

/** Vinculación (puerto 6467). Todos los métodos bloquean: llamarlos fuera del hilo principal. */
final class Pairing {
    static final int PORT = 6467;

    static final class BadCode extends IOException {
        BadCode() {
            super("código incorrecto");
        }
    }

    private final Identity id;
    private final Socket raw;
    private final SSLSocket ssl;

    /** Conecta y hace que el Chromecast muestre el código en la tele. */
    Pairing(Identity id, String host, int port, String clientName) throws Exception {
        this.id = id;
        raw = new Socket();
        try {
            Net.preferWifi(raw);
            raw.connect(new InetSocketAddress(host, port), 5000);
            raw.setSoTimeout(10000);
            ssl = (SSLSocket) id.socketFactory().createSocket(raw, host, port, true);
            ssl.startHandshake();
            exchange(message().msg(10, new Pb().str(1, "atvremote").str(2, clientName)), 11);
            Pb hexCode = new Pb().num(1, 3).num(2, 6); // hexadecimal, 6 símbolos
            exchange(message().msg(20, new Pb().msg(1, hexCode).num(3, 1)), 20);
            exchange(message().msg(30, new Pb().msg(1, hexCode).num(2, 1)), 31);
        } catch (Exception e) {
            close();
            throw e;
        }
    }

    /** Envía el código que se ve en la tele. Si no coincide lanza BadCode sin cortar la sesión. */
    void finish(String code) throws Exception {
        if (!code.matches("[0-9a-fA-F]{6}")) throw new BadCode();
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        add(h, id.cert);
        add(h, (X509Certificate) ssl.getSession().getPeerCertificates()[0]);
        byte[] c = Identity.hex(code);
        h.update(c, 1, 2);
        byte[] secret = h.digest();
        if (secret[0] != c[0]) throw new BadCode();
        exchange(message().msg(40, new Pb().bytes(1, secret)), 41);
    }

    void close() {
        try {
            raw.close();
        } catch (IOException ignored) {
        }
    }

    private static void add(MessageDigest h, X509Certificate cert) {
        RSAPublicKey k = (RSAPublicKey) cert.getPublicKey();
        h.update(unsigned(k.getModulus()));
        h.update(unsigned(k.getPublicExponent()));
    }

    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        if (b[0] != 0) return b;
        byte[] r = new byte[b.length - 1];
        System.arraycopy(b, 1, r, 0, r.length);
        return r;
    }

    private static Pb message() {
        return new Pb().num(1, 2).num(2, 200);
    }

    private void exchange(Pb m, int expected) throws IOException {
        ssl.getOutputStream().write(m.framed());
        ssl.getOutputStream().flush();
        Pb.Reader r = Pb.readFramed(ssl.getInputStream());
        int status = r.num(2);
        if (status == 402) throw new BadCode();
        if (status != 200) throw new IOException("el Chromecast respondió error " + status);
        if (!r.has(expected)) throw new IOException("respuesta inesperada del Chromecast");
    }
}
