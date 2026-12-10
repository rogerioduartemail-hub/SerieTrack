package pt.rogerio.serietrack;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;

import java.util.List;

/** Verifica periodicamente novos episódios, estreias de filmes e sincroniza com o Google Drive. */
public class CheckJobService extends JobService {
    private volatile Thread worker;

    @Override
    public boolean onStartJob(final JobParameters params) {
        worker = new Thread(new Runnable() {
            @Override public void run() {
                boolean retry = false;
                try {
                    if (SyncManager.connected(CheckJobService.this)) SyncManager.syncNow(CheckJobService.this);
                    syncAll(CheckJobService.this, true);
                } catch (Exception e) {
                    retry = true;
                }
                jobFinished(params, retry);
            }
        });
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (worker != null) worker.interrupt();
        return true;
    }

    /** Atualiza todas as séries (API); se notify=true envia notificações dos episódios novos. */
    public static int syncAll(Context ctx, boolean notify) throws Exception {
        Store store = Store.get(ctx);
        int errors = 0;
        for (Store.Show s : store.allShows()) {
            if (Thread.currentThread().isInterrupted()) break;
            try {
                Store.Show fresh = Api.show(s.id);
                List<Store.Episode> newly = store.merge(fresh);
                if (notify && store.notificationsEnabled && s.notify) {
                    Store.Show cur = store.getShow(s.id);
                    if (cur != null) Notifier.notifyEpisodes(ctx, cur, newly);
                }
            } catch (Exception e) {
                errors++;
            }
            try { Thread.sleep(300); } catch (InterruptedException ie) { break; }
        }
        List<Store.Movie> released = store.releasedMovies();
        if (notify && store.notificationsEnabled) {
            for (Store.Movie m : released) Notifier.notifyMovie(ctx, m);
        }
        // grava já, nesta thread de fundo: o Android pode terminar o processo logo a seguir
        store.flush();
        return errors;
    }
}
