package pt.rogerio.serietrack;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Cliente da API pública e gratuita TVmaze (sem chave). */
public final class Api {
    private static final String BASE = "https://api.tvmaze.com";

    public static String get(String url) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "SerieTrack/1.0 (Android)");
            c.setRequestProperty("Accept", "application/json");
            try {
                int code = c.getResponseCode();
                if (code == 429) { // limite de pedidos: aguardar e repetir
                    Thread.sleep(1500L * (attempt + 1));
                    last = new Exception("HTTP 429");
                    continue;
                }
                if (code == 404) throw new Exception("Não encontrado");
                if (code >= 400) throw new Exception("HTTP " + code);
                InputStream in = c.getInputStream();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                return bo.toString("UTF-8");
            } finally {
                c.disconnect();
            }
        }
        throw last != null ? last : new Exception("Falha de rede");
    }

    public static List<Store.Show> search(String q) throws Exception {
        String json = get(BASE + "/search/shows?q=" + URLEncoder.encode(q, "UTF-8"));
        JSONArray arr = new JSONArray(json);
        List<Store.Show> out = new ArrayList<Store.Show>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i).optJSONObject("show");
            if (o != null) out.add(parseShow(o));
        }
        return out;
    }

    public static Store.Show show(long id) throws Exception {
        String json = get(BASE + "/shows/" + id + "?embed=episodes");
        JSONObject o = new JSONObject(json);
        Store.Show s = parseShow(o);
        JSONObject emb = o.optJSONObject("_embedded");
        if (emb != null) {
            JSONArray eps = emb.optJSONArray("episodes");
            if (eps != null) {
                for (int i = 0; i < eps.length(); i++) {
                    JSONObject e = eps.getJSONObject(i);
                    if (e.isNull("number")) continue; // especiais sem número
                    Store.Episode ep = new Store.Episode();
                    ep.id = e.getLong("id");
                    ep.season = e.optInt("season");
                    ep.number = e.optInt("number");
                    ep.name = str(e, "name");
                    ep.airdate = str(e, "airdate");
                    ep.airstamp = parseStamp(str(e, "airstamp"));
                    ep.runtime = e.isNull("runtime") ? 0 : e.optInt("runtime");
                    ep.summary = str(e, "summary");
                    s.episodes.add(ep);
                }
            }
        }
        return s;
    }

    // ------------------------------------------------------------------
    // Filmes: API pública do iTunes (sem chave), catálogo de Portugal
    // ------------------------------------------------------------------

    public static List<Store.Movie> searchMovies(String q) throws Exception {
        List<Store.Movie> out = searchMovies(q, "PT");
        if (out.isEmpty()) out = searchMovies(q, "US");
        return out;
    }

    private static List<Store.Movie> searchMovies(String q, String country) throws Exception {
        String json = get("https://itunes.apple.com/search?media=movie&entity=movie&limit=40&lang=pt_pt&country="
                + country + "&term=" + URLEncoder.encode(q, "UTF-8"));
        JSONArray arr = new JSONObject(json).optJSONArray("results");
        List<Store.Movie> out = new ArrayList<Store.Movie>();
        java.util.Set<Long> seen = new java.util.HashSet<Long>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (!o.has("trackId")) continue;
            Store.Movie m = parseMovie(o);
            if (seen.add(m.id)) out.add(m);
        }
        return out;
    }

    private static Store.Movie parseMovie(JSONObject o) throws Exception {
        Store.Movie m = new Store.Movie();
        m.id = o.getLong("trackId");
        m.title = str(o, "trackName");
        m.director = str(o, "artistName");
        m.genre = str(o, "primaryGenreName");
        m.advisory = str(o, "contentAdvisoryRating");
        m.summary = str(o, "longDescription");
        if (m.summary.isEmpty()) m.summary = str(o, "shortDescription");
        m.url = str(o, "trackViewUrl");
        long ms = o.optLong("trackTimeMillis", 0);
        m.runtime = (int) (ms / 60000);
        String rd = str(o, "releaseDate");
        if (rd.length() >= 4) m.year = rd.substring(0, 4);
        if (rd.length() >= 10) {
            try {
                m.release = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(rd.substring(0, 10)).getTime();
            } catch (Exception ignored) {
            }
        }
        String art = str(o, "artworkUrl100");
        if (!art.isEmpty()) m.image = art.replace("100x100bb", "400x600bb").replace("http://", "https://");
        return m;
    }

    private static Store.Show parseShow(JSONObject o) throws Exception {
        Store.Show s = new Store.Show();
        s.id = o.getLong("id");
        s.name = str(o, "name");
        JSONObject img = o.optJSONObject("image");
        if (img != null) {
            String m = str(img, "medium");
            if (m.isEmpty()) m = str(img, "original");
            s.image = m.replace("http://", "https://");
        }
        s.status = str(o, "status");
        JSONObject net = o.optJSONObject("network");
        JSONObject web = o.optJSONObject("webChannel");
        if (net != null) s.network = str(net, "name");
        else if (web != null) s.network = str(web, "name");
        s.summary = str(o, "summary");
        s.premiered = str(o, "premiered");
        s.url = str(o, "officialSite");
        if (s.url.isEmpty()) s.url = str(o, "url");
        JSONArray g = o.optJSONArray("genres");
        if (g != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < g.length(); i++) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(g.optString(i));
            }
            s.genres = sb.toString();
        }
        JSONObject r = o.optJSONObject("rating");
        if (r != null && !r.isNull("average")) s.rating = r.optDouble("average", 0);
        return s;
    }

    private static String str(JSONObject o, String k) {
        if (o == null || o.isNull(k)) return "";
        return o.optString(k, "");
    }

    static long parseStamp(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT).parse(s).getTime();
        } catch (Exception e) {
            return 0;
        }
    }
}
