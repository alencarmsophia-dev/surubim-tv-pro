package app.surubim.tv;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Catálogo de Avatares SURUBIM (Custo R$ 0 no servidor):
 * - Originais SURUBIM (drawables WebP locais exclusivos, zero peso em rede)
 * - Histórico recente local por perfil (MRU, até 8 itens)
 * - Personagens de séries icônicas via API TMDB (/tv/{id}/aggregate_credits -> 3 personagens)
 * - Artes de animações Kids via API TMDB (/tv/{id}/images -> 3 artes sem dubladores humanos)
 * - Logos oficiais PNG transparentes por série (/tv/{id}/images -> w300 PNG)
 * - Recorte inteligente com foco fechado no rosto (top-weighted 11%), contraste sutil e vinheta limpa
 * - Seguro para TVs de 1 GB de RAM (RGB_565 192px + LruCache medido em KB)
 */
public final class AvatarCatalog {

    public static final String CAT_ORIGINALS = "Os clássicos";
    public static final String CAT_SERIES    = "Séries Icônicas";
    public static final String CAT_KIDS      = "Kids & Animação";

    public static final Pattern VALID_AVATAR_ID = Pattern.compile("^[a-zA-Z0-9_:\\-]{1,36}$");

    public static final class AvatarOption {
        public final String id;
        public final String label;
        public final String category;
        public final boolean kidsSafe;
        public final int drawableRes; // >0 para originais locais, 0 para TMDB ou mono

        public AvatarOption(String id, String label, String category, boolean kidsSafe, int drawableRes) {
            this.id = id;
            this.label = label;
            this.category = category;
            this.kidsSafe = kidsSafe;
            this.drawableRes = drawableRes;
        }

        public boolean isTmdb() { return id != null && id.startsWith("tmdb:"); }
        public boolean isOriginal() { return drawableRes != 0; }
        public boolean isMono() { return "mono".equals(id); }
    }

    public static final class SeriesShelf {
        public final int tvId;
        public final String title;
        public final boolean kidsSafe;
        public final int logoRes;
        public final List<AvatarOption> slots;

        public SeriesShelf(int tvId, String title, boolean kidsSafe, int logoRes, List<AvatarOption> slots) {
            this.tvId = tvId;
            this.title = title;
            this.kidsSafe = kidsSafe;
            this.logoRes = logoRes;
            this.slots = Collections.unmodifiableList(slots);
        }
    }

    public interface BitmapCallback {
        void onResult(String avatarId, Bitmap bitmap);
    }

    public interface LogoCallback {
        void onResult(int tvId, Bitmap logo);
    }

    private static final String PREFS_PATHS = "surubim_tmdb_av_paths_v2";
    private static final String PREFS_HISTORY = "surubim_avatar_history_v1";
    private static final int MAX_HISTORY = 8;
    private static final long PATH_TTL_MS = 30L * 24L * 60L * 60L * 1000L; // 30 dias

    // Chaves reserva válidas (sincronizadas com TmdbClient)
    private static final String[] BACKUP_TMDB_KEYS = {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };
    private static final AtomicInteger keyCursor = new AtomicInteger(0);

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(() -> {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            r.run();
        }, "surubim-avatar-bg");
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile LruCache<String, Bitmap> memCache;
    private static volatile LruCache<String, Bitmap> logoCache;
    private static volatile Boolean cachedLowRam = null;

    private static final Map<String, List<BitmapCallback>> INFLIGHT = new ConcurrentHashMap<>();
    private static final Map<Integer, List<LogoCallback>> INFLIGHT_LOGOS = new ConcurrentHashMap<>();
    private static final Map<String, String> DYNAMIC_CHAR_LABELS = new ConcurrentHashMap<>();

    private static final List<AvatarOption> ORIGINALS = new ArrayList<>();
    private static final List<SeriesShelf> SERIES_SHELVES = new ArrayList<>();
    private static final List<AvatarOption> ALL = new ArrayList<>();
    private static final Map<String, AvatarOption> BY_ID = new HashMap<>();

