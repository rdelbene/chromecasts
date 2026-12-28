package com.casa.controltv;
import java.io.*; import java.util.concurrent.*;
public class ProtoTest {
    static BlockingQueue<String> tv = new LinkedBlockingQueue<String>(), ev = new LinkedBlockingQueue<String>();
    static String want(BlockingQueue<String> q, String p) throws Exception {
        long end = System.currentTimeMillis() + 15000; StringBuilder seen = new StringBuilder();
        while (System.currentTimeMillis() < end) { String s = q.poll(500, TimeUnit.MILLISECONDS); if (s == null) continue; seen.append(s).append('|');
            if (s.startsWith(p)) { System.out.println("ok  " + s); return s; } }
        throw new AssertionError("falta " + p + " vi " + seen);
    }
    public static void main(String[] a) throws Exception {
        final String dir = a[1]; Identity g = Identity.create(); g.cert.verify(g.cert.getPublicKey());
        Identity id = Identity.load(g.keyHex(), g.certHex());
        PrintWriter w = new PrintWriter(dir + "/client.pem"); w.println("-----BEGIN CERTIFICATE-----\n" + java.util.Base64.getMimeEncoder().encodeToString(id.cert.getEncoded()) + "\n-----END CERTIFICATE-----"); w.close();
        final Process p = new ProcessBuilder("python3", a[2], a[0], dir).redirectErrorStream(true).start();
        new Thread() { { setDaemon(true); } public void run() { try { BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream())); String s; while ((s = r.readLine()) != null) tv.add(s); } catch (IOException e) { } } }.start();
        try {
            want(tv, "UP");
            RemoteConnection.Listener l = new RemoteConnection.Listener() {
                public void onState(RemoteConnection c, RemoteConnection.State s) { ev.add("" + s); }
                public void onVolume(RemoteConnection c, int v, int m, boolean q) { ev.add("vol " + v + "/" + m + " " + q); }
                public void onVoiceBegin(RemoteConnection c, int s) { ev.add("voice " + s); }
                public void onVoiceEnd(RemoteConnection c) { ev.add("voiceEnd"); } };
            RemoteConnection c = new RemoteConnection(id, "127.0.0.1", 16466, l); c.start(); want(ev, "NEEDS_PAIRING"); c.close();
            Pairing pr = new Pairing(id, "127.0.0.1", 16467, "Test ñ"); String code = want(tv, "CODE").substring(5);
            String bad = (code.charAt(0) == '0' ? "1" : "0") + code.substring(1);
            try { pr.finish(bad); throw new AssertionError(); } catch (Pairing.BadCode e) { System.out.println("ok  codigo malo rechazado"); }
            pr.finish(code.toLowerCase()); want(tv, "PAIRED"); pr.close(); new File(dir, "paired").createNewFile();
            c = new RemoteConnection(id, "127.0.0.1", 16466, l); c.start(); c.key(19, 3); // antes de conectar
            want(tv, "FEATURES 623"); want(ev, "vol 42/100 false"); want(ev, "READY"); want(tv, "KEY 19 3");
            c.key(23, 1); c.key(23, 2); want(tv, "KEY 23 1"); want(tv, "KEY 23 2");
            c.openApp("netflix://"); want(tv, "remote_app_link_launch_request app_link: \"netflix://\"");
            c.text("año ñandú"); want(tv, "remote_ime_batch_edit ime_counter: 7 field_counter: 9");
            c.key(84, 3); want(ev, "voice 5"); c.voiceBegin(5); want(tv, "remote_voice_begin"); c.voiceAudio(5, new byte[100], 100); want(tv, "AUDIO 5 8192"); c.voiceEnd(5); want(tv, "remote_voice_end"); want(ev, "voiceEnd");
            c.key(3, 3); want(tv, "CUT"); want(ev, "READY"); c.key(20, 3); want(tv, "KEY 20 3"); System.out.println("ok  reconecta solo"); c.close();
            c = new RemoteConnection(id, "127.0.0.1", 16999, l); c.start(); want(ev, "OFFLINE"); c.close(); System.out.println("TODO OK");
        } finally { p.destroy(); }
        System.exit(0);
    }
}
