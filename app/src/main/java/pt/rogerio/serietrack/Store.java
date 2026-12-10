package pt.rogerio.serietrack;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/** Armazenamento local (ficheiro JSON): séries, filmes, listas e sincronização. */
public final class Store {

    // =====================================================================
    // modelos
    // =====================================================================

    public static final class Episode {
        public long id;
        public int season;
        public int number;
        public String name = "";
        public String airdate = "";
        public long airstamp; // epoch ms, 0 = desconhecido
        public int runtime;
        public String summary = "";

        public boolean aired(long now) { return airstamp > 0 && airstamp <= now; }
        public String code() { return String.format(Locale.ROOT, "T%02dE%02d", season, number); }
    }

    public static final class Show {
        public long id;
        public String name = "";
        public String image = "";
        public String status = "";
        public String network = "";
        public String summary = "";
        public String premiered = "";
        public String genres = "";
        public String url = "";
        public double rating;
        public long addedAt;
        public long modifiedAt;
        public long lastSync;
        public boolean notify = true;
        public List<Episode> episodes = new ArrayList<Episode>();
        public Set<Long> watched = new HashSet<Long>();
        public Set<Long> notified = new HashSet<Long>();

        public int airedCount(long now) {
            int c = 0;
            for (Episode e : episodes) if (e.aired(now)) c++;
            return c;
        }
        public int watchedAiredCount(long now) {
            int c = 0;
            for (Episode e : episodes) if (e.aired(now) && watched.contains(e.id)) c++;
            return c;
        }
        public Episode nextToWatch(long now) {
            for (Episode e : episodes) if (e.aired(now) && !watched.contains(e.id)) return e;
            return null;
        }
        public Episode nextAiring(long now) {
            for (Episode e : episodes) if (e.airstamp > now) return e;
            return null;
        }
        public boolean ended() { return "Ended".equalsIgnoreCase(status); }
        public List<Integer> seasons() {
            List<Integer> l = new ArrayList<Integer>();
            for (Episode e : episodes) if (!l.contains(e.season)) l.add(e.season);
            return l;
        }
        public String key() { return "s:" + id; }
    }

    public static final class Movie {
        public long id; // iTunes trackId
        public String title = "";
        public String year = "";
        public String image = "";
        public String genre = "";
        public String director = "";
        public String advisory = "";
        public String summary = "";
        public String url = "";
        public int runtime; // minutos
        public long release; // epoch ms
        public boolean watched;
        public long watchedAt;
        public long addedAt;
        public long modifiedAt;
        public boolean notified;

        public String key() { return "m:" + id; }
        public String duration() {
            if (runtime <= 0) return "";
            int h = runtime / 60, m = runtime % 60;
            return h > 0 ? h + " h " + (m > 0 ? m + " min" : "") : m + " min";
        }
    }

    public static final class Playlist {
        public String id;
        public String name = "";
        public List<String> items = new ArrayList<String>();
        public long createdAt;
        public long modifiedAt;
    }

    // =====================================================================
    // estado
    // =====================================================================

    private static Store instance;
    private final File file;
    private final LinkedHashMap<Long, Show> shows = new LinkedHashMap<Long, Show>();
    private final LinkedHashMap<Long, Movie> movies = new LinkedHashMap<Long, Movie>();
    private final LinkedHashMap<String, Playlist> playlists = new LinkedHashMap<String, Playlist>();
    private final Map<String, Long> deleted = new HashMap<String, Long>();
    public boolean notificationsEnabled = true;
    public String userName = "";

    /** Chamado após cada alteração feita pelo utilizador (usado para sincronizar). */
    public static Runnable onChange;