    static {
        // 1. Os clássicos (6 blocos lisos de cor padrão SURUBIM + Inicial — 100% nativos, 0 ms)
        addOriginal(new AvatarOption("orig:surubim", "Clássico Ouro",      CAT_ORIGINALS, true, R.drawable.av_orig_surubim));
        addOriginal(new AvatarOption("orig:leao",    "Clássico Rubi",      CAT_ORIGINALS, true, R.drawable.av_orig_leao));
        addOriginal(new AvatarOption("orig:astro",   "Clássico Safira",    CAT_ORIGINALS, true, R.drawable.av_orig_astro));
        addOriginal(new AvatarOption("orig:raposa",  "Clássico Esmeralda", CAT_ORIGINALS, true, R.drawable.av_orig_raposa));
        addOriginal(new AvatarOption("orig:panda",   "Clássico Ametista",  CAT_ORIGINALS, true, R.drawable.av_orig_panda));
        addOriginal(new AvatarOption("orig:coruja",  "Clássico Grafite",   CAT_ORIGINALS, true, R.drawable.av_orig_coruja));
        addOriginal(new AvatarOption("mono",         "Inicial",            CAT_ORIGINALS, true, 0));

        // 2. Séries Icônicas (5 personagens em estúdio com fundo liso + logo PNG nativo — 0 ms, zero espera de API)
        addNativeSeriesShelf(1399, "Game of Thrones", R.drawable.logo_ser_got,
                new String[] { "Jon Snow", "Daenerys Targaryen", "Tyrion Lannister", "Arya Stark", "Rei da Noite" },
                new int[] {
                        R.drawable.av_ser_got_0, R.drawable.av_ser_got_1, R.drawable.av_ser_got_2,
                        R.drawable.av_ser_got_3, R.drawable.av_ser_got_4
                });
        addNativeSeriesShelf(1396, "Breaking Bad", R.drawable.logo_ser_bb,
                new String[] { "Walter White", "Jesse Pinkman", "Saul Goodman", "Gus Fring", "Mike Ehrmantraut" },
                new int[] {
                        R.drawable.av_ser_bb_0, R.drawable.av_ser_bb_1, R.drawable.av_ser_bb_2,
                        R.drawable.av_ser_bb_3, R.drawable.av_ser_bb_4
                });
        addNativeSeriesShelf(66732, "Stranger Things", R.drawable.logo_ser_st,
                new String[] { "Eleven", "Jim Hopper", "Dustin Henderson", "Steve Harrington", "Max Mayfield" },
                new int[] {
                        R.drawable.av_ser_st_0, R.drawable.av_ser_st_1, R.drawable.av_ser_st_2,
                        R.drawable.av_ser_st_3, R.drawable.av_ser_st_4
                });
        addNativeSeriesShelf(71446, "La Casa de Papel", R.drawable.logo_ser_lcdp,
                new String[] { "O Professor", "Tóquio", "Berlim", "Denver", "Nairóbi" },
                new int[] {
                        R.drawable.av_ser_lcdp_0, R.drawable.av_ser_lcdp_1, R.drawable.av_ser_lcdp_2,
                        R.drawable.av_ser_lcdp_3, R.drawable.av_ser_lcdp_4
                });
        addNativeSeriesShelf(60574, "Peaky Blinders", R.drawable.logo_ser_pb,
                new String[] { "Thomas Shelby", "Arthur Shelby", "Polly Gray", "Alfie Solomons", "Ada Shelby" },
                new int[] {
                        R.drawable.av_ser_pb_0, R.drawable.av_ser_pb_1, R.drawable.av_ser_pb_2,
                        R.drawable.av_ser_pb_3, R.drawable.av_ser_pb_4
                });

        // 3. Kids & Animação (4 personagens por desenho em fundo liso + logo PNG nativo — 0 ms, zero API)
        addNativeKidsShelf(387, "Bob Esponja", R.drawable.logo_ser_kids_bob,
                new String[] { "Bob Esponja", "Patrick Estrela", "Lula Molusco", "Sandy Bochechas" },
                new int[] { R.drawable.av_kids_bob_0, R.drawable.av_kids_bob_1, R.drawable.av_kids_bob_2, R.drawable.av_kids_bob_3 });
        addNativeKidsShelf(82728, "Bluey", R.drawable.logo_ser_kids_bluey,
                new String[] { "Bluey", "Bingo", "Bandit", "Chilli" },
                new int[] { R.drawable.av_kids_bluey_0, R.drawable.av_kids_bluey_1, R.drawable.av_kids_bluey_2, R.drawable.av_kids_bluey_3 });
        addNativeKidsShelf(60572, "Pokémon", R.drawable.logo_ser_kids_poke,
                new String[] { "Pikachu", "Charmander", "Squirtle", "Bulbasaur" },
                new int[] { R.drawable.av_kids_poke_0, R.drawable.av_kids_poke_1, R.drawable.av_kids_poke_2, R.drawable.av_kids_poke_3 });
        addNativeKidsShelf(40075, "Gravity Falls", R.drawable.logo_ser_kids_gf,
                new String[] { "Dipper Pines", "Mabel Pines", "Tio-Avô Stan", "Bill Cipher" },
                new int[] { R.drawable.av_kids_gf_0, R.drawable.av_kids_gf_1, R.drawable.av_kids_gf_2, R.drawable.av_kids_gf_3 });
    }

    private AvatarCatalog() {}

    private static void addOriginal(AvatarOption opt) {
        ORIGINALS.add(opt);
        ALL.add(opt);
        BY_ID.put(opt.id, opt);
    }

    private static void addNativeSeriesShelf(int tvId, String title, int logoRes, String[] labels, int[] drawables) {
        List<AvatarOption> slots = new ArrayList<>();
        int count = Math.min(labels.length, drawables.length);
        for (int i = 0; i < count; i++) {
            String id = "tmdb:c:" + tvId + ":" + i;
            AvatarOption opt = new AvatarOption(id, labels[i], CAT_SERIES, false, drawables[i]);
            slots.add(opt);
            ALL.add(opt);
            BY_ID.put(id, opt);
        }
        SERIES_SHELVES.add(new SeriesShelf(tvId, title, false, logoRes, slots));
    }

    private static void addNativeKidsShelf(int tvId, String title, int logoRes, String[] labels, int[] drawables) {
        List<AvatarOption> slots = new ArrayList<>();
        int count = Math.min(labels.length, drawables.length);
        for (int i = 0; i < count; i++) {
            String id = "tmdb:k:" + tvId + ":" + i;
            AvatarOption opt = new AvatarOption(id, labels[i], CAT_KIDS, true, drawables[i]);
            slots.add(opt);
            ALL.add(opt);
            BY_ID.put(id, opt);
        }
        SERIES_SHELVES.add(new SeriesShelf(tvId, title, true, logoRes, slots));
    }

