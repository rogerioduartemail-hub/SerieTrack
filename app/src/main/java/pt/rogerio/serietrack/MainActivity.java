package pt.rogerio.serietrack;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    // ---------- paleta (modo escuro) ----------
    static final int BG = 0xFF0E1014;
    static final int SURFACE = 0xFF171A21;
    static final int SURFACE2 = 0xFF20242D;
    static final int LINE = 0xFF2A2F3A;
    static final int TEXT = 0xFFECEDEF;
    static final int TEXT2 = 0xFF9AA0A8;
    static final int TEXT3 = 0xFF6B717B;
    static final int ACCENT = 0xFFFFC83D;
    static final int ACCENT_DIM = 0x33FFC83D;
    static final int ON_ACCENT = 0xFF1A1400;

    static final int REQ_CREATE = 1001;
    static final int REQ_OPEN = 1002;

    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService bg = Executors.newFixedThreadPool(3);
    Store store;
    ImageLoader images;

    private FrameLayout rootFrame;
    private FrameLayout content;
    private TextView headerTitle, headerSub;
    private IconView refreshIcon;
    private final LinearLayout[] tabs = new LinearLayout[5];
    int currentTab = 0;
    private final List<Screen> stack = new ArrayList<Screen>();
    private boolean syncing;
    private boolean resumeWhenLoaded;

    // ======================================================================
    // ciclo de vida
    // ======================================================================

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        images = ImageLoader.get(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(SURFACE);
        if (Store.isLoaded()) {
            start(Store.get(this));
            return;
        }
        // primeira abertura do processo: ler os dados do disco em segundo plano,
        // para a interface não ficar bloqueada durante a leitura
        showLoading();
        bg.execute(new Runnable() {
            @Override public void run() {
                final Store s = Store.get(MainActivity.this);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing() && !isDestroyed()) start(s);
                    }
                });
            }
        });
    }

    /** Ecrã provisório enquanto os dados são lidos (o indicador só aparece se a leitura demorar). */
    private void showLoading() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(BG);
        final ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        pb.setVisibility(View.INVISIBLE);
        f.addView(pb, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        setContentView(f);
        ui.postDelayed(new Runnable() {
            @Override public void run() { pb.setVisibility(View.VISIBLE); }
        }, 300);
    }

    /** Constrói a interface depois de os dados estarem em memória. */
    private void start(Store s) {
        store = s;
        SyncManager.onSynced = new Runnable() {
            @Override public void run() { refreshVisible(); }
        };

        buildShell();
        selectTab(0);

        Notifier.ensureChannel(this);
        Notifier.schedule(this);
        if (!appPrefs().getBoolean("onboarded", false) && store.isEmpty()) {
            openScreen(new OnboardingScreen());
        } else {
            appPrefs().edit().putBoolean("onboarded", true).apply();
            askNotificationPermission();
        }
        handleIntent(getIntent());
        syncAll(false);
        if (resumeWhenLoaded) { // onResume() chegou antes de os dados estarem prontos
            resumeWhenLoaded = false;
            resumeLoaded();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (store != null) handleIntent(intent); // se ainda está a carregar, start() trata da intenção
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (store != null) store.flushAsync(); // gravar já o que estiver pendente, em segundo plano
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store == null) { // ainda a carregar: start() conclui este passo
            resumeWhenLoaded = true;
            return;
        }
        resumeLoaded();
    }

    private void resumeLoaded() {
        refreshVisible();
        if (SyncManager.connected(this) && System.currentTimeMillis() - SyncManager.lastSync(this) > 60000) {
            bg.execute(new Runnable() {
                @Override public void run() { SyncManager.syncNow(MainActivity.this); }
            });
        }
    }

    SharedPreferences appPrefs() { return getSharedPreferences("app", MODE_PRIVATE); }

    private void handleIntent(Intent i) {
        if (i == null) return;
        long id = i.getLongExtra("showId", -1);
        long mid = i.getLongExtra("movieId", -1);
        if (id > 0 || mid > 0) {
            i.removeExtra("showId");
            i.removeExtra("movieId");
            while (!stack.isEmpty()) popScreen();
            if (id > 0) openShow(id, null);
            else {
                Store.Movie m = store.getMovie(mid);
                if (m != null) openMovie(m);
            }
        }
    }

    void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    @Override
    public void onBackPressed() {
        if (!stack.isEmpty()) {
            if (stack.get(stack.size() - 1) instanceof OnboardingScreen) {
                super.onBackPressed();
                return;
            }
            popScreen();
            return;
        }
        if (currentTab != 0) {
            selectTab(0);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if ((req != REQ_CREATE && req != REQ_OPEN) || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        toast(req == REQ_OPEN ? "A importar dados do Google Drive…" : "A guardar dados no Google Drive…");
        bg.execute(new Runnable() {
            @Override public void run() {
                // connect() consulta o nome do ficheiro à app do Google Drive: fora da thread principal
                SyncManager.connect(MainActivity.this, uri);
                final String err = SyncManager.syncNow(MainActivity.this);
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (err == null) toast("Sincronização ativa ✓");
                        else showError("Não foi possível sincronizar", err);
                        refreshVisible();
                    }
                });
            }
        });
    }

    // ======================================================================
    // utilitários de UI
    // ======================================================================

    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    TextView single(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    GradientDrawable roundStroke(int fill, int stroke, float radiusDp) {
        GradientDrawable g = round(fill, radiusDp);
        g.setStroke(dp(1.5f), stroke);
        return g;
    }

    Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content,
                content != null ? content : new ColorDrawable(Color.WHITE));
    }

    ImageView poster(int wDp, int hDp) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(round(SURFACE2, 8));
        iv.setClipToOutline(true);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(wDp), dp(hDp)));
        return iv;
    }

    IconView icon(String kind, int color, int sizeDp, int padDp) {
        IconView iv = new IconView(this, kind, color);
        iv.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    /** Botão circular com ícone (usado para «visto», «adicionar», etc.). */
    FrameLayout circleButton(String kind, boolean filled, int sizeDp) {
        FrameLayout f = new FrameLayout(this);
        IconView ic = new IconView(this, kind, filled ? ON_ACCENT : ACCENT);
        int pad = Math.max(dp(sizeDp) / 4, dp(6));
        ic.setPadding(pad, pad, pad, pad);
        f.addView(ic, new FrameLayout.LayoutParams(-1, -1));
        f.setBackground(ripple(filled ? round(ACCENT, sizeDp / 2f) : roundStroke(Color.TRANSPARENT, ACCENT, sizeDp / 2f)));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return f;
    }

    void setCircle(FrameLayout f, String kind, boolean filled, int sizeDp) {
        IconView ic = (IconView) f.getChildAt(0);
        ic.setKind(kind);
        ic.setColor(filled ? ON_ACCENT : ACCENT);
        f.setBackground(ripple(filled ? round(ACCENT, sizeDp / 2f) : roundStroke(Color.TRANSPARENT, ACCENT, sizeDp / 2f)));
    }

    TextView pill(String text, boolean primary) {
        TextView b = tv(text, 14, primary ? ON_ACCENT : TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(16), dp(11), dp(16), dp(11));
        b.setBackground(ripple(primary ? round(ACCENT, 22) : roundStroke(SURFACE2, LINE, 22)));
        return b;
    }

    ProgressBar hbar() {
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        bar.setMax(1000);
        return bar;
    }

    ProgressBar spinner() {
        ProgressBar p = new ProgressBar(this);
        p.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        return p;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    static String html(String s) {
        if (s == null || s.isEmpty()) return "";
        return Html.fromHtml(s, Html.FROM_HTML_MODE_COMPACT).toString().trim();
    }

    static String year(String premiered) {
        return premiered != null && premiered.length() >= 4 ? premiered.substring(0, 4) : "";
    }

    static String join(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    void hideKeyboard(View v) {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    void showKeyboard(final View v) {
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                v.requestFocus();
                InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (im != null) im.showSoftInput(v, 0);
            }
        }, 250);
    }

    AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert);
    }

    void showError(String title, String msg) {
        dialog().setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("Não foi possível abrir a ligação");
        }
    }

    /** Barra superior dos ecrãs sobrepostos: voltar + título + ação opcional. */
    LinearLayout topBar(String title, View action) {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(8), dp(4));
        IconView back = icon("back", TEXT, 48, 12);
        back.setBackground(ripple(null));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { popScreen(); }
        });
        top.addView(back);
        TextView t = single(tv(title, 18, TEXT, true));
        t.setTag("title");
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) top.addView(action);
        return top;
    }

    // ======================================================================
    // estrutura principal
    // ======================================================================

    private void buildShell() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(BG);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(14), dp(6), dp(8));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        headerSub = tv("", 13, TEXT2, false);
        titles.addView(headerSub);
        headerTitle = single(tv("", 24, TEXT, true));
        titles.addView(headerTitle);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));

        IconView search = icon("search", TEXT, 44, 10);
        search.setBackground(ripple(null));
        search.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(currentTab == 2 ? 1 : 0); }
        });
        header.addView(search);
        refreshIcon = icon("refresh", TEXT2, 44, 11);
        refreshIcon.setBackground(ripple(null));
        refreshIcon.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { syncAll(true); }
        });
        header.addView(refreshIcon);
        IconView more = icon("more", TEXT2, 44, 10);
        more.setBackground(ripple(null));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });
        header.addView(more);
        main.addView(header);

        content = new FrameLayout(this);
        main.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        View sep = new View(this);
        sep.setBackgroundColor(LINE);
        main.addView(sep, new LinearLayout.LayoutParams(-1, 1));
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(SURFACE);
        nav.setPadding(0, dp(6), 0, dp(8));
        String[] labels = {"Início", "Séries", "Filmes", "Calendário", "Listas"};
        String[] kinds = {"home", "tv", "film", "cal", "list"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            t.setBackground(ripple(null));
            t.addView(icon(kinds[i], TEXT3, 28, 3));
            TextView l = single(tv(labels[i], 11, TEXT3, true));
            t.addView(l);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    while (!stack.isEmpty()) popScreen();
                    selectTab(idx);
                }
            });
            tabs[i] = t;
            nav.addView(t, new LinearLayout.LayoutParams(0, dp(54), 1));
        }
        main.addView(nav);

        rootFrame.addView(main, new FrameLayout.LayoutParams(-1, -1));
        setContentView(rootFrame);
    }

    void selectTab(int i) {
        currentTab = i;
        for (int k = 0; k < 5; k++) {
            int col = k == i ? ACCENT : TEXT3;
            ((IconView) tabs[k].getChildAt(0)).setColor(col);
            ((TextView) tabs[k].getChildAt(1)).setTextColor(col);
        }
        refreshTab();
    }

    void refreshTab() {
        if (content == null) return;
        if (currentTab == 0) {
            headerSub.setVisibility(View.VISIBLE);
            String d = new SimpleDateFormat("EEEE, d 'de' MMMM", Store.PT).format(new Date());
            headerSub.setText(d.substring(0, 1).toUpperCase(Store.PT) + d.substring(1));
            String name = store.userName.trim();
            headerTitle.setText(greeting() + (name.isEmpty() ? "" : ", " + name));
        } else {
            headerSub.setVisibility(View.GONE);
            headerTitle.setText(new String[]{"", "Séries", "Filmes", "Calendário", "Listas"}[currentTab]);
        }
        if (currentTab == 0) showHomeTab();
        else if (currentTab == 1) showShowsTab();
        else if (currentTab == 2) showMoviesTab();
        else if (currentTab == 3) showCalendarTab();
        else showListsTab();
    }

    static String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h >= 6 && h < 13) return "Bom dia";
        if (h >= 13 && h < 20) return "Boa tarde";
        return "Boa noite";
    }

    void refreshVisible() {
        if (!stack.isEmpty()) stack.get(stack.size() - 1).render();
        else refreshTab();
    }

    // ======================================================================
    // ecrãs sobrepostos
    // ======================================================================

    void openScreen(Screen s) {
        stack.add(s);
        View v = s.view();
        rootFrame.addView(v, new FrameLayout.LayoutParams(-1, -1));
        v.setTranslationX(getResources().getDisplayMetrics().widthPixels * 0.25f);
        v.setAlpha(0f);
        v.animate().translationX(0).alpha(1f).setDuration(180).start();
    }

    void popScreen() {
        if (stack.isEmpty()) return;
        final Screen s = stack.remove(stack.size() - 1);
        final View v = s.view();
        hideKeyboard(v);
        v.animate().translationX(getResources().getDisplayMetrics().widthPixels * 0.25f).alpha(0f)
                .setDuration(150).withEndAction(new Runnable() {
                    @Override public void run() { rootFrame.removeView(v); }
                }).start();
        refreshVisible();
    }

    void openShow(long id, Store.Show preview) { openScreen(new ShowDetail(this, id, preview)); }
    void openMovie(Store.Movie m) { openScreen(new MovieDetail(this, m)); }
    void openSearch(int mode) { openScreen(new SearchScreen(this, mode)); }
    void openPlaylist(Store.Playlist p) { openScreen(new PlaylistDetail(this, p.id)); }

    // ======================================================================
    // adaptador genérico
    // ======================================================================

    static final class Row {
        final int type;
        final Object data;
        Row(int type, Object data) { this.type = type; this.data = data; }
    }

    interface Binder {
        View create(int type);
        void bind(View v, Row r);
    }

    static final class RowAdapter extends BaseAdapter {
        List<Row> rows;
        final Binder binder;
        final int types;
        RowAdapter(List<Row> rows, int types, Binder b) { this.rows = rows; this.types = types; this.binder = b; }
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return types; }
        @Override public int getItemViewType(int p) { return rows.get(p).type; }
        @Override public boolean isEnabled(int p) { return false; }
        @Override public View getView(int p, View v, ViewGroup parent) {
            Row r = rows.get(p);
            if (v == null) v = binder.create(r.type);
            binder.bind(v, r);
            return v;
        }
    }

    ListView newList() {
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setSelector(new ColorDrawable(Color.TRANSPARENT));
        lv.setCacheColorHint(Color.TRANSPARENT);
        lv.setClipToPadding(false);
        lv.setPadding(0, 0, 0, dp(16));
        return lv;
    }

    TextView sectionHeader() {
        TextView t = tv("", 13, ACCENT, true);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(20), dp(18), dp(20), dp(8));
        return t;
    }

    View emptyState(String iconKind, String title, String msg, String button, View.OnClickListener l) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(32), dp(32), dp(32), dp(32));
        box.addView(icon(iconKind, TEXT3, 72, 10));
        TextView t = tv(title, 18, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, dp(6));
        box.addView(t);
        TextView m = tv(msg, 14, TEXT2, false);
        m.setGravity(Gravity.CENTER);
        box.addView(m);
        if (button != null) {
            TextView btn = pill(button, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = dp(20);
            btn.setOnClickListener(l);
            box.addView(btn, lp);
        }
        return box;
    }

    // ======================================================================
    // separador: Início
    // ======================================================================

    private void showHomeTab() {
        content.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(28));
        sv.addView(col);
        long now = System.currentTimeMillis();

        if (store.isEmpty()) {
            col.addView(welcomeCard());
            if (!SyncManager.connected(this)) col.addView(syncPromoCard());
            content.addView(sv);
            return;
        }

        col.addView(statsCard());

        // continuar a ver
        List<Store.Show> cont = new ArrayList<Store.Show>();
        for (Store.Show s : store.allShows()) if (s.nextToWatch(now) != null) cont.add(s);
        Collections.sort(cont, new Comparator<Store.Show>() {
            @Override public int compare(Store.Show a, Store.Show b) { return Long.compare(b.modifiedAt, a.modifiedAt); }
        });
        if (!cont.isEmpty()) {
            col.addView(homeSection("Continuar a ver", "Ver tudo", 1));
            LinearLayout row = carousel(col);
            for (Store.Show s : cont) row.addView(continueCard(s));
        }

        // próximas estreias (14 dias)
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long today = cal.getTimeInMillis();
        List<Store.Upcoming> ups = store.upcoming(today, today + 15L * 86400000);
        if (!ups.isEmpty()) {
            col.addView(homeSection("Próximas estreias", "Calendário", 3));
            LinearLayout row = carousel(col);
            int n = 0;
            for (Store.Upcoming u : ups) {
                row.addView(upcomingCard(u, today));
                if (++n >= 20) break;
            }
        }

        // filmes por ver
        List<Store.Movie> toWatch = new ArrayList<Store.Movie>();
        for (Store.Movie m : store.allMovies()) if (!m.watched) toWatch.add(m);
        Collections.sort(toWatch, new Comparator<Store.Movie>() {
            @Override public int compare(Store.Movie a, Store.Movie b) { return Long.compare(b.addedAt, a.addedAt); }
        });
        if (!toWatch.isEmpty()) {
            col.addView(homeSection("Filmes por ver", "Ver tudo", 2));
            LinearLayout row = carousel(col);
            for (Store.Movie m : toWatch) row.addView(movieCard(m));
        }

        // listas
        col.addView(homeSection("As minhas listas", store.allPlaylists().isEmpty() ? null : "Ver tudo", 4));
        LinearLayout lrow = carousel(col);
        for (Store.Playlist p : store.allPlaylists()) lrow.addView(playlistCard(p));
        lrow.addView(newPlaylistCard());

        // atalhos
        LinearLayout quick = new LinearLayout(this);
        quick.setPadding(dp(16), dp(22), dp(16), 0);
        TextView addS = pill("+ Série", false);
        addS.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(0); }
        });
        quick.addView(addS, new LinearLayout.LayoutParams(0, -2, 1));
        TextView addM = pill("+ Filme", false);
        addM.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(1); }
        });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1);
        ml.leftMargin = dp(10);
        quick.addView(addM, ml);
        col.addView(quick);

        if (SyncManager.connected(this)) col.addView(syncStatusLine());
        else col.addView(syncPromoCard());

        content.addView(sv);
    }

    private View welcomeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(22), dp(20), dp(20));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF3A2F0E, 0xFF1A1D24});
        g.setCornerRadius(dp(20));
        card.setBackground(g);
        card.addView(icon("tv", ACCENT, 52, 4));
        TextView t = tv("Comece a sua coleção", 22, TEXT, true);
        t.setPadding(0, dp(10), 0, dp(6));
        card.addView(t);
        card.addView(tv("Adicione as séries e filmes que acompanha. Registe o que já viu, crie listas e receba avisos de novos episódios.", 14, TEXT2, false));
        LinearLayout btns = new LinearLayout(this);
        btns.setPadding(0, dp(18), 0, 0);
        TextView s = pill("Adicionar séries", true);
        s.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(0); }
        });
        btns.addView(s, new LinearLayout.LayoutParams(0, -2, 1));
        TextView m = pill("Adicionar filmes", false);
        m.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(1); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = dp(10);
        btns.addView(m, lp);
        card.addView(btns);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.setMargins(dp(16), dp(8), dp(16), 0);
        card.setLayoutParams(clp);
        return card;
    }

    private View syncPromoCard() {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(ripple(roundStroke(SURFACE, LINE, 16)));
        card.addView(icon("cloud", ACCENT, 40, 6));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(8), 0);
        mid.addView(tv("Use em vários dispositivos", 15, TEXT, true));
        mid.addView(tv("Ligue a sua conta Google (Google Drive) para guardar e sincronizar os dados.", 13, TEXT2, false));
        card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { syncDialog(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), dp(22), dp(16), 0);
        card.setLayoutParams(lp);
        return card;
    }

    private View syncStatusLine() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER);
        l.setPadding(dp(16), dp(26), dp(16), 0);
        l.addView(icon("cloud", TEXT3, 20, 1));
        long last = SyncManager.lastSync(this);
        String err = SyncManager.lastError(this);
        TextView t = tv(err.isEmpty()
                ? "Sincronizado com o Google Drive" + (last > 0 ? " · " + Store.ago(last) : "")
                : "Sincronização com erro — toque para ver", 12, err.isEmpty() ? TEXT3 : 0xFFE5636A, false);
        t.setPadding(dp(6), 0, 0, 0);
        l.addView(t);
        l.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { syncDialog(); }
        });
        return l;
    }

    private View statsCard() {
        int[] st = store.stats();
        LinearLayout card = new LinearLayout(this);
        card.setPadding(dp(8), dp(16), dp(8), dp(16));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF2C2512, 0xFF181B22});
        g.setCornerRadius(dp(18));
        card.setBackground(g);
        int hours = st[3] / 60;
        String[][] items = {
                {String.valueOf(st[0]), "Séries"},
                {String.valueOf(st[1]), "Filmes"},
                {String.valueOf(st[2]), "Episódios\nvistos"},
                {hours >= 1000 ? (hours / 1000) + "," + ((hours % 1000) / 100) + " mil" : String.valueOf(hours), "Horas\nvistas"}};
        for (int i = 0; i < items.length; i++) {
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView n = single(tv(items[i][0], 22, ACCENT, true));
            t.addView(n);
            TextView l = tv(items[i][1], 11, TEXT2, false);
            l.setGravity(Gravity.CENTER);
            t.addView(l);
            card.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            if (i < items.length - 1) {
                View sep = new View(this);
                sep.setBackgroundColor(0x22FFFFFF);
                card.addView(sep, new LinearLayout.LayoutParams(1, -1));
            }
        }
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showStats(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(16), dp(8), dp(16), 0);
        card.setLayoutParams(lp);
        return card;
    }

    private View homeSection(String title, String action, final int tab) {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(20), dp(24), dp(12), dp(10));
        h.addView(tv(title, 18, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            TextView a = tv(action, 13, ACCENT, true);
            a.setPadding(dp(8), dp(6), dp(8), dp(6));
            a.setBackground(ripple(null));
            a.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(tab); }
            });
            h.addView(a);
        }
        return h;
    }

    private LinearLayout carousel(LinearLayout parent) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setPadding(dp(16), 0, dp(6), 0);
        LinearLayout row = new LinearLayout(this);
        hs.addView(row);
        parent.addView(hs);
        return row;
    }

    private LinearLayout.LayoutParams cardLp(int wDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wDp), -2);
        lp.rightMargin = dp(12);
        return lp;
    }

    private View continueCard(final Store.Show s) {
        long now = System.currentTimeMillis();
        final Store.Episode next = s.nextToWatch(now);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutParams(cardLp(124));

        FrameLayout pf = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        images.load(s.image, iv);
        pf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE6000000, 0x00000000}));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, dp(70));
        slp.gravity = Gravity.BOTTOM;
        pf.addView(shade, slp);
        TextView code = tv(next.code(), 12, Color.WHITE, true);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2);
        clp.gravity = Gravity.BOTTOM | Gravity.START;
        clp.setMargins(dp(8), 0, 0, dp(8));
        pf.addView(code, clp);
        FrameLayout chk = circleButton("check", true, 34);
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(dp(34), dp(34));
        klp.gravity = Gravity.BOTTOM | Gravity.END;
        klp.setMargins(0, 0, dp(6), dp(6));
        pf.addView(chk, klp);
        chk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                store.setWatched(s, next, true);
                toast(next.code() + " de «" + s.name + "» marcado como visto");
                refreshVisible();
            }
        });
        pf.setBackground(round(SURFACE2, 10));
        pf.setClipToOutline(true);
        c.addView(pf, new LinearLayout.LayoutParams(-1, dp(184)));

        ProgressBar bar = hbar();
        int aired = s.airedCount(now), w = s.watchedAiredCount(now);
        bar.setProgress(aired == 0 ? 0 : (int) (1000L * w / aired));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(3));
        blp.topMargin = dp(6);
        c.addView(bar, blp);
        TextView t = single(tv(s.name, 13, TEXT, true));
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t);
        int left = aired - w;
        c.addView(single(tv(left + (left == 1 ? " episódio por ver" : " episódios por ver"), 11, TEXT2, false)));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openShow(s.id, s); }
        });
        return c;
    }

    private View upcomingCard(final Store.Upcoming u, long today) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutParams(cardLp(112));
        FrameLayout pf = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        images.load(u.movie != null ? u.movie.image : u.show.image, iv);
        pf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        long when = u.when();
        long diff = (dayStart(when) - today) / 86400000L;
        String badge = diff <= 0 ? "Hoje" : diff == 1 ? "Amanhã" : Store.fmtBadge(when);
        TextView b = tv(badge, 11, ON_ACCENT, true);
        b.setPadding(dp(8), dp(3), dp(8), dp(3));
        b.setBackground(round(ACCENT, 10));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2);
        blp.setMargins(dp(6), dp(6), 0, 0);
        pf.addView(b, blp);
        pf.setBackground(round(SURFACE2, 10));
        pf.setClipToOutline(true);
        c.addView(pf, new LinearLayout.LayoutParams(-1, dp(166)));
        TextView t = single(tv(u.movie != null ? u.movie.title : u.show.name, 13, TEXT, true));
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t);
        String sub = u.movie != null ? "Filme" : u.ep.code() + " · " + Store.fmtTime(u.ep.airstamp);
        c.addView(single(tv(sub, 11, TEXT2, false)));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (u.movie != null) openMovie(u.movie);
                else openShow(u.show.id, u.show);
            }
        });
        return c;
    }

    static long dayStart(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private View movieCard(final Store.Movie m) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setLayoutParams(cardLp(112));
        ImageView iv = poster(112, 166);
        iv.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(166)));
        images.load(m.image, iv);
        c.addView(iv);
        TextView t = single(tv(m.title, 13, TEXT, true));
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t);
        c.addView(single(tv(join(" · ", m.year, m.duration()), 11, TEXT2, false)));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openMovie(m); }
        });
        return c;
    }

    /** Imagens dos primeiros itens de uma lista. */
    List<String> playlistImages(Store.Playlist p, int max) {
        List<String> out = new ArrayList<String>();
        for (String k : p.items) {
            String img = null;
            try {
                long id = Long.parseLong(k.substring(2));
                if (k.startsWith("s:")) { Store.Show s = store.getShow(id); if (s != null) img = s.image; }
                else { Store.Movie m = store.getMovie(id); if (m != null) img = m.image; }
            } catch (Exception ignored) {
            }
            if (img != null) out.add(img);
            if (out.size() >= max) break;
        }
        return out;
    }

    View collage(Store.Playlist p, int hDp) {
        FrameLayout f = new FrameLayout(this);
        List<String> imgs = playlistImages(p, 3);
        int w = (int) (hDp * 0.68f);
        for (int i = imgs.size() - 1; i >= 0; i--) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(round(SURFACE2, 6));
            iv.setClipToOutline(true);
            images.load(imgs.get(i), iv);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(w), dp(hDp - i * 8));
            lp.leftMargin = dp(i * (w * 0.55f));
            lp.gravity = Gravity.CENTER_VERTICAL;
            iv.setElevation(dp(3 - i));
            f.addView(iv, lp);
        }
        if (imgs.isEmpty()) {
            IconView ic = new IconView(this, "list", TEXT3);
            ic.setPadding(dp(10), dp(10), dp(10), dp(10));
            ic.setBackground(round(SURFACE2, 8));
            f.addView(ic, new FrameLayout.LayoutParams(dp(w), dp(hDp)));
        }
        return f;
    }

    private View playlistCard(final Store.Playlist p) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        c.setBackground(ripple(round(SURFACE, 14)));
        c.setLayoutParams(cardLp(160));
        c.addView(collage(p, 74), new LinearLayout.LayoutParams(-1, dp(78)));
        TextView t = single(tv(p.name, 14, TEXT, true));
        t.setPadding(0, dp(8), 0, 0);
        c.addView(t);
        c.addView(tv(p.items.size() + (p.items.size() == 1 ? " título" : " títulos"), 12, TEXT2, false));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openPlaylist(p); }
        });
        return c;
    }

    private View newPlaylistCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable g = round(Color.TRANSPARENT, 14);
        g.setStroke(dp(1.5f), LINE, dp(6), dp(4));
        c.setBackground(ripple(g));
        LinearLayout.LayoutParams lp = cardLp(120);
        lp.height = dp(136);
        c.setLayoutParams(lp);
        c.addView(icon("plus", ACCENT, 36, 6));
        c.addView(tv("Nova lista", 13, TEXT, true));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                newPlaylistDialog(new PlaylistCallback() {
                    @Override public void done(Store.Playlist p) { openPlaylist(p); }
                });
            }
        });
        return c;
    }

    // ======================================================================
    // separador: Séries
    // ======================================================================

    static final class ShowHolder {
        ImageView poster;
        TextView title, sub, count;
        ProgressBar bar;
        FrameLayout checkBox;
    }

    private void showShowsTab() {
        content.removeAllViews();
        List<Store.Show> shows = store.sortedShows();
        if (shows.isEmpty()) {
            content.addView(emptyState("tv", "Ainda sem séries",
                    "Pesquise as suas séries favoritas e adicione-as para acompanhar os episódios.",
                    "Pesquisar séries", new View.OnClickListener() {
                        @Override public void onClick(View v) { openSearch(0); }
                    }));
            return;
        }
        long now = System.currentTimeMillis();
        List<Row> rows = new ArrayList<Row>();
        int lastRank = -1;
        String[] titles = {"Para ver", "A aguardar novos episódios", "Terminadas"};
        for (Store.Show s : shows) {
            int r = Store.rank(s, now);
            if (r != lastRank) {
                int c = 0;
                for (Store.Show x : shows) if (Store.rank(x, now) == r) c++;
                rows.add(new Row(0, titles[r] + "  ·  " + c));
                lastRank = r;
            }
            rows.add(new Row(1, s));
        }
        ListView lv = newList();
        lv.setAdapter(new RowAdapter(rows, 2, new Binder() {
            @Override public View create(int type) { return type == 0 ? sectionHeader() : createShowRow(); }
            @Override public void bind(View v, Row r) {
                if (r.type == 0) ((TextView) v).setText((String) r.data);
                else bindShowRow(v, (Store.Show) r.data);
            }
        }));
        content.addView(lv);
    }

    private View createShowRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(12), dp(8));
        row.setBackground(ripple(null));
        ShowHolder h = new ShowHolder();
        h.poster = poster(58, 84);
        row.addView(h.poster);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(14), 0, dp(8), 0);
        h.title = single(tv("", 16, TEXT, true));
        mid.addView(h.title);
        h.sub = tv("", 13, TEXT2, false);
        h.sub.setMaxLines(2);
        h.sub.setEllipsize(TextUtils.TruncateAt.END);
        h.sub.setPadding(0, dp(2), 0, dp(8));
        mid.addView(h.sub);
        LinearLayout prog = new LinearLayout(this);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        h.bar = hbar();
        prog.addView(h.bar, new LinearLayout.LayoutParams(0, dp(4), 1));
        h.count = tv("", 12, TEXT3, false);
        h.count.setPadding(dp(10), 0, 0, 0);
        prog.addView(h.count);
        mid.addView(prog);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        h.checkBox = circleButton("check", false, 44);
        row.addView(h.checkBox);
        row.setTag(h);
        return row;
    }

    private void bindShowRow(View v, final Store.Show s) {
        ShowHolder h = (ShowHolder) v.getTag();
        long now = System.currentTimeMillis();
        images.load(s.image, h.poster);
        h.title.setText(s.name);
        int aired = s.airedCount(now), w = s.watchedAiredCount(now);
        h.bar.setProgress(aired == 0 ? 0 : (int) (1000L * w / aired));
        h.count.setText(w + "/" + aired);
        final Store.Episode next = s.nextToWatch(now);
        if (next != null) {
            int left = aired - w;
            h.sub.setText(next.code() + (next.name.isEmpty() ? "" : " · " + next.name)
                    + (left > 1 ? "\n" + left + " episódios por ver" : ""));
            h.sub.setTextColor(TEXT2);
            h.checkBox.setVisibility(View.VISIBLE);
            h.checkBox.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    store.setWatched(s, next, true);
                    toast(next.code() + " marcado como visto");
                    refreshTab();
                }
            });
        } else {
            Store.Episode up = s.nextAiring(now);
            if (up != null) {
                h.sub.setText("Próximo: " + up.code() + " · " + Store.fmtDateTime(up.airstamp));
                h.sub.setTextColor(ACCENT);
            } else if (s.episodes.isEmpty()) {
                h.sub.setText("A carregar episódios…");
                h.sub.setTextColor(TEXT3);
            } else if (s.ended()) {
                h.sub.setText(aired > 0 ? "Série terminada · tudo visto" : "Série terminada");
                h.sub.setTextColor(TEXT3);
            } else {
                h.sub.setText(join(" · ", "Em dia", Store.status(s.status), s.network));
                h.sub.setTextColor(TEXT3);
            }
            h.checkBox.setVisibility(View.GONE);
        }
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openShow(s.id, s); }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                showQuickMenu(s);
                return true;
            }
        });
    }

    private void showQuickMenu(final Store.Show s) {
        String[] items = {"Marcar temporadas vistas…", "Adicionar a uma lista…", "Remover das minhas séries"};
        dialog().setTitle(s.name).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) seasonsDialog(s, null);
                else if (which == 1) addToPlaylists(s.key(), s.name);
                else confirmRemoveShow(s.id, s.name, null);
            }
        }).show();
    }

    // ======================================================================
    // separador: Filmes
    // ======================================================================

    static final class MovieHolder {
        ImageView poster;
        TextView title, sub, sub2;
        FrameLayout check;
    }

    private void showMoviesTab() {
        content.removeAllViews();
        List<Store.Movie> all = store.allMovies();
        if (all.isEmpty()) {
            content.addView(emptyState("film", "Ainda sem filmes",
                    "Pesquise filmes para guardar os que quer ver e registar os que já viu.",
                    "Pesquisar filmes", new View.OnClickListener() {
                        @Override public void onClick(View v) { openSearch(1); }
                    }));
            return;
        }
        long now = System.currentTimeMillis();
        List<Store.Movie> toWatch = new ArrayList<Store.Movie>(), soon = new ArrayList<Store.Movie>(), seen = new ArrayList<Store.Movie>();
        for (Store.Movie m : all) {
            if (m.watched) seen.add(m);
            else if (m.release > now) soon.add(m);
            else toWatch.add(m);
        }
        Collections.sort(toWatch, new Comparator<Store.Movie>() {
            @Override public int compare(Store.Movie a, Store.Movie b) { return Long.compare(b.addedAt, a.addedAt); }
        });
        Collections.sort(soon, new Comparator<Store.Movie>() {
            @Override public int compare(Store.Movie a, Store.Movie b) { return Long.compare(a.release, b.release); }
        });
        Collections.sort(seen, new Comparator<Store.Movie>() {
            @Override public int compare(Store.Movie a, Store.Movie b) { return Long.compare(b.watchedAt, a.watchedAt); }
        });
        List<Row> rows = new ArrayList<Row>();
        if (!toWatch.isEmpty()) {
            rows.add(new Row(0, "Por ver  ·  " + toWatch.size()));
            for (Store.Movie m : toWatch) rows.add(new Row(1, m));
        }
        if (!soon.isEmpty()) {
            rows.add(new Row(0, "Brevemente  ·  " + soon.size()));
            for (Store.Movie m : soon) rows.add(new Row(1, m));
        }
        if (!seen.isEmpty()) {
            rows.add(new Row(0, "Vistos  ·  " + seen.size()));
            for (Store.Movie m : seen) rows.add(new Row(1, m));
        }
        ListView lv = newList();
        lv.setAdapter(new RowAdapter(rows, 2, new Binder() {
            @Override public View create(int type) { return type == 0 ? sectionHeader() : createMovieRow(); }
            @Override public void bind(View v, Row r) {
                if (r.type == 0) ((TextView) v).setText((String) r.data);
                else bindMovieRow(v, (Store.Movie) r.data, true);
            }
        }));
        content.addView(lv);
    }

    View createMovieRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(12), dp(8));
        row.setBackground(ripple(null));
        MovieHolder h = new MovieHolder();
        h.poster = poster(58, 86);
        row.addView(h.poster);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(14), 0, dp(8), 0);
        h.title = tv("", 16, TEXT, true);
        h.title.setMaxLines(2);
        h.title.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(h.title);
        h.sub = single(tv("", 13, TEXT2, false));
        h.sub.setPadding(0, dp(2), 0, 0);
        mid.addView(h.sub);
        h.sub2 = single(tv("", 12, TEXT3, false));
        h.sub2.setPadding(0, dp(2), 0, 0);
        mid.addView(h.sub2);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        h.check = circleButton("check", false, 44);
        row.addView(h.check);
        row.setTag(h);
        return row;
    }

    /** inLibrary=true: botão marca visto; false (pesquisa): botão adiciona/remove. */
    void bindMovieRow(View v, final Store.Movie preview, final boolean inLibrary) {
        MovieHolder h = (MovieHolder) v.getTag();
        Store.Movie stored = store.getMovie(preview.id);
        final Store.Movie m = stored != null ? stored : preview;
        long now = System.currentTimeMillis();
        images.load(m.image, h.poster);
        h.title.setText(m.title);
        h.sub.setText(join(" · ", m.year, m.genre, m.duration()));
        if (m.watched) {
            h.sub2.setText("Visto em " + Store.fmtShortDate(m.watchedAt));
            h.sub2.setTextColor(TEXT3);
        } else if (m.release > now) {
            h.sub2.setText("Estreia " + Store.fmtDate(m.release));
            h.sub2.setTextColor(ACCENT);
        } else {
            h.sub2.setText(m.director);
            h.sub2.setTextColor(TEXT3);
        }
        if (inLibrary) {
            setCircle(h.check, "check", m.watched, 44);
            h.check.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    store.setMovieWatched(m, !m.watched);
                    toast(m.watched ? "«" + m.title + "» marcado como visto" : "Marcado como não visto");
                    refreshVisible();
                }
            });
        } else {
            final boolean has = stored != null;
            setCircle(h.check, has ? "check" : "plus", has, 44);
            h.check.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (store.hasMovie(m.id)) confirmRemoveMovie(m, null);
                    else {
                        store.addMovie(m);
                        toast("«" + m.title + "» adicionado aos seus filmes");
                        refreshVisible();
                    }
                }
            });
        }
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openMovie(m); }
        });
    }

    // ======================================================================
    // separador: Calendário
    // ======================================================================

    static final class CalHolder {
        ImageView poster;
        TextView title, sub, time;
    }

    private void showCalendarTab() {
        content.removeAllViews();
        long today = dayStart(System.currentTimeMillis());
        List<Store.Upcoming> ups = store.upcoming(today, Long.MAX_VALUE);
        if (ups.isEmpty()) {
            content.addView(emptyState("cal", "Sem estreias agendadas",
                    store.isEmpty() ? "Adicione séries e filmes para ver aqui as próximas estreias."
                            : "Nenhum dos seus títulos tem estreias com data anunciada.", null, null));
            return;
        }
        List<Row> rows = new ArrayList<Row>();
        long lastDay = -1;
        for (Store.Upcoming u : ups) {
            long day = dayStart(u.when());
            if (day != lastDay) {
                long diff = Math.round((day - today) / 86400000.0);
                String label = diff == 0 ? "Hoje" : diff == 1 ? "Amanhã" : Store.fmtDayHeader(day);
                rows.add(new Row(0, label));
                lastDay = day;
            }
            rows.add(new Row(1, u));
        }
        ListView lv = newList();
        lv.setAdapter(new RowAdapter(rows, 2, new Binder() {
            @Override public View create(int type) {
                if (type == 0) return sectionHeader();
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(7), dp(16), dp(7));
                row.setBackground(ripple(null));
                CalHolder h = new CalHolder();
                h.poster = poster(44, 64);
                row.addView(h.poster);
                LinearLayout mid = new LinearLayout(MainActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(dp(14), 0, dp(8), 0);
                h.title = single(tv("", 15, TEXT, true));
                mid.addView(h.title);
                h.sub = single(tv("", 13, TEXT2, false));
                mid.addView(h.sub);
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
                h.time = tv("", 13, ACCENT, true);
                h.time.setPadding(dp(10), dp(4), dp(10), dp(4));
                h.time.setBackground(round(ACCENT_DIM, 12));
                row.addView(h.time);
                row.setTag(h);
                return row;
            }
            @Override public void bind(View v, Row r) {
                if (r.type == 0) {
                    ((TextView) v).setText((String) r.data);
                    return;
                }
                final Store.Upcoming u = (Store.Upcoming) r.data;
                CalHolder h = (CalHolder) v.getTag();
                if (u.movie != null) {
                    images.load(u.movie.image, h.poster);
                    h.title.setText(u.movie.title);
                    h.sub.setText(join(" · ", "Filme", u.movie.genre));
                    h.time.setText("Estreia");
                } else {
                    images.load(u.show.image, h.poster);
                    h.title.setText(u.show.name);
                    h.sub.setText(join(" · ", u.ep.code(), u.ep.name, u.show.network));
                    h.time.setText(Store.fmtTime(u.ep.airstamp));
                }
                v.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        if (u.movie != null) openMovie(u.movie);
                        else openShow(u.show.id, u.show);
                    }
                });
            }
        }));
        content.addView(lv);
    }

    // ======================================================================
    // separador: Listas
    // ======================================================================

    private void showListsTab() {
        content.removeAllViews();
        final List<Store.Playlist> pls = store.allPlaylists();
        if (pls.isEmpty()) {
            content.addView(emptyState("list", "Ainda sem listas",
                    "Crie listas personalizadas (ex.: «Ver em família», «Clássicos», «Fim de semana») com séries e filmes.",
                    "Criar lista", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            newPlaylistDialog(new PlaylistCallback() {
                                @Override public void done(Store.Playlist p) { openPlaylist(p); }
                            });
                        }
                    }));
            return;
        }
        List<Row> rows = new ArrayList<Row>();
        rows.add(new Row(0, null));
        for (Store.Playlist p : pls) rows.add(new Row(1, p));
        ListView lv = newList();
        lv.setAdapter(new RowAdapter(rows, 2, new Binder() {
            @Override public View create(int type) {
                if (type == 0) {
                    LinearLayout l = new LinearLayout(MainActivity.this);
                    l.setPadding(dp(16), dp(4), dp(16), dp(10));
                    TextView b = pill("+ Nova lista", true);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            newPlaylistDialog(new PlaylistCallback() {
                                @Override public void done(Store.Playlist p) { openPlaylist(p); }
                            });
                        }
                    });
                    l.addView(b);
                    return l;
                }
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setBackground(ripple(null));
                return row;
            }
            @Override public void bind(View v, Row r) {
                if (r.type == 0) return;
                final Store.Playlist p = (Store.Playlist) r.data;
                LinearLayout row = (LinearLayout) v;
                row.removeAllViews();
                row.addView(collage(p, 70), new LinearLayout.LayoutParams(dp(104), dp(74)));
                LinearLayout mid = new LinearLayout(MainActivity.this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(dp(14), 0, 0, 0);
                mid.addView(single(tv(p.name, 17, TEXT, true)));
                int ns = 0, nm = 0;
                for (String k : p.items) if (k.startsWith("s:")) ns++; else nm++;
                mid.addView(tv(join(" · ", ns > 0 ? ns + (ns == 1 ? " série" : " séries") : "",
                        nm > 0 ? nm + (nm == 1 ? " filme" : " filmes") : "",
                        p.items.isEmpty() ? "Lista vazia" : ""), 13, TEXT2, false));
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { openPlaylist(p); }
                });
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View view) {
                        playlistMenu(p, null);
                        return true;
                    }
                });
            }
        }));
        content.addView(lv);
    }

    interface PlaylistCallback { void done(Store.Playlist p); }

    void newPlaylistDialog(final PlaylistCallback cb) {
        final EditText input = dialogInput("Nome da lista", "");
        dialog().setTitle("Nova lista")
                .setView(wrapInput(input))
                .setPositiveButton("Criar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) { toast("Indique um nome"); return; }
                        Store.Playlist p = store.createPlaylist(name);
                        if (cb != null) cb.done(p);
                        refreshVisible();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
        showKeyboard(input);
    }

    EditText dialogInput(String hint, String value) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value);
        input.setSelection(value.length());
        input.setTextColor(TEXT);
        input.setHintTextColor(TEXT3);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return input;
    }

    View wrapInput(View input) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(22), dp(8), dp(22), 0);
        wrap.addView(input);
        return wrap;
    }

    void playlistMenu(final Store.Playlist p, final Runnable afterDelete) {
        dialog().setTitle(p.name).setItems(new String[]{"Mudar o nome", "Eliminar lista"}, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    final EditText input = dialogInput("Nome da lista", p.name);
                    dialog().setTitle("Mudar o nome").setView(wrapInput(input))
                            .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d2, int w) {
                                    String n = input.getText().toString().trim();
                                    if (!n.isEmpty()) store.renamePlaylist(p, n);
                                    refreshVisible();
                                }
                            }).setNegativeButton("Cancelar", null).show();
                } else {
                    dialog().setTitle("Eliminar lista")
                            .setMessage("Eliminar a lista «" + p.name + "»? As séries e filmes continuam na sua coleção.")
                            .setPositiveButton("Eliminar", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d2, int w) {
                                    store.deletePlaylist(p);
                                    if (afterDelete != null) afterDelete.run();
                                    refreshVisible();
                                }
                            }).setNegativeButton("Cancelar", null).show();
                }
            }
        }).show();
    }

    /** Escolher as listas onde um título fica (o título já deve estar na coleção). */
    void addToPlaylists(final String key, final String title) {
        final List<Store.Playlist> pls = store.allPlaylists();
        if (pls.isEmpty()) {
            newPlaylistDialog(new PlaylistCallback() {
                @Override public void done(Store.Playlist p) {
                    store.setInPlaylist(p, key, true);
                    toast("Adicionado a «" + p.name + "»");
                    refreshVisible();
                }
            });
            return;
        }
        String[] names = new String[pls.size()];
        final boolean[] checked = new boolean[pls.size()];
        for (int i = 0; i < pls.size(); i++) {
            names[i] = pls.get(i).name;
            checked[i] = pls.get(i).items.contains(key);
        }
        dialog().setTitle("Listas · " + title)
                .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean isChecked) { checked[which] = isChecked; }
                })
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        for (int i = 0; i < pls.size(); i++) store.setInPlaylist(pls.get(i), key, checked[i]);
                        toast("Listas atualizadas");
                        refreshVisible();
                    }
                })
                .setNeutralButton("Nova lista…", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        newPlaylistDialog(new PlaylistCallback() {
                            @Override public void done(Store.Playlist p) {
                                store.setInPlaylist(p, key, true);
                                toast("Adicionado a «" + p.name + "»");
                                refreshVisible();
                            }
                        });
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ======================================================================
    // séries: adicionar, remover, temporadas
    // ======================================================================

    interface ShowCallback { void done(Store.Show s); }

    /** Adiciona a série; ask=true pergunta o que já foi visto. */
    void addShow(final long id, final boolean ask, final ShowCallback done) {
        toast("A adicionar…");
        bg.execute(new Runnable() {
            @Override public void run() {
                try {
                    final Store.Show s = Api.show(id);
                    s.lastSync = System.currentTimeMillis();
                    store.addShow(s);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            toast("«" + s.name + "» adicionada às suas séries");
                            if (done != null) done.done(s);
                            refreshVisible();
                            if (ask && s.airedCount(System.currentTimeMillis()) > 0) startPrompt(s);
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override public void run() { toast("Erro ao adicionar: " + e.getMessage()); }
                    });
                }
            }
        });
    }

    /** Pergunta após adicionar: até onde já viu. */
    void startPrompt(final Store.Show s) {
        String[] items = {"Ainda não comecei", "Já vi algumas temporadas…", "Já vi tudo o que foi emitido"};
        dialog().setTitle("Já viu «" + s.name + "»?").setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 1) seasonsDialog(s, null);
                else if (which == 2) {
                    store.markAllWatched(s);
                    toast("Série marcada como vista");
                    refreshVisible();
                }
            }
        }).show();
    }

    /** Diálogo para marcar temporadas completas como vistas (ex.: já vi a 1 e a 2). */
    void seasonsDialog(final Store.Show s, final Runnable after) {
        long now = System.currentTimeMillis();
        final List<Integer> seasons = new ArrayList<Integer>();
        final List<String> labels = new ArrayList<String>();
        for (Integer season : s.seasons()) {
            int aired = 0, total = 0;
            for (Store.Episode e : s.episodes) {
                if (e.season != season) continue;
                total++;
                if (e.aired(now)) aired++;
            }
            if (aired == 0) continue;
            seasons.add(season);
            labels.add("Temporada " + season + "  ·  " + aired + (aired == 1 ? " episódio" : " episódios")
                    + (aired < total ? " (em exibição)" : ""));
        }
        if (seasons.isEmpty()) {
            toast("Ainda não há episódios emitidos");
            return;
        }
        final boolean[] initial = new boolean[seasons.size()];
        final boolean[] checked = new boolean[seasons.size()];
        for (int i = 0; i < seasons.size(); i++) initial[i] = checked[i] = store.seasonComplete(s, seasons.get(i));
        dialog().setTitle("Temporadas que já viu")
                .setMultiChoiceItems(labels.toArray(new String[0]), checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean isChecked) { checked[which] = isChecked; }
                })
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        int n = 0;
                        for (int i = 0; i < seasons.size(); i++) {
                            if (checked[i] != initial[i]) {
                                store.setSeasonWatched(s, seasons.get(i), checked[i]);
                                n++;
                            }
                        }
                        if (n > 0) toast("Temporadas atualizadas");
                        if (after != null) after.run();
                        refreshVisible();
                    }
                })
                .setNeutralButton("Todas", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        store.markAllWatched(s);
                        toast("Todas as temporadas marcadas como vistas");
                        if (after != null) after.run();
                        refreshVisible();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void confirmRemoveShow(final long id, String name, final Runnable after) {
        dialog().setTitle("Remover série")
                .setMessage("Remover «" + name + "» das suas séries? O registo de episódios vistos será apagado.")
                .setPositiveButton("Remover", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        store.removeShow(id);
                        if (after != null) after.run();
                        refreshVisible();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void confirmRemoveMovie(final Store.Movie m, final Runnable after) {
        dialog().setTitle("Remover filme")
                .setMessage("Remover «" + m.title + "» dos seus filmes?")
                .setPositiveButton("Remover", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        store.removeMovie(m.id);
                        if (after != null) after.run();
                        refreshVisible();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void whereToWatch(String name, String network, boolean movie) {
        final String q = name;
        final boolean mv = movie;
        String[] items = {"JustWatch (Portugal)", "Pesquisar no Google"};
        dialog().setTitle("Onde ver «" + name + "»" + (network == null || network.isEmpty() ? "" : "\nCanal: " + network))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) openUrl("https://www.google.com/search?btnI=1&q="
                                + Uri.encode(q + (mv ? " filme" : " série") + " site:justwatch.com/pt"));
                        else openUrl("https://www.google.com/search?q=" + Uri.encode("onde ver " + q + " streaming Portugal"));
                    }
                }).show();
    }

    // ======================================================================
    // sincronização com a API
    // ======================================================================

    void syncAll(final boolean manual) {
        if (syncing) return;
        if (store.allShows().isEmpty() && store.allMovies().isEmpty()) {
            if (manual && SyncManager.connected(this)) {
                bg.execute(new Runnable() {
                    @Override public void run() { SyncManager.syncNow(MainActivity.this); }
                });
            } else if (manual) toast("Ainda não há títulos para atualizar");
            return;
        }
        syncing = true;
        refreshIcon.animate().rotationBy(720).setDuration(1600).start();
        if (manual) toast("A atualizar…");
        bg.execute(new Runnable() {
            @Override public void run() {
                int errors;
                String syncErr = null;
                try {
                    if (SyncManager.connected(MainActivity.this)) syncErr = SyncManager.syncNow(MainActivity.this);
                    errors = CheckJobService.syncAll(MainActivity.this, manual);
                } catch (Exception e) {
                    errors = -1;
                }
                final int fErr = errors;
                final String fSync = syncErr;
                ui.post(new Runnable() {
                    @Override public void run() {
                        syncing = false;
                        if (manual) {
                            if (fSync != null) toast("Erro na sincronização com o Google Drive");
                            else toast(fErr == 0 ? "Tudo atualizado" : "Atualizado com falhas (" + fErr + ")");
                        }
                        refreshVisible();
                    }
                });
            }
        });
    }

    // ======================================================================
    // conta Google / sincronização
    // ======================================================================

    void syncDialog() {
        if (!SyncManager.connected(this)) {
            dialog().setTitle("Conta Google · sincronização")
                    .setMessage("Os seus dados ficam guardados num ficheiro no Google Drive da sua conta Google, "
                            + "e ficam disponíveis em todos os dispositivos Android onde instalar a app.\n\n"
                            + "• Primeiro dispositivo: toque em «Criar no Drive», escolha «Drive» no menu lateral e guarde.\n\n"
                            + "• Outros dispositivos: toque em «Já tenho cópia» e selecione o ficheiro SerieTrack_sync.json no Drive.\n\n"
                            + "A sincronização é automática a partir desse momento.")
                    .setPositiveButton("Criar no Drive", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { pickSyncFile(true); }
                    })
                    .setNeutralButton("Já tenho cópia", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { pickSyncFile(false); }
                    })
                    .setNegativeButton("Agora não", null)
                    .show();
            return;
        }
        long last = SyncManager.lastSync(this);
        String err = SyncManager.lastError(this);
        String msg = "Ficheiro: " + SyncManager.fileName(this)
                + "\nÚltima sincronização: " + (last > 0 ? Store.ago(last) : "nunca")
                + (err.isEmpty() ? "" : "\n\nÚltimo erro: " + err)
                + "\n\nAs alterações são enviadas automaticamente e recebidas ao abrir a app.";
        dialog().setTitle("Sincronização ativa")
                .setMessage(msg)
                .setPositiveButton("Sincronizar agora", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        toast("A sincronizar…");
                        bg.execute(new Runnable() {
                            @Override public void run() {
                                final String e = SyncManager.syncNow(MainActivity.this);
                                ui.post(new Runnable() {
                                    @Override public void run() {
                                        if (e == null) toast("Sincronizado ✓");
                                        else showError("Erro na sincronização", e);
                                        refreshVisible();
                                    }
                                });
                            }
                        });
                    }
                })
                .setNeutralButton("Desligar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        SyncManager.disconnect(MainActivity.this);
                        toast("Sincronização desligada (os dados locais mantêm-se)");
                        refreshVisible();
                    }
                })
                .setNegativeButton("Fechar", null)
                .show();
    }

    void pickSyncFile(boolean create) {
        Intent i = new Intent(create ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(create ? "application/json" : "*/*");
        if (create) i.putExtra(Intent.EXTRA_TITLE, "SerieTrack_sync.json");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, create ? REQ_CREATE : REQ_OPEN);
        } catch (Exception e) {
            toast("Seletor de ficheiros indisponível");
        }
    }

    // ======================================================================
    // menu principal
    // ======================================================================

    private void showMenu() {
        String[] items = {
                SyncManager.connected(this) ? "Conta Google · sincronização ativa" : "Conta Google · ligar Google Drive",
                "Notificações: " + (store.notificationsEnabled ? "ativadas" : "desativadas"),
                "Estatísticas",
                "O meu nome",
                "Exportar cópia de segurança",
                "Importar cópia de segurança",
                "Sobre"
        };
        dialog().setTitle("SérieTrack").setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                switch (which) {
                    case 0: syncDialog(); break;
                    case 1:
                        store.notificationsEnabled = !store.notificationsEnabled;
                        store.saveQuiet();
                        if (store.notificationsEnabled) askNotificationPermission();
                        toast(store.notificationsEnabled ? "Notificações ativadas" : "Notificações desativadas");
                        break;
                    case 2: showStats(); break;
                    case 3: nameDialog(); break;
                    case 4: exportBackup(); break;
                    case 5: importBackup(); break;
                    default: showAbout();
                }
            }
        }).show();
    }

    private void nameDialog() {
        final EditText input = dialogInput("Como gostaria de ser tratado", store.userName);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        dialog().setTitle("O meu nome").setView(wrapInput(input))
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        store.userName = input.getText().toString().trim();
                        store.saveQuiet();
                        refreshVisible();
                    }
                }).setNegativeButton("Cancelar", null).show();
        showKeyboard(input);
    }

    void showStats() {
        int[] st = store.stats();
        int minutes = st[3];
        int days = minutes / 1440, hours = (minutes % 1440) / 60, mins = minutes % 60;
        long now = System.currentTimeMillis();
        int pending = 0, done = 0;
        for (Store.Show s : store.allShows()) {
            if (s.nextToWatch(now) != null) pending += s.airedCount(now) - s.watchedAiredCount(now);
            else if (s.ended() && s.airedCount(now) > 0) done++;
        }
        String msg = "Séries acompanhadas: " + st[0]
                + "\nSéries concluídas: " + done
                + "\nEpisódios vistos: " + st[2]
                + "\nEpisódios por ver: " + pending
                + "\n\nFilmes na coleção: " + st[1]
                + "\nFilmes vistos: " + st[4]
                + "\n\nListas: " + store.allPlaylists().size()
                + "\nTempo total visto: " + days + " d " + hours + " h " + mins + " min";
        dialog().setTitle("Estatísticas").setMessage(msg).setPositiveButton("OK", null).show();
    }

    private void exportBackup() {
        try {
            String text = store.toJson(false).toString();
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("SerieTrack", text));
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Cópia de segurança SérieTrack");
            send.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(send, "Guardar cópia de segurança"));
            toast("Cópia copiada para a área de transferência");
        } catch (Exception e) {
            toast("Erro ao exportar: " + e.getMessage());
        }
    }

    private void importBackup() {
        final EditText input = new EditText(this);
        input.setHint("Cole aqui o texto da cópia de segurança");
        input.setTextColor(TEXT);
        input.setHintTextColor(TEXT3);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setGravity(Gravity.TOP);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence c = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (c != null && c.toString().contains("SerieTrack")) input.setText(c);
            else if (c != null && c.toString().contains("\"backup\"")) input.setText(c);
        }
        dialog().setTitle("Importar cópia de segurança")
                .setView(wrapInput(input))
                .setPositiveButton("Importar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { doImport(input.getText().toString()); }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void doImport(final String text) {
        final JSONObject root;
        try {
            root = new JSONObject(text.trim());
        } catch (Exception e) {
            toast("Texto inválido");
            return;
        }
        toast("A importar…");
        bg.execute(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    if (root.has("backup")) { // formato da versão 1.0
                        JSONArray arr = root.getJSONArray("backup");
                        int ok = 0;
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            long id = o.getLong("id");
                            Store.Show s = store.getShow(id);
                            if (s == null) {
                                s = Api.show(id);
                                store.addShow(s);
                                s = store.getShow(id);
                                Thread.sleep(250);
                            }
                            store.addWatchedFromBackup(s, o.optJSONArray("watched"));
                            ok++;
                        }
                        store.save();
                        msg = ok + " séries importadas";
                    } else {
                        List<Long> missing = store.missingRemoteShows(root);
                        Map<Long, Store.Show> fetched = new HashMap<Long, Store.Show>();
                        for (Long id : missing) {
                            try { fetched.put(id, Api.show(id)); Thread.sleep(250); } catch (Exception ignored) { }
                        }
                        store.mergeRemote(root, fetched);
                        store.save();
                        msg = "Cópia importada";
                    }
                } catch (Exception e) {
                    msg = "Erro ao importar: " + e.getMessage();
                }
                final String fMsg = msg;
                ui.post(new Runnable() {
                    @Override public void run() {
                        toast(fMsg);
                        refreshVisible();
                    }
                });
            }
        });
    }

    private void showAbout() {
        ScrollView sv = new ScrollView(this);
        TextView t = tv("SérieTrack 2.0\n\n"
                + "Acompanhe séries e filmes: registe o que já viu, consulte o calendário de estreias, "
                + "crie listas e receba notificações de novos episódios (verificação a cada 4 horas).\n\n"
                + "Sugestões:\n"
                + "• Toque no círculo de um episódio para o marcar como visto.\n"
                + "• Toque longo num episódio para marcar todos até esse.\n"
                + "• No detalhe da série, «Temporadas vistas» marca temporadas completas.\n"
                + "• Toque longo numa série da lista para opções rápidas.\n\n"
                + "Dados de séries: TVmaze.com (CC BY-SA).\n"
                + "Dados de filmes: Apple iTunes Search API.\n"
                + "Os dados pessoais ficam no telemóvel e, se ativar, no seu Google Drive.", 14, TEXT2, false);
        t.setPadding(dp(24), dp(12), dp(24), dp(8));
        t.setLineSpacing(dp(2), 1f);
        sv.addView(t);
        dialog().setTitle("Sobre").setView(sv).setPositiveButton("OK", null).show();
    }

    // ======================================================================
    // boas-vindas (primeira utilização)
    // ======================================================================

    final class OnboardingScreen implements Screen {
        final FrameLayout root;

        OnboardingScreen() {
            root = new FrameLayout(MainActivity.this);
            root.setClickable(true);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF2A230E, BG, BG});
            root.setBackground(g);
            ScrollView sv = new ScrollView(MainActivity.this);
            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(28), dp(56), dp(28), dp(28));
            sv.addView(col);

            ImageView logo = new ImageView(MainActivity.this);
            logo.setImageResource(R.mipmap.ic_launcher);
            col.addView(logo, new LinearLayout.LayoutParams(dp(96), dp(96)));
            TextView name = tv("SérieTrack", 34, TEXT, true);
            name.setPadding(0, dp(16), 0, dp(4));
            col.addView(name);
            TextView tag = tv("Séries e filmes, sempre em dia.", 16, TEXT2, false);
            tag.setPadding(0, 0, 0, dp(28));
            col.addView(tag);

            String[][] feats = {
                    {"tv", "Acompanhe séries episódio a episódio"},
                    {"film", "Guarde filmes para ver e registe os vistos"},
                    {"list", "Crie listas personalizadas"},
                    {"cal", "Calendário de estreias e notificações"},
                    {"cloud", "Sincronização com a sua conta Google"}};
            for (String[] f : feats) {
                LinearLayout r = new LinearLayout(MainActivity.this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, dp(7), 0, dp(7));
                IconView ic = icon(f[0], ACCENT, 40, 8);
                ic.setBackground(round(ACCENT_DIM, 12));
                r.addView(ic);
                TextView tt = tv(f[1], 15, TEXT, false);
                tt.setPadding(dp(14), 0, 0, 0);
                r.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
                col.addView(r, new LinearLayout.LayoutParams(-1, -2));
            }

            final EditText input = dialogInput("Como gostaria de ser tratado? (opcional)", "");
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            input.setBackground(round(SURFACE2, 14));
            input.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
            ilp.topMargin = dp(24);
            col.addView(input, ilp);

            TextView start = pill("Começar", true);
            start.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    finish(input.getText().toString());
                }
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(18);
            col.addView(start, slp);

            TextView restore = pill("Já uso noutro dispositivo", false);
            restore.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    finish(input.getText().toString());
                    pickSyncFile(false);
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(10);
            col.addView(restore, rlp);
            TextView hint = tv("Para restaurar, selecione o ficheiro SerieTrack_sync.json no seu Google Drive.", 12, TEXT3, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(10), 0, 0);
            col.addView(hint);

            root.addView(sv);
        }

        void finish(String name) {
            store.userName = name.trim();
            store.saveQuiet();
            appPrefs().edit().putBoolean("onboarded", true).apply();
            popScreen();
            askNotificationPermission();
        }

        @Override public View view() { return root; }
        @Override public void render() { }
    }
}