    // gravação em segundo plano: a interface nunca espera pelo disco
    /** Espera antes de gravar, para juntar alterações seguidas numa só gravação. */
    private static final long WRITE_DELAY_MS = 400;
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "SerieTrack-gravacao");
            t.setDaemon(true);
            return t;
        }
    });
    /** Uma gravação de cada vez, pela ordem em que os dados foram copiados. */
    private final Object writeLock = new Object();
    private ScheduledFuture<?> pendingWrite; // protegido pelo lock do Store
    private boolean dirty;                   // protegido pelo lock do Store
    private final Runnable writeTask = new Runnable() {
        @Override public void run() { writeNow(); }
    };

    private Store(Context ctx) {
        file = new File(ctx.getFilesDir(), "serietrack.json");
        load();
        final Context app = ctx.getApplicationContext();
        onChange = new Runnable() {
            @Override public void run() { SyncManager.requestPush(app); }
        };
    }

    /** Devolve os dados, lendo-os do disco na primeira chamada (usar fora da thread principal se isLoaded() for false). */
    public static synchronized Store get(Context ctx) {
        if (instance == null) instance = new Store(ctx.getApplicationContext());
        return instance;
    }

    /** true se os dados já estão em memória (get() devolve logo, sem ler o disco). */
    public static synchronized boolean isLoaded() { return instance != null; }

    // =====================================================================
    // persistência local
    // =====================================================================

    private synchronized void load() {
        if (!file.exists()) return;
        try {
            FileInputStream in = new FileInputStream(file);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(bo.toString("UTF-8"));
            notificationsEnabled = root.optBoolean("notifications", true);
            userName = root.optString("userName", "");
            JSONArray arr = root.optJSONArray("shows");
            if (arr != null) for (int i = 0; i < arr.length(); i++) {
                Show s = showFromJson(arr.getJSONObject(i), true);
                shows.put(s.id, s);
            }
            JSONArray ms = root.optJSONArray("movies");
            if (ms != null) for (int i = 0; i < ms.length(); i++) {
                Movie m = movieFromJson(ms.getJSONObject(i));
                movies.put(m.id, m);
            }
            JSONArray ps = root.optJSONArray("playlists");
            if (ps != null) for (int i = 0; i < ps.length(); i++) {
                Playlist p = playlistFromJson(ps.getJSONObject(i));
                playlists.put(p.id, p);
            }
            JSONObject del = root.optJSONObject("deleted");
            if (del != null) {
                Iterator<String> it = del.keys();
                while (it.hasNext()) { String k = it.next(); deleted.put(k, del.getLong(k)); }
            }
        } catch (Exception ignored) {
        }
    }

    /** Guarda localmente (em segundo plano) e sinaliza alteração (para sincronização). */
    public synchronized void save() {
        saveQuiet();
        Runnable r = onChange;
        if (r != null) r.run();
    }

    /**
     * Guarda localmente sem sinalizar alteração. A gravação é feita numa thread própria, pouco
     * depois da última alteração: várias alterações seguidas dão uma só gravação e quem chama
     * (normalmente a thread principal) não espera pelo disco.
     */
    public synchronized void saveQuiet() {
        dirty = true;
        scheduleWrite(WRITE_DELAY_MS);
    }

    /** Antecipa a gravação pendente, sem esperar por ela (ex.: quando a app deixa de estar visível). */
    public synchronized void flushAsync() {
        if (dirty) scheduleWrite(0);
    }

    /**
     * Grava já, na thread atual, e só termina com os dados no disco. Usar apenas fora da thread
     * principal e sem o lock do Store (ex.: no fim da verificação periódica, antes de o Android
     * poder terminar o processo).
     */
    public void flush() {
        synchronized (this) {
            dirty = true;
            if (pendingWrite != null) {
                pendingWrite.cancel(false);
                pendingWrite = null;
            }
        }
        writeNow();
    }

    /** Chamado com o lock do Store. */
    private void scheduleWrite(long delayMs) {
        if (pendingWrite != null) pendingWrite.cancel(false);
        pendingWrite = writer.schedule(writeTask, delayMs, TimeUnit.MILLISECONDS);
    }

    /**
     * Copia os dados com o lock do Store (rápido) e escreve o ficheiro já sem ele, para que a
     * thread principal não fique à espera do disco. Se a cópia falhar, não grava nada (nunca
     * substitui o ficheiro por um incompleto) e volta a tentar na gravação seguinte.
     */
    private void writeNow() {
        synchronized (writeLock) {
            JSONObject snapshot = new JSONObject();
            synchronized (this) {
                if (!dirty) return;
                try {
                    fillJson(snapshot, true);
                } catch (Exception e) {
                    return;
                }
                dirty = false;
            }
            try {
                byte[] data = snapshot.toString().getBytes("UTF-8");
                File tmp = new File(file.getPath() + ".tmp");
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    out.write(data);
                    out.getFD().sync();
                } finally {
                    out.close();
                }
                if (!tmp.renameTo(file)) {
                    file.delete();
                    tmp.renameTo(file);
                }
            } catch (Exception e) {
                synchronized (this) { dirty = true; }
            }
        }
    }

    /** full=true inclui episódios em cache (local); false = formato compacto para sincronização. */
    public synchronized JSONObject toJson(boolean full) {
        JSONObject root = new JSONObject();
        try {
            fillJson(root, full);
        } catch (Exception ignored) {
        }
        return root;
    }

    /** Preenche root com os dados; lança exceção se algum registo não puder ser convertido. */
    private synchronized void fillJson(JSONObject root, boolean full) throws Exception {
        root.put("app", "SerieTrack");
        root.put("version", 2);
        root.put("updatedAt", System.currentTimeMillis());
        if (full) {
            root.put("notifications", notificationsEnabled);
            root.put("userName", userName);
        }
        JSONArray arr = new JSONArray();
        for (Show s : shows.values()) arr.put(showToJson(s, full));
        root.put("shows", arr);
        JSONArray ms = new JSONArray();
        for (Movie m : movies.values()) ms.put(movieToJson(m));
        root.put("movies", ms);
        JSONArray ps = new JSONArray();
        for (Playlist p : playlists.values()) ps.put(playlistToJson(p));
        root.put("playlists", ps);
        JSONObject del = new JSONObject();
        for (Map.Entry<String, Long> e : deleted.entrySet()) del.put(e.getKey(), e.getValue().longValue());
        root.put("deleted", del);
    }

    private static JSONObject showToJson(Show s, boolean full) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", s.id);
        o.put("name", s.name);
        o.put("image", s.image);
        o.put("status", s.status);
        o.put("network", s.network);
        o.put("addedAt", s.addedAt);
        o.put("modifiedAt", s.modifiedAt);
        o.put("notify", s.notify);
        o.put("watched", toArr(s.watched));
        if (full) {
            o.put("summary", s.summary);
            o.put("premiered", s.premiered);
            o.put("genres", s.genres);
            o.put("url", s.url);
            o.put("rating", s.rating);
            o.put("lastSync", s.lastSync);
            o.put("notified", toArr(s.notified));
            JSONArray eps = new JSONArray();
            for (Episode e : s.episodes) {
                JSONObject eo = new JSONObject();
                eo.put("id", e.id);
                eo.put("s", e.season);
                eo.put("n", e.number);
                eo.put("name", e.name);
                eo.put("d", e.airdate);
                eo.put("t", e.airstamp);
                eo.put("r", e.runtime);
                eo.put("sum", e.summary);
                eps.put(eo);
            }
            o.put("episodes", eps);
        }
        return o;
    }

    private static Show showFromJson(JSONObject o, boolean full) throws Exception {
        Show s = new Show();
        s.id = o.getLong("id");
        s.name = o.optString("name");
        s.image = o.optString("image");
        s.status = o.optString("status");
        s.network = o.optString("network");
        s.summary = o.optString("summary");
        s.premiered = o.optString("premiered");
        s.genres = o.optString("genres");
        s.url = o.optString("url");
        s.rating = o.optDouble("rating", 0);
        s.addedAt = o.optLong("addedAt");
        s.modifiedAt = o.optLong("modifiedAt", s.addedAt);
        s.lastSync = o.optLong("lastSync");
        s.notify = o.optBoolean("notify", true);
        JSONArray eps = o.optJSONArray("episodes");
        if (full && eps != null) {
            for (int j = 0; j < eps.length(); j++) {
                JSONObject eo = eps.getJSONObject(j);
                Episode e = new Episode();
                e.id = eo.getLong("id");
                e.season = eo.optInt("s");
                e.number = eo.optInt("n");
                e.name = eo.optString("name");
                e.airdate = eo.optString("d");
                e.airstamp = eo.optLong("t");
                e.runtime = eo.optInt("r");
                e.summary = eo.optString("sum");
                s.episodes.add(e);
            }
        }
        JSONArray w = o.optJSONArray("watched");
        if (w != null) for (int j = 0; j < w.length(); j++) s.watched.add(w.getLong(j));
        JSONArray nt = o.optJSONArray("notified");
        if (nt != null) for (int j = 0; j < nt.length(); j++) s.notified.add(nt.getLong(j));
        return s;
    }

    static JSONObject movieToJson(Movie m) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", m.id);
        o.put("title", m.title);
        o.put("year", m.year);
        o.put("image", m.image);
        o.put("genre", m.genre);
        o.put("director", m.director);
        o.put("advisory", m.advisory);
        o.put("summary", m.summary);
        o.put("url", m.url);
        o.put("runtime", m.runtime);
        o.put("release", m.release);
        o.put("watched", m.watched);
        o.put("watchedAt", m.watchedAt);
        o.put("addedAt", m.addedAt);
        o.put("modifiedAt", m.modifiedAt);
        o.put("notified", m.notified);
        return o;
    }

    static Movie movieFromJson(JSONObject o) throws Exception {
        Movie m = new Movie();
        m.id = o.getLong("id");
        m.title = o.optString("title");
        m.year = o.optString("year");
        m.image = o.optString("image");
        m.genre = o.optString("genre");
        m.director = o.optString("director");
        m.advisory = o.optString("advisory");
        m.summary = o.optString("summary");
        m.url = o.optString("url");
        m.runtime = o.optInt("runtime");
        m.release = o.optLong("release");
        m.watched = o.optBoolean("watched");
        m.watchedAt = o.optLong("watchedAt");
        m.addedAt = o.optLong("addedAt");
        m.modifiedAt = o.optLong("modifiedAt", m.addedAt);
        m.notified = o.optBoolean("notified");
        return m;
    }

    private static JSONObject playlistToJson(Playlist p) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", p.id);
        o.put("name", p.name);
        JSONArray a = new JSONArray();
        for (String k : p.items) a.put(k);
        o.put("items", a);
        o.put("createdAt", p.createdAt);
        o.put("modifiedAt", p.modifiedAt);
        return o;
    }

    private static Playlist playlistFromJson(JSONObject o) throws Exception {
        Playlist p = new Playlist();
        p.id = o.getString("id");
        p.name = o.optString("name");
        JSONArray a = o.optJSONArray("items");
        if (a != null) for (int i = 0; i < a.length(); i++) p.items.add(a.getString(i));
        p.createdAt = o.optLong("createdAt");
        p.modifiedAt = o.optLong("modifiedAt", p.createdAt);
        return p;
    }

    private static JSONArray toArr(Set<Long> set) {
        JSONArray a = new JSONArray();
        for (Long l : set) a.put(l.longValue());
        return a;
    }

    // =====================================================================
    // sincronização (fusão com cópia remota)
    // =====================================================================

    /** IDs de séries remotas que ainda não existem localmente (para obter da API antes da fusão). */
    public synchronized List<Long> missingRemoteShows(JSONObject remote) {
        List<Long> ids = new ArrayList<Long>();
        JSONArray arr = remote.optJSONArray("shows");
        if (arr == null) return ids;
        Map<String, Long> del = mergedDeleted(remote);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long id = o.optLong("id");
            Long t = del.get("s:" + id);
            if (!shows.containsKey(id) && (t == null || t < o.optLong("modifiedAt"))) ids.add(id);
        }
        return ids;
    }

    private Map<String, Long> mergedDeleted(JSONObject remote) {
        Map<String, Long> m = new HashMap<String, Long>(deleted);
        JSONObject rd = remote.optJSONObject("deleted");
        if (rd != null) {
            Iterator<String> it = rd.keys();
            while (it.hasNext()) {
                String k = it.next();
                long v = rd.optLong(k);
                Long cur = m.get(k);
                if (cur == null || v > cur) m.put(k, v);
            }
        }
        return m;
    }

    /** Funde a cópia remota com a local (o registo mais recente prevalece). Devolve true se houve alterações. */
    public synchronized boolean mergeRemote(JSONObject remote, Map<Long, Show> fetched) throws Exception {
        boolean changed = false;
        long now = System.currentTimeMillis();
        Map<String, Long> del = mergedDeleted(remote);
        if (!del.equals(deleted)) { deleted.clear(); deleted.putAll(del); changed = true; }

        // séries
        JSONArray arr = remote.optJSONArray("shows");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            Show r = showFromJson(arr.getJSONObject(i), false);
            Long t = deleted.get(r.key());
            if (t != null && t >= r.modifiedAt) continue;
            Show l = shows.get(r.id);
            if (l == null) {
                Show base = fetched != null ? fetched.get(r.id) : null;
                if (base == null) base = r;
                base.addedAt = r.addedAt;
                base.modifiedAt = r.modifiedAt;
                base.notify = r.notify;
                base.watched = r.watched;
                base.lastSync = base == r ? 0 : now;
                for (Episode e : base.episodes) if (e.aired(now)) base.notified.add(e.id);
                shows.put(base.id, base);
                changed = true;
            } else if (r.modifiedAt > l.modifiedAt) {
                l.watched = r.watched;
                l.notify = r.notify;
                l.modifiedAt = r.modifiedAt;
                changed = true;
            }
        }
        for (Iterator<Show> it = shows.values().iterator(); it.hasNext(); ) {
            Show s = it.next();
            Long t = deleted.get(s.key());
            if (t != null && t >= s.modifiedAt) { it.remove(); changed = true; }
        }

        // filmes
        JSONArray ms = remote.optJSONArray("movies");
        if (ms != null) for (int i = 0; i < ms.length(); i++) {
            Movie r = movieFromJson(ms.getJSONObject(i));
            Long t = deleted.get(r.key());
            if (t != null && t >= r.modifiedAt) continue;
            Movie l = movies.get(r.id);
            if (l == null || r.modifiedAt > l.modifiedAt) {
                if (l == null) r.notified = r.release > 0 && r.release <= now;
                else r.notified = l.notified;
                movies.put(r.id, r);
                changed = true;
            }
        }
        for (Iterator<Movie> it = movies.values().iterator(); it.hasNext(); ) {
            Movie m = it.next();
            Long t = deleted.get(m.key());
            if (t != null && t >= m.modifiedAt) { it.remove(); changed = true; }
        }

        // listas
        JSONArray ps = remote.optJSONArray("playlists");
        if (ps != null) for (int i = 0; i < ps.length(); i++) {
            Playlist r = playlistFromJson(ps.getJSONObject(i));
            Long t = deleted.get("p:" + r.id);
            if (t != null && t >= r.modifiedAt) continue;
            Playlist l = playlists.get(r.id);
            if (l == null || r.modifiedAt > l.modifiedAt) {
                playlists.put(r.id, r);
                changed = true;
            }
        }
        for (Iterator<Playlist> it = playlists.values().iterator(); it.hasNext(); ) {
            Playlist p = it.next();
            Long t = deleted.get("p:" + p.id);
            if (t != null && t >= p.modifiedAt) { it.remove(); changed = true; }
        }
        if (changed) saveQuiet();
        return changed;
    }

    // =====================================================================
    // séries
    // =====================================================================

    public synchronized boolean isFavorite(long id) { return shows.containsKey(id); }
    public synchronized Show getShow(long id) { return shows.get(id); }
    public synchronized List<Show> allShows() { return new ArrayList<Show>(shows.values()); }

    public synchronized List<Show> sortedShows() {
        final long now = System.currentTimeMillis();
        List<Show> list = new ArrayList<Show>(shows.values());
        Collections.sort(list, new Comparator<Show>() {
            @Override public int compare(Show a, Show b) {
                int ra = rank(a, now), rb = rank(b, now);
                if (ra != rb) return ra - rb;
                if (ra == 0 && a.modifiedAt != b.modifiedAt) return a.modifiedAt > b.modifiedAt ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return list;
    }

    /** 0 = por ver, 1 = a aguardar, 2 = terminada e completa. */
    public static int rank(Show s, long now) {
        if (s.nextToWatch(now) != null) return 0;
        if (!s.ended()) return 1;
        return 2;
    }

    public synchronized void addShow(Show s) {
        long now = System.currentTimeMillis();
        s.addedAt = now;
        s.modifiedAt = now;
        for (Episode e : s.episodes) if (e.aired(now)) s.notified.add(e.id);
        shows.put(s.id, s);
        deleted.remove(s.key());
        save();
    }

    public synchronized void removeShow(long id) {
        Show s = shows.remove(id);
        if (s != null) deleted.put(s.key(), System.currentTimeMillis());
        for (Playlist p : playlists.values()) if (p.items.remove("s:" + id)) p.modifiedAt = System.currentTimeMillis();
        save();
    }

    private static void touch(Show s) { s.modifiedAt = System.currentTimeMillis(); }

    public synchronized void setNotify(Show s, boolean n) { s.notify = n; touch(s); save(); }

    public synchronized void setWatched(Show s, Episode e, boolean w) {
        if (w) s.watched.add(e.id); else s.watched.remove(e.id);
        touch(s);
        save();
    }

    public synchronized void setSeasonWatched(Show s, int season, boolean w) {
        long now = System.currentTimeMillis();
        for (Episode e : s.episodes) {
            if (e.season != season) continue;
            if (w) { if (e.aired(now)) s.watched.add(e.id); }
            else s.watched.remove(e.id);
        }
        touch(s);
        save();
    }

    /** Define de uma vez quais as temporadas vistas (as restantes ficam por ver). */
    public synchronized void setSeasonsWatched(Show s, Set<Integer> seen) {
        long now = System.currentTimeMillis();
        for (Episode e : s.episodes) {
            if (seen.contains(e.season)) { if (e.aired(now)) s.watched.add(e.id); }
            else s.watched.remove(e.id);
        }
        touch(s);
        save();
    }

    public synchronized boolean seasonComplete(Show s, int season) {
        long now = System.currentTimeMillis();
        int aired = 0;
        for (Episode e : s.episodes) {
            if (e.season != season || !e.aired(now)) continue;
            aired++;
            if (!s.watched.contains(e.id)) return false;
        }
        return aired > 0;
    }

    public synchronized void watchUpTo(Show s, Episode target) {
        for (Episode e : s.episodes) {
            s.watched.add(e.id);
            if (e.id == target.id) break;
        }
        touch(s);
        save();
    }

    public synchronized void markAllWatched(Show s) {
        long now = System.currentTimeMillis();
        for (Episode e : s.episodes) if (e.aired(now)) s.watched.add(e.id);
        touch(s);
        save();
    }

    public synchronized void clearWatched(Show s) {
        s.watched.clear();
        touch(s);
        save();
    }

    /**
     * Junta os episódios vistos de uma cópia de segurança (formato 1.0). Feito com o lock do
     * Store, porque a importação corre em segundo plano. Gravar depois com save().
     */
    public synchronized void addWatchedFromBackup(Show s, JSONArray ids) throws Exception {
        if (ids != null) for (int j = 0; j < ids.length(); j++) s.watched.add(ids.getLong(j));
        touch(s);
    }

    /** Atualiza dados da série (API). Devolve episódios emitidos desde a última verificação. */
    public synchronized List<Episode> merge(Show fresh) {
        List<Episode> newly = new ArrayList<Episode>();
        Show s = shows.get(fresh.id);
        if (s == null) return newly;
        long now = System.currentTimeMillis();
        boolean firstLoad = s.episodes.isEmpty();
        s.name = fresh.name;
        s.image = fresh.image;
        s.status = fresh.status;
        s.network = fresh.network;
        s.summary = fresh.summary;
        s.premiered = fresh.premiered;
        s.genres = fresh.genres;
        s.url = fresh.url;
        s.rating = fresh.rating;
        s.episodes = fresh.episodes;
        s.lastSync = now;
        for (Episode e : s.episodes) {
            if (e.aired(now) && !s.notified.contains(e.id)) {
                s.notified.add(e.id);
                if (!firstLoad && !s.watched.contains(e.id)) newly.add(e);
            }
        }
        return newly;
    }

    // =====================================================================
    // filmes
    // =====================================================================

    public synchronized boolean hasMovie(long id) { return movies.containsKey(id); }
    public synchronized Movie getMovie(long id) { return movies.get(id); }
    public synchronized List<Movie> allMovies() { return new ArrayList<Movie>(movies.values()); }

    public synchronized void addMovie(Movie m) {
        long now = System.currentTimeMillis();
        m.addedAt = now;
        m.modifiedAt = now;
        m.notified = m.release > 0 && m.release <= now;
        movies.put(m.id, m);
        deleted.remove(m.key());
        save();
    }

    public synchronized void removeMovie(long id) {
        Movie m = movies.remove(id);
        if (m != null) deleted.put(m.key(), System.currentTimeMillis());
        for (Playlist p : playlists.values()) if (p.items.remove("m:" + id)) p.modifiedAt = System.currentTimeMillis();
        save();
    }

    public synchronized void setMovieWatched(Movie m, boolean w) {
        m.watched = w;
        m.watchedAt = w ? System.currentTimeMillis() : 0;
        m.modifiedAt = System.currentTimeMillis();
        save();
    }

    /** Filmes cuja estreia já ocorreu e ainda não foram notificados. */
    public synchronized List<Movie> releasedMovies() {
        List<Movie> out = new ArrayList<Movie>();
        long now = System.currentTimeMillis();
        for (Movie m : movies.values()) {
            if (!m.notified && m.release > 0 && m.release <= now) {
                m.notified = true;
                if (!m.watched) out.add(m);
            }
        }
        return out;
    }

    // =====================================================================
    // listas
    // =====================================================================

    public synchronized List<Playlist> allPlaylists() {
        List<Playlist> l = new ArrayList<Playlist>(playlists.values());
        Collections.sort(l, new Comparator<Playlist>() {
            @Override public int compare(Playlist a, Playlist b) { return a.name.compareToIgnoreCase(b.name); }
        });
        return l;
    }
    public synchronized Playlist getPlaylist(String id) { return playlists.get(id); }

    public synchronized Playlist createPlaylist(String name) {
        Playlist p = new Playlist();
        p.id = UUID.randomUUID().toString();
        p.name = name;
        p.createdAt = p.modifiedAt = System.currentTimeMillis();
        playlists.put(p.id, p);
        save();
        return p;
    }

    public synchronized void renamePlaylist(Playlist p, String name) {
        p.name = name;
        p.modifiedAt = System.currentTimeMillis();
        save();
    }

    public synchronized void deletePlaylist(Playlist p) {
        playlists.remove(p.id);
        deleted.put("p:" + p.id, System.currentTimeMillis());
        save();
    }

    public synchronized void setInPlaylist(Playlist p, String key, boolean in) {
        boolean has = p.items.contains(key);
        if (in && !has) p.items.add(0, key);
        else if (!in && has) p.items.remove(key);
        else return;
        p.modifiedAt = System.currentTimeMillis();
        save();
    }

    // =====================================================================
    // consultas compostas
    // =====================================================================

    public static final class Upcoming {
        public Show show;
        public Episode ep;
        public Movie movie;
        public long when() { return movie != null ? movie.release : ep.airstamp; }
    }

    public synchronized List<Upcoming> upcoming(long from, long to) {
        List<Upcoming> list = new ArrayList<Upcoming>();
        for (Show s : shows.values()) {
            for (Episode e : s.episodes) {
                if (e.airstamp >= from && e.airstamp < to) {
                    Upcoming u = new Upcoming();
                    u.show = s;
                    u.ep = e;
                    list.add(u);
                }
            }
        }
        for (Movie m : movies.values()) {
            if (m.release >= from && m.release < to) {
                Upcoming u = new Upcoming();
                u.movie = m;
                list.add(u);
            }
        }
        Collections.sort(list, new Comparator<Upcoming>() {
            @Override public int compare(Upcoming a, Upcoming b) { return Long.compare(a.when(), b.when()); }
        });
        return list;
    }

    /** stats: [séries, filmes, episódios vistos, minutos totais, filmes vistos] */
    public synchronized int[] stats() {
        int eps = 0, minutes = 0, mv = 0;
        for (Show s : shows.values()) {
            for (Episode e : s.episodes) {
                if (s.watched.contains(e.id)) {
                    eps++;
                    minutes += Math.max(e.runtime, 0);
                }
            }
        }
        for (Movie m : movies.values()) if (m.watched) { mv++; minutes += Math.max(m.runtime, 0); }
        return new int[]{shows.size(), movies.size(), eps, minutes, mv};
    }

    public synchronized boolean isEmpty() { return shows.isEmpty() && movies.isEmpty(); }

    // =====================================================================
    // formatação
    // =====================================================================

    public static final Locale PT = new Locale("pt", "PT");

    public static String fmtDate(long ms) { return new SimpleDateFormat("EEE, d MMM yyyy", PT).format(new Date(ms)); }
    public static String fmtShortDate(long ms) { return new SimpleDateFormat("dd/MM/yyyy", PT).format(new Date(ms)); }
    public static String fmtDateTime(long ms) { return new SimpleDateFormat("EEE, d MMM · HH:mm", PT).format(new Date(ms)); }
    public static String fmtTime(long ms) { return new SimpleDateFormat("HH:mm", PT).format(new Date(ms)); }
    public static String fmtDayHeader(long ms) { return new SimpleDateFormat("EEEE, d 'de' MMMM", PT).format(new Date(ms)); }
    public static String fmtBadge(long ms) { return new SimpleDateFormat("EEE d MMM", PT).format(new Date(ms)); }

    public static String status(String s) {
        if ("Running".equals(s)) return "Em exibição";
        if ("Ended".equals(s)) return "Terminada";
        if ("To Be Determined".equals(s)) return "Por decidir";
        if ("In Development".equals(s)) return "Em desenvolvimento";
        return s;
    }

    public static String ago(long ms) {
        long d = (System.currentTimeMillis() - ms) / 1000;
        if (d < 60) return "agora mesmo";
        if (d < 3600) return "há " + (d / 60) + " min";
        if (d < 86400) return "há " + (d / 3600) + " h";
        return "em " + fmtShortDate(ms);
    }
}
