package pt.rogerio.serietrack;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.List;

/** Notificações e agendamento da verificação periódica de novos episódios. */
public final class Notifier {
    public static final String CHANNEL = "novos_episodios";
    public static final int JOB_ID = 4242;

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Novos episódios",
                        NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Aviso quando sai um novo episódio de uma série favorita");
                nm.createNotificationChannel(ch);
            }
        }
    }

    public static void schedule(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (js.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, CheckJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(4L * 60 * 60 * 1000) // a cada 4 horas
                .setPersisted(true)
                .build();
        js.schedule(job);
    }

    public static void notifyMovie(Context ctx, Store.Movie m) {
        ensureChannel(ctx);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (!nm.areNotificationsEnabled()) return;
        Intent open = new Intent(ctx, MainActivity.class);
        open.putExtra("movieId", m.id);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, (int) (m.id % 100000) + 500000, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL) : new Notification.Builder(ctx);
        nb.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Estreia: " + m.title)
                .setContentText("Já disponível · " + Store.fmtShortDate(m.release))
                .setColor(0xFFFFC83D)
                .setAutoCancel(true)
                .setContentIntent(pi);
        nm.notify((int) (m.id % 100000) + 500000, nb.build());
    }

    public static void notifyEpisodes(Context ctx, Store.Show show, List<Store.Episode> eps) {
        if (eps.isEmpty()) return;
        ensureChannel(ctx);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return;

        Intent open = new Intent(ctx, MainActivity.class);
        open.putExtra("showId", show.id);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, (int) show.id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String title;
        String text;
        if (eps.size() == 1) {
            Store.Episode e = eps.get(0);
            title = "Novo episódio: " + show.name;
            text = e.code() + (e.name.isEmpty() ? "" : " · " + e.name);
        } else {
            title = eps.size() + " novos episódios: " + show.name;
            Store.Episode a = eps.get(0), b = eps.get(eps.size() - 1);
            text = a.code() + " a " + b.code();
        }

        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL)
                : new Notification.Builder(ctx);
        nb.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setColor(0xFFFFC83D)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setCategory(Notification.CATEGORY_RECOMMENDATION);
        nm.notify((int) show.id, nb.build());
    }
}
