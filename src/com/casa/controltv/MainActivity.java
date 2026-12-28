package com.casa.controltv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity
        implements RemoteView.Listener, RemoteConnection.Listener, Discovery.Listener, Voice.Listener {

    private static final int ASK_MIC = 1;
    private static final int INK = 0xFFEDEFF2, MUTED = 0xFF9AA5B4, CHIP = 0xFF232A34;
    private static final int GREEN = 0xFF63D297, RED = 0xFFF0776C;
    private static final long TAP_MS = 400;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newCachedThreadPool();
    private final List<Tv> found = new ArrayList<Tv>();

    private Tv.Store store;
    private Discovery discovery;
    private Lan lan;
    private RemoteView remote;
    private LinearLayout tabs;
    private TextView status;

    private boolean visible;
    private RemoteConnection conn;
    private RemoteConnection.State state = RemoteConnection.State.OFFLINE;
    private Voice voice;
    private long micDownAt;
    private boolean micWasOn;
    private ArrayAdapter<String> foundAdapter; // lista del diálogo "agregar", si está abierto
    private Pairing pairing;
    private boolean updating; // buscando, preguntando o descargando una versión nueva
    private long nextCheck; // reloj monotónico, en ms

    private final Runnable restoreStatus = new Runnable() {
        @Override public void run() {
            showState();
        }
    };

    // ---------- pantalla ----------

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Tv.Store(this);
        discovery = new Discovery(this, this);
        lan = new Lan(this);
        Net.binder = lan;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(RemoteRenderer.BACKGROUND);
        root.setPadding(dp(12), dp(10), dp(12), dp(4));

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        scroll.addView(tabs);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setTextSize(15);
        status.setTextColor(MUTED);
        status.setGravity(Gravity.CENTER);
        status.setMinHeight(dp(48));
        status.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                onStatusTapped();
            }
        });
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        remote = new RemoteView(this, this);
        root.addView(remote, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView keyboard = chip("Escribir en la tele", false);
        keyboard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showKeyboard();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(12);
        root.addView(keyboard, lp);

        TextView version = new TextView(this);
        version.setText("Versión " + installed().versionName + " · Actualizar");
        version.setTextSize(13);
        version.setTextColor(MUTED);
        version.setGravity(Gravity.CENTER);
        version.setMinHeight(dp(44));
        version.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                checkUpdate(true);
            }
        });
        TextView report = new TextView(this);
        report.setText("Enviar diagnóstico");
        report.setTextSize(13);
        report.setTextColor(MUTED);
        report.setGravity(Gravity.CENTER);
        report.setMinHeight(dp(44));
        report.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sendReport();
            }
        });
        LinearLayout footer = new LinearLayout(this);
        footer.addView(version, new LinearLayout.LayoutParams(0, -2, 1));
        footer.addView(report, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        buildTabs();
        showState();
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (foundAdapter != null) {
            discovery.start();
            lan.startScan(this);
        }
        if (store.current() != null) connect();
        else if (pairing == null) showAdd();
        checkUpdate(false);
    }

    @Override protected void onStop() {
        visible = false;
        if (voice != null) voice.finish();
        disconnect();
        discovery.stop();
        lan.stopScan();
        super.onStop();
    }

    @Override protected void onDestroy() {
        closePairing();
        work.shutdown();
        super.onDestroy();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView chip(String text, boolean on) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setSingleLine(true);
        t.setTextColor(on ? 0xFF2A1F0C : INK);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setMinWidth(dp(56));
        t.setPadding(dp(20), 0, dp(20), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(on ? RemoteRenderer.ACCENT : CHIP);
        t.setBackground(bg);
        return t;
    }

    private void buildTabs() {
        tabs.removeAllViews();
        for (int i = 0; i < store.tvs.size(); i++) {
            final int index = i;
            TextView t = chip(store.tvs.get(i).name, i == store.selected);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    select(index);
                }
            });
            t.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    showEdit(store.tvs.get(index));
                    return true;
                }
            });
            addTab(t);
        }
        TextView add = chip(store.tvs.isEmpty() ? "Agregar tele" : "+", false);
        add.setContentDescription("Agregar tele");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showAdd();
            }
        });
        addTab(add);
    }

    private void addTab(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        tabs.addView(v, lp);
    }

    private void select(int index) {
        if (index == store.selected && conn != null && state != RemoteConnection.State.NEEDS_PAIRING) {
            conn.retryNow();
            return;
        }
        store.selected = index;
        store.save();
        buildTabs();
        connect();
    }

    private void showState() {
        main.removeCallbacks(restoreStatus);
        int color;
        String text;
        if (store.current() == null) {
            color = MUTED;
            text = "Agregá tu primera tele";
        } else {
            switch (state) {
                case READY:
                    color = GREEN;
                    text = "Conectado";
                    break;
                case CONNECTING:
                    color = RemoteRenderer.ACCENT;
                    text = "Conectando…";
                    break;
                case NEEDS_PAIRING:
                    color = RED;
                    text = "Este teléfono no está vinculado. Tocá acá para vincularlo.";
                    break;
                default:
                    color = RED;
                    text = offlineReason(store.current());
            }
        }
        if (voice != null) text = "Escuchando…";
        status.setText(text);
        status.setTextColor(voice != null ? RemoteRenderer.ACCENT : color);
        remote.renderer.led = color;
        remote.renderer.listening = voice != null;
        remote.invalidate();
    }

    private String offlineReason(Tv t) {
        String ip = lan.wifiIp();
        if (ip == null) return "Conectá el teléfono al WiFi de casa.";
        if (lan.vpn()) {
            return "La VPN no deja llegar a la tele. Excluí Control TV en la app de la VPN o permití la red local.";
        }
        if (t.host.indexOf(':') < 0 && !Lan.prefix(ip).equals(Lan.prefix(t.host))) {
            return "Parecen redes distintas: teléfono " + ip + ", tele " + t.host + ".";
        }
        return "La tele (" + t.host + ") no contesta. Si está prendida, puede que el router separe las dos bandas"
                + " o que le haya cambiado la IP.";
    }

    private void sendReport() {
        Tv t = store.current();
        String text = "Control TV " + installed().versionName
                + "\nTeléfono: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + "\nWiFi: " + lan.wifiIp() + ", VPN: " + (lan.vpn() ? "sí" : "no")
                + "\nTele: " + (t == null ? "ninguna" : t.host) + ", estado " + state
                + "\nMicrófono: " + (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED ? "permitido" : "sin permiso")
                + "\n\n" + Diag.dump();
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text), "Enviar diagnóstico"));
    }

    private void onStatusTapped() {
        Tv t = store.current();
        if (t == null) showAdd();
        else if (state == RemoteConnection.State.NEEDS_PAIRING) startPairing(t);
        else if (conn != null) conn.retryNow();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // ---------- conexión ----------

    private void connect() {
        disconnect();
        final Tv t = store.current();
        state = t == null ? RemoteConnection.State.OFFLINE : RemoteConnection.State.CONNECTING;
        showState();
        if (t == null || !visible) return;
        work.execute(new Runnable() {
            @Override public void run() {
                final Identity id;
                try {
                    id = store.identity();
                } catch (Exception e) {
                    return;
                }
                main.post(new Runnable() {
                    @Override public void run() {
                        if (!visible || conn != null || store.current() != t) return;
                        conn = new RemoteConnection(id, t.host, RemoteConnection.PORT, MainActivity.this);
                        conn.start();
                    }
                });
            }
        });
    }

    private void disconnect() {
        if (voice != null) voice.finish();
        if (conn != null) conn.close();
        conn = null;
    }

    @Override public void onState(final RemoteConnection c, final RemoteConnection.State s) {
        main.post(new Runnable() {
            @Override public void run() {
                if (c != conn) return;
                // Entre reintentos no parpadea: sigue diciendo que no lo encuentra hasta que conecte.
                if (s == RemoteConnection.State.CONNECTING && state == RemoteConnection.State.OFFLINE) return;
                state = s;
                if (s == RemoteConnection.State.OFFLINE) discovery.start(); // capaz cambió la IP
                else if (s == RemoteConnection.State.READY && foundAdapter == null) discovery.stop();
                showState();
            }
        });
    }

    @Override public void onVolume(final RemoteConnection c, final int level, final int max, final boolean muted) {
        main.post(new Runnable() {
            @Override public void run() {
                if (c != conn || state != RemoteConnection.State.READY || voice != null || max <= 0) return;
                status.setText(muted ? "Silenciado" : "Volumen " + level + " de " + max);
                main.removeCallbacks(restoreStatus);
                main.postDelayed(restoreStatus, 1500);
            }
        });
    }

    // ---------- teclas ----------

    private static int code(int key) {
        switch (key) {
            case RemoteRenderer.UP: return KeyEvent.KEYCODE_DPAD_UP;
            case RemoteRenderer.DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case RemoteRenderer.LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            case RemoteRenderer.RIGHT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case RemoteRenderer.OK: return KeyEvent.KEYCODE_DPAD_CENTER;
            case RemoteRenderer.BACK: return KeyEvent.KEYCODE_BACK;
            case RemoteRenderer.HOME: return KeyEvent.KEYCODE_HOME;
            case RemoteRenderer.MUTE: return KeyEvent.KEYCODE_VOLUME_MUTE;
            case RemoteRenderer.POWER: return KeyEvent.KEYCODE_POWER;
            case RemoteRenderer.INPUT: return KeyEvent.KEYCODE_TV_INPUT;
            case RemoteRenderer.VOL_UP: return KeyEvent.KEYCODE_VOLUME_UP;
            case RemoteRenderer.VOL_DOWN: return KeyEvent.KEYCODE_VOLUME_DOWN;
            default: return 0;
        }
    }

    private void send(int keyCode, int direction) {
        if (conn != null) conn.key(keyCode, direction);
    }

    @Override public void onTap(int key) {
        if (conn == null) return;
        if (key == RemoteRenderer.YOUTUBE) conn.openApp("vnd.youtube://");
        else if (key == RemoteRenderer.NETFLIX) conn.openApp("netflix://");
        else send(code(key), RemoteConnection.SHORT);
    }

    @Override public void onHoldStart(int key) {
        send(code(key), RemoteConnection.START_LONG);
    }

    @Override public void onHoldEnd(int key) {
        send(code(key), RemoteConnection.END_LONG);
    }

    /** Las teclas de volumen del teléfono manejan el volumen de la tele. */
    @Override public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            send(keyCode, RemoteConnection.SHORT);
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) return true;
        return super.onKeyUp(keyCode, e);
    }

    // ---------- voz: mantener apretado, o tocar para empezar y tocar para terminar ----------

    @Override public void onMicDown() {
        micDownAt = System.nanoTime();
        micWasOn = voice != null;
        if (micWasOn) {
            voice.finish();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC);
            return;
        }
        if (conn == null || state != RemoteConnection.State.READY) return;
        if (!conn.supportsVoice()) {
            send(KeyEvent.KEYCODE_SEARCH, RemoteConnection.SHORT);
            return;
        }
        voice = new Voice(conn, this);
        voice.start();
        send(KeyEvent.KEYCODE_SEARCH, RemoteConnection.SHORT);
        showState();
    }

    @Override public void onMicUp() {
        boolean tap = (System.nanoTime() - micDownAt) / 1000000 < TAP_MS;
        if (voice != null && !micWasOn && !tap) voice.finish();
    }

    @Override public void onVoiceBegin(final RemoteConnection c, final int session) {
        main.post(new Runnable() {
            @Override public void run() {
                if (c == conn && voice != null) voice.begin(session);
            }
        });
    }

    /** El Chromecast ya entendió el final de la frase. */
    @Override public void onVoiceEnd(final RemoteConnection c) {
        main.post(new Runnable() {
            @Override public void run() {
                if (c == conn && voice != null) voice.finish();
            }
        });
    }

    @Override public void onVoiceDone(final Voice v, final String error) {
        main.post(new Runnable() {
            @Override public void run() {
                if (v != voice) return;
                if (error != null) Diag.add("voz: " + error);
                voice = null;
                showState();
                if (error != null && visible) toast(error);
            }
        });
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code != ASK_MIC || r.length == 0) return;
        toast(r[0] == PackageManager.PERMISSION_GRANTED
                ? "Listo. Mantené apretado el micrófono y hablá."
                : "Sin permiso de micrófono no puedo mandar la voz.");
    }

    // ---------- actualizaciones ----------

    private PackageInfo installed() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Al abrir la app (como mucho una vez por hora) o cuando la persona lo pide. */
    private void checkUpdate(final boolean asked) {
        if (updating || (!asked && SystemClock.elapsedRealtime() < nextCheck)) return;
        updating = true;
        if (asked) toast("Buscando…");
        work.execute(new Runnable() {
            @Override public void run() {
                Update u = null;
                try {
                    u = Update.latest(Update.REPO);
                } catch (Exception e) {
                    // sin internet o repo no disponible: solo se avisa si lo pidió la persona
                }
                final Update latest = u;
                main.post(new Runnable() {
                    @Override public void run() {
                        updating = false;
                        if (!visible) return;
                        if (latest == null) {
                            if (asked) toast("No pude consultar si hay una versión nueva. Revisá la conexión a internet.");
                            return;
                        }
                        if (latest.code <= installed().versionCode) {
                            nextCheck = SystemClock.elapsedRealtime() + 3600000;
                            if (asked) toast("Ya tenés la última versión.");
                            return;
                        }
                        // No interrumpe mientras se agrega una tele; vuelve a preguntar al abrir la app.
                        if (!asked && (foundAdapter != null || pairing != null)) return;
                        nextCheck = SystemClock.elapsedRealtime() + 3600000;
                        offerUpdate(latest);
                    }
                });
            }
        });
    }

    private void offerUpdate(final Update u) {
        updating = true;
        AlertDialog d = dialog("Hay una versión nueva: " + u.name)
                .setMessage(u.notes.isEmpty() ? "¿Querés actualizar ahora?" : u.notes)
                .setPositiveButton("Actualizar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        downloadUpdate(u);
                    }
                })
                .setNegativeButton("Más tarde", null)
                .create();
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface x) {
                updating = false;
            }
        });
        d.show();
    }

    private void downloadUpdate(final Update u) {
        final AlertDialog d = dialog("Actualizando").setMessage("Descargando…").setCancelable(false).create();
        d.show();
        work.execute(new Runnable() {
            @Override public void run() {
                boolean ok = true;
                try {
                    InstallReceiver.install(getApplicationContext(), u, new Update.Progress() {
                        @Override public void onProgress(final int percent) {
                            main.post(new Runnable() {
                                @Override public void run() {
                                    d.setMessage("Descargando… " + percent + " %");
                                }
                            });
                        }
                    });
                } catch (Exception e) {
                    ok = false;
                }
                final boolean done = ok;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        d.dismiss();
                        if (!done) toast("No se pudo descargar la actualización. Probá de nuevo en un rato.");
                    }
                });
            }
        });
    }

    // ---------- diálogos ----------

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this).setTitle(title);
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        return e;
    }

    private View padded(View v) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2));
        return f;
    }

    private static void showWithKeyboard(AlertDialog d, View focus) {
        d.show();
        focus.requestFocus();
        d.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void showAdd() {
        if (foundAdapter != null) return;
        found.clear();
        foundAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        discovery.stop();
        discovery.start();
        lan.startScan(this);
        AlertDialog d = dialog("Buscando Chromecast en tu WiFi…")
                .setAdapter(foundAdapter, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        startPairing(found.get(i));
                    }
                })
                .setNeutralButton("Poner la IP", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        showManual();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .create();
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface x) {
                foundAdapter = null;
                discovery.stop();
                lan.stopScan();
            }
        });
        d.show();
    }

    @Override public void onFound(Tv t) {
        for (Tv s : store.tvs) {
            if (s.id.isEmpty() && s.host.equals(t.host)) { // cargada sin identificador: ya lo sabemos
                s.id = t.id;
                store.save();
            } else if (!t.id.isEmpty() && s.id.equals(t.id) && !s.host.equals(t.host)) { // el router le dio otra IP
                s.host = t.host;
                store.save();
                if (s == store.current() && conn != null) conn.setHost(t.host);
            }
        }
        if (foundAdapter == null) return;
        int at = 0;
        while (at < found.size() && !found.get(at).host.equals(t.host)) at++;
        if (at == found.size()) found.add(t);
        else if (found.get(at).id.isEmpty()) found.set(at, t); // ahora con nombre
        else return;
        foundAdapter.clear();
        for (Tv f : found) {
            foundAdapter.add(f.name + "\n" + f.host + (findSaved(f) != null ? "  ·  ya agregada" : ""));
        }
    }

    private Tv findSaved(Tv t) {
        for (Tv s : store.tvs) {
            if ((!t.id.isEmpty() && t.id.equals(s.id)) || t.host.equals(s.host)) return s;
        }
        return null;
    }

    private void showManual() {
        final EditText ip = input("192.168.0.25", InputType.TYPE_CLASS_PHONE);
        AlertDialog d = dialog("IP del Chromecast")
                .setMessage("Está en la tele: Configuración → Red e Internet → tu WiFi.")
                .setView(padded(ip))
                .setPositiveButton("Seguir", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        String s = ip.getText().toString().trim();
                        if (s.matches("\\d{1,3}(\\.\\d{1,3}){3}")) startPairing(new Tv("", "Tele", s));
                        else toast("Esa IP no es válida. Tiene que ser como 192.168.0.25");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .create();
        showWithKeyboard(d, ip);
    }

    private void closePairing() {
        final Pairing p = pairing;
        pairing = null;
        if (p == null) return;
        new Thread("pair-close") {
            @Override public void run() {
                p.close();
            }
        }.start();
    }

    private void startPairing(final Tv t) {
        closePairing();
        final AlertDialog wait = dialog("Vincular " + t.name).setMessage("Conectando…").setCancelable(false).create();
        wait.show();
        work.execute(new Runnable() {
            @Override public void run() {
                Pairing p = null;
                try {
                    p = new Pairing(store.identity(), t.host, Pairing.PORT, "Control TV (" + Build.MODEL + ")");
                } catch (Exception e) {
                    // se avisa abajo
                }
                final Pairing ready = p;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        wait.dismiss();
                        pairing = ready;
                        if (ready != null) askCode(t, ready);
                        else toast("No pude conectarme a " + t.host + ". Fijate que la tele esté prendida y en el mismo WiFi.");
                    }
                });
            }
        });
    }

    private void askCode(final Tv t, final Pairing p) {
        final EditText code = input("Ej.: 4F09A2", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6), new InputFilter.AllCaps()});
        code.setTextSize(24);
        AlertDialog d = dialog("Código de la tele")
                .setMessage("Escribí el código de 6 caracteres que aparece en la tele.")
                .setView(padded(code))
                .setCancelable(false)
                .setPositiveButton("Vincular", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        finishPairing(t, p, code.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancelar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        closePairing();
                    }
                })
                .create();
        showWithKeyboard(d, code);
    }

    private void finishPairing(final Tv t, final Pairing p, final String code) {
        work.execute(new Runnable() {
            @Override public void run() {
                Exception failure = null;
                try {
                    p.finish(code);
                } catch (Exception e) {
                    failure = e;
                }
                final Exception e = failure;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (e instanceof Pairing.BadCode) {
                            toast("El código no coincide. Probá de nuevo.");
                            askCode(t, p);
                            return;
                        }
                        closePairing();
                        if (e != null) {
                            toast("Se cortó la vinculación. Empezá de nuevo.");
                            return;
                        }
                        paired(t);
                    }
                });
            }
        });
    }

    private void paired(Tv t) {
        Tv saved = findSaved(t);
        boolean isNew = saved == null;
        if (isNew) {
            saved = t;
            store.tvs.add(t);
        } else {
            saved.host = t.host;
            if (!t.id.isEmpty()) saved.id = t.id;
        }
        store.selected = store.tvs.indexOf(saved);
        store.save();
        buildTabs();
        connect();
        if (isNew) showEdit(saved);
        else toast("Listo, vinculada.");
    }

    private void showEdit(final Tv t) {
        final EditText name = input("Living, Dormitorio…",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(t.name);
        name.selectAll();
        AlertDialog d = dialog("Nombre de la tele")
                .setView(padded(name))
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        String s = name.getText().toString().trim();
                        if (!s.isEmpty()) t.name = s;
                        store.save();
                        buildTabs();
                    }
                })
                .setNeutralButton("Quitar tele", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        confirmRemove(t);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .create();
        showWithKeyboard(d, name);
    }

    private void confirmRemove(final Tv t) {
        dialog("¿Quitar " + t.name + "?")
                .setMessage("La podés volver a agregar cuando quieras.")
                .setPositiveButton("Quitar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        Tv current = store.current();
                        store.tvs.remove(t);
                        store.selected = Math.max(0, store.tvs.indexOf(current));
                        store.save();
                        buildTabs();
                        if (current == t) connect();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showKeyboard() {
        if (store.current() == null) {
            showAdd();
            return;
        }
        final EditText text = input("Lo que quieras buscar", InputType.TYPE_CLASS_TEXT);
        final AlertDialog d = dialog("Escribir en la tele")
                .setMessage("Primero elegí en la tele el campo donde va el texto.")
                .setView(padded(text))
                .setPositiveButton("Enviar", null)
                .setNeutralButton("Borrar letra", null)
                .setNegativeButton("Cerrar", null)
                .create();
        showWithKeyboard(d, text);
        // Se asignan después de mostrar para que el diálogo quede abierto al tocarlos.
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String s = text.getText().toString();
                if (s.isEmpty() || conn == null) return;
                conn.text(s);
                text.setText("");
            }
        });
        d.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                send(KeyEvent.KEYCODE_DEL, RemoteConnection.SHORT);
            }
        });
    }
}
