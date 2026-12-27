package app.surubim.tv;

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
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loader de capas ultra-leve para TV com pouca RAM:
 * - Memória RAM limitada a 12 MB (RGB_565 = metade da RAM por bitmap)
 * - Cache em disco limitado a 35 MB (limpeza automática de arquivos antigos)
 * - Redimensionamento automático para no máximo 240x360
 */
public class ImageLoader {
    private static final int MAX_MEM_KB = 12 * 1024;
    private static final long MAX_DISK_BYTES = 35L * 1024L * 1024L;
    private static ImageLoader instance;

    private final LruCache<String, Bitmap> memCache;
    private final File diskDir;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());

    public static synchronized ImageLoader get(Context ctx) {
        if (instance == null) instance = new ImageLoader(ctx.getApplicationContext());
        return instance;
    }

    private ImageLoader(Context ctx) {
        diskDir = new File(ctx.getCacheDir(), "posters");
        if (!diskDir.exists()) diskDir.mkdirs();
        int capKb = AppExecutors.isLowMemoryDevice() ? (8 * 1024) : MAX_MEM_KB;
        memCache = new LruCache<String, Bitmap>(capKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
    }

    public void load(final String url, final ImageView iv) {
        if (iv == null) return;
        iv.setTag(url);
        iv.setImageBitmap(null);
        if (url == null || !url.startsWith("http")) return;
        final String key = md5(url);
        Bitmap cached = memCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            iv.setImageBitmap(cached);
            return;
        }
        final WeakReference<ImageView> ivRef = new WeakReference<>(iv);
        pool.execute(() -> {
            if (ivRef.get() == null) return;
            Bitmap bmp = loadDiskOrNet(url, key);
            if (bmp != null) {
                memCache.put(key, bmp);
                main.post(() -> {
                    ImageView target = ivRef.get();
                    if (target != null && url.equals(target.getTag())) target.setImageBitmap(bmp);
                });
            }
        });
    }

    private Bitmap loadDiskOrNet(String urlStr, String key) {
        File f = new File(diskDir, key + ".img");
        if (f.exists() && f.length() > 0) {
            f.setLastModified(System.currentTimeMillis());
            Bitmap decoded = decodeSampled(f);
            if (decoded != null) return decoded;
            try { f.delete(); } catch (Throwable ignored) {}
        }
        File tmp = new File(diskDir, key + ".tmp." + Thread.currentThread().getId());
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(6500);
                c.setReadTimeout(9000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "SurubimTV/1.0");
                int code = c.getResponseCode();
                if (code == 429 || code >= 500) {
                    if (attempt == 0) { try { Thread.sleep(320L); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (code != 200) return null;
                boolean tooLarge = false;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int n, total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 2 * 1024 * 1024) {
                            tooLarge = true;
                            break;
                        }
                        out.write(buf, 0, n);
                    }
                }
                if (tooLarge || !tmp.exists() || tmp.length() == 0) {
                    try { tmp.delete(); } catch (Throwable ignored) {}
                    if (tooLarge) return null;
                    if (attempt == 0) { try { Thread.sleep(320L); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (!tmp.renameTo(f)) {
                    try { f.delete(); } catch (Throwable ignored) {}
                    if (!tmp.renameTo(f)) {
                        Bitmap fallback = decodeSampled(tmp);
                        try { tmp.delete(); } catch (Throwable ignored) {}
                        return fallback;
                    }
                }
                trimDiskIfNeeded();
                Bitmap bmp = decodeSampled(f);
                if (bmp == null) {
                    try { f.delete(); } catch (Throwable ignored) {}
                    if (attempt == 0) { try { Thread.sleep(320L); } catch (InterruptedException ignored) {} }
                    continue;
                }
                return bmp;
            } catch (Exception e) {
                try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
                if (attempt == 0) {
                    try { Thread.sleep(320L); } catch (InterruptedException ignored) {}
                    continue;
                }
                return null;
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    private Bitmap decodeSampled(File f) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            int w = opts.outWidth, h = opts.outHeight;
            if (w <= 0 || h <= 0) return null;
            int sample = 1;
            while ((w / sample) > 260 || (h / sample) > 380) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Throwable t) {
            return null;
        }
    }

    private synchronized void trimDiskIfNeeded() {
        try {
            File[] files = diskDir.listFiles();
            if (files == null || files.length < 120) return;
            long sum = 0;
            for (File f : files) sum += f.length();
            if (sum <= MAX_DISK_BYTES) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified));
            for (File f : files) {
                sum -= f.length();
                f.delete();
                if (sum <= MAX_DISK_BYTES * 3 / 4) break;
            }
        } catch (Exception ignored) {}
    }

    public void trimMemory() {
        try {
            memCache.evictAll();
        } catch (Throwable ignored) {}
    }

    public static void trimMemoryIfInitialized() {
        ImageLoader inst = instance;
        if (inst != null) inst.trimMemory();
    }

    private String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
