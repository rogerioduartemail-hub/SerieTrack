package pt.rogerio.serietrack;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sincronização entre dispositivos através de um ficheiro guardado no Google Drive
 * da conta Google do utilizador (escolhido pelo seletor de ficheiros do Android).
 */
public final class SyncManager {
    private static final String PREFS = "sync";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Object lock = new Object();
    private static Runnable pending;
    public static Runnable onSynced; // chamado na thread principal após sincronizar

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Uri uri(Context c) {
        String s = prefs(c).getString("uri", null);
        return s == null ? null : Uri.parse(s);
    }

    public static boolean connected(Context c) { return uri(c) != null; }

    public static String fileName(Context c) {
        return prefs(c).getString("name", "SerieTrack_sync.json");
    }

    public static long lastSync(Context c) { return prefs(c).getLong("last", 0); }
    public static String lastError(Context c) { return prefs(c).getString("error", ""); }

    public static void connect(Context c, Uri uri) {
        String name = "SerieTrack_sync.json";
        try {
            Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cur != null) {
                if (cur.moveToFirst()) name = cur.getString(0);
                cur.close();
            }
        } catch (Exception ignored) {
        }
        prefs(c).edit().putString("uri", uri.toString()).putString("name", name).putString("error", "").apply();
    }

    public static void disconnect(Context c) {
        Uri u = uri(c);
        if (u != null) {
            try {
                c.getContentResolver().releasePersistableUriPermission(u,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
        }
        prefs(c).edit().clear().apply();
    }

    /** Agenda envio das alterações (agrupadas) alguns segundos depois. */
    public static void requestPush(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (!connected(c)) return;
        main.post(new Runnable() {
            @Override public void run() {
                if (pending != null) main.removeCallbacks(pending);
                pending = new Runnable() {
                    @Override public void run() {
                        pending = null;
                        new Thread(new Runnable() {
                            @Override public void run() { syncNow(c); }
                        }).start();
                    }
                };
                main.postDelayed(pending, 4000);
            }
        });
    }

    /**
     * Lê a cópia remota, funde com a local e grava o resultado no Drive.
     * Devolve null em caso de sucesso, ou a mensagem de erro.
     */
    public static String syncNow(Context ctx) {
        final Context c = ctx.getApplicationContext();
        Uri u = uri(c);
        if (u == null) return "Sincronização não configurada";
        synchronized (lock) {
            Store store = Store.get(c);
            String err = null;
            boolean changed = false;
            try {
                String text = read(c, u);
                if (text != null && text.trim().startsWith("{")) {
                    JSONObject remote = new JSONObject(text);
                    List<Long> missing = store.missingRemoteShows(remote);
                    Map<Long, Store.Show> fetched = new HashMap<Long, Store.Show>();
                    for (Long id : missing) {
                        try {
                            fetched.put(id, Api.show(id));
                            Thread.sleep(250);
                        } catch (Exception ignored) {
                        }
                    }
                    changed = store.mergeRemote(remote, fetched);
                }
                write(c, u, store.toJson(false).toString());
                prefs(c).edit().putLong("last", System.currentTimeMillis()).putString("error", "").apply();
            } catch (SecurityException se) {
                err = "Sem permissão para aceder ao ficheiro. Volte a ligar o Google Drive.";
            } catch (Exception e) {
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            if (err != null) prefs(c).edit().putString("error", err).apply();
            final boolean fChanged = changed;
            main.post(new Runnable() {
                @Override public void run() {
                    Runnable r = onSynced;
                    if (r != null && fChanged) r.run();
                }
            });
            return err;
        }
    }

    private static String read(Context c, Uri u) throws Exception {
        InputStream in = c.getContentResolver().openInputStream(u);
        if (in == null) return null;
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }

    private static void write(Context c, Uri u, String text) throws Exception {
        OutputStream out;
        try {
            out = c.getContentResolver().openOutputStream(u, "wt");
        } catch (Exception e) {
            out = c.getContentResolver().openOutputStream(u, "w");
        }
        if (out == null) throw new Exception("Não foi possível escrever no ficheiro");
        out.write(text.getBytes("UTF-8"));
        out.flush();
        out.close();
    }
}
