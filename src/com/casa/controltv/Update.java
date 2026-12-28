package com.casa.controltv;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** Una versión publicada en el repo. Los métodos usan la red: llamarlos fuera del hilo principal. */
final class Update {
    static final String REPO = "https://raw.githubusercontent.com/rdelbene/chromecasts/main/";
    private static final long MAX_SIZE = 50L * 1024 * 1024;

    interface Progress {
        void onProgress(int percent);
    }

    final int code;
    final String name;
    final String notes;
    final long size;
    private final String url;
    private final String sha256;

    private Update(String base, JSONObject o) throws JSONException, IOException {
        code = o.getInt("versionCode");
        name = o.getString("versionName");
        notes = o.optString("novedades", "");
        size = o.getLong("size");
        sha256 = o.getString("sha256");
        String file = o.getString("apk");
        if (!file.matches("[A-Za-z0-9._-]+") || size <= 0 || size > MAX_SIZE) {
            throw new IOException("version.json inválido");
        }
        url = base + file;
    }

    static Update latest(String base) throws IOException, JSONException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HttpURLConnection c = open(base + "version.json");
        try {
            InputStream in = c.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 65536) throw new IOException("version.json demasiado grande");
            }
        } finally {
            c.disconnect();
        }
        return new Update(base, new JSONObject(new String(out.toByteArray(), "UTF-8")));
    }

    /** Copia el APK a out. Falla si no es exactamente el archivo publicado. */
    void download(OutputStream out, Progress progress) throws Exception {
        MessageDigest h = MessageDigest.getInstance("SHA-256");
        HttpURLConnection c = open(url);
        long done = 0;
        int shown = -1;
        try {
            InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                done += n;
                if (done > size) break;
                h.update(buf, 0, n);
                out.write(buf, 0, n);
                int percent = (int) (100 * done / size);
                if (percent != shown) progress.onProgress(shown = percent);
            }
        } finally {
            c.disconnect();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : h.digest()) hex.append(String.format("%02x", b));
        if (done != size || !hex.toString().equals(sha256)) throw new IOException("descarga incompleta o alterada");
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        if (c.getResponseCode() != 200) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("respuesta " + code);
        }
        return c;
    }
}
