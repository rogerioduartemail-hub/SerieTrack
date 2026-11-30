package pt.rogerio.serietrack;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Carregamento simples de imagens com cache em memória e em disco. */
public final class ImageLoader {
    private static ImageLoader instance;
    private final LruCache<String, Bitmap> mem;
    private final File dir;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());

    private ImageLoader(Context ctx) {
        int max = (int) (Runtime.getRuntime().maxMemory() / 8);
        mem = new LruCache<String, Bitmap>(max) {
            @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
        };
        dir = new File(ctx.getCacheDir(), "img");
        dir.mkdirs();
    }

    public static synchronized ImageLoader get(Context ctx) {
        if (instance == null) instance = new ImageLoader(ctx.getApplicationContext());
        return instance;
    }

    public void load(final String url, final ImageView iv) {
        if (iv == null) return;
        iv.setTag(R.id.img_url, url);
        if (url == null || url.isEmpty()) {
            iv.setImageBitmap(null);
            return;
        }
        Bitmap b = mem.get(url);
        if (b != null) {
            iv.setImageBitmap(b);
            return;
        }
        iv.setImageBitmap(null);
        pool.execute(new Runnable() {
            @Override public void run() {
                final Bitmap bmp = fetch(url);
                if (bmp != null) mem.put(url, bmp);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (url.equals(iv.getTag(R.id.img_url))) iv.setImageBitmap(bmp);
                    }
                });
            }
        });
    }

    private Bitmap fetch(String url) {
        File f = new File(dir, Integer.toHexString(url.hashCode()) + "_" + url.length());
        try {
            if (!f.exists()) {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                InputStream in = c.getInputStream();
                File tmp = new File(f.getPath() + ".tmp");
                FileOutputStream out = new FileOutputStream(tmp);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
                c.disconnect();
                tmp.renameTo(f);
            }
            return BitmapFactory.decodeFile(f.getPath());
        } catch (Exception e) {
            return null;
        }
    }
}
