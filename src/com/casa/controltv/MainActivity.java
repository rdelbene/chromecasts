package com.casa.controltv;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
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
import android.provider.Settings;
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
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity
        implements RemoteView.Listener, RemoteConnection.Listener, Discovery.Listener, BtRemote.Listener {

    private static final int ASK_BT = 1, ENABLE_BT = 2, VISIBLE_BT = 3;
    // Permisos de Android 12 en adelante
    private static final String BT_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private static final String BT_ADVERTISE = "android.permission.BLUETOOTH_ADVERTISE";
    private static final int INK = 0xFFEDEFF2, MUTED = 0xFF9AA5B4, CHIP = 0xFF232A34;
    private static final int GREEN = 0xFF63D297, RED = 0xFFF0776C;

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
    private ArrayAdapter<String> foundAdapter; // lista del diálogo "agregar", si está abierto
    private Pairing pairing;
    private TextView mode;
    private BtRemote bt;
    private String btProblem; // por qué no se puede usar Bluetooth, o null
    private boolean btAsked; // ya se pidió permiso o prenderlo; no insistir hasta que la persona toque
    private boolean keepBt; // se abrieron los ajustes de Bluetooth: no cortar al salir de pantalla
    private boolean btVisible; // esperando que elijan este teléfono en la tele
    private boolean updating; // buscando, preguntando o descargando una versión nueva
    private long nextCheck; // reloj monotónico, en ms

    private final Runnable leaveBluetooth = new Runnable() {
        @Override public void run() {
            keepBt = false;
            if (!visible) disconnect();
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

        mode = chip("", false);
        mode.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                switchMode();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(12);
        root.addView(mode, lp);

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
        if (keepBt && bt != null) showState();
        else if (store.current() != null) connect();
        else if (pairing == null) showAdd();
        checkUpdate(false);
    }

    @Override protected void onResume() {
        super.onResume();
        keepBt = false;
        main.removeCallbacks(leaveBluetooth);
        if (bt != null) bt.setCovered(false);
    }

    @Override protected void onPause() {
        if (bt != null) bt.setCovered(true);
        super.onPause();
    }

    @Override protected void onStop() {
        visible = false;
        if (keepBt) main.postDelayed(leaveBluetooth, 180000);
        else disconnect();
        discovery.stop();
        lan.stopScan();
        super.onStop();
    }

    @Override protected void onDestroy() {
        disconnect();
        main.removeCallbacks(leaveBluetooth);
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
        if (index == store.selected && bt != null && btProblem == null) return;
        if (index == store.selected && conn != null && bt == null && state != RemoteConnection.State.NEEDS_PAIRING) {
            conn.retryNow();
            return;
        }
        store.selected = index;
        store.save();
        buildTabs();
        btAsked = false;
        connect();
    }

    private void showState() {
        boolean blue = store.current() != null && store.current().bluetooth;
        mode.setVisibility(store.current() == null || (Build.VERSION.SDK_INT < 28 && !blue) ? View.GONE : View.VISIBLE);
        mode.setText(blue ? "Pasar a WiFi" : "Pasar a Bluetooth");
        remote.renderer.youtube = !blue;
        int color;
        String text;
        if (store.current() == null) {
            color = MUTED;
            text = "Agregá tu primera tele";
        } else if (blue) {
            color = state == RemoteConnection.State.READY ? GREEN
                    : state == RemoteConnection.State.CONNECTING ? RemoteRenderer.ACCENT : RED;
            if (btProblem != null) text = btProblem;
            else if (state == RemoteConnection.State.READY) text = "Conectado por Bluetooth";
            else if (state == RemoteConnection.State.CONNECTING) text = "Conectando por Bluetooth…";
            else if (state == RemoteConnection.State.OFFLINE) {
                text = "El Chromecast no contesta por Bluetooth. Fijate que esté prendido, o tocá acá para vincularlo de nuevo.";
            } else if (btVisible) {
                color = RemoteRenderer.ACCENT;
                text = "En la tele: Configuración → Controles remotos y accesorios → Vincular control o accesorio. Elegí \""
                        + phoneName() + "\". ¿No aparece? Tocá acá.";
            } else text = "Falta vincular por Bluetooth. Tocá acá.";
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
        status.setText(text);
        status.setTextColor(color);
        remote.renderer.led = color;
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
                + "\nModo: " + (t != null && t.bluetooth ? "Bluetooth" + (t.btAddress.isEmpty() ? ", sin vincular" : "")
                        + (btProblem == null ? "" : ", " + btProblem) : "WiFi")
                + "\n\n" + Diag.dump();
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text), "Enviar diagnóstico"));
    }

    private void onStatusTapped() {
        Tv t = store.current();
        if (t == null) showAdd();
        else if (t.bluetooth) {
            if (btProblem != null) {
                btAsked = false;
                connect();
            } else if (btVisible) showBtPick(t);
            else if (state != RemoteConnection.State.READY) showBtSetup(t);
        } else if (state == RemoteConnection.State.NEEDS_PAIRING) startPairing(t);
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
        if (t.bluetooth) {
            openBluetooth(t);
            // Hasta que quede vinculada, el WiFi sigue andando para poder moverse por los menús de la tele.
            if (!t.btAddress.isEmpty()) return;
        }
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
                        if (!visible || conn != null || store.current() != t
                                || (t.bluetooth && !t.btAddress.isEmpty())) return;
                        conn = new RemoteConnection(id, t.host, RemoteConnection.PORT, MainActivity.this);
                        conn.start();
                    }
                });
            }
        });
    }

    private void disconnect() {
        if (conn != null) conn.close();
        conn = null;
        closeBluetooth();
        btProblem = null;
        btVisible = false;
    }

    @Override public void onState(final RemoteConnection c, final RemoteConnection.State s) {
        main.post(new Runnable() {
            @Override public void run() {
                if (c != conn || store.current().bluetooth) return;
                // Entre reintentos no parpadea: sigue diciendo que no lo encuentra hasta que conecte.
                if (s == RemoteConnection.State.CONNECTING && state == RemoteConnection.State.OFFLINE) return;
                state = s;
                if (s == RemoteConnection.State.OFFLINE) discovery.start(); // capaz cambió la IP
                else if (s == RemoteConnection.State.READY && foundAdapter == null) discovery.stop();
                showState();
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
            case RemoteRenderer.POWER: return KeyEvent.KEYCODE_POWER;
            default: return 0;
        }
    }

    private void send(int keyCode, int direction) {
        if (bt != null && bt.ready()) bt.key(keyCode, direction);
        else if (conn != null) conn.key(keyCode, direction);
    }

    @Override public void onTap(int key) {
        if (key != RemoteRenderer.YOUTUBE) send(code(key), RemoteConnection.SHORT);
        else if (conn != null) conn.openApp("vnd.youtube://");
    }

    @Override public void onHoldStart(int key) {
        send(code(key), RemoteConnection.START_LONG);
    }

    @Override public void onHoldEnd(int key) {
        send(code(key), RemoteConnection.END_LONG);
    }

    // ---------- bluetooth ----------

    private void switchMode() {
        Tv t = store.current();
        if (t == null) return;
        t.bluetooth = !t.bluetooth;
        store.save();
        btAsked = false;
        connect();
        if (t.bluetooth && t.btAddress.isEmpty() && bt != null) showBtSetup(t);
    }

    private boolean btAllowed() {
        return Build.VERSION.SDK_INT < 31
                || (checkSelfPermission(BT_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(BT_ADVERTISE) == PackageManager.PERMISSION_GRANTED);
    }

    private String phoneName() {
        try {
            String n = BluetoothAdapter.getDefaultAdapter().getName();
            return n == null ? Build.MODEL : n;
        } catch (RuntimeException e) {
            return Build.MODEL;
        }
    }

    private void openBluetooth(Tv t) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        boolean ask = !btAsked;
        btAsked = true;
        if (a == null || Build.VERSION.SDK_INT < 28) {
            btProblem = "Este teléfono no puede hacer de control Bluetooth. Usá el WiFi.";
        } else if (!btAllowed()) {
            btProblem = "Falta el permiso \"Dispositivos cercanos\". Tocá acá, o dalo en los ajustes del teléfono.";
            if (ask) requestPermissions(new String[]{BT_CONNECT, BT_ADVERTISE}, ASK_BT);
        } else if (!a.isEnabled()) {
            btProblem = "El Bluetooth del teléfono está apagado. Tocá acá para prenderlo.";
            if (ask) startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ENABLE_BT);
        } else {
            bt = new BtRemote(this, t.btAddress, this);
            try {
                startService(new Intent(this, BtService.class));
            } catch (RuntimeException e) {
                Diag.add("bluetooth: sin servicio"); // anda igual mientras nada tape la app
            }
            bt.start();
            return;
        }
        state = RemoteConnection.State.OFFLINE;
        showState();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == ASK_BT && r.length > 0) reopenBluetooth();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request == ENABLE_BT && result == RESULT_OK) {
            reopenBluetooth();
        } else if (request == VISIBLE_BT) {
            btVisible = result != RESULT_CANCELED && bt != null;
            showState();
        }
    }

    private void closeBluetooth() {
        if (bt == null) return;
        bt.close();
        bt = null;
        stopService(new Intent(this, BtService.class));
    }

    private void reopenBluetooth() {
        Tv t = store.current();
        if (t == null || !t.bluetooth || !visible) return;
        connect();
        if (bt != null && t.btAddress.isEmpty()) showBtSetup(t);
    }

    @Override public void onBtState(BtRemote b, RemoteConnection.State s) {
        // bt todavía no está asignado cuando avisa el estado inicial, desde start()
        Tv t = store.current();
        if ((bt != null && b != bt) || t == null) return;
        state = s;
        if (s == RemoteConnection.State.READY) {
            btVisible = false;
            if (!t.btAddress.equals(b.target())) {
                t.btAddress = b.target();
                store.save();
            }
            if (conn != null) conn.close();
            conn = null;
        }
        showState();
    }

    @Override public void onBtNewHost(BtRemote b, String address, String name) {
        if (b != bt) return;
        for (Tv o : store.tvs) if (o != store.current() && o.btAddress.equals(address)) return; // es la otra tele
        toast("Vinculada con " + name);
        b.setTarget(address, false);
    }

    @Override public void onBtUnavailable(BtRemote b) {
        if (bt != null && b != bt) return;
        closeBluetooth();
        btVisible = false;
        btProblem = "No pude activar el control Bluetooth. Puede que el teléfono no lo permita, o que otra app lo esté usando."
                + " Tocá acá para reintentar.";
        state = RemoteConnection.State.OFFLINE;
        showState();
    }

    private void showBtSetup(final Tv t) {
        dialog("Vincular por Bluetooth")
                .setMessage("1. Tocá \"Hacer visible\" y aceptá.\n\n"
                        + "2. En la tele andá a Configuración → Controles remotos y accesorios → Vincular control o accesorio.\n\n"
                        + "3. Elegí \"" + phoneName() + "\" y aceptá el código en la tele y en el teléfono.\n\n"
                        + "Hacelo con esta pantalla abierta.")
                .setPositiveButton("Hacer visible", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180), VISIBLE_BT);
                    }
                })
                .setNeutralButton("Otra forma", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        showBtPick(t);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Si la tele no ve el teléfono: vincular desde este lado o elegir un aparato ya vinculado. */
    private void showBtPick(Tv t) {
        if (bt == null) return;
        final List<String> addresses = new ArrayList<String>();
        final List<String> names = new ArrayList<String>();
        String announced = t.id.toUpperCase(Locale.ROOT); // el Chromecast anuncia por WiFi su dirección Bluetooth
        if (BluetoothAdapter.checkBluetoothAddress(announced)) {
            addresses.add(announced);
            names.add("Vincular desde el teléfono con este Chromecast");
        }
        try {
            for (BluetoothDevice d : BluetoothAdapter.getDefaultAdapter().getBondedDevices()) {
                if (d.getAddress().equals(announced)) continue;
                addresses.add(d.getAddress());
                names.add(d.getName() + " (ya vinculado al teléfono)");
            }
        } catch (SecurityException e) {
            return;
        }
        dialog(names.isEmpty() ? "Primero vinculá la tele desde los ajustes de Bluetooth" : "¿Cuál es la tele?")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        if (bt != null) bt.setTarget(addresses.get(i), true);
                    }
                })
                .setNeutralButton("Ajustes de Bluetooth", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface x, int i) {
                        keepBt = true;
                        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
}
