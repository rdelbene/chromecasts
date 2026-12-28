package com.casa.controltv;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.ByteArrayOutputStream;

/** Una consulta por voz: graba desde el primer instante y transmite cuando el Chromecast está listo. */
final class Voice extends Thread {
    interface Listener {
        /** Se llama desde el hilo de grabación. */
        void onVoiceDone(Voice v, String error);
    }

    // Se graba a 16 kHz, que anda en todos los teléfonos, y se manda a 8 kHz, que es lo que pide el Chromecast.
    private static final int RATE = 16000, CHUNK = 8 * 1024;
    private static final long WAIT_MS = 2500, MAX_MS = 10000;

    private final RemoteConnection conn;
    private final Listener listener;
    private volatile boolean stop;
    private volatile Integer session;

    Voice(RemoteConnection conn, Listener listener) {
        super("tv-voice");
        this.conn = conn;
        this.listener = listener;
    }

    void begin(int id) {
        session = id;
    }

    void finish() {
        stop = true;
    }

    @Override public void run() {
        String error = null;
        AudioRecord rec = null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 4 * CHUNK));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException();
            rec.startRecording();
            error = stream(rec);
        } catch (RuntimeException e) {
            error = "No pude usar el micrófono";
        } finally {
            if (rec != null) rec.release();
        }
        listener.onVoiceDone(this, error);
    }

    private String stream(AudioRecord rec) {
        long t0 = System.nanoTime();
        ByteArrayOutputStream pending = new ByteArrayOutputStream();
        short[] buf = new short[1024];
        int peak = 0, sent = 0;
        boolean open = false;
        int id = 0;
        while (true) {
            long ms = (System.nanoTime() - t0) / 1000000;
            boolean ending = stop || ms > MAX_MS;
            if (!ending) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) return "No pude usar el micrófono";
                for (int i = 0; i + 1 < n; i += 2) {
                    int v = (buf[i] + buf[i + 1]) / 2;
                    peak = Math.max(peak, Math.abs(v));
                    pending.write(v);
                    pending.write(v >> 8);
                }
            }
            if (session != null && session < 0) return "El Chromecast no pudo empezar a escuchar";
            if (!open && session != null) {
                id = session;
                open = true;
                conn.voiceBegin(id);
            }
            if (!open) {
                if (ms > WAIT_MS) return "El Chromecast no aceptó la voz. Probá con el teclado.";
                if (ending) pause(20);
                continue;
            }
            if (pending.size() >= CHUNK || (ending && pending.size() > 0)) {
                byte[] all = pending.toByteArray();
                pending.reset();
                for (int off = 0; off < all.length; off += CHUNK) {
                    int n = Math.min(CHUNK, all.length - off);
                    if (n < CHUNK && !ending) {
                        pending.write(all, off, n);
                        break;
                    }
                    byte[] part = new byte[n];
                    System.arraycopy(all, off, part, 0, n);
                    conn.voiceAudio(id, part, n);
                    sent += n;
                }
            }
            if (ending) {
                conn.voiceEnd(id);
                Diag.add("voz: " + sent + " bytes enviados, nivel máximo " + peak + " de 32767");
                return null;
            }
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
