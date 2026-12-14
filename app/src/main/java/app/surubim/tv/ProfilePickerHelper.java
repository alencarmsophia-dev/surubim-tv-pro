package app.surubim.tv;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Seletor de Perfis Cinema Pro SURUBIM para Fire TV:
 * - Títulos aleatórios já lançados (sem rótulo Top 10) com logo oficial transparente (PNG) + gêneros embaixo
 * - Movimento cinematográfico lento e contínuo no banner (pan + zoom suave) + troca ao navegar entre perfis
 * - Perfil focado cresce e se sobressai sobre os demais com mini borda fina + lápis de edição à esquerda (DPAD_LEFT)
 */
public class ProfilePickerHelper {

    private static final String PREF_SHOWCASE = "surubim_tv_profile_showcase_v2";
    private static final String KEY_ITEMS = "items_logo_json";
    private static final String KEY_TS = "items_ts";
    private static final long SHOWCASE_TTL_MS = 12L * 60L * 60L * 1000L;
    private static final int MAX_IMG_BYTES = 6 * 1024 * 1024;
    private static final String[] TMDB_KEYS = {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };

    private interface SlideApplyCallback {
        void apply(Bitmap bgBmp, Bitmap logoBmp, ShowcaseItem it);
    }

    private static class ShowcaseItem {
        int tmdbId;
        String title;
        String mediaType;
        String genres;
        String backdropUrl;
        String logoUrl;
    }

    private static volatile List<ShowcaseItem> cachedItemsMem = new ArrayList<>();
    private static volatile Bitmap preloadedFirstBmp = null;
    private static volatile Bitmap preloadedFirstLogo = null;
    private static volatile ShowcaseItem preloadedFirstItem = null;
    private static volatile boolean warmupStarted = false;
    private static volatile boolean warmupDone = false;
    private static final List<Runnable> readyWaiters = new ArrayList<>();

    // Ícone vetorial minimalista de lápis (editar perfil à esquerda do avatar focado)
    private static class PencilIconView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int strokeColor = Color.parseColor("#D5DCE8");

        PencilIconView(Context ctx) {
            super(ctx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void setIconColor(int color) {
            this.strokeColor = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setColor(strokeColor);
            p.setStrokeWidth(Math.max(2f, w * 0.085f));
            // Corpo diagonal do lápis (canto inferior esquerdo -> superior direito)
            path.reset();
            path.moveTo(w * 0.22f, h * 0.78f);
            path.lineTo(w * 0.28f, h * 0.56f);
            path.lineTo(w * 0.68f, h * 0.16f);
            path.lineTo(w * 0.84f, h * 0.32f);
            path.lineTo(w * 0.44f, h * 0.72f);
            path.close();
            c.drawPath(path, p);
            c.drawLine(w * 0.58f, h * 0.26f, w * 0.74f, h * 0.42f, p);
        }
    }

    public static class AvatarCrestView extends View {
        private static final int COLOR_INITIAL_TEXT = Color.parseColor("#F7F9FC");
        private static final int AVATAR_TARGET_PX = 256;
        private static final LruCache<String, Bitmap> AVATAR_BMP_CACHE = new LruCache<>(8);
        private static final Set<String> AVATAR_IN_FLIGHT =
                Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
        private String colorKey;
        private String initial;
        private String avatarId;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF oval = new RectF();
        private final Path clipPath = new Path();

        public AvatarCrestView(Context ctx, String colorKey, String name) {
            this(ctx, colorKey, name, "");
        }

        public AvatarCrestView(Context ctx, String colorKey, String name, String avatarId) {
            super(ctx);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = avatarId != null ? avatarId : "";
            ringPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            preloadAvatarForView(ctx, this.avatarId, this);
        }

        public void update(String colorKey, String name) {
            update(colorKey, name, this.avatarId);
        }

        public void update(String colorKey, String name, String avatarId) {
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = avatarId != null ? avatarId : "";
            preloadAvatarForView(getContext(), this.avatarId, this);
            invalidate();
        }

        private static int avatarResId(String id) {
            if ("astro".equals(id)) return R.drawable.av_astro;
            if ("cat".equals(id)) return R.drawable.av_cat;
            if ("fox".equals(id)) return R.drawable.av_fox;
            if ("robot".equals(id)) return R.drawable.av_robot;
            if ("lion".equals(id)) return R.drawable.av_lion;
            if ("owl".equals(id)) return R.drawable.av_owl;
            return 0;
        }

        private static Bitmap decodeAvatarSampled(Context appCtx, int resId) {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeResource(appCtx.getResources(), resId, bounds);
                int sample = 1;
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    while ((bounds.outWidth / sample) > AVATAR_TARGET_PX
                            || (bounds.outHeight / sample) > AVATAR_TARGET_PX) {
                        sample *= 2;
                    }
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                return BitmapFactory.decodeResource(appCtx.getResources(), resId, opts);
            } catch (OutOfMemoryError oom) {
                AVATAR_BMP_CACHE.evictAll();
                try {
                    BitmapFactory.Options fallback = new BitmapFactory.Options();
                    fallback.inSampleSize = 4;
                    fallback.inPreferredConfig = Bitmap.Config.RGB_565;
                    return BitmapFactory.decodeResource(appCtx.getResources(), resId, fallback);
                } catch (Throwable ignored) {
                    return null;
                }
            } catch (Throwable ignored) {
                return null;
            }
        }

        private static void preloadAvatarForView(Context ctx, final String id, final View targetView) {
            final int resId = avatarResId(id);
            if (resId == 0 || ctx == null) return;
            Bitmap cached = AVATAR_BMP_CACHE.get(id);
            if (cached != null && !cached.isRecycled()) return;
            final Context appCtx = ctx.getApplicationContext();
            if (!AVATAR_IN_FLIGHT.add(id)) {
                if (targetView != null) {
                    targetView.postDelayed(targetView::invalidate, 120L);
                }
                return;
            }
            AppExecutors.io(() -> {
                try {
                    Bitmap b = decodeAvatarSampled(appCtx, resId);
                    if (b != null) {
                        AVATAR_BMP_CACHE.put(id, b);
                    }
                } finally {
                    AVATAR_IN_FLIGHT.remove(id);
                }
                if (targetView != null) {
                    targetView.postInvalidate();
                }
            });
        }

        private static Bitmap getAvatarBitmapCached(Context ctx, String id, View targetView) {
            if (id == null || id.isEmpty()) return null;
            Bitmap b = AVATAR_BMP_CACHE.get(id);
            if (b != null && !b.isRecycled()) return b;
            preloadAvatarForView(ctx, id, targetView);
            return null;
        }

        private static String extractInitial(String name) {
            if (name == null) return "S";
            String t = name.trim();
            return t.isEmpty() ? "S" : t.substring(0, 1).toUpperCase();
        }

        private int cachedShaderW = -1, cachedShaderH = -1;
        private String cachedShaderColor = null;
        private Shader cachedRingShader = null;
        private Shader cachedBgShader = null;

        private void ensureShaders(int w, int h, float cx, float cy, float r, int mainC, int lightC, int darkC) {
            if (cachedShaderW == w && cachedShaderH == h && colorKey != null && colorKey.equals(cachedShaderColor)
                    && cachedRingShader != null && cachedBgShader != null) return;
            cachedShaderW = w;
            cachedShaderH = h;
            cachedShaderColor = colorKey;
            cachedRingShader = new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    lightC, mainC, Shader.TileMode.CLAMP);
            cachedBgShader = new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    blend(darkC, mainC, 0.24f), darkC, Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f, cy = h * 0.5f;
            float r = Math.min(w, h) * 0.48f;
            int mainC = ProfileManager.primaryColor(colorKey);
            int lightC = ProfileManager.accentLightColor(colorKey);
            int darkC = ProfileManager.darkSurfaceColor(colorKey);
            float stroke = Math.max(2f, r * 0.055f);
            ensureShaders(w, h, cx, cy, r, mainC, lightC, darkC);

            Bitmap avBmp = getAvatarBitmapCached(getContext(), avatarId, this);
            if (avBmp != null && !avBmp.isRecycled()) {
                float imgR = r - stroke * 0.5f;
                clipPath.reset();
                clipPath.addCircle(cx, cy, imgR, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clipPath);
                oval.set(cx - imgR, cy - imgR, cx + imgR, cy + imgR);
                canvas.drawBitmap(avBmp, null, oval, bmpPaint);
                canvas.restore();

                ringPaint.setStrokeWidth(stroke);
                ringPaint.setShader(cachedRingShader);
                canvas.drawCircle(cx, cy, r - stroke, ringPaint);
                return;
            }

            bgPaint.setShader(cachedBgShader);
            canvas.drawCircle(cx, cy, r, bgPaint);

            ringPaint.setStrokeWidth(stroke);
            ringPaint.setShader(cachedRingShader);
            canvas.drawCircle(cx, cy, r - stroke, ringPaint);

            float innerR = r * 0.74f;
            oval.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR);
            arcPaint.setStrokeWidth(Math.max(1.5f, r * 0.032f));
            arcPaint.setColor(Color.argb(90, Color.red(lightC), Color.green(lightC), Color.blue(lightC)));
            canvas.drawArc(oval, -52f, 104f, false, arcPaint);
            canvas.drawArc(oval, 128f, 104f, false, arcPaint);

