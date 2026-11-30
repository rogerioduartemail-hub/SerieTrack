package pt.rogerio.serietrack;

import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import static pt.rogerio.serietrack.MainActivity.*;

/** Pesquisa de séries (TVmaze) e filmes (iTunes). */
final class SearchScreen implements Screen {
    final MainActivity a;
    final Store store;
    int mode; // 0 séries, 1 filmes
    final FrameLayout root;
    final EditText input;
    final TextView[] seg = new TextView[2];
    final ListView list;
    final ProgressBar progress;
    final TextView msg;
    List<Object> results = new ArrayList<Object>();
    String lastQuery = "";
    int searchSeq;

    SearchScreen(MainActivity act, int mode) {
        a = act;
        store = act.store;
        this.mode = mode;
        root = new FrameLayout(a);
        root.setBackgroundColor(BG);
        root.setClickable(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);

        // barra de pesquisa
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(a.dp(6), a.dp(8), a.dp(16), a.dp(4));
        IconView back = a.icon("back", TEXT, 48, 12);
        back.setBackground(a.ripple(null));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.popScreen(); }
        });
        top.addView(back);
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(a.round(SURFACE2, 14));
        bar.setPadding(a.dp(12), 0, a.dp(6), 0);
        bar.addView(a.icon("search", TEXT2, 22, 0));
        input = new EditText(a);
        input.setHintTextColor(TEXT3);
        input.setTextColor(TEXT);
        input.setTextSize(16);
        input.setBackground(null);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setPadding(a.dp(10), a.dp(12), a.dp(10), a.dp(12));
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                search(v.getText().toString());
                return true;
            }
        });
        bar.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(bar, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(top);

        // seletor séries / filmes
        LinearLayout segBox = new LinearLayout(a);
        segBox.setBackground(a.round(SURFACE, 20));
        segBox.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
        String[] labels = {"Séries", "Filmes"};
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            TextView t = a.tv(labels[i], 14, TEXT2, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, a.dp(8), 0, a.dp(8));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setMode(idx); }
            });
            seg[i] = t;
            segBox.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(a.dp(16), a.dp(8), a.dp(16), a.dp(6));
        col.addView(segBox, slp);

        progress = a.spinner();
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(a.dp(36), a.dp(36));
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.topMargin = a.dp(16);
        col.addView(progress, plp);

        msg = a.tv("", 14, TEXT2, false);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(a.dp(32), a.dp(24), a.dp(32), a.dp(8));
        col.addView(msg);

        list = a.newList();
        col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col);
        applyMode();
        a.showKeyboard(input);
    }

    @Override public View view() { return root; }

    void setMode(int m) {
        if (m == mode) return;
        mode = m;
        applyMode();
        String q = input.getText().toString().trim();
        results = new ArrayList<Object>();
        renderResults();
        if (!q.isEmpty()) search(q);
    }

    void applyMode() {
        for (int i = 0; i < 2; i++) {
            boolean on = i == mode;
            seg[i].setTextColor(on ? ON_ACCENT : TEXT2);
            seg[i].setBackground(on ? a.round(ACCENT, 16) : null);
        }
        input.setHint(mode == 0 ? "Nome da série…" : "Título do filme…");
        if (results.isEmpty() && input.getText().length() == 0) {
            msg.setVisibility(View.VISIBLE);
            msg.setText(mode == 0
                    ? "Pesquise por título (ex.: «The Bear», «Slow Horses»).\nDados: TVmaze.com"
                    : "Pesquise por título (ex.: «Oppenheimer», «Dune»).\nDados: Apple iTunes");
        }
    }

    void search(String q) {
        final String query = q.trim();
        if (query.isEmpty()) return;
        lastQuery = query;
        a.hideKeyboard(input);
        progress.setVisibility(View.VISIBLE);
        msg.setVisibility(View.GONE);
        results = new ArrayList<Object>();
        renderResults();
        final int seq = ++searchSeq;
        final int m = mode;
        a.bg.execute(new Runnable() {
            @Override public void run() {
                List<Object> res = null;
                String err = null;
                try {
                    res = new ArrayList<Object>();
                    if (m == 0) res.addAll(Api.search(query));
                    else res.addAll(Api.searchMovies(query));
                } catch (Exception e) {
                    res = null;
                    err = e.getMessage();
                }
                final List<Object> fRes = res;
                final String fErr = err;
                a.ui.post(new Runnable() {
                    @Override public void run() {
                        if (seq != searchSeq) return;
                        progress.setVisibility(View.GONE);
                        if (fRes == null) {
                            msg.setVisibility(View.VISIBLE);
                            msg.setText("Não foi possível pesquisar. Verifique a ligação à Internet.\n(" + fErr + ")");
                            return;
                        }
                        results = fRes;
                        if (fRes.isEmpty()) {
                            msg.setVisibility(View.VISIBLE);
                            msg.setText("Sem resultados para «" + query + "».");
                        }
                        renderResults();
                    }
                });
            }
        });
    }

    @Override
    public void render() { renderResults(); }

    void renderResults() {
        List<Row> rows = new ArrayList<Row>();
        for (Object o : results) rows.add(new Row(o instanceof Store.Movie ? 1 : 0, o));
        list.setAdapter(new RowAdapter(rows, 2, new Binder() {
            @Override public View create(int type) { return type == 1 ? a.createMovieRow() : createShowRow(); }
            @Override public void bind(View v, Row r) {
                if (r.type == 1) a.bindMovieRow(v, (Store.Movie) r.data, false);
                else bindShowRow(v, (Store.Show) r.data);
            }
        }));
    }

    View createShowRow() {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(16), a.dp(8), a.dp(12), a.dp(8));
        row.setBackground(a.ripple(null));
        ImageView poster = a.poster(58, 84);
        poster.setTag("p");
        row.addView(poster);
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(a.dp(14), 0, a.dp(8), 0);
        TextView title = a.tv("", 16, TEXT, true);
        title.setMaxLines(2);
        title.setTag("t");
        mid.addView(title);
        TextView sub = a.single(a.tv("", 13, TEXT2, false));
        sub.setTag("s");
        mid.addView(sub);
        TextView st = a.single(a.tv("", 12, TEXT3, false));
        st.setTag("st");
        st.setPadding(0, a.dp(2), 0, 0);
        mid.addView(st);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        FrameLayout add = a.circleButton("plus", false, 44);
        add.setTag("add");
        row.addView(add);
        return row;
    }

    void bindShowRow(View v, final Store.Show s) {
        a.images.load(s.image, (ImageView) v.findViewWithTag("p"));
        ((TextView) v.findViewWithTag("t")).setText(s.name);
        ((TextView) v.findViewWithTag("s")).setText(join(" · ", year(s.premiered), s.network));
        ((TextView) v.findViewWithTag("st")).setText(join(" · ", Store.status(s.status), s.genres));
        FrameLayout add = (FrameLayout) v.findViewWithTag("add");
        boolean fav = store.isFavorite(s.id);
        a.setCircle(add, fav ? "check" : "plus", fav, 44);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (store.isFavorite(s.id)) a.confirmRemoveShow(s.id, s.name, null);
                else a.addShow(s.id, true, null);
            }
        });
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { a.openShow(s.id, s); }
        });
    }
}