    private static void addSeriesShelf(int tvId, String title, boolean kidsSafe, int logoRes, String[] defaultLabels) {
        List<AvatarOption> slots = new ArrayList<>();
        String prefix = kidsSafe ? "tmdb:k:" : "tmdb:c:";
        String cat = kidsSafe ? CAT_KIDS : CAT_SERIES;
        for (int i = 0; i < 3; i++) {
            String id = prefix + tvId + ":" + i;
            String lbl = (defaultLabels != null && i < defaultLabels.length) ? defaultLabels[i] : (title + " #" + (i + 1));
            AvatarOption opt = new AvatarOption(id, lbl, cat, kidsSafe, 0);
            slots.add(opt);
            ALL.add(opt);
            BY_ID.put(id, opt);
        }
        SERIES_SHELVES.add(new SeriesShelf(tvId, title, kidsSafe, logoRes, slots));
    }

    public static boolean isValidId(String id) {
        return id != null && VALID_AVATAR_ID.matcher(id.trim()).matches();
    }

    public static boolean isLowRamDevice(Context ctx) {
        if (cachedLowRam != null) return cachedLowRam;
        boolean low = false;
        try {
            if (ctx != null) {
                ActivityManager am = (ActivityManager) ctx.getApplicationContext().getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    low = am.isLowRamDevice() || am.getMemoryClass() <= 128;
                }
            }
        } catch (Throwable ignored) {}
        cachedLowRam = low;
        return low;
    }

    private static synchronized LruCache<String, Bitmap> getMemCache(Context ctx) {
        if (memCache == null) {
            int memClass = 192;
            try {
                ActivityManager am = (ActivityManager) ctx.getApplicationContext().getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) memClass = am.getMemoryClass();
            } catch (Throwable ignored) {}
            int maxKb = isLowRamDevice(ctx) ? 2048 : (memClass <= 192 ? 4096 : 6144);
            memCache = new LruCache<String, Bitmap>(maxKb) {
                @Override protected int sizeOf(String key, Bitmap bmp) {
                    return Math.max(1, bmp.getByteCount() / 1024);
                }
            };
        }
        return memCache;
    }

    private static synchronized LruCache<String, Bitmap> getLogoCache(Context ctx) {
        if (logoCache == null) {
            int maxKb = isLowRamDevice(ctx) ? 768 : 2048;
            logoCache = new LruCache<String, Bitmap>(maxKb) {
                @Override protected int sizeOf(String key, Bitmap bmp) {
                    return Math.max(1, bmp.getByteCount() / 1024);
                }
            };
        }
        return logoCache;
    }

    public static List<AvatarOption> getOriginals() {
        return Collections.unmodifiableList(ORIGINALS);
    }

    public static List<SeriesShelf> getSeriesShelves(boolean kidsOnly) {
        List<SeriesShelf> out = new ArrayList<>();
        for (SeriesShelf s : SERIES_SHELVES) {
            if (kidsOnly && !s.kidsSafe) continue;
            out.add(s);
        }
        return out;
    }

    public static List<AvatarOption> getByCategory(String category, boolean kidsOnly) {
        if (CAT_ORIGINALS.equals(category)) return getOriginals();
        List<AvatarOption> out = new ArrayList<>();
        for (AvatarOption o : ALL) {
            if (category != null && !category.equals(o.category)) continue;
            if (kidsOnly && !o.kidsSafe) continue;
            out.add(o);
        }
        return out;
    }

    public static AvatarOption find(String id) {
        if (id == null) return null;
        return BY_ID.get(id.trim());
    }

    public static boolean isKidsSafe(String id) {
        if (id == null || id.trim().isEmpty()) return true;
        String clean = id.trim();
        if (clean.startsWith("tmdb:c:") || clean.startsWith("tmdb:tv:") || clean.startsWith("tmdb:movie:")) {
            AvatarOption o = BY_ID.get(clean);
            return o != null && o.kidsSafe;
        }
        return true; // orig:*, mono, tmdb:k:*, legados clássicos
    }

    public static String labelFor(String id) {
        if (id == null || id.trim().isEmpty()) return "Inicial";
        String clean = id.trim();
        String dyn = DYNAMIC_CHAR_LABELS.get(clean);
        if (dyn != null && !dyn.isEmpty()) return dyn;
        AvatarOption o = BY_ID.get(clean);
        if (o != null) return o.label;
        if ("lion".equals(clean)) return "Clássico Rubi";
        if ("astro".equals(clean)) return "Clássico Safira";
        if ("fox".equals(clean)) return "Clássico Esmeralda";
        if ("owl".equals(clean)) return "Clássico Grafite";
        if ("cat".equals(clean)) return "Clássico Ametista";
        if ("robot".equals(clean)) return "Clássico Ouro";
        if (clean.startsWith("tmdb:")) return "Personagem TMDB";
        return "Perfil";
    }

    public static boolean isTmdb(String id) {
        return id != null && id.trim().startsWith("tmdb:");
    }

    public static boolean isOriginal(String id) {
        if (id == null) return false;
        AvatarOption o = BY_ID.get(id.trim());
        return o != null && o.drawableRes != 0;
    }

    public static int resolveLocalDrawable(String id) {
        if (id == null) return 0;
        String clean = id.trim();
        AvatarOption o = BY_ID.get(clean);
        if (o != null && o.drawableRes != 0) return o.drawableRes;
        if ("lion".equals(clean))  return R.drawable.av_orig_leao;
        if ("astro".equals(clean)) return R.drawable.av_orig_astro;
        if ("fox".equals(clean))   return R.drawable.av_orig_raposa;
        if ("owl".equals(clean))   return R.drawable.av_orig_coruja;
        if ("cat".equals(clean))   return R.drawable.av_orig_panda;
        if ("robot".equals(clean)) return R.drawable.av_orig_surubim;
        return 0;
    }

    /** Registra avatar no histórico local MRU (até 8 itens por perfil). */
    public static void recordHistory(Context ctx, String profileId, String avatarId) {
        if (ctx == null || !isValidId(avatarId)) return;
        String clean = avatarId.trim();
        String key = "hist_" + (profileId != null && !profileId.isEmpty() ? profileId : "p1");
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_HISTORY, Context.MODE_PRIVATE);
            String raw = sp.getString(key, "[]");
            JSONArray arr = new JSONArray(raw != null ? raw : "[]");
            List<String> list = new ArrayList<>();
            list.add(clean);
            for (int i = 0; i < arr.length() && list.size() < MAX_HISTORY; i++) {
                String it = arr.optString(i, "");
                if (isValidId(it) && !it.equals(clean)) list.add(it);
            }
            JSONArray out = new JSONArray();
            for (String s : list) out.put(s);
            sp.edit().putString(key, out.toString()).apply();
        } catch (Throwable ignored) {}
    }

    /** Retorna o histórico local de avatares usados (filtra adultos se kidsOnly). */
    public static List<String> getHistory(Context ctx, String profileId, boolean kidsOnly) {
        List<String> out = new ArrayList<>();
        if (ctx == null) return out;
        String key = "hist_" + (profileId != null && !profileId.isEmpty() ? profileId : "p1");
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS_HISTORY, Context.MODE_PRIVATE);
            String raw = sp.getString(key, "[]");
            JSONArray arr = new JSONArray(raw != null ? raw : "[]");
            for (int i = 0; i < arr.length(); i++) {
                String it = arr.optString(i, "");
                if (!isValidId(it)) continue;
                if (kidsOnly && !isKidsSafe(it)) continue;
                if (!out.contains(it)) out.add(it);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** Retorna bitmap já em memória (instantâneo na UI thread) ou null. */
    public static Bitmap getCachedBitmap(String avatarId) {
        if (avatarId == null || memCache == null) return null;
        Bitmap b = memCache.get(avatarId.trim());
        return (b != null && !b.isRecycled()) ? b : null;
    }

    /**
     * Retorna bitmap imediatamente (0 ms) para qualquer ícone nativo embutido no APK
     * (Os clássicos e os 25 retratos de séries), cacheando no LruCache em memória.
     */
    public static Bitmap getLocalBitmapSync(Context ctx, String avatarId) {
        if (ctx == null || avatarId == null || avatarId.trim().isEmpty()) return null;
        String cleanId = avatarId.trim();
        LruCache<String, Bitmap> cache = getMemCache(ctx.getApplicationContext());
        Bitmap cached = cache.get(cleanId);
        if (cached != null && !cached.isRecycled()) return cached;
        int localRes = resolveLocalDrawable(cleanId);
        if (localRes == 0) return null;
        Bitmap bmp = decodeLocalDrawable(ctx.getApplicationContext(), localRes);
        if (bmp != null) cache.put(cleanId, bmp);
        return bmp;
    }

    /** Carrega o bitmap do avatar (local ou TMDB com cache em disco + memória). */
    public static void loadBitmapAsync(Context ctx, String avatarId, BitmapCallback cb) {
        if (ctx == null || avatarId == null || avatarId.trim().isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onResult(avatarId, null));
            return;
        }
        final String cleanId = avatarId.trim();
        final Context app = ctx.getApplicationContext();
        final LruCache<String, Bitmap> cache = getMemCache(app);

        Bitmap cached = cache.get(cleanId);
        if (cached != null && !cached.isRecycled()) {
            if (cb != null) cb.onResult(cleanId, cached);
            return;
        }

        final int localRes = resolveLocalDrawable(cleanId);
        if (localRes != 0) {
            EXEC.execute(() -> {
                Bitmap bmp = decodeLocalDrawable(app, localRes);
                if (bmp != null) cache.put(cleanId, bmp);
                if (cb != null) MAIN.post(() -> cb.onResult(cleanId, bmp));
            });
            return;
        }

        if (!cleanId.startsWith("tmdb:")) {
            if (cb != null) MAIN.post(() -> cb.onResult(cleanId, null));
            return;
        }

        synchronized (INFLIGHT) {
            List<BitmapCallback> waiters = INFLIGHT.get(cleanId);
            if (waiters != null) {
                if (cb != null) waiters.add(cb);
                return;
            }
            List<BitmapCallback> list = new ArrayList<>();
            if (cb != null) list.add(cb);
            INFLIGHT.put(cleanId, list);
        }

        EXEC.execute(() -> {
            Bitmap result = null;
            try {
                result = loadTmdbAvatarSync(app, cleanId);
                if (result != null) cache.put(cleanId, result);
            } catch (Throwable ignored) {}

            final Bitmap finalBmp = result;
            List<BitmapCallback> toNotify;
            synchronized (INFLIGHT) {
                toNotify = INFLIGHT.remove(cleanId);
            }
            if (toNotify != null) {
                MAIN.post(() -> {
                    for (BitmapCallback w : toNotify) {
                        try { w.onResult(cleanId, finalBmp); } catch (Throwable ignored) {}
                    }
                });
            }
        });
    }

    /** Carrega o logo oficial PNG transparente da série via TMDB (w300, cacheado em disco). */
    public static void loadSeriesLogoAsync(Context ctx, int tvId, LogoCallback cb) {
        if (ctx == null || tvId <= 0) {
            if (cb != null) MAIN.post(() -> cb.onResult(tvId, null));
            return;
        }
        final Context app = ctx.getApplicationContext();
        final String key = "logo_tv_" + tvId;
        final LruCache<String, Bitmap> lCache = getLogoCache(app);

        Bitmap cached = lCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            if (cb != null) cb.onResult(tvId, cached);
            return;
        }

        synchronized (INFLIGHT_LOGOS) {
            List<LogoCallback> waiters = INFLIGHT_LOGOS.get(tvId);
            if (waiters != null) {
                if (cb != null) waiters.add(cb);
                return;
            }
            List<LogoCallback> list = new ArrayList<>();
            if (cb != null) list.add(cb);
            INFLIGHT_LOGOS.put(tvId, list);
        }

        EXEC.execute(() -> {
            Bitmap bmp = null;
            try {
                bmp = loadSeriesLogoSync(app, tvId);
                if (bmp != null) lCache.put(key, bmp);
            } catch (Throwable ignored) {}

            final Bitmap finalBmp = bmp;
            List<LogoCallback> toNotify;
            synchronized (INFLIGHT_LOGOS) {
                toNotify = INFLIGHT_LOGOS.remove(tvId);
            }
            if (toNotify != null) {
                MAIN.post(() -> {
                    for (LogoCallback w : toNotify) {
                        try { w.onResult(tvId, finalBmp); } catch (Throwable ignored) {}
                    }
                });
            }
        });
    }

    private static Bitmap decodeLocalDrawable(Context app, int resId) {
        try {
            boolean lowRam = isLowRamDevice(app);
            int target = lowRam ? 192 : 256;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(app.getResources(), resId, opts);
            opts.inSampleSize = calcSampleSize(opts.outWidth, opts.outHeight, target);
            opts.inJustDecodeBounds = false;
            opts.inScaled = false;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeResource(app.getResources(), resId, opts);
        } catch (Throwable t) {
            return null;
        }
    }

    private static File getAvatarCacheDir(Context app) {
        File dir = new File(app.getCacheDir(), "surubim_avatars");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static Bitmap loadTmdbAvatarSync(Context app, String cleanId) {
        boolean lowRam = isLowRamDevice(app);
        int targetPx = lowRam ? 192 : 256;

        File dir = getAvatarCacheDir(app);
        String safeFile = cleanId.replace(':', '_') + (lowRam ? "_lr.jpg" : ".jpg");
        File disk = new File(dir, safeFile);
        if (disk.exists() && disk.length() > 1200) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = lowRam ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
            Bitmap b = BitmapFactory.decodeFile(disk.getAbsolutePath(), o);
            if (b != null) return b;
        }

        // Parse ID formats:
        // tmdb:c:{tvId}:{idx} -> character portrait from /aggregate_credits
        // tmdb:k:{tvId}:{idx} -> animated art from /images (never voice actors)
        // tmdb:tv:{tvId} or tmdb:movie:{id} -> legacy poster
        String[] parts = cleanId.split(":");
        if (parts.length < 3) return null;

        String mode = parts[1];
        String imgPath = null;
        boolean isBackdrop = false;

        if ("c".equals(mode) && parts.length >= 4) {
            int tvId = safeInt(parts[2]);
            int idx = safeInt(parts[3]);
            imgPath = resolveCharacterPath(app, tvId, idx);
        } else if ("k".equals(mode) && parts.length >= 4) {
            int tvId = safeInt(parts[2]);
            int idx = safeInt(parts[3]);
            String[] res = resolveKidsArtPath(app, tvId, idx);
            if (res != null) {
                imgPath = res[0];
                isBackdrop = "1".equals(res[1]);
            }
        } else if ("tv".equals(mode) || "movie".equals(mode)) {
            imgPath = resolveLegacyPosterPath(app, cleanId, mode, parts[2]);
        }

        if (imgPath == null || imgPath.isEmpty()) return null;

        String sizeSeg = isBackdrop ? "w500" : "w342";
        byte[] bytes = downloadBytes("https://image.tmdb.org/t/p/" + sizeSeg + imgPath);
        if (bytes == null || bytes.length < 1000) return null;

        Bitmap processed = processAvatarBitmap(bytes, targetPx, isBackdrop, lowRam);
        if (processed == null) return null;

        try (FileOutputStream fos = new FileOutputStream(disk)) {
            processed.compress(Bitmap.CompressFormat.JPEG, 86, fos);
        } catch (Throwable ignored) {}
        return processed;
    }

    private static Bitmap loadSeriesLogoSync(Context app, int tvId) {
        File dir = getAvatarCacheDir(app);
        File disk = new File(dir, "logo_tv_" + tvId + ".png");
        if (disk.exists() && disk.length() > 500) {
            Bitmap b = BitmapFactory.decodeFile(disk.getAbsolutePath());
            if (b != null) return b;
        }

        String logoPath = resolveSeriesLogoPath(app, tvId);
        if (logoPath == null || logoPath.isEmpty()) return null;

        byte[] bytes = downloadBytes("https://image.tmdb.org/t/p/w300" + logoPath);
        if (bytes == null || bytes.length < 400) return null;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        opts.inSampleSize = calcSampleSize(opts.outWidth, opts.outHeight, 320);
        opts.inJustDecodeBounds = false;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        if (bmp == null) return null;

        try (FileOutputStream fos = new FileOutputStream(disk)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        } catch (Throwable ignored) {}
        return bmp;
    }

    private static String resolveCharacterPath(Context app, int tvId, int idx) {
        if (tvId <= 0 || idx < 0 || idx > 2) return null;
        SharedPreferences sp = app.getSharedPreferences(PREFS_PATHS, Context.MODE_PRIVATE);
        String cacheKey = "ser_c_" + tvId;
        String cached = sp.getString(cacheKey, null);
        if (cached != null) {
            try {
                JSONObject j = new JSONObject(cached);
                if (System.currentTimeMillis() - j.optLong("ts", 0L) < PATH_TTL_MS) {
                    JSONArray arr = j.optJSONArray("p");
                    JSONArray names = j.optJSONArray("n");
                    if (names != null) {
                        for (int i = 0; i < names.length(); i++) {
                            String nm = names.optString(i, "");
                            if (!nm.isEmpty()) DYNAMIC_CHAR_LABELS.put("tmdb:c:" + tvId + ":" + i, nm);
                        }
                    }
                    if (arr != null && idx < arr.length()) {
                        String p = arr.optString(idx, "");
                        if (!p.isEmpty()) return p;
                    }
                }
            } catch (Throwable ignored) {}
        }

        // Fetch /tv/{tvId}/aggregate_credits (1 call populates all 3 slots)
        List<String> paths = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();
        Set<Integer> seenActorIds = new HashSet<>();

        String body = fetchTmdbJson(app, "/tv/" + tvId + "/aggregate_credits?language=pt-BR");
        if (body != null) {
            try {
                JSONObject root = new JSONObject(body);
                JSONArray cast = root.optJSONArray("cast");
                if (cast != null) {
                    for (int i = 0; i < cast.length() && paths.size() < 3; i++) {
                        JSONObject person = cast.optJSONObject(i);
                        if (person == null) continue;
                        int actorId = person.optInt("id", -1);
                        String pp = person.optString("profile_path", "");
                        if (pp == null || !pp.startsWith("/")) continue;
                        if (seenPaths.contains(pp) || (actorId > 0 && seenActorIds.contains(actorId))) continue;
                        seenPaths.add(pp);
                        if (actorId > 0) seenActorIds.add(actorId);
                        paths.add(pp);

                        String charName = "";
                        JSONArray roles = person.optJSONArray("roles");
                        if (roles != null && roles.length() > 0) {
                            JSONObject r0 = roles.optJSONObject(0);
                            if (r0 != null) charName = sanitizeCharacterName(r0.optString("character", ""));
                        }
                        if (charName.isEmpty()) charName = sanitizeCharacterName(person.optString("name", ""));
                        names.add(charName);
                        if (!charName.isEmpty()) DYNAMIC_CHAR_LABELS.put("tmdb:c:" + tvId + ":" + (paths.size() - 1), charName);
                    }
                }
            } catch (Throwable ignored) {}
        }

        // Fallback if < 3 portraits: fill from /images
        if (paths.size() < 3) {
            String imgBody = fetchTmdbJson(app, "/tv/" + tvId + "/images?include_image_language=pt,en,null");
            if (imgBody != null) {
                try {
                    JSONObject j = new JSONObject(imgBody);
                    JSONArray posters = j.optJSONArray("posters");
                    if (posters != null) {
                        for (int i = 0; i < posters.length() && paths.size() < 3; i++) {
                            JSONObject p = posters.optJSONObject(i);
                            if (p == null) continue;
                            String fp = p.optString("file_path", "");
                            if (fp.startsWith("/") && !seenPaths.contains(fp)) {
                                seenPaths.add(fp);
                                paths.add(fp);
                                names.add("");
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }

        if (!paths.isEmpty()) {
            try {
                JSONObject save = new JSONObject();
                save.put("ts", System.currentTimeMillis());
                save.put("p", new JSONArray(paths));
                save.put("n", new JSONArray(names));
                sp.edit().putString(cacheKey, save.toString()).apply();
            } catch (Throwable ignored) {}
        }

        return (idx < paths.size()) ? paths.get(idx) : null;
    }

    /** Para animações Kids: NUNCA chama /credits; pega 3 artes textless + logo em 1 única chamada /images. */
    private static String[] resolveKidsArtPath(Context app, int tvId, int idx) {
        if (tvId <= 0 || idx < 0 || idx > 2) return null;
        SharedPreferences sp = app.getSharedPreferences(PREFS_PATHS, Context.MODE_PRIVATE);
        String cacheKey = "ser_k_" + tvId;
        String cached = sp.getString(cacheKey, null);
        if (cached != null) {
            try {
                JSONObject j = new JSONObject(cached);
                if (System.currentTimeMillis() - j.optLong("ts", 0L) < PATH_TTL_MS) {
                    JSONArray arr = j.optJSONArray("p");
                    JSONArray bds = j.optJSONArray("b");
                    if (arr != null && idx < arr.length()) {
                        String p = arr.optString(idx, "");
                        if (!p.isEmpty()) {
                            return new String[] { p, (bds != null && idx < bds.length() && bds.optBoolean(idx, false)) ? "1" : "0" };
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        String body = fetchTmdbJson(app, "/tv/" + tvId + "/images?include_image_language=pt,en,null");
        if (body == null) return null;

        List<String> paths = new ArrayList<>();
        List<Boolean> isBds = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        try {
            JSONObject root = new JSONObject(body);
            // Opportunistically cache logo from the exact same response (0 extra requests)
            String bestLogo = pickBestLogoFromJson(root);
            if (bestLogo != null && !bestLogo.isEmpty()) {
                JSONObject lSave = new JSONObject();
                lSave.put("p", bestLogo);
                lSave.put("ts", System.currentTimeMillis());
                sp.edit().putString("logo_path_" + tvId, lSave.toString()).apply();
            }

            // 1. Prefer textless posters (iso_639_1 == null/empty)
            collectScoredImages(root.optJSONArray("posters"), true, false, paths, isBds, seen, 3);
            // 2. Fill with textless backdrops
            if (paths.size() < 3) {
                collectScoredImages(root.optJSONArray("backdrops"), true, true, paths, isBds, seen, 3);
            }
            // 3. Fallback: localized posters
            if (paths.size() < 3) {
                collectScoredImages(root.optJSONArray("posters"), false, false, paths, isBds, seen, 3);
            }
        } catch (Throwable ignored) {}

        if (!paths.isEmpty()) {
            try {
                JSONObject save = new JSONObject();
                save.put("ts", System.currentTimeMillis());
                save.put("p", new JSONArray(paths));
                save.put("b", new JSONArray(isBds));
                sp.edit().putString(cacheKey, save.toString()).apply();
            } catch (Throwable ignored) {}
        }

        if (idx < paths.size()) {
            return new String[] { paths.get(idx), isBds.get(idx) ? "1" : "0" };
        }
        return null;
    }

    private static void collectScoredImages(JSONArray arr, boolean textlessOnly, boolean isBackdrop,
                                            List<String> outPaths, List<Boolean> outBds, Set<String> seen, int limit) {
        if (arr == null || outPaths.size() >= limit) return;
        List<double[]> scoredIdx = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String fp = o.optString("file_path", "");
            if (!fp.startsWith("/") || fp.toLowerCase(Locale.ROOT).endsWith(".svg") || seen.contains(fp)) continue;
            String lang = o.isNull("iso_639_1") ? "" : o.optString("iso_639_1", "");
            boolean isTextless = lang.isEmpty() || "null".equalsIgnoreCase(lang) || "xx".equalsIgnoreCase(lang);
            if (textlessOnly && !isTextless) continue;
            if (isBackdrop && o.optInt("width", 0) < 600) continue;
            double score = o.optDouble("vote_average", 0.0) * 5.0 + Math.min(o.optInt("vote_count", 0), 50) * 0.25;
            scoredIdx.add(new double[] { i, score });
        }
        Collections.sort(scoredIdx, (a, b) -> Double.compare(b[1], a[1]));
        for (double[] pair : scoredIdx) {
            if (outPaths.size() >= limit) break;
            JSONObject o = arr.optJSONObject((int) pair[0]);
            if (o == null) continue;
            String fp = o.optString("file_path", "");
            if (!seen.contains(fp)) {
                seen.add(fp);
                outPaths.add(fp);
                outBds.add(isBackdrop);
            }
        }
    }

    private static String resolveSeriesLogoPath(Context app, int tvId) {
        SharedPreferences sp = app.getSharedPreferences(PREFS_PATHS, Context.MODE_PRIVATE);
        String key = "logo_path_" + tvId;
        String cached = sp.getString(key, null);
        if (cached != null) {
            try {
                JSONObject j = new JSONObject(cached);
                if (System.currentTimeMillis() - j.optLong("ts", 0L) < PATH_TTL_MS) {
                    String p = j.optString("p", "");
                    if (!p.isEmpty()) return p;
                }
            } catch (Throwable ignored) {}
        }

        String body = fetchTmdbJson(app, "/tv/" + tvId + "/images?include_image_language=pt,en,null");
        if (body == null) return null;
        try {
            JSONObject root = new JSONObject(body);
            String best = pickBestLogoFromJson(root);
            if (best != null && !best.isEmpty()) {
                JSONObject save = new JSONObject();
                save.put("p", best);
                save.put("ts", System.currentTimeMillis());
                sp.edit().putString(key, save.toString()).apply();
                return best;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String pickBestLogoFromJson(JSONObject root) {
        if (root == null) return null;
        JSONArray logos = root.optJSONArray("logos");
        if (logos == null || logos.length() == 0) return null;
        String bestPath = null;
        double bestScore = -1e9;
        for (int i = 0; i < logos.length(); i++) {
            JSONObject o = logos.optJSONObject(i);
            if (o == null) continue;
            String fp = o.optString("file_path", "");
            if (!fp.startsWith("/") || fp.toLowerCase(Locale.ROOT).endsWith(".svg")) continue;
            String lang = o.isNull("iso_639_1") ? "" : o.optString("iso_639_1", "");
            double score = 0.0;
            if ("pt".equalsIgnoreCase(lang)) score += 100.0;
            else if ("en".equalsIgnoreCase(lang)) score += 60.0;
            else score += 25.0;
            score += o.optDouble("vote_average", 0.0) * 3.0;
            double ar = o.optDouble("aspect_ratio", 0.0);
            if (ar >= 1.2 && ar <= 5.5) score += 15.0;
            if (score > bestScore) {
                bestScore = score;
                bestPath = fp;
            }
        }
        return bestPath;
    }

    private static String resolveLegacyPosterPath(Context app, String cleanId, String kind, String idStr) {
        SharedPreferences sp = app.getSharedPreferences(PREFS_PATHS, Context.MODE_PRIVATE);
        String cached = sp.getString(cleanId, null);
        if (cached != null) {
            try {
                JSONObject j = new JSONObject(cached);
                if (System.currentTimeMillis() - j.optLong("ts", 0L) < PATH_TTL_MS) {
                    String p = j.optString("p", "");
                    if (!p.isEmpty()) return p;
                }
            } catch (Throwable ignored) {}
        }
        String body = fetchTmdbJson(app, "/" + kind + "/" + idStr + "?language=pt-BR");
        if (body == null) return null;
        try {
            JSONObject j = new JSONObject(body);
            String pp = j.optString("poster_path", "");
            if (pp.startsWith("/")) {
                JSONObject save = new JSONObject();
                save.put("p", pp);
                save.put("ts", System.currentTimeMillis());
                sp.edit().putString(cleanId, save.toString()).apply();
                return pp;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static List<String> getTmdbKeys(Context app) {
        List<String> keys = new ArrayList<>();
        try {
            String raw = ApiClient.prefs(app).getString("tmdb_keys", "");
            if (raw != null && !raw.trim().isEmpty()) {
                for (String k : raw.split("[,\\s]+")) {
                    String t = k.trim();
                    if (t.length() >= 16 && !keys.contains(t)) keys.add(t);
                }
            }
        } catch (Throwable ignored) {}
        for (String bk : BACKUP_TMDB_KEYS) {
            if (!keys.contains(bk)) keys.add(bk);
        }
        return keys;
    }

    private static String fetchTmdbJson(Context app, String pathAndQuery) {
        List<String> keys = getTmdbKeys(app);
        int start = Math.abs(keyCursor.getAndIncrement());
        String sep = pathAndQuery.contains("?") ? "&" : "?";
        for (int attempt = 0; attempt < keys.size(); attempt++) {
            String key = keys.get((start + attempt) % keys.size());
            HttpURLConnection conn = null;
            try {
                URL url = new URL("https://api.themoviedb.org/3" + pathAndQuery + sep + "api_key=" + key);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(6500);
                conn.setReadTimeout(7500);
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                if (code == 200) {
                    return readStreamAsString(conn.getInputStream());
                }
                if (code == 401 || code == 429) continue;
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static byte[] downloadBytes(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(9000);
            if (conn.getResponseCode() != 200) return null;
            InputStream is = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            int total = 0;
            while ((r = is.read(buf)) != -1) {
                total += r;
                if (total > 1024 * 1024) { is.close(); return null; }
                bos.write(buf, 0, r);
            }
            is.close();
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    public static void trimMemoryCaches() {
        try { if (memCache != null) memCache.evictAll(); } catch (Throwable ignored) {}
        try { if (logoCache != null) logoCache.evictAll(); } catch (Throwable ignored) {}
    }

    private static String readStreamAsString(InputStream is) throws Exception {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r, total = 0;
            while ((r = is.read(buf)) != -1) {
                total += r;
                if (total > 2 * 1024 * 1024) break;
                bos.write(buf, 0, r);
            }
            return bos.toString("UTF-8");
        } finally {
            try { if (is != null) is.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Recorte inteligente com foco no rosto (top-weighted 11% em retratos 2:3),
     * leve ganho de nitidez/contraste (+10%) e vinheta radial limpa estilo estúdio.
     */
    private static Bitmap processAvatarBitmap(byte[] data, int targetPx, boolean isBackdrop, boolean lowRam) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = calcSampleSize(bounds.outWidth, bounds.outHeight, targetPx * 2);
            opts.inPreferredConfig = lowRam ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
            Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (raw == null) return null;

            int w = raw.getWidth();
            int h = raw.getHeight();
            int side = Math.min(w, h);
            int x = (w - side) / 2;
            float topWeight = (h > w && !isBackdrop) ? 0.11f : 0.50f;
            int y = (int) ((h - side) * topWeight);
            y = Math.max(0, Math.min(y, h - side));

            Bitmap out;
            Canvas canvas;
            try {
                out = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.RGB_565);
                canvas = new Canvas(out);

                // Contraste sutil (+10%) para rosto mais nítido em tela OLED
                float contrast = 1.10f;
                float translate = (-0.5f * contrast + 0.5f) * 255f;
                ColorMatrix cm = new ColorMatrix(new float[] {
                        contrast, 0, 0, 0, translate,
                        0, contrast, 0, 0, translate,
                        0, 0, contrast, 0, translate,
                        0, 0, 0, 1, 0
                });
                Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                imgPaint.setColorFilter(new ColorMatrixColorFilter(cm));

                Rect src = new Rect(x, y, x + side, y + side);
                Rect dst = new Rect(0, 0, targetPx, targetPx);
                canvas.drawBitmap(raw, src, dst, imgPaint);
            } finally {
                if (!raw.isRecycled()) raw.recycle();
            }

            // Vinheta radial sutil nas bordas para destacar o rosto no centro
            Paint vigPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            vigPaint.setShader(new RadialGradient(
                    targetPx * 0.50f, targetPx * 0.44f, targetPx * 0.72f,
                    new int[] { 0x00000000, 0x20000000, 0x82000000 },
                    new float[] { 0.54f, 0.78f, 1.00f },
                    Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, targetPx, targetPx, vigPaint);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String sanitizeCharacterName(String raw) {
        if (raw == null) return "";
        String s = raw.split("/")[0].replaceAll("'[^']*'", "").replaceAll("\\s+", " ").trim();
        if (s.length() > 20) s = s.substring(0, 19).trim();
        return s;
    }

    private static int safeInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return -1; }
    }

    private static int calcSampleSize(int w, int h, int req) {
        int s = 1;
        while ((w / (s * 2)) >= req && (h / (s * 2)) >= req) s *= 2;
        return s;
    }
}
