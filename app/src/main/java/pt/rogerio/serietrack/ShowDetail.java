package pt.rogerio.serietrack;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static pt.rogerio.serietrack.MainActivity.*;

/** Detalhe de uma série: informação, temporadas e episódios. */
final class ShowDetail implements Screen {
    final MainActivity a;
    final Store store;
    final long id;
    Store.Show show;
    final FrameLayout root;
    final ListView list;
    final ProgressBar loading;
    RowAdapter adapter;
    final Set<Integer> expanded = new HashSet<Integer>();
    boolean expandedInit, summaryOpen;

    static final class SeasonHolder {
        TextView title, count;
        IconView chev;
        FrameLayout allBox;
    }

    static final class EpHolder {
        TextView code, name, date;
        FrameLayout box;
    }

    ShowDetail(MainActivity act, long id, Store.Show preview) {
        a = act;
        store = act.store;
        this.id = id;
        Store.Show fav = store.getShow(id);
        show = fav != null ? fav : preview;
        root = new FrameLayout(a);
        root.setBackgroundColor(BG);
        root.setClickable(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(a.topBar(show != null ? show.name : "", null));
        list = a.newList();
        col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(col);
        loading = a.spinner();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(a.dp(40), a.dp(40));
        lp.gravity = Gravity.CENTER;
        root.addView(loading, lp);
        loading.setVisibility(View.GONE);
        load();
    }

    @Override public View view() { return root; }

    boolean fav() { return store.isFavorite(id); }

    void load() {
        if (show == null || show.episodes.isEmpty()) loading.setVisibility(View.VISIBLE);
        if (show != null) render();
        a.bg.execute(new Runnable() {
            @Override public void run() {
                try {
                    final Store.Show fresh = Api.show(id);
                    a.ui.post(new Runnable() {
                        @Override public void run() {
                            loading.setVisibility(View.GONE);
                            if (store.isFavorite(id)) {
                                store.merge(fresh);
                                store.saveQuiet();
                                show = store.getShow(id);
                            } else {
                                show = fresh;
                            }
                            render();
                        }
                    });
                } catch (final Exception e) {
                    a.ui.post(new Runnable() {
                        @Override public void run() {
                            loading.setVisibility(View.GONE);
                            if (show == null || show.episodes.isEmpty())
                                a.toast("Não foi possível carregar a série: " + e.getMessage());
                        }
                    });
                }
            }
        });
    }

    @Override
    public void render() {
        if (store.isFavorite(id)) show = store.getShow(id);
        if (show == null) return;
        TextView t = (TextView) root.findViewWithTag("title");
        if (t != null) t.setText(show.name);
        long now = System.currentTimeMillis();

        if (!expandedInit && !show.episodes.isEmpty()) {
            expandedInit = true;
            Store.Episode next = fav() ? show.nextToWatch(now) : null;
            if (next != null) expanded.add(next.season);
            else {
                Store.Episode up = show.nextAiring(now);
                if (up != null) expanded.add(up.season);
                else expanded.add(show.episodes.get(show.episodes.size() - 1).season);
            }
        }

        List<Row> rows = new ArrayList<Row>();
        rows.add(new Row(0, show));
        int lastSeason = -1;
        for (Store.Episode e : show.episodes) {
            if (e.season != lastSeason) {
                rows.add(new Row(1, e.season));
                lastSeason = e.season;
            }
            if (expanded.contains(e.season)) rows.add(new Row(2, e));
        }
        if (show.episodes.isEmpty() && loading.getVisibility() != View.VISIBLE)
            rows.add(new Row(3, "Ainda não há episódios anunciados para esta série."));
        rows.add(new Row(3, "Dados fornecidos por TVmaze.com (CC BY-SA)"));

        if (adapter == null) {
            adapter = new RowAdapter(rows, 4, new Binder() {
                @Override public View create(int type) {
                    if (type == 0) return createHeader();
                    if (type == 1) return createSeasonRow();
                    if (type == 2) return createEpisodeRow();
                    TextView n = a.tv("", 12, TEXT3, false);
                    n.setGravity(Gravity.CENTER);
                    n.setPadding(a.dp(20), a.dp(20), a.dp(20), a.dp(12));
                    return n;
                }
                @Override public void bind(View v, Row r) {
                    if (r.type == 0) bindHeader(v);
                    else if (r.type == 1) bindSeason(v, (Integer) r.data);
                    else if (r.type == 2) bindEpisode(v, (Store.Episode) r.data);
                    else ((TextView) v).setText((String) r.data);
                }
            });
            list.setAdapter(adapter);
        } else {
            adapter.rows = rows;
            adapter.notifyDataSetChanged();
        }
    }

    // ---------------------------------------------------------------- cabeçalho

    TextView smallPill(String text) {
        TextView b = a.tv(text, 13, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(10));
        b.setBackground(a.ripple(a.roundStroke(SURFACE2, LINE, 20)));
        return b;
    }

    View createHeader() {
        LinearLayout h = new LinearLayout(a);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(8));

        LinearLayout top = new LinearLayout(a);
        ImageView p = a.poster(112, 162);
        p.setTag("poster");
        top.addView(p);
        LinearLayout info = new LinearLayout(a);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(a.dp(16), a.dp(2), 0, 0);
        TextView name = a.tv("", 21, TEXT, true);
        name.setTag("name");
        info.addView(name);
        TextView meta = a.tv("", 13, TEXT2, false);
        meta.setTag("meta");
        meta.setPadding(0, a.dp(6), 0, 0);
        meta.setLineSpacing(a.dp(2), 1f);
        info.addView(meta);
        TextView prog = a.tv("", 13, ACCENT, true);
        prog.setTag("prog");
        prog.setPadding(0, a.dp(8), 0, 0);
        info.addView(prog);
        ProgressBar bar = a.hbar();
        bar.setTag("bar");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, a.dp(5));
        blp.topMargin = a.dp(6);
        info.addView(bar, blp);
        top.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        h.addView(top);

