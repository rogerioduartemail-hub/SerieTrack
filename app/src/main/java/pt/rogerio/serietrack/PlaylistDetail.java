package pt.rogerio.serietrack;

import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import static pt.rogerio.serietrack.MainActivity.*;

/** Conteúdo de uma lista personalizada. */
final class PlaylistDetail implements Screen {
    final MainActivity a;
    final Store store;
    final String id;
    final FrameLayout root;
    final FrameLayout body;

    PlaylistDetail(MainActivity act, String id) {
        a = act;
        store = act.store;
        this.id = id;
        root = new FrameLayout(a);
        root.setBackgroundColor(BG);
        root.setClickable(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        IconView more = a.icon("more", TEXT2, 44, 10);
        more.setBackground(a.ripple(null));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Store.Playlist p = store.getPlaylist(PlaylistDetail.this.id);
                if (p != null) a.playlistMenu(p, new Runnable() {
                    @Override public void run() { a.popScreen(); }
                });
            }
        });
        Store.Playlist p = store.getPlaylist(id);
        col.addView(a.topBar(p != null ? p.name : "", more));
        body = new FrameLayout(a);
        col.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col);
        render();
    }

    @Override public View view() { return root; }

    static final class Item {
        Store.Show show;
        Store.Movie movie;
    }

    @Override
    public void render() {
        final Store.Playlist p = store.getPlaylist(id);
        body.removeAllViews();
        if (p == null) return;
        TextView t = (TextView) root.findViewWithTag("title");
        if (t != null) t.setText(p.name);

        List<Row> rows = new ArrayList<Row>();
        for (String k : p.items) {
            try {
                long iid = Long.parseLong(k.substring(2));
                Item it = new Item();
                if (k.startsWith("s:")) it.show = store.getShow(iid);
                else it.movie = store.getMovie(iid);
                if (it.show != null || it.movie != null) rows.add(new Row(0, it));
            } catch (Exception ignored) {
            }
        }
        if (rows.isEmpty()) {
            body.addView(a.emptyState("list", "Lista vazia",
                    "Abra uma série ou filme e toque em «+ Lista» para o adicionar aqui.",
                    "Pesquisar títulos", new View.OnClickListener() {
                        @Override public void onClick(View v) { a.openSearch(0); }
                    }));
            return;
        }
        TextView count = a.tv(rows.size() + (rows.size() == 1 ? " título" : " títulos") + " · toque longo para retirar", 12, TEXT3, false);
        count.setPadding(a.dp(20), a.dp(4), a.dp(20), a.dp(6));
        ListView lv = a.newList();
        lv.addHeaderView(count, null, false);
        lv.setAdapter(new RowAdapter(rows, 1, new Binder() {
            @Override public View create(int type) {
                LinearLayout row = new LinearLayout(a);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(8));
                row.setBackground(a.ripple(null));
                ImageView poster = a.poster(52, 76);
                poster.setTag("poster");
                row.addView(poster);
                LinearLayout mid = new LinearLayout(a);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setPadding(a.dp(14), 0, 0, 0);
                TextView title = a.single(a.tv("", 16, TEXT, true));
                title.setTag("t");
                mid.addView(title);
                TextView sub = a.single(a.tv("", 13, TEXT2, false));
                sub.setTag("s");
                mid.addView(sub);
                TextView chip = a.tv("", 11, ACCENT, true);
                chip.setTag("c");
                chip.setPadding(a.dp(8), a.dp(2), a.dp(8), a.dp(2));
                chip.setBackground(a.round(ACCENT_DIM, 8));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                clp.topMargin = a.dp(6);
                mid.addView(chip, clp);
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
                return row;
            }
            @Override public void bind(View v, Row r) {
                final Item it = (Item) r.data;
                long now = System.currentTimeMillis();
                ImageView poster = (ImageView) v.findViewWithTag("poster");
                TextView title = (TextView) v.findViewWithTag("t");
                TextView sub = (TextView) v.findViewWithTag("s");
                TextView chip = (TextView) v.findViewWithTag("c");
                final String key, name;
                if (it.show != null) {
                    Store.Show s = it.show;
                    key = s.key();
                    name = s.name;
                    a.images.load(s.image, poster);
                    title.setText(s.name);
                    int aired = s.airedCount(now), w = s.watchedAiredCount(now);
                    sub.setText(aired > 0 ? w + "/" + aired + " episódios vistos" : Store.status(s.status));
                    chip.setText("SÉRIE");
                } else {
                    Store.Movie m = it.movie;
                    key = m.key();
                    name = m.title;
                    a.images.load(m.image, poster);
                    title.setText(m.title);
                    sub.setText(m.watched ? "Visto em " + Store.fmtShortDate(m.watchedAt) : join(" · ", m.year, m.genre));
                    chip.setText("FILME");
                }
                v.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        if (it.show != null) a.openShow(it.show.id, it.show);
                        else a.openMovie(it.movie);
                    }
                });
                v.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View view) {
                        a.dialog().setMessage("Retirar «" + name + "» da lista «" + p.name + "»?")
                                .setPositiveButton("Retirar", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) {
                                        store.setInPlaylist(p, key, false);
                                        render();
                                    }
                                }).setNegativeButton("Cancelar", null).show();
                        return true;
                    }
                });
            }
        }));
        body.addView(lv);
    }
}
