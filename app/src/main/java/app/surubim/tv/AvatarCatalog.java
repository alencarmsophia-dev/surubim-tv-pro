package app.surubim.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Catálogo unificado de avatares SURUBIM para Android TV (1 GB RAM safe, RGB_565 256px).
 * Mesmos IDs canônicos do app mobile ("orig:surubim", "tmdb:tv:1399", etc.) para sync R$ 0.
 */
public final class AvatarCatalog {

    public static final String CAT_ORIGINALS = "Originais SURUBIM";
    public static final String CAT_SERIES    = "Séries Icônicas";
    public static final String CAT_KIDS      = "Animações & Kids";

    public static final class AvatarOption {
        public final String id;
        public final String label;
        public final String category;
        public final boolean kidsSafe;
        public final int drawableRes;

        public AvatarOption(String id, String label, String category, boolean kidsSafe, int drawableRes) {
            this.id = id;
            this.label = label;
            this.category = category;
            this.kidsSafe = kidsSafe;
            this.drawableRes = drawableRes;
        }
    }

    public interface BitmapCallback {
        void onLoaded(String avatarId, Bitmap bmp);
    }

    private static final String PREFS_PATHS = "surubim_tmdb_av_paths_v1";
    private static final long PATH_TTL_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final int TARGET_PX = 256;
    private static final String[] BACKUP_TMDB_KEYS = {
            "1924847c6776ef394022cf35008ba82a",
            "2e4bd757a343b15583010602138e0449",
            "b95bdc9e78102031215f116958e07f70"
    };

    private static final ExecutorService IO_EXEC = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> MEM_CACHE = new LruCache<>(16);
    private static final Map<String, List<BitmapCallback>> IN_FLIGHT = new HashMap<>();
    private static int keyCursor = 0;

    private static List<AvatarOption> ALL_OPTIONS;

    private AvatarCatalog() {}

    public static synchronized List<AvatarOption> getAllOptions() {
        if (ALL_OPTIONS == null) {
            List<AvatarOption> list = new ArrayList<>();
            // 1. Originais SURUBIM
            list.add(new AvatarOption("orig:surubim", "Surubim", CAT_ORIGINALS, true, R.drawable.av_orig_surubim));
            list.add(new AvatarOption("orig:leao",    "Leão",    CAT_ORIGINALS, true, R.drawable.av_orig_leao));
            list.add(new AvatarOption("orig:astro",   "Astro",   CAT_ORIGINALS, true, R.drawable.av_orig_astro));
            list.add(new AvatarOption("orig:raposa",  "Raposa",  CAT_ORIGINALS, true, R.drawable.av_orig_raposa));
            list.add(new AvatarOption("orig:panda",   "Panda",   CAT_ORIGINALS, true, R.drawable.av_orig_panda));
            list.add(new AvatarOption("orig:coruja",  "Coruja",  CAT_ORIGINALS, true, R.drawable.av_orig_coruja));
            list.add(new AvatarOption("mono",         "Inicial", CAT_ORIGINALS, true, 0));

            // 2. Séries Icônicas (TMDB — ocultadas automaticamente no Perfil Kids)
            list.add(new AvatarOption("tmdb:tv:1399",   "Game of Thrones", CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:1396",   "Breaking Bad",    CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:66732",  "Stranger Things", CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:100088", "The Last of Us",  CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:60574",  "Peaky Blinders",  CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:71446",  "La Casa de Papel",CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:71912",  "The Witcher",     CAT_SERIES, false, 0));
            list.add(new AvatarOption("tmdb:tv:119051", "Wandinha",        CAT_SERIES, false, 0));

            // 3. Animações & Kids (TMDB — classificação livre)
            list.add(new AvatarOption("tmdb:tv:387",   "Bob Esponja",   CAT_KIDS, true, 0));
            list.add(new AvatarOption("tmdb:tv:82728", "Bluey",         CAT_KIDS, true, 0));
            list.add(new AvatarOption("tmdb:tv:60572", "Pokémon",       CAT_KIDS, true, 0));
            list.add(new AvatarOption("tmdb:tv:40075", "Gravity Falls", CAT_KIDS, true, 0));

            ALL_OPTIONS = list;
        }
        return ALL_OPTIONS;
    }

    public static List<AvatarOption> getByCategory(String category, boolean kidsOnly) {
        List<AvatarOption> out = new ArrayList<>();
        for (AvatarOption opt : getAllOptions()) {
            if (!category.equals(opt.category)) continue;
            if (kidsOnly && !opt.kidsSafe) continue;
            out.add(opt);
        }
        return out;
    }

    public static String labelFor(String avatarId) {
        if (avatarId == null || avatarId.isEmpty() || "mono".equals(avatarId)) return "Inicial";
        for (AvatarOption opt : getAllOptions()) {
            if (opt.id.equals(avatarId)) return opt.label;
        }
        if ("lion".equals(avatarId)) return "Leão Clássico";
        if ("astro".equals(avatarId)) return "Astro Clássico";
        if ("fox".equals(avatarId)) return "Raposa Clássica";
        if ("owl".equals(avatarId)) return "Coruja Clássica";
        if ("cat".equals(avatarId)) return "Gato Clássico";
        if ("robot".equals(avatarId)) return "Robô Clássico";
        return "Personalizado";
    }