        LinearLayout actions = new LinearLayout(a);
        actions.setTag("actions");
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, a.dp(16), 0, 0);
        h.addView(actions);

        LinearLayout actions2 = new LinearLayout(a);
        actions2.setTag("actions2");
        actions2.setPadding(0, a.dp(10), 0, a.dp(4));
        h.addView(actions2);

        TextView next = a.tv("", 14, TEXT, false);
        next.setTag("next");
        next.setPadding(a.dp(14), a.dp(12), a.dp(14), a.dp(12));
        next.setBackground(a.round(SURFACE, 12));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = a.dp(10);
        h.addView(next, nlp);

        TextView sum = a.tv("", 14, TEXT2, false);
        sum.setTag("summary");
        sum.setLineSpacing(a.dp(3), 1f);
        sum.setPadding(0, a.dp(14), 0, 0);
        h.addView(sum);
        return h;
    }

    void bindHeader(View v) {
        final Store.Show s = show;
        long now = System.currentTimeMillis();
        a.images.load(s.image, (ImageView) v.findViewWithTag("poster"));
        ((TextView) v.findViewWithTag("name")).setText(s.name);
        StringBuilder meta = new StringBuilder(join(" · ", year(s.premiered), s.network));
        meta.append(meta.length() > 0 ? "\n" : "").append(Store.status(s.status));
        if (s.rating > 0) meta.append(String.format(Locale.ROOT, " · ★ %.1f", s.rating));
        if (!s.genres.isEmpty()) meta.append("\n").append(s.genres);
        ((TextView) v.findViewWithTag("meta")).setText(meta.toString());

        int aired = s.airedCount(now), w = s.watchedAiredCount(now);
        TextView prog = (TextView) v.findViewWithTag("prog");
        ProgressBar bar = (ProgressBar) v.findViewWithTag("bar");
        boolean fav = fav();
        if (fav && aired > 0) {
            prog.setVisibility(View.VISIBLE);
            bar.setVisibility(View.VISIBLE);
            prog.setText(w + " de " + aired + " episódios vistos");
            bar.setProgress((int) (1000L * w / aired));
        } else {
            prog.setVisibility(fav || s.episodes.isEmpty() ? View.GONE : View.VISIBLE);
            prog.setText(s.episodes.size() + " episódios · " + s.seasons().size() + " temporadas");
            bar.setVisibility(View.GONE);
        }

        // linha 1: adicionar/remover, notificações, mais
        LinearLayout actions = (LinearLayout) v.findViewWithTag("actions");
        actions.removeAllViews();
        TextView favBtn = a.pill(fav ? "✓ Nas minhas séries" : "+ Adicionar às minhas séries", !fav);
        favBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (fav()) a.confirmRemoveShow(id, s.name, null);
                else a.addShow(id, true, null);
            }
        });
        actions.addView(favBtn, new LinearLayout.LayoutParams(0, -2, 1));
        if (fav) {
            IconView bell = new IconView(a, "bell", s.notify ? ACCENT : TEXT3);
            bell.setFilled(s.notify);
            bell.setPadding(a.dp(11), a.dp(11), a.dp(11), a.dp(11));
            bell.setBackground(a.ripple(a.roundStroke(SURFACE2, LINE, 22)));
            bell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    store.setNotify(s, !s.notify);
                    a.toast(s.notify ? "Notificações ativadas para esta série" : "Notificações desativadas para esta série");
                    render();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(44), a.dp(44));
            lp.leftMargin = a.dp(8);
            actions.addView(bell, lp);
        }
        IconView more = new IconView(a, "more", TEXT2);
        more.setPadding(a.dp(11), a.dp(11), a.dp(11), a.dp(11));
        more.setBackground(a.ripple(null));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { menu(); }
        });
        actions.addView(more, new LinearLayout.LayoutParams(a.dp(40), a.dp(44)));

        // linha 2: onde ver, listas, temporadas
        LinearLayout actions2 = (LinearLayout) v.findViewWithTag("actions2");
        actions2.removeAllViews();
        TextView where = smallPill("Onde ver");
        where.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { a.whereToWatch(s.name, s.network, false); }
        });
        actions2.addView(where, new LinearLayout.LayoutParams(0, -2, 1));
        TextView lists = smallPill("+ Lista");
        lists.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                ensureFav(new Runnable() {
                    @Override public void run() { a.addToPlaylists(show.key(), show.name); }
                });
            }
        });
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1);
        l2.leftMargin = a.dp(8);
        actions2.addView(lists, l2);
        TextView seasons = smallPill("Temporadas vistas");
        seasons.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                ensureFav(new Runnable() {
                    @Override public void run() { a.seasonsDialog(show, null); }
                });
            }
        });
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(0, -2, 1.5f);
        l3.leftMargin = a.dp(8);
        actions2.addView(seasons, l3);

        TextView next = (TextView) v.findViewWithTag("next");
        Store.Episode toWatch = fav ? s.nextToWatch(now) : null;
        Store.Episode airing = s.nextAiring(now);
        StringBuilder nb = new StringBuilder();
        if (toWatch != null) nb.append("Por ver: ").append(toWatch.code()).append(toWatch.name.isEmpty() ? "" : " · " + toWatch.name);
        if (airing != null) {
            if (nb.length() > 0) nb.append("\n");
            nb.append("Próximo episódio: ").append(airing.code()).append(" · ").append(Store.fmtDateTime(airing.airstamp));
        }
        if (nb.length() == 0) next.setVisibility(View.GONE);
        else {
            next.setVisibility(View.VISIBLE);
            next.setText(nb.toString());
        }

        final TextView sum = (TextView) v.findViewWithTag("summary");
        String text = html(s.summary);
        sum.setText(text.isEmpty() ? "Sem sinopse disponível." : text);
        applySummary(sum);
        sum.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                summaryOpen = !summaryOpen;
                applySummary(sum);
            }
        });
    }

    void applySummary(TextView sum) {
        sum.setMaxLines(summaryOpen ? Integer.MAX_VALUE : 4);
        sum.setEllipsize(summaryOpen ? null : TextUtils.TruncateAt.END);
    }

    // ---------------------------------------------------------------- temporadas

    View createSeasonRow() {
        LinearLayout outer = new LinearLayout(a);
        outer.setOrientation(LinearLayout.VERTICAL);
        View sep = new View(a);
        sep.setBackgroundColor(LINE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 1);
        slp.leftMargin = a.dp(16);
        slp.rightMargin = a.dp(16);
        outer.addView(sep, slp);

        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(16), a.dp(6), a.dp(12), a.dp(6));
        SeasonHolder h = new SeasonHolder();
        h.chev = new IconView(a, "chev", TEXT2);
        row.addView(h.chev, new LinearLayout.LayoutParams(a.dp(22), a.dp(22)));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(a.dp(12), a.dp(8), 0, a.dp(8));
        h.title = a.tv("", 16, TEXT, true);
        mid.addView(h.title);
        h.count = a.tv("", 12, TEXT2, false);
        mid.addView(h.count);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        h.allBox = a.circleButton("check", false, 38);
        row.addView(h.allBox);
        outer.addView(row);
        outer.setBackground(a.ripple(null));
        outer.setTag(h);
        return outer;
    }

    void bindSeason(View v, final int season) {
        SeasonHolder h = (SeasonHolder) v.getTag();
        long now = System.currentTimeMillis();
        int total = 0, aired = 0, w = 0;
        for (Store.Episode e : show.episodes) {
            if (e.season != season) continue;
            total++;
            if (e.aired(now)) aired++;
            if (show.watched.contains(e.id)) w++;
        }
        h.chev.setKind(expanded.contains(season) ? "chevup" : "chev");
        h.title.setText("Temporada " + season);
        String cnt = total + (total == 1 ? " episódio" : " episódios");
        if (fav()) cnt = w + "/" + aired + " vistos · " + cnt;
        if (aired < total) cnt += " · " + (total - aired) + " por estrear";
        h.count.setText(cnt);
        final boolean complete = aired > 0 && w >= aired;
        h.allBox.setVisibility(aired > 0 ? View.VISIBLE : View.INVISIBLE);
        a.setCircle(h.allBox, "check", complete, 38);
        h.allBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                ensureFav(new Runnable() {
                    @Override public void run() {
                        store.setSeasonWatched(show, season, !complete);
                        a.toast(!complete ? "Temporada " + season + " marcada como vista" : "Temporada " + season + " desmarcada");
                        render();
                    }
                });
            }
        });
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (expanded.contains(season)) expanded.remove(season);
                else expanded.add(season);
                render();
            }
        });
    }

    // ---------------------------------------------------------------- episódios

    View createEpisodeRow() {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(50), a.dp(8), a.dp(14), a.dp(8));
        row.setBackground(a.ripple(null));
        EpHolder h = new EpHolder();
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        h.code = a.tv("", 12, ACCENT, true);
        line.addView(h.code);
        h.name = single(a.tv("", 15, TEXT, false));
        h.name.setPadding(a.dp(8), 0, 0, 0);
        line.addView(h.name, new LinearLayout.LayoutParams(0, -2, 1));
        mid.addView(line);
        h.date = a.tv("", 12, TEXT3, false);
        h.date.setPadding(0, a.dp(2), 0, 0);
        mid.addView(h.date);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        h.box = new FrameLayout(a);
        IconView chk = new IconView(a, "check", TEXT3);
        chk.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8));
        h.box.addView(chk, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(34), a.dp(34));
        lp.leftMargin = a.dp(10);
        row.addView(h.box, lp);
        row.setTag(h);
        return row;
    }

    private static TextView single(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    void bindEpisode(View v, final Store.Episode e) {
        EpHolder h = (EpHolder) v.getTag();
        long now = System.currentTimeMillis();
        final boolean aired = e.aired(now);
        final boolean seen = show.watched.contains(e.id);
        h.code.setText(String.format(Locale.ROOT, "E%02d", e.number));
        h.name.setText(e.name.isEmpty() ? "Episódio " + e.number : e.name);
        h.name.setTextColor(seen ? TEXT2 : TEXT);
        String date;
        if (e.airstamp > 0) date = aired ? Store.fmtDate(e.airstamp) : "Estreia " + Store.fmtDateTime(e.airstamp);
        else date = e.airdate.isEmpty() ? "Data por anunciar" : e.airdate;
        if (e.runtime > 0) date += " · " + e.runtime + " min";
        h.date.setText(date);
        h.date.setTextColor(aired ? TEXT3 : ACCENT);
        IconView chk = (IconView) h.box.getChildAt(0);
        if (seen) {
            chk.setColor(ON_ACCENT);
            h.box.setBackground(a.round(ACCENT, 17));
        } else {
            chk.setColor(aired ? TEXT3 : 0x33FFFFFF);
            h.box.setBackground(a.roundStroke(Color.TRANSPARENT, aired ? TEXT3 : 0x22FFFFFF, 17));
        }
        h.box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!aired && !seen) {
                    a.toast("Este episódio ainda não foi emitido");
                    return;
                }
                ensureFav(new Runnable() {
                    @Override public void run() {
                        store.setWatched(show, e, !seen);
                        render();
                    }
                });
            }
        });
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { episodeDialog(e); }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                if (!aired) return false;
                ensureFav(new Runnable() {
                    @Override public void run() {
                        store.watchUpTo(show, e);
                        a.toast("Marcados como vistos até " + e.code());
                        render();
                    }
                });
                return true;
            }
        });
    }

    void episodeDialog(final Store.Episode e) {
        long now = System.currentTimeMillis();
        final boolean aired = e.aired(now);
        final boolean seen = show.watched.contains(e.id);
        StringBuilder msg = new StringBuilder();
        if (e.airstamp > 0) msg.append(aired ? "Emitido: " : "Estreia: ").append(Store.fmtDateTime(e.airstamp));
        else msg.append("Data por anunciar");
        if (e.runtime > 0) msg.append(" · ").append(e.runtime).append(" min");
        String sum = html(e.summary);
        msg.append("\n\n").append(sum.isEmpty() ? "Sem sinopse disponível." : sum);
        AlertDialog.Builder b = a.dialog()
                .setTitle(e.code() + (e.name.isEmpty() ? "" : " · " + e.name))
                .setMessage(msg.toString())
                .setNegativeButton("Fechar", null);
        if (aired || seen) {
            b.setPositiveButton(seen ? "Não visto" : "Marcar como visto", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    ensureFav(new Runnable() {
                        @Override public void run() {
                            store.setWatched(show, e, !seen);
                            render();
                        }
                    });
                }
            });
        }
        if (aired) {
            b.setNeutralButton("Vistos até aqui", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    ensureFav(new Runnable() {
                        @Override public void run() {
                            store.watchUpTo(show, e);
                            render();
                        }
                    });
                }
            });
        }
        b.show();
    }

    /** Garante que a série está na coleção antes de registar progresso. */
    void ensureFav(final Runnable r) {
        if (fav()) {
            r.run();
            return;
        }
        a.addShow(id, false, new MainActivity.ShowCallback() {
            @Override public void done(Store.Show s) {
                show = store.getShow(id);
                r.run();
            }
        });
    }

    void menu() {
        final boolean fav = fav();
        String[] items = {
                "Marcar temporadas vistas…",
                "Marcar toda a série como vista",
                "Desmarcar todos os episódios",
                "Adicionar a uma lista…",
                "Abrir página da série",
                "Procurar trailer no YouTube"};
        a.dialog().setTitle(show.name).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                switch (which) {
                    case 0:
                        ensureFav(new Runnable() {
                            @Override public void run() { a.seasonsDialog(show, null); }
                        });
                        break;
                    case 1:
                        ensureFav(new Runnable() {
                            @Override public void run() {
                                store.markAllWatched(show);
                                a.toast("Série marcada como vista");
                                render();
                            }
                        });
                        break;
                    case 2:
                        if (!fav) return;
                        a.dialog().setMessage("Desmarcar todos os episódios vistos de «" + show.name + "»?")
                                .setPositiveButton("Desmarcar", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d2, int w) {
                                        store.clearWatched(show);
                                        render();
                                    }
                                }).setNegativeButton("Cancelar", null).show();
                        break;
                    case 3:
                        ensureFav(new Runnable() {
                            @Override public void run() { a.addToPlaylists(show.key(), show.name); }
                        });
                        break;
                    case 4:
                        a.openUrl(show.url.isEmpty() ? "https://www.tvmaze.com/shows/" + show.id : show.url);
                        break;
                    default:
                        a.openUrl("https://www.youtube.com/results?search_query=" + Uri.encode(show.name + " trailer"));
                }
            }
        }).show();
    }
}
