package pt.rogerio.serietrack;

import android.content.DialogInterface;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static pt.rogerio.serietrack.MainActivity.*;

/** Detalhe de um filme. */
final class MovieDetail implements Screen {
    final MainActivity a;
    final Store store;
    Store.Movie movie;
    final FrameLayout root;
    final LinearLayout body;
    boolean summaryOpen;

    MovieDetail(MainActivity act, Store.Movie m) {
        a = act;
        store = act.store;
        Store.Movie stored = store.getMovie(m.id);
        movie = stored != null ? stored : m;
        root = new FrameLayout(a);
        root.setBackgroundColor(BG);
        root.setClickable(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        IconView more = a.icon("more", TEXT2, 44, 10);
        more.setBackground(a.ripple(null));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { menu(); }
        });
        col.addView(a.topBar(movie.title, more));
        ScrollView sv = new ScrollView(a);
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(28));
        sv.addView(body);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col);
        render();
    }

    @Override public View view() { return root; }

    boolean inLib() { return store.hasMovie(movie.id); }

    @Override
    public void render() {
        Store.Movie stored = store.getMovie(movie.id);
        if (stored != null) movie = stored;
        final Store.Movie m = movie;
        body.removeAllViews();
        long now = System.currentTimeMillis();

        LinearLayout top = new LinearLayout(a);
        ImageView p = a.poster(124, 186);
        a.images.load(m.image, p);
        top.addView(p);
        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(a.dp(16), a.dp(2), 0, 0);
        info.addView(a.tv(m.title, 21, TEXT, true));
        TextView meta = a.tv(join("\n", join(" · ", m.year, m.duration(), m.advisory), m.genre,
                m.director.isEmpty() ? "" : "Realização: " + m.director), 13, TEXT2, false);
        meta.setPadding(0, a.dp(6), 0, 0);
        meta.setLineSpacing(a.dp(2), 1f);
        info.addView(meta);
        TextView state = a.tv("", 13, ACCENT, true);
        state.setPadding(0, a.dp(10), 0, 0);
        if (m.watched && inLib()) state.setText("✓ Visto em " + Store.fmtShortDate(m.watchedAt));
        else if (m.release > now) state.setText("Estreia " + Store.fmtDate(m.release));
        else if (inLib()) state.setText("Na sua lista de filmes por ver");
        else state.setVisibility(View.GONE);
        info.addView(state);
        top.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(top);

        // ações
        LinearLayout row1 = new LinearLayout(a);
        row1.setPadding(0, a.dp(18), 0, 0);
        final boolean lib = inLib();
        TextView watch = a.pill(m.watched && lib ? "✓ Visto" : "Marcar como visto", !(m.watched && lib));
        watch.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!inLib()) store.addMovie(m);
                Store.Movie cur = store.getMovie(m.id);
                store.setMovieWatched(cur, !cur.watched);
                a.toast(cur.watched ? "Marcado como visto" : "Marcado como não visto");
                render();
            }
        });
        row1.addView(watch, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = a.pill(lib ? "Na coleção ✓" : "+ Quero ver", false);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (inLib()) a.confirmRemoveMovie(m, null);
                else {
                    store.addMovie(m);
                    a.toast("«" + m.title + "» adicionado aos seus filmes");
                    render();
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = a.dp(10);
        row1.addView(add, lp);
        body.addView(row1);

        LinearLayout row2 = new LinearLayout(a);
        row2.setPadding(0, a.dp(10), 0, 0);
        TextView where = a.pill("Onde ver", false);
        where.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.whereToWatch(m.title, "", true); }
        });
        row2.addView(where, new LinearLayout.LayoutParams(0, -2, 1));
        TextView list = a.pill("+ Lista", false);
        list.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!inLib()) store.addMovie(m);
                a.addToPlaylists(m.key(), m.title);
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, -2, 1);
        lp2.leftMargin = a.dp(10);
        row2.addView(list, lp2);
        body.addView(row2);

        TextView h = a.tv("Sinopse", 16, TEXT, true);
        h.setPadding(0, a.dp(22), 0, a.dp(6));
        body.addView(h);
        final TextView sum = a.tv(m.summary.isEmpty() ? "Sem sinopse disponível." : m.summary, 14, TEXT2, false);
        sum.setLineSpacing(a.dp(3), 1f);
        sum.setMaxLines(summaryOpen ? Integer.MAX_VALUE : 8);
        sum.setEllipsize(summaryOpen ? null : TextUtils.TruncateAt.END);
        sum.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                summaryOpen = !summaryOpen;
                sum.setMaxLines(summaryOpen ? Integer.MAX_VALUE : 8);
                sum.setEllipsize(summaryOpen ? null : TextUtils.TruncateAt.END);
            }
        });
        body.addView(sum);

        TextView credit = a.tv("Dados de filmes: Apple iTunes", 12, TEXT3, false);
        credit.setGravity(Gravity.CENTER);
        credit.setPadding(0, a.dp(24), 0, 0);
        body.addView(credit);
    }

    void menu() {
        final Store.Movie m = movie;
        String[] items = {"Procurar trailer no YouTube", "Ver na Apple TV / iTunes", inLib() ? "Remover dos meus filmes" : "Adicionar aos meus filmes"};
        a.dialog().setTitle(m.title).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) a.openUrl("https://www.youtube.com/results?search_query=" + Uri.encode(m.title + " " + m.year + " trailer"));
                else if (which == 1) {
                    if (m.url.isEmpty()) a.toast("Ligação indisponível");
                    else a.openUrl(m.url);
                } else {
                    if (inLib()) a.confirmRemoveMovie(m, null);
                    else {
                        store.addMovie(m);
                        render();
                    }
                }
            }
        }).show();
    }
}