    public static int resolveLocalDrawable(String avatarId) {
        if (avatarId == null || avatarId.isEmpty() || "mono".equals(avatarId)) return 0;
        switch (avatarId) {
            case "orig:surubim": return R.drawable.av_orig_surubim;
            case "orig:leao":    return R.drawable.av_orig_leao;
            case "orig:astro":   return R.drawable.av_orig_astro;
            case "orig:raposa":  return R.drawable.av_orig_raposa;
            case "orig:panda":   return R.drawable.av_orig_panda;
            case "orig:coruja":  return R.drawable.av_orig_coruja;
            case "lion":  return R.drawable.av_lion;
            case "astro": return R.drawable.av_astro;
            case "cat":   return R.drawable.av_cat;
            case "fox":   return R.drawable.av_fox;
            case "robot": return R.drawable.av_robot;
            case "owl":   return R.drawable.av_owl;
            default: return 0;
        }
    }

    public static Bitmap getCachedBitmap(String avatarId) {
        if (avatarId == null || avatarId.isEmpty() || "mono".equals(avatarId)) return null;
        synchronized (MEM_CACHE) {
            Bitmap b = MEM_CACHE.get(avatarId);
            return (b != null && !b.isRecycled()) ? b : null;
        }
    }

    public static void loadBitmapAsync(Context ctx, final String avatarId, final BitmapCallback cb) {
        if (ctx == null || avatarId == null || avatarId.isEmpty() || "mono".equals(avatarId)) {
            if (cb != null) cb.onLoaded(avatarId, null);
            return;
        }
        Bitmap cached = getCachedBitmap(avatarId);
        if (cached != null) {
            if (cb != null) cb.onLoaded(avatarId, cached);
            return;
        }
        final Context app = ctx.getApplicationContext();
        synchronized (IN_FLIGHT) {
            List<BitmapCallback> waiters = IN_FLIGHT.get(avatarId);
            if (waiters != null) {
                if (cb != null) waiters.add(cb);
                return;
            }
            waiters = new ArrayList<>();
            if (cb != null) waiters.add(cb);
            IN_FLIGHT.put(avatarId, waiters);
        }

        IO_EXEC.execute(() -> {
            Bitmap result = null;
            try {
                int localRes = resolveLocalDrawable(avatarId);
                if (localRes != 0) {
                    result = decodeResourceSafe(app, localRes);
                } else if (avatarId.startsWith("tmdb:")) {
                    result = loadTmdbAvatarSync(app, avatarId);
                }
            } catch (Throwable ignored) {}

            if (result != null && !result.isRecycled()) {
                synchronized (MEM_CACHE) {
                    MEM_CACHE.put(avatarId, result);
                }
            }
            final Bitmap finalBmp = result;
            final List<BitmapCallback> toNotify;
            synchronized (IN_FLIGHT) {
                toNotify = IN_FLIGHT.remove(avatarId);
            }
            if (toNotify != null && !toNotify.isEmpty()) {
                MAIN.post(() -> {
                    for (BitmapCallback w : toNotify) {
                        try { w.onLoaded(avatarId, finalBmp); } catch (Throwable ignored) {}
                    }
                });
            }
        });
    }

