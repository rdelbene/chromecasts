package com.casa.controltv;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.Socket;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Identidad de este teléfono: clave RSA + certificado autofirmado. El Chromecast recuerda el
 * certificado al vincularse, y por eso cada teléfono tiene el suyo.
 */
final class Identity {
    final PrivateKey key;
    final X509Certificate cert;

    private Identity(PrivateKey key, X509Certificate cert) {
        this.key = key;
        this.cert = cert;
    }

    static Identity create() throws Exception {
        SecureRandom rnd = new SecureRandom();
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048, rnd);
        KeyPair kp = g.generateKeyPair();

        String cn = "controltv-" + new BigInteger(64, rnd).toString(16);
        byte[] alg = seq(hex("06092a864886f70d01010b0500")); // sha256WithRSAEncryption
        byte[] name = seq(der(0x31, seq(hex("0603550403"), der(0x0C, Pb.utf8(cn)))));
        byte[] validity = seq(der(0x17, Pb.utf8("200101000000Z")), der(0x17, Pb.utf8("491231235959Z")));
        byte[] basic = seq(hex("0603551d13"), der(0x04, seq(hex("0101ff"), hex("020100"))));
        byte[] san = seq(hex("0603551d11"), der(0x04, seq(der(0x82, Pb.utf8(cn)))));
        byte[] tbs = seq(
                hex("a003020102"),
                der(0x02, new BigInteger(63, rnd).add(BigInteger.ONE).toByteArray()),
                alg, name, validity, name,
                kp.getPublic().getEncoded(),
                der(0xA3, seq(basic, san)));

        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(kp.getPrivate());
        s.update(tbs);
        byte[] cert = seq(tbs, alg, der(0x03, new byte[]{0}, s.sign()));
        return new Identity(kp.getPrivate(), parse(cert));
    }

    static Identity load(String keyHex, String certHex) throws Exception {
        PrivateKey k = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(hex(keyHex)));
        return new Identity(k, parse(hex(certHex)));
    }

    String keyHex() {
        return toHex(key.getEncoded());
    }

    String certHex() throws Exception {
        return toHex(cert.getEncoded());
    }

    SSLSocketFactory socketFactory() throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(new KeyManager[]{new SingleKey()}, new TrustManager[]{new AcceptTv()}, null);
        return ctx.getSocketFactory();
    }

    private static X509Certificate parse(byte[] der) throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    private static byte[] seq(byte[]... parts) {
        return der(0x30, parts);
    }

    private static byte[] der(int tag, byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int n = 0;
        for (byte[] p : parts) n += p.length;
        o.write(tag);
        if (n < 0x80) {
            o.write(n);
        } else if (n < 0x100) {
            o.write(0x81);
            o.write(n);
        } else {
            o.write(0x82);
            o.write(n >> 8);
            o.write(n);
        }
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    static byte[] hex(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) {
            r[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return r;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return sb.toString();
    }

    /** Presenta siempre nuestro certificado, pida lo que pida el servidor. */
    private final class SingleKey extends X509ExtendedKeyManager {
        private static final String ALIAS = "tv";

        @Override public String[] getClientAliases(String t, Principal[] i) { return new String[]{ALIAS}; }
        @Override public String chooseClientAlias(String[] t, Principal[] i, Socket s) { return ALIAS; }
        @Override public String chooseEngineClientAlias(String[] t, Principal[] i, SSLEngine e) { return ALIAS; }
        @Override public String[] getServerAliases(String t, Principal[] i) { return null; }
        @Override public String chooseServerAlias(String t, Principal[] i, Socket s) { return null; }
        @Override public X509Certificate[] getCertificateChain(String a) { return new X509Certificate[]{cert}; }
        @Override public PrivateKey getPrivateKey(String a) { return key; }
    }

    /**
     * El Chromecast usa un certificado autofirmado, así que no hay autoridad contra la cual
     * validarlo. La autenticación la da el código de 6 caracteres de la vinculación.
     */
    private static final class AcceptTv implements X509TrustManager {
        @Override public void checkClientTrusted(X509Certificate[] c, String a) { }
        @Override public void checkServerTrusted(X509Certificate[] c, String a) { }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
