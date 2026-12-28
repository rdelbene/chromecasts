package com.casa.controltv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Un Chromecast guardado. */
final class Tv {
    /** Identificador que anuncia por la red (no cambia con la IP); vacío si se cargó a mano. */
    String id = "";
    String name = "";
    String host = "";
    boolean bluetooth; // manejarla por Bluetooth en vez de WiFi
    String btAddress = ""; // vacío hasta vincularla por Bluetooth

    Tv(String id, String name, String host) {
        this.id = id;
        this.name = name;
        this.host = host;
    }

    static final class Store {
        private final SharedPreferences prefs;
        final List<Tv> tvs = new ArrayList<Tv>();
        int selected;

        Store(Context c) {
            prefs = c.getSharedPreferences("control", Context.MODE_PRIVATE);
            try {
                JSONArray a = new JSONArray(prefs.getString("tvs", "[]"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    Tv t = new Tv(o.getString("id"), o.getString("name"), o.getString("host"));
                    t.bluetooth = o.optBoolean("bluetooth");
                    t.btAddress = o.optString("btAddress", "");
                    tvs.add(t);
                }
            } catch (JSONException e) {
                tvs.clear();
            }
            selected = Math.max(0, Math.min(prefs.getInt("selected", 0), tvs.size() - 1));
        }

        Tv current() {
            return tvs.isEmpty() ? null : tvs.get(selected);
        }

        void save() {
            JSONArray a = new JSONArray();
            try {
                for (Tv t : tvs) {
                    a.put(new JSONObject().put("id", t.id).put("name", t.name).put("host", t.host)
                            .put("bluetooth", t.bluetooth).put("btAddress", t.btAddress));
                }
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            prefs.edit().putString("tvs", a.toString()).putInt("selected", selected).apply();
        }

        /** Crea la identidad del teléfono la primera vez. Tarda: fuera del hilo principal. */
        synchronized Identity identity() throws Exception {
            String k = prefs.getString("key", null), c = prefs.getString("cert", null);
            if (k != null && c != null) return Identity.load(k, c);
            Identity id = Identity.create();
            prefs.edit().putString("key", id.keyHex()).putString("cert", id.certHex()).commit();
            return id;
        }
    }
}