            textPaint.setTextSize(r * 0.88f);
            textPaint.setColor(COLOR_INITIAL_TEXT);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float ty = cy - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(initial, cx, ty, textPaint);
        }

        private static int blend(int c1, int c2, float ratio) {
            float inv = 1f - ratio;
            return Color.rgb(
                    Math.round(Color.red(c1) * inv + Color.red(c2) * ratio),
                    Math.round(Color.green(c1) * inv + Color.green(c2) * ratio),
                    Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio)
            );
        }
    }

    private static String mapGenrePt(int id) {
        switch (id) {
            case 28: return "Ação";
            case 12: return "Aventura";
            case 16: return "Animação";
            case 35: return "Comédia";
            case 80: return "Crime";
            case 99: return "Documentário";
            case 18: return "Drama";
            case 10751: return "Família";
            case 14: return "Fantasia";
            case 36: return "História";
            case 27: return "Terror";
            case 10402: return "Música";
            case 9648: return "Mistério";
            case 10749: return "Romance";
            case 878: return "Ficção Científica";
            case 53: return "Suspense";
            case 10752: return "Guerra";
            case 37: return "Faroeste";
            case 10759: return "Ação e Aventura";
            case 10762: return "Infantil";
            case 10765: return "Sci-Fi e Fantasia";
            case 10768: return "Guerra e Política";
            default: return "";
        }
    }

    private static String extractGenresLine(JSONArray gids) {
        if (gids == null || gids.length() == 0) return "";
        List<String> names = new ArrayList<>();
        for (int i = 0; i < gids.length() && names.size() < 3; i++) {
            String n = mapGenrePt(gids.optInt(i, -1));
            if (!n.isEmpty() && !names.contains(n)) names.add(n);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append("  •  ");
            sb.append(names.get(i));
        }
        return sb.toString();
    }

    public static void warmupTop10Banners(final Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled() && !cachedItemsMem.isEmpty()) {
            warmupDone = true;
            return;
        }
        if (warmupStarted) return;
        warmupStarted = true;
        warmupDone = false;

        AppExecutors.io(() -> {
            boolean loadedOk = false;
            try {
                List<ShowcaseItem> items = readCachedShowcase(appCtx);
                boolean stale = isShowcaseCacheStale(appCtx);
                if (items.isEmpty()) {
                    items = fetchRandomReleasedFromTmdb(appCtx);
                } else if (stale) {
                    AppExecutors.io(() -> fetchRandomReleasedFromTmdb(appCtx));
                }
                if (!items.isEmpty()) {
                    List<ShowcaseItem> shuffled = new ArrayList<>(items);
                    Collections.shuffle(shuffled);
                    cachedItemsMem = shuffled;
                    for (int i = 0; i < Math.min(3, shuffled.size()); i++) {
                        ShowcaseItem cand = shuffled.get(i);
                        Bitmap bmp = downloadBitmap(cand.backdropUrl, Bitmap.Config.RGB_565);
                        if (bmp != null) {
                            Bitmap logoBmp = (cand.logoUrl != null && !cand.logoUrl.isEmpty())
                                    ? downloadBitmap(cand.logoUrl, Bitmap.Config.ARGB_8888) : null;
                            preloadedFirstBmp = bmp;
                            preloadedFirstLogo = logoBmp;
                            preloadedFirstItem = cand;
                            loadedOk = true;
                            break;
                        }
                    }
                    if (!loadedOk) loadedOk = !cachedItemsMem.isEmpty();
                }
            } catch (Exception ignored) {
            } finally {
                if (!loadedOk) {
                    warmupStarted = false;
                }
                warmupDone = true;
                notifyReadyWaiters();
            }
        });
    }

    public static void waitUntilBannerReady(final Activity act, final long maxWaitMs, final Runnable onReady) {
        if (onReady == null || act == null || act.isFinishing() || act.isDestroyed()) return;
        if ((warmupDone && !cachedItemsMem.isEmpty()) || (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled())) {
            onReady.run();
            return;
        }
        warmupTop10Banners(act);
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] fired = { false };
        final Runnable fireOnce = () -> {
            if (fired[0]) return;
            fired[0] = true;
            h.removeCallbacksAndMessages(null);
            if (act.isFinishing() || act.isDestroyed()) return;
            onReady.run();
        };
        synchronized (readyWaiters) {
            if (warmupDone) {
                h.post(fireOnce);
                return;
            }
            readyWaiters.add(() -> h.post(fireOnce));
        }
        h.postDelayed(fireOnce, Math.max(500L, maxWaitMs));
    }

    private static void notifyReadyWaiters() {
        List<Runnable> copy;
        synchronized (readyWaiters) {
            if (readyWaiters.isEmpty()) return;
            copy = new ArrayList<>(readyWaiters);
            readyWaiters.clear();
        }
        for (Runnable r : copy) {
            try { r.run(); } catch (Exception ignored) {}
        }
    }

    private static boolean isShowcaseCacheStale(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_SHOWCASE, Context.MODE_PRIVATE);
            long ts = sp.getLong(KEY_TS, 0L);
            return ts <= 0L || (System.currentTimeMillis() - ts) >= SHOWCASE_TTL_MS;
        } catch (Exception e) {
            return true;
        }
    }

    private static List<ShowcaseItem> readCachedShowcase(Context ctx) {
        List<ShowcaseItem> out = new ArrayList<>();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_SHOWCASE, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_ITEMS, "");
            if (raw == null || !raw.startsWith("[")) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length() && out.size() < 14; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ShowcaseItem it = new ShowcaseItem();
                it.tmdbId = o.optInt("id", 0);
                it.title = o.optString("title", "");
                it.mediaType = o.optString("type", "movie");
                it.genres = o.optString("genres", "");
                it.backdropUrl = o.optString("bg", "");
                it.logoUrl = o.optString("logo", "");
                if (!it.backdropUrl.isEmpty() && !it.title.isEmpty()) out.add(it);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String fetchTmdbLogoUrl(String preferredKey, String mediaType, int tmdbId) {
        if (tmdbId <= 0) return "";
        String path = "tv".equals(mediaType) ? "tv" : "movie";
        List<String> keysToTry = new ArrayList<>(TMDB_KEYS.length);
        if (preferredKey != null && !preferredKey.isEmpty()) keysToTry.add(preferredKey);
        for (String k : TMDB_KEYS) {
            if (!keysToTry.contains(k)) keysToTry.add(k);
        }
        for (String key : keysToTry) {
            HttpURLConnection c = null;
            try {
                URL u = new URL("https://api.themoviedb.org/3/" + path + "/" + tmdbId
                        + "/images?include_image_language=pt-BR,en,null&api_key=" + key);
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(9000);
                c.setRequestProperty("Accept", "application/json");
                int code = c.getResponseCode();
                if (code == 429 || (code >= 500 && code < 600)) {
                    try { Thread.sleep(250L); } catch (InterruptedException ignored) {}
                    continue;
                }
                if (code != 200) return "";
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                JSONArray logos = j.optJSONArray("logos");
                if (logos == null || logos.length() == 0) return "";
                String bestPt = "", bestEn = "", bestAny = "";
                for (int i = 0; i < logos.length(); i++) {
                    JSONObject lo = logos.optJSONObject(i);
                    if (lo == null) continue;
                    String fp = lo.optString("file_path", "");
                    if (fp == null || fp.isEmpty() || fp.endsWith(".svg")) continue;
                    String lang = lo.optString("iso_639_1", "");
                    String country = lo.isNull("iso_3166_1") ? "" : lo.optString("iso_3166_1", "");
                    if ("pt".equals(lang) && "PT".equalsIgnoreCase(country)) continue;
                    if ("pt".equals(lang) && bestPt.isEmpty()) bestPt = fp;
                    else if ("en".equals(lang) && bestEn.isEmpty()) bestEn = fp;
                    else if (bestAny.isEmpty()) bestAny = fp;
                }
                String chosen = !bestPt.isEmpty() ? bestPt : (!bestEn.isEmpty() ? bestEn : bestAny);
                return chosen.isEmpty() ? "" : ("https://image.tmdb.org/t/p/w500" + chosen);
            } catch (Exception ignored) {
                return "";
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        }
        return "";
    }

    private static List<ShowcaseItem> fetchRandomReleasedFromTmdb(Context ctx) {
        List<ShowcaseItem> pool = new ArrayList<>();
        String todayStr = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
        int randPage = 1 + (int) (Math.random() * 4); // páginas 1..4 para variedade aleatória real
        String[] endpoints = {
                "https://api.themoviedb.org/3/movie/popular?language=pt-BR&page=" + randPage + "&api_key=",
                "https://api.themoviedb.org/3/tv/popular?language=pt-BR&page=" + randPage + "&api_key="
        };
        String workingKey = null;

        for (String key : TMDB_KEYS) {
            for (int e = 0; e < endpoints.length; e++) {
                String mt = (e == 1) ? "tv" : "movie";
                HttpURLConnection c = null;
                try {
                    URL u = new URL(endpoints[e] + key);
                    c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(9000);
                    c.setRequestProperty("Accept", "application/json");
                    int code = c.getResponseCode();
                    if (code == 429 || (code >= 500 && code < 600)) {
                        try { Thread.sleep(350L); } catch (InterruptedException ignored) {}
                        break;
                    }
                    if (code == 200) {
                        workingKey = key;
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = br.readLine()) != null) sb.append(line);
                        }
                        JSONObject json = new JSONObject(sb.toString());
                        JSONArray res = json.optJSONArray("results");
                        if (res != null) {
                            for (int i = 0; i < res.length(); i++) {
                                JSONObject item = res.optJSONObject(i);
                                if (item == null) continue;
                                String bp = item.optString("backdrop_path", "");
                                if (bp == null || bp.isEmpty() || "null".equals(bp)) continue;
                                String dateRaw = "tv".equals(mt)
                                        ? item.optString("first_air_date", "")
                                        : item.optString("release_date", "");
                                if (dateRaw == null || dateRaw.length() < 10) continue;
                                if (dateRaw.substring(0, 10).compareTo(todayStr) > 0) continue;
                                if (item.optInt("vote_count", 0) < 60) continue;
                                String title = "tv".equals(mt)
                                        ? item.optString("name", item.optString("original_name", ""))
                                        : item.optString("title", item.optString("original_title", ""));
                                if (title == null || title.trim().isEmpty()) continue;

                                ShowcaseItem t = new ShowcaseItem();
                                t.tmdbId = item.optInt("id", 0);
                                t.title = title.trim();
                                t.mediaType = mt;
                                t.genres = extractGenresLine(item.optJSONArray("genre_ids"));
                                t.backdropUrl = "https://image.tmdb.org/t/p/w1280" + bp;
                                t.logoUrl = "";
                                pool.add(t);
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
                }
            }
            if (!pool.isEmpty()) break;
        }

        Collections.shuffle(pool);
        List<ShowcaseItem> selected = new ArrayList<>();
        for (int i = 0; i < pool.size() && selected.size() < 10; i++) {
            ShowcaseItem it = pool.get(i);
            if (workingKey != null) {
                it.logoUrl = fetchTmdbLogoUrl(workingKey, it.mediaType, it.tmdbId);
            }
            selected.add(it);
        }

        if (!selected.isEmpty() && ctx != null) {
            try {
                JSONArray arr = new JSONArray();
                for (ShowcaseItem it : selected) {
                    JSONObject o = new JSONObject();
                    o.put("id", it.tmdbId);
                    o.put("title", it.title);
                    o.put("type", it.mediaType);
                    o.put("genres", it.genres);
                    o.put("bg", it.backdropUrl);
                    o.put("logo", it.logoUrl);
                    arr.put(o);
                }
                ctx.getSharedPreferences(PREF_SHOWCASE, Context.MODE_PRIVATE).edit()
                        .putString(KEY_ITEMS, arr.toString())
                        .putLong(KEY_TS, System.currentTimeMillis())
                        .apply();
            } catch (Exception ignored) {}
        }
        return selected;
    }

    private static Bitmap downloadBitmap(String urlStr, Bitmap.Config cfg) {
        if (urlStr == null || urlStr.isEmpty()) return null;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(9000);
            if (c.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream(32768);
            int total = 0;
            try (InputStream is = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_IMG_BYTES) return null;
                    baos.write(buf, 0, n);
                }
            }
            byte[] data = baos.toByteArray();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            while (bounds.outWidth > 0 && ((bounds.outWidth / sample) > 1280 || (bounds.outHeight / sample) > 720)) sample *= 2;
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = cfg;
                return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            } catch (OutOfMemoryError oom) {
                try {
                    BitmapFactory.Options fallback = new BitmapFactory.Options();
                    fallback.inSampleSize = Math.max(2, sample * 2);
                    fallback.inPreferredConfig = Bitmap.Config.RGB_565;
                    return BitmapFactory.decodeByteArray(data, 0, data.length, fallback);
                } catch (Throwable ignored2) {
                    return null;
                }
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    public static void showPickerDialog(final Activity act, final Runnable onSelected) {
        showPickerDialogInternal(act, onSelected, null, false);
    }

    public static void showStartupPickerDialog(final Activity act, final Runnable onSelected, final Runnable onCancelled) {
        showPickerDialogInternal(act, onSelected, onCancelled, true);
    }

    private static void showPickerDialogInternal(final Activity act, final Runnable onSelected, final Runnable onCancelled, final boolean isStartup) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final List<ProfileManager.Profile> profiles = ProfileManager.getDisplayProfiles(act);
        if (profiles.isEmpty()) {
            if (onSelected != null) onSelected.run();
            return;
        }

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(true);

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#05070C"));

        // ==================== CAMADA 1: PALCO FULL-BLEED COM MOVIMENTO LENTO E SUAVE ====================
        final ImageView imgA = new ImageView(act);
        imgA.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgA.setAlpha(0f);
        root.addView(imgA, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ImageView imgB = new ImageView(act);
        imgB.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgB.setAlpha(0f);
        root.addView(imgB, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final View leftScrim = new View(act);
        leftScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#F505070C"),
                        Color.parseColor("#C205070C"),
                        Color.parseColor("#4405070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        root.addView(leftScrim, new FrameLayout.LayoutParams(
                Math.max(dp(act, 420), Math.round(screenW * 0.56f)),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START));

        final View bottomScrim = new View(act);
        bottomScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{
                        Color.parseColor("#EC04060A"),
                        Color.parseColor("#8C04060A"),
                        Color.parseColor("#0004060A")
                }
        ));
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        root.addView(bottomScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(dp(act, 220), Math.round(screenH * 0.44f)),
                Gravity.BOTTOM));

        // ==================== CAMADA 2: LOGO TRANSPARENTE DO TÍTULO + GÊNEROS (CANTO INFERIOR DIREITO) ====================
        final LinearLayout spotBox = new LinearLayout(act);
        spotBox.setOrientation(LinearLayout.VERTICAL);
        spotBox.setGravity(Gravity.CENTER_HORIZONTAL);
        spotBox.setAlpha(0f);

        final ImageView ivTitleLogo = new ImageView(act);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(act, 320), dp(act, 92));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        spotBox.addView(ivTitleLogo, logoLp);

        final TextView tvTitleFallback = new TextView(act);
        tvTitleFallback.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitleFallback.setTextSize(30f);
        tvTitleFallback.setMaxLines(2);
        tvTitleFallback.setEllipsize(TextUtils.TruncateAt.END);
        tvTitleFallback.setGravity(Gravity.CENTER);
        tvTitleFallback.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitleFallback.setShadowLayer(14f, 0f, 3f, Color.parseColor("#DD000000"));
        tvTitleFallback.setVisibility(View.GONE);
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(dp(act, 360), ViewGroup.LayoutParams.WRAP_CONTENT);
        fbLp.gravity = Gravity.CENTER_HORIZONTAL;
        spotBox.addView(tvTitleFallback, fbLp);

        final TextView tvGenres = new TextView(act);
        tvGenres.setTextColor(Color.parseColor("#E2E8F0"));
        tvGenres.setTextSize(13.5f);
        tvGenres.setLetterSpacing(0.04f);
        tvGenres.setGravity(Gravity.CENTER);
        tvGenres.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvGenres.setShadowLayer(8f, 0f, 2f, Color.parseColor("#DD000000"));
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gLp.gravity = Gravity.CENTER_HORIZONTAL;
        gLp.topMargin = dp(act, 10);
        spotBox.addView(tvGenres, gLp);

        FrameLayout.LayoutParams spotLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        spotLp.rightMargin = dp(act, 52);
        spotLp.bottomMargin = dp(act, 38);
        root.addView(spotBox, spotLp);

        // ==================== CAMADA 3: TRILHO VERTICAL COM SOBREPOSIÇÃO SUAVE + LÁPIS À ESQUERDA ====================
        final LinearLayout rail = new LinearLayout(act);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        rail.setPadding(dp(act, 42), dp(act, 36), dp(act, 24), dp(act, 36));
        rail.setClipChildren(false);
        rail.setClipToPadding(false);
        root.addView(rail, new FrameLayout.LayoutParams(
                Math.max(dp(act, 380), Math.round(screenW * 0.40f)),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START));

        // Logo original S dourado + SURUBIM
        LinearLayout brandRow = new LinearLayout(act);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        brandRow.setPadding(dp(act, 36), 0, 0, 0);
        ImageView mark = new ImageView(act);
        mark.setImageResource(R.drawable.ic_brand_s_gold);
        brandRow.addView(mark, new LinearLayout.LayoutParams(dp(act, 30), dp(act, 30)));
        TextView brand = new TextView(act);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#F5F7FC"));
        brand.setTextSize(17.5f);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brand.setPadding(dp(act, 10), 0, 0, 0);
        brandRow.addView(brand);
        rail.addView(brandRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView heading = new TextView(act);
        heading.setText("Escolha um perfil");
        heading.setTextColor(Color.parseColor("#B6C1D4"));
        heading.setTextSize(14.5f);
        heading.setPadding(dp(act, 38), dp(act, 8), 0, dp(act, 26));
        rail.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout profilesCol = new LinearLayout(act);
        profilesCol.setOrientation(LinearLayout.VERTICAL);
        profilesCol.setClipChildren(false);
        profilesCol.setClipToPadding(false);
        rail.addView(profilesCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ==================== MOTOR DE BANNER COM MOVIMENTO LENTO E TROCA POR PERFIL ====================
        final Handler slideHandler = new Handler(Looper.getMainLooper());
        final boolean[] alive = { true };
        final List<ShowcaseItem> items = new ArrayList<>(cachedItemsMem);
        final int[] curIdx = { 0 };
        final boolean[] useA = { true };
        final boolean[] panDir = { true };
        final Runnable[] cycleTask = new Runnable[1];
        final ObjectAnimator[] activeFadeIn = { null };
        final ObjectAnimator[] activeFadeOut = { null };

        final SlideApplyCallback applySlide = (bgBmp, logoBmp, it) -> {
            if (!alive[0] || !dlg.isShowing() || bgBmp == null) return;
            ImageView inView = useA[0] ? imgA : imgB;
            ImageView outView = useA[0] ? imgB : imgA;
            useA[0] = !useA[0];
            boolean goRight = panDir[0];
            panDir[0] = !panDir[0];

            inView.animate().cancel();
            outView.animate().cancel();
            inView.setImageBitmap(bgBmp);
            inView.setAlpha(0f);
            inView.setScaleX(1.03f);
            inView.setScaleY(1.03f);
            float startTx = dp(act, goRight ? -14 : 14);
            float endTx = dp(act, goRight ? 14 : -14);
            inView.setTranslationX(startTx);
            inView.bringToFront();
            leftScrim.bringToFront();
            bottomScrim.bringToFront();
            spotBox.bringToFront();
            rail.bringToFront();

            if (activeFadeIn[0] != null) { activeFadeIn[0].cancel(); activeFadeIn[0] = null; }
            if (activeFadeOut[0] != null) { activeFadeOut[0].cancel(); activeFadeOut[0] = null; }
            ObjectAnimator fadeIn = ObjectAnimator.ofFloat(inView, "alpha", 0f, 0.92f);
            fadeIn.setDuration(1400L);
            activeFadeIn[0] = fadeIn;
            fadeIn.start();
            // Movimento cinematográfico bem lento e suave (pan horizontal + zoom leve em 12s)
            inView.animate()
                    .scaleX(1.10f)
                    .scaleY(1.10f)
                    .translationX(endTx)
                    .setDuration(12000L)
                    .setInterpolator(new DecelerateInterpolator(0.6f))
                    .start();

            ObjectAnimator fadeOut = ObjectAnimator.ofFloat(outView, "alpha", outView.getAlpha(), 0f);
            fadeOut.setDuration(1400L);
            activeFadeOut[0] = fadeOut;
            fadeOut.start();

            if (it != null) {
                spotBox.animate().cancel();
                spotBox.animate().alpha(0f).setDuration(240L).withEndAction(() -> {
                    if (!alive[0] || !dlg.isShowing()) return;
                    if (logoBmp != null && !logoBmp.isRecycled()) {
                        ivTitleLogo.setImageBitmap(logoBmp);
                        ivTitleLogo.setVisibility(View.VISIBLE);
                        tvTitleFallback.setVisibility(View.GONE);
                    } else {
                        ivTitleLogo.setVisibility(View.GONE);
                        tvTitleFallback.setText(it.title);
                        tvTitleFallback.setVisibility(View.VISIBLE);
                    }
                    tvGenres.setText(it.genres != null ? it.genres : "");
                    tvGenres.setVisibility((it.genres != null && !it.genres.isEmpty()) ? View.VISIBLE : View.GONE);
                    spotBox.animate().alpha(1f).setDuration(600L).start();
                }).start();
            }
        };

        cycleTask[0] = () -> {
            if (!alive[0] || !dlg.isShowing() || items.isEmpty()) return;
            final ShowcaseItem nextItem = items.get(curIdx[0] % items.size());
            curIdx[0] = (curIdx[0] + 1) % items.size();

            AppExecutors.io(() -> {
                final Bitmap bgBmp = downloadBitmap(nextItem.backdropUrl, Bitmap.Config.RGB_565);
                final Bitmap logoBmp = (bgBmp != null && nextItem.logoUrl != null && !nextItem.logoUrl.isEmpty())
                        ? downloadBitmap(nextItem.logoUrl, Bitmap.Config.ARGB_8888) : null;
                slideHandler.post(() -> {
                    if (!alive[0] || !dlg.isShowing()) return;
                    if (bgBmp != null) {
                        applySlide.apply(bgBmp, logoBmp, nextItem);
                        slideHandler.postDelayed(cycleTask[0], 9000L);
                    } else {
                        slideHandler.postDelayed(cycleTask[0], 3000L);
                    }
                });
            });
        };

        final int[] lastProfileFocusIdx = { -1 };
        final List<android.animation.ValueAnimator> allAuraPulses = new ArrayList<>();
        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            for (android.animation.ValueAnimator va : allAuraPulses) {
                try { va.cancel(); } catch (Exception ignored) {}
            }
            allAuraPulses.clear();
            profilesCol.removeAllViews();
            List<ProfileManager.Profile> curList = ProfileManager.getDisplayProfiles(act);
            View firstAvatarFocus = null;

            for (int i = 0; i < curList.size(); i++) {
                final int rowIdx = i;
                final ProfileManager.Profile pr = curList.get(i);

                final LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);

                // Botão Lápis à esquerda (visível apenas no perfil focado; acessível com DPAD_LEFT!)
                final FrameLayout pencilBtn = new FrameLayout(act);
                pencilBtn.setFocusable(false);
                pencilBtn.setClickable(true);
                pencilBtn.setAlpha(0f);
                if (Build.VERSION.SDK_INT >= 26) pencilBtn.setDefaultFocusHighlightEnabled(false);
                final PencilIconView pencilIc = new PencilIconView(act);
                pencilBtn.addView(pencilIc, new FrameLayout.LayoutParams(dp(act, 20), dp(act, 20), Gravity.CENTER));
                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(act, 34), dp(act, 34));
                pLp.rightMargin = dp(act, 8);
                row.addView(pencilBtn, pLp);

                // Avatar focado cresce com aura luminosa radial na cor do próprio perfil (sem borda branca!)
                final FrameLayout avatarFocusBox = new FrameLayout(act);
                avatarFocusBox.setFocusable(true);
                avatarFocusBox.setClickable(true);
                avatarFocusBox.setClipChildren(false);
                avatarFocusBox.setClipToPadding(false);
                if (Build.VERSION.SDK_INT >= 26) avatarFocusBox.setDefaultFocusHighlightEnabled(false);

                final ProfileAuraView auraView = new ProfileAuraView(act, pr.color);
                auraView.setAlpha(0f);
                auraView.setScaleX(0.82f);
                auraView.setScaleY(0.82f);
                FrameLayout.LayoutParams auraLp = new FrameLayout.LayoutParams(dp(act, 118), dp(act, 118), Gravity.CENTER);
                avatarFocusBox.addView(auraView, auraLp);

                final AvatarCrestView avatar = new AvatarCrestView(act, pr.color, pr.name, pr.avatar);
                avatarFocusBox.addView(avatar, new FrameLayout.LayoutParams(dp(act, 68), dp(act, 68), Gravity.CENTER));
                avatarFocusBox.setAlpha(0.62f);
                // Container exatamente do tamanho da aura (118dp) para o hardware NUNCA recortar em quadrado ao animar!
                LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(dp(act, 118), dp(act, 118));
                boxLp.setMargins(-dp(act, 20), -dp(act, 18), -dp(act, 14), -dp(act, 18));
                row.addView(avatarFocusBox, boxLp);

                final android.animation.ValueAnimator[] auraPulse = { null };

                // Nome do perfil (aparece nítido ao lado direito quando focado)
                final TextView tvName = new TextView(act);
                tvName.setText(pr.isKids ? (pr.name + "  ·  KIDS") : pr.name);
                tvName.setTextColor(Color.parseColor(pr.isKids ? "#7DD3FC" : "#FFFFFF"));
                tvName.setTextSize(21f);
                tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvName.setShadowLayer(12f, 0f, 2f, Color.parseColor("#CC000000"));
                tvName.setPadding(dp(act, 22), 0, 0, 0);
                tvName.setAlpha(0f);
                row.addView(tvName, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                final Runnable updateRowVisual = () -> {
                    boolean active = avatarFocusBox.hasFocus() || pencilBtn.hasFocus();
                    if (active) {
                        if (Build.VERSION.SDK_INT >= 21) row.setZ(12f);
                        avatarFocusBox.animate().cancel();
                        avatarFocusBox.animate().scaleX(1.24f).scaleY(1.24f).alpha(1.0f).setDuration(220L).start();
                        auraView.animate().cancel();
                        auraView.animate().alpha(1.0f).scaleX(1.0f).scaleY(1.0f).setDuration(260L).start();
                        if (auraPulse[0] == null) {
                            android.animation.ValueAnimator p = android.animation.ValueAnimator.ofFloat(0.95f, 1.07f);
                            p.setDuration(2100L);
                            p.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                            p.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                            p.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                            p.addUpdateListener(an -> {
                                float sc = (float) an.getAnimatedValue();
                                auraView.setScaleX(sc);
                                auraView.setScaleY(sc);
                            });
                            auraPulse[0] = p;
                            allAuraPulses.add(p);
                            p.start();
                        }
                        tvName.animate().alpha(1f).translationX(dp(act, 4)).setDuration(200L).start();
                        pencilBtn.animate().alpha(pencilBtn.hasFocus() ? 1.0f : 0.78f)
                                .scaleX(pencilBtn.hasFocus() ? 1.22f : 1.0f)
                                .scaleY(pencilBtn.hasFocus() ? 1.22f : 1.0f)
                                .setDuration(160L).start();
                        pencilIc.setIconColor(Color.parseColor(pencilBtn.hasFocus() ? "#E8BC66" : "#D5DCE8"));
                    } else {
                        if (Build.VERSION.SDK_INT >= 21) row.setZ(1f);
                        pencilBtn.setFocusable(false);
                        if (auraPulse[0] != null) {
                            auraPulse[0].cancel();
                            auraPulse[0] = null;
                        }
                        auraView.animate().cancel();
                        auraView.animate().alpha(0f).scaleX(0.76f).scaleY(0.76f).setDuration(200L).start();
                        avatarFocusBox.animate().cancel();
                        avatarFocusBox.animate().scaleX(1.0f).scaleY(1.0f).alpha(0.58f).setDuration(200L).start();
                        tvName.animate().alpha(0f).translationX(0f).setDuration(150L).start();
                        pencilBtn.animate().cancel();
                        pencilBtn.animate().alpha(0f).scaleX(1.0f).scaleY(1.0f).setDuration(150L).start();
                    }
                };

                avatarFocusBox.setOnFocusChangeListener((v, has) -> {
                    updateRowVisual.run();
                    if (has && lastProfileFocusIdx[0] != -1 && lastProfileFocusIdx[0] != rowIdx && items.size() > 1) {
                        // Troca suave para outro filme/série aleatório ao navegar entre perfis!
                        slideHandler.removeCallbacks(cycleTask[0]);
                        slideHandler.post(cycleTask[0]);
                    }
                    if (has) lastProfileFocusIdx[0] = rowIdx;
                });
                pencilBtn.setOnFocusChangeListener((v, has) -> updateRowVisual.run());

                avatarFocusBox.setOnKeyListener((v, keyCode, ev) -> {
                    if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        pencilBtn.setFocusable(true);
                if (Build.VERSION.SDK_INT >= 26) pencilBtn.setDefaultFocusHighlightEnabled(false);
                        pencilBtn.requestFocus();
                        return true;
                    }
                    return false;
                });
                pencilBtn.setOnKeyListener((v, keyCode, ev) -> {
                    if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        avatarFocusBox.requestFocus();
                        pencilBtn.setFocusable(false);
                        return true;
                    }
                    return false;
                });

                pencilBtn.setOnClickListener(v -> showEditProfileDialog(act, pr, () -> renderRef[0].run()));
                avatarFocusBox.setOnClickListener(v -> {
                    dlg.dismiss();
                    showSwitchOverlayAndRun(act, pr, onSelected, isStartup);
                });

                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = dp(act, 14);
                profilesCol.addView(row, rlp);
                if (i == 0) firstAvatarFocus = avatarFocusBox;
            }
            if (firstAvatarFocus != null) firstAvatarFocus.requestFocus();
        };

        dlg.setOnDismissListener(d -> {
            alive[0] = false;
            slideHandler.removeCallbacksAndMessages(null);
            if (activeFadeIn[0] != null) { activeFadeIn[0].cancel(); activeFadeIn[0] = null; }
            if (activeFadeOut[0] != null) { activeFadeOut[0].cancel(); activeFadeOut[0] = null; }
            imgA.animate().cancel();
            imgB.animate().cancel();
            spotBox.animate().cancel();
            for (android.animation.ValueAnimator va : allAuraPulses) {
                try { va.cancel(); } catch (Exception ignored) {}
            }
            allAuraPulses.clear();
        });

        if (onCancelled != null) {
            dlg.setOnCancelListener(d -> onCancelled.run());
        }

        // Pinta o 1º banner + logo transparente pré-carregados ANTES de dlg.show() (zero tela vazia!)
        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()) {
            imgA.setImageBitmap(preloadedFirstBmp);
            imgA.setAlpha(0.92f);
            imgA.setScaleX(1.03f);
            imgA.setScaleY(1.03f);
            imgA.setTranslationX(dp(act, -14));
            useA[0] = false;
            if (preloadedFirstItem != null) {
                if (preloadedFirstLogo != null && !preloadedFirstLogo.isRecycled()) {
                    ivTitleLogo.setImageBitmap(preloadedFirstLogo);
                    ivTitleLogo.setVisibility(View.VISIBLE);
                    tvTitleFallback.setVisibility(View.GONE);
                } else {
                    ivTitleLogo.setVisibility(View.GONE);
                    tvTitleFallback.setText(preloadedFirstItem.title);
                    tvTitleFallback.setVisibility(View.VISIBLE);
                }
                tvGenres.setText(preloadedFirstItem.genres != null ? preloadedFirstItem.genres : "");
                tvGenres.setVisibility((preloadedFirstItem.genres != null && !preloadedFirstItem.genres.isEmpty()) ? View.VISIBLE : View.GONE);
                spotBox.setAlpha(1f);
                for (int i = 0; i < items.size(); i++) {
                    if (items.get(i).backdropUrl.equals(preloadedFirstItem.backdropUrl)) {
                        curIdx[0] = (i + 1) % items.size();
                        break;
                    }
                }
            }
        }

        dlg.setContentView(root);
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        dlg.show();
        renderRef[0].run();

        if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()) {
            imgA.animate()
                    .scaleX(1.10f)
                    .scaleY(1.10f)
                    .translationX(dp(act, 14))
                    .setDuration(12000L)
                    .setInterpolator(new DecelerateInterpolator(0.6f))
                    .start();
            if (items.size() > 1) {
                slideHandler.postDelayed(cycleTask[0], 9000L);
            }
        } else if (!items.isEmpty()) {
            slideHandler.post(cycleTask[0]);
        } else {
            warmupTop10Banners(act);
            waitUntilBannerReady(act, 8500L, () -> {
                if (!alive[0] || !dlg.isShowing()) return;
                if (!cachedItemsMem.isEmpty()) {
                    items.clear();
                    items.addAll(cachedItemsMem);
                    curIdx[0] = 0;
                    if (preloadedFirstBmp != null && !preloadedFirstBmp.isRecycled()) {
                        applySlide.apply(preloadedFirstBmp, preloadedFirstLogo, preloadedFirstItem);
                        slideHandler.postDelayed(cycleTask[0], 9000L);
                    } else {
                        slideHandler.post(cycleTask[0]);
                    }
                }
            });
        }
    }

    private static void showEditProfileDialog(final Activity act, final ProfileManager.Profile pr, final Runnable onSaved) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final Dialog ed = new Dialog(act);
        ed.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(act, 26), dp(act, 24), dp(act, 26), dp(act, 22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0D1320"));
        bg.setCornerRadius(dp(act, 18));
        bg.setStroke(dp(act, 2), Color.parseColor("#2A354D"));
        box.setBackground(bg);

        TextView title = new TextView(act);
        title.setText("Editar " + pr.name);
        title.setTextColor(Color.parseColor("#F4F6FA"));
        title.setTextSize(18f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        box.addView(title);

        final EditText etName = new EditText(act);
        etName.setText(pr.name);
        etName.setHint("Nome do perfil");
        etName.setHintTextColor(Color.parseColor("#6B778D"));
        etName.setTextColor(Color.WHITE);
        etName.setSingleLine(true);
        etName.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(24) });
        etName.setPadding(dp(act, 14), dp(act, 10), dp(act, 14), dp(act, 10));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(Color.parseColor("#131B2C"));
        inBg.setCornerRadius(dp(act, 12));
        inBg.setStroke(dp(act, 1), Color.parseColor("#2E3B56"));
        etName.setBackground(inBg);
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(dp(act, 320), dp(act, 46));
        inLp.topMargin = dp(act, 14);
        box.addView(etName, inLp);

        TextView lblColor = new TextView(act);
        lblColor.setText("Cor do avatar");
        lblColor.setTextColor(Color.parseColor("#8A94A6"));
        lblColor.setTextSize(12.5f);
        lblColor.setPadding(0, dp(act, 16), 0, dp(act, 10));
        box.addView(lblColor);

        final String[] pickedColor = { pr.color };
        final LinearLayout colorRow = new LinearLayout(act);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        final View[] swatches = new View[ProfileManager.COLORS.length];

        for (int i = 0; i < ProfileManager.COLORS.length; i++) {
            final String ck = ProfileManager.COLORS[i];
            View sw = new View(act);
            sw.setFocusable(true);
            sw.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) sw.setDefaultFocusHighlightEnabled(false);
            swatches[i] = sw;
            sw.setOnClickListener(v -> {
                pickedColor[0] = ck;
                for (int k = 0; k < swatches.length; k++) {
                    updateSwatchBg(act, swatches[k], ProfileManager.COLORS[k], ProfileManager.COLORS[k].equals(pickedColor[0]));
                }
            });
            updateSwatchBg(act, sw, ck, ck.equals(pickedColor[0]));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38));
            if (i > 0) slp.leftMargin = dp(act, 12);
            colorRow.addView(sw, slp);
        }
        box.addView(colorRow);

        TextView lblAvatar = new TextView(act);
        lblAvatar.setText("Foto do perfil");
        lblAvatar.setTextColor(Color.parseColor("#8A94A6"));
        lblAvatar.setTextSize(12.5f);
        lblAvatar.setPadding(0, dp(act, 16), 0, dp(act, 10));
        box.addView(lblAvatar);

        final String[] pickedAvatar = { (pr.avatar != null && !pr.avatar.isEmpty()) ? pr.avatar : ProfileManager.defaultAvatarFor(pr.id) };
        HorizontalScrollView avScroll = new HorizontalScrollView(act);
        avScroll.setFocusable(false);
        avScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout avRow = new LinearLayout(act);
        avRow.setOrientation(LinearLayout.HORIZONTAL);
        avRow.setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 4));
        final FrameLayout[] avWraps = new FrameLayout[ProfileManager.AVATARS.length];
        final AvatarCrestView[] avViews = new AvatarCrestView[ProfileManager.AVATARS.length];

        for (int i = 0; i < ProfileManager.AVATARS.length; i++) {
            final String ak = ProfileManager.AVATARS[i];
            final FrameLayout wrap = new FrameLayout(act);
            wrap.setPadding(dp(act, 3), dp(act, 3), dp(act, 3), dp(act, 3));
            wrap.setFocusable(true);
            wrap.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) wrap.setDefaultFocusHighlightEnabled(false);

            final AvatarCrestView avv = new AvatarCrestView(act, pickedColor[0], pr.name, ak);
            wrap.addView(avv, new FrameLayout.LayoutParams(dp(act, 54), dp(act, 54), Gravity.CENTER));
            avWraps[i] = wrap;
            avViews[i] = avv;

            final Runnable refreshAvBorders = () -> {
                for (int k = 0; k < avWraps.length; k++) {
                    boolean sel = ProfileManager.AVATARS[k].equals(pickedAvatar[0]);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setShape(GradientDrawable.OVAL);
                    gd.setColor(Color.TRANSPARENT);
                    if (sel) gd.setStroke(dp(act, 2), Color.parseColor("#E8BC66"));
                    else if (avWraps[k].hasFocus()) gd.setStroke(dp(act, 2), Color.parseColor("#94A3B8"));
                    avWraps[k].setBackground(gd);
                }
            };

            wrap.setOnFocusChangeListener((v, has) -> refreshAvBorders.run());
            wrap.setOnClickListener(v -> {
                pickedAvatar[0] = ak;
                refreshAvBorders.run();
            });

            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(act, 60), dp(act, 60));
            if (i > 0) alp.leftMargin = dp(act, 10);
            avRow.addView(wrap, alp);
            if (i == ProfileManager.AVATARS.length - 1) refreshAvBorders.run();
        }
        avScroll.addView(avRow);
        box.addView(avScroll, new LinearLayout.LayoutParams(dp(act, 360), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(act, 22);

        TextView btnNo = new TextView(act);
        btnNo.setText("Cancelar");
        btnNo.setGravity(Gravity.CENTER);
        btnNo.setTextSize(13.5f);
        btnNo.setTextColor(Color.parseColor("#CBD5E1"));
        btnNo.setBackground(makePillBg(act));
        btnNo.setPadding(dp(act, 20), 0, dp(act, 20), 0);
        btnNo.setFocusable(true);
        btnNo.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnNo.setDefaultFocusHighlightEnabled(false);
        btnNo.setOnClickListener(v -> ed.dismiss());
        btnRow.addView(btnNo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40)));

        TextView btnOk = new TextView(act);
        btnOk.setText("Salvar");
        btnOk.setGravity(Gravity.CENTER);
        btnOk.setTextSize(13.5f);
        btnOk.setTextColor(Color.parseColor("#14110A"));
        btnOk.setTypeface(Typeface.DEFAULT_BOLD);
        btnOk.setBackgroundResource(R.drawable.bg_btn);
        btnOk.setPadding(dp(act, 24), 0, dp(act, 24), 0);
        btnOk.setFocusable(true);
        btnOk.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnOk.setDefaultFocusHighlightEnabled(false);
        btnOk.setOnClickListener(v -> {
            String nm = etName.getText().toString().trim();
            if (nm.isEmpty()) nm = pr.name;
            ProfileManager.setAvatarId(act, pr.id, pickedAvatar[0]);
            ProfileManager.updateProfileLocal(act, pr.id, nm, pickedColor[0]);
            CloudSyncHelper.updateProfileRemoteAsync(act, pr.id, nm, pickedColor[0]);
            ed.dismiss();
            Toast.makeText(act, "Perfil atualizado", Toast.LENGTH_SHORT).show();
            if (onSaved != null) onSaved.run();
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 40));
        okLp.leftMargin = dp(act, 10);
        btnRow.addView(btnOk, okLp);
        box.addView(btnRow, brlp);

        ed.setContentView(box);
        if (ed.getWindow() != null) ed.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if (act.isFinishing() || act.isDestroyed()) return;
        ed.show();
    }

    private static void updateSwatchBg(Context ctx, View v, String colorKey, boolean selected) {
        GradientDrawable foc = new GradientDrawable();
        foc.setShape(GradientDrawable.OVAL);
        foc.setColor(ProfileManager.primaryColor(colorKey));
        foc.setStroke(dp(ctx, 3), Color.WHITE);

        GradientDrawable norm = new GradientDrawable();
        norm.setShape(GradientDrawable.OVAL);
        norm.setColor(ProfileManager.primaryColor(colorKey));
        norm.setStroke(dp(ctx, selected ? 2 : 1), selected ? Color.parseColor("#F4F6FA") : Color.parseColor("#2A354D"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        v.setBackground(sld);
    }

    private static StateListDrawable makeProfileCardBg(Context ctx, String colorKey) {
        int accent = ProfileManager.primaryColor(colorKey);
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(ProfileManager.darkSurfaceColor(colorKey));
        foc.setCornerRadius(dp(ctx, 22));
        foc.setStroke(dp(ctx, 2), accent);

        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#0E131D"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#182030"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

    private static StateListDrawable makePillBg(Context ctx) {
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(Color.parseColor("#221D15"));
        foc.setCornerRadius(dp(ctx, 22));
        foc.setStroke(dp(ctx, 2), Color.parseColor("#D9A441"));

        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#121722"));
        norm.setCornerRadius(dp(ctx, 22));
        norm.setStroke(dp(ctx, 2), Color.parseColor("#222C40"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }


    private static void showSwitchOverlayAndRun(final Activity act, final ProfileManager.Profile target, final Runnable onSelected, final boolean forceOverlay) {
        // Transição direta e limpa sem overlay duplicado de 3 listras:
        // a própria Home já exibe o carregamento oficial único ("Preparando seu cinema...").
        ProfileManager.switchToProfile(act, target.id, onSelected);
    }

    /**
     * Aura luminosa radial multicamada na cor do perfil (substitui a borda branca com acabamento cinema).
     */
    private static class ProfileAuraView extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int mainColor;
        private final int lightColor;
        private int lastW = -1, lastH = -1;

        ProfileAuraView(android.content.Context ctx, String colorKey) {
            super(ctx);
            this.mainColor = ProfileManager.primaryColor(colorKey);
            this.lightColor = ProfileManager.accentLightColor(colorKey);
        }

        private int withAlpha(int color, int a) {
            return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            if (w != lastW || h != lastH) {
                lastW = w;
                lastH = h;
                paint.setShader(new android.graphics.RadialGradient(
                        cx, cy, r,
                        new int[]{
                                withAlpha(lightColor, 215),
                                withAlpha(mainColor, 165),
                                withAlpha(mainColor, 82),
                                withAlpha(mainColor, 20),
                                Color.TRANSPARENT,
                                Color.TRANSPARENT
                        },
                        new float[]{ 0.0f, 0.36f, 0.56f, 0.72f, 0.84f, 1.0f },
                        android.graphics.Shader.TileMode.CLAMP
                ));
            }
            canvas.drawCircle(cx, cy, r, paint);
        }
    }
}