    private static Bitmap decodeResourceSafe(Context app, int resId) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(app.getResources(), resId, bounds);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = calcSampleSize(bounds.outWidth, bounds.outHeight, TARGET_PX);
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeResource(app.getResources(), resId, opts);
        } catch (OutOfMemoryError oom) {
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 4;
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                return BitmapFactory.decodeResource(app.getResources(), resId, opts);
            } catch (Throwable ignored) { return null; }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File avatarDiskFile(Context app, String avatarId) {
        File dir = new File(app.getCacheDir(), "surubim_avatars");
        if (!dir.exists()) dir.mkdirs();
        String safe = avatarId.replaceAll("[^a-zA-Z0-9_\\-]", "_");
        return new File(dir, safe + ".jpg");
    }

    private static Bitmap loadTmdbAvatarSync(Context app, String avatarId) {
        File disk = avatarDiskFile(app, avatarId);
        if (disk.exists() && disk.length() > 800) {
            Bitmap b = decodeFileSafe(disk);
            if (b != null) return b;
        }

        String[] parts = avatarId.split(":");
        if (parts.length < 3) return null;
        String kind = "movie".equals(parts[1]) ? "movie" : "tv";
        String idStr = parts[2].replaceAll("[^0-9]", "");
        if (idStr.isEmpty()) return null;

        String path = getCachedTmdbPath(app, avatarId);
        if (path == null || path.isEmpty()) {
            path = fetchTmdbPosterPath(app, kind, idStr);
            if (path != null && !path.isEmpty()) {
                saveCachedTmdbPath(app, avatarId, path);
            }
        }
        if (path == null || path.isEmpty()) return null;

        byte[] bytes = downloadBytes("https://image.tmdb.org/t/p/w342" + path);
        if (bytes == null || bytes.length < 500) {
            String freshPath = fetchTmdbPosterPath(app, kind, idStr);
            if (freshPath != null && !freshPath.isEmpty() && !freshPath.equals(path)) {
                saveCachedTmdbPath(app, avatarId, freshPath);
                bytes = downloadBytes("https://image.tmdb.org/t/p/w342" + freshPath);
            }
        }
        if (bytes == null || bytes.length < 500) return null;

        Bitmap cropped = decodeAndSquareCrop(bytes, TARGET_PX);
        if (cropped == null) return null;

        try (FileOutputStream fos = new FileOutputStream(disk)) {
            cropped.compress(Bitmap.CompressFormat.JPEG, 86, fos);
        } catch (Throwable ignored) {}
        return cropped;
    }

    private static Bitmap decodeFileSafe(File f) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = calcSampleSize(bounds.outWidth, bounds.outHeight, TARGET_PX);
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Throwable ignored) { return null; }
    }

    private static Bitmap decodeAndSquareCrop(byte[] data, int targetPx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = calcSampleSize(bounds.outWidth, bounds.outHeight, targetPx * 2);
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (raw == null) return null;

            int w = raw.getWidth();
            int h = raw.getHeight();
            int side = Math.min(w, h);
            int x = (w - side) / 2;
            int y = (int) ((h - side) * 0.22f);
            if (y < 0) y = 0;
            if (y + side > h) y = Math.max(0, h - side);

            Bitmap sq = Bitmap.createBitmap(raw, x, y, side, side);
            if (sq != raw) raw.recycle();
            if (side > targetPx) {
                Bitmap scaled = Bitmap.createScaledBitmap(sq, targetPx, targetPx, true);
                if (scaled != sq) sq.recycle();
                return scaled;
            }
            return sq;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int calcSampleSize(int w, int h, int target) {
        int s = 1;
        while ((w / s) > target * 2 && (h / s) > target * 2) s *= 2;
        return Math.max(1, s);
    }

    private static String getCachedTmdbPath(Context app, String avatarId) {
        try {
            SharedPreferences sp = app.getSharedPreferences(PREFS_PATHS, Context.MODE_PRIVATE);
            String raw = sp.getString(avatarId, "");
            if (raw == null || raw.isEmpty()) return null;
            JSONObject o = new JSONObject(raw);
            if (System.currentTimeMillis() - o.optLong("ts", 0) > PATH_TTL_MS) return null;
            return o.optString("p", "");
        } catch (Throwable ignored) { return null; }
    }

    private static void saveCachedTmdbPath(Context app, String avatarId, String path) {
        try {
            JSONObject o = new JSONObject();
            o.put("p", path);
            o.put("ts", System.currentTimeMillis());
            app.getSharedPreferences(PREFS_PATHS, Context.MODE_PRIVATE)
                    .edit().putString(avatarId, o.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private static List<String> getTmdbKeys(Context app) {
        List<String> keys = new ArrayList<>();
        try {
            String raw = ApiClient.prefs(app).getString("tmdb_keys", "");
            if (raw != null && raw.startsWith("[")) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, "").trim();
                    if (!k.isEmpty()) keys.add(k);
                }
            }
        } catch (Throwable ignored) {}
        for (String bk : BACKUP_TMDB_KEYS) {
            if (!keys.contains(bk)) keys.add(bk);
        }
        return keys;
    }

    private static String fetchTmdbPosterPath(Context app, String kind, String idStr) {
        List<String> keys = getTmdbKeys(app);
        for (int attempt = 0; attempt < Math.min(3, keys.size()); attempt++) {
            String key = keys.get((keyCursor++ & 0x7fffffff) % keys.size());
            String urlStr = "https://api.themoviedb.org/3/" + kind + "/" + idStr
                    + "?api_key=" + key + "&language=pt-BR";
            byte[] data = downloadBytes(urlStr);
            if (data == null || data.length < 20) continue;
            try {
                JSONObject j = new JSONObject(new String(data, "UTF-8"));
                String poster = j.optString("poster_path", "");
                if (poster != null && poster.startsWith("/")) return poster;
                String bd = j.optString("backdrop_path", "");
                if (bd != null && bd.startsWith("/")) return bd;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static byte[] downloadBytes(String urlStr) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(6500);
            c.setReadTimeout(7500);
            c.setRequestProperty("Accept", "application/json,image/*");
            if (c.getResponseCode() != 200) return null;
            try (InputStream is = c.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = is.read(buf)) > 0 && total < 2_000_000) {
                    bos.write(buf, 0, n);
                    total += n;
                }
                return bos.toByteArray();
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }
}
