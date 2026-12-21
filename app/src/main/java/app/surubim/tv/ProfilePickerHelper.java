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
    private static final int MAX_IMG_BYTES = 2 * 1024 * 1024;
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
        private String colorKey;
        private String initial;
        private String avatarId;
        private Bitmap loadedBmp;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF boxRect = new RectF();
        private final RectF strokeRect = new RectF();
        private final Path clipPath = new Path();
        private int lastShaderW = -1, lastShaderH = -1;
        private String lastShaderColor = "";

        public AvatarCrestView(Context ctx, String colorKey, String name) {
            this(ctx, colorKey, name, "");
        }

        public AvatarCrestView(Context ctx, String colorKey, String name, String avatarId) {
            super(ctx);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = avatarId != null ? avatarId : "";
            ringPaint.setStyle(Paint.Style.STROKE);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            triggerBitmapLoad();
        }

        public void update(String colorKey, String name) {
            update(colorKey, name, this.avatarId);
        }

        public void update(String colorKey, String name, String avatarId) {
            String nextAv = avatarId != null ? avatarId : "";
            boolean avChanged = !nextAv.equals(this.avatarId);
            this.colorKey = colorKey != null ? colorKey : "gold";
            this.initial = extractInitial(name);
            this.avatarId = nextAv;
            this.lastShaderColor = "";
            if (avChanged || loadedBmp == null || loadedBmp.isRecycled()) {
                triggerBitmapLoad();
            }
            invalidate();
        }

        private void triggerBitmapLoad() {
            if (avatarId == null || avatarId.isEmpty() || "mono".equals(avatarId)) {
                loadedBmp = null;
                return;
            }
            Bitmap cached = AvatarCatalog.getCachedBitmap(avatarId);
            if (cached != null && !cached.isRecycled()) {
                loadedBmp = cached;
                return;
            }
            loadedBmp = null;
            final String reqId = avatarId;
            AvatarCatalog.loadBitmapAsync(getContext(), reqId, (id, bmp) -> {
                if (reqId.equals(AvatarCrestView.this.avatarId) && bmp != null && !bmp.isRecycled()) {
                    AvatarCrestView.this.loadedBmp = bmp;
                    invalidate();
                }
            });
        }

        private static String extractInitial(String name) {
            if (name == null) return "S";
            String t = name.trim();
            return t.isEmpty() ? "S" : t.substring(0, 1).toUpperCase();
        }

        private void ensureShaders(int w, int h) {
            if (w == lastShaderW && h == lastShaderH && colorKey.equals(lastShaderColor)) return;
            lastShaderW = w;
            lastShaderH = h;
            lastShaderColor = colorKey;
            int mainC = ProfileManager.primaryColor(colorKey);
            int lightC = ProfileManager.accentLightColor(colorKey);
            int darkC = ProfileManager.darkSurfaceColor(colorKey);
            ringPaint.setShader(new LinearGradient(0, 0, w, h, lightC, mainC, Shader.TileMode.CLAMP));
            bgPaint.setShader(new LinearGradient(0, 0, w, h, blend(darkC, mainC, 0.34f), darkC, Shader.TileMode.CLAMP));
        }

        private final Paint subtleBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        {
            subtleBorderPaint.setStyle(Paint.Style.STROKE);
            subtleBorderPaint.setColor(Color.parseColor("#1FFFFFFF"));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);

            float side = Math.min(w, h);
            float left = (w - side) * 0.5f;
            float top = (h - side) * 0.5f;
            float stroke = Math.max(1.5f, side * 0.012f);
            float radius = side * 0.12f;

            boxRect.set(left, top, left + side, top + side);
            strokeRect.set(left + stroke * 0.5f, top + stroke * 0.5f, left + side - stroke * 0.5f, top + side - stroke * 0.5f);

            Bitmap avBmp = loadedBmp;
            if (avBmp != null && !avBmp.isRecycled()) {
                clipPath.reset();
                clipPath.addRoundRect(boxRect, radius, radius, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clipPath);
                canvas.drawBitmap(avBmp, null, boxRect, bmpPaint);
                canvas.restore();

                subtleBorderPaint.setStrokeWidth(stroke);
                canvas.drawRoundRect(strokeRect, radius, radius, subtleBorderPaint);
                return;
            }

            canvas.drawRoundRect(boxRect, radius, radius, bgPaint);
            subtleBorderPaint.setStrokeWidth(stroke);
            canvas.drawRoundRect(strokeRect, radius, radius, subtleBorderPaint);

            textPaint.setTextSize(side * 0.44f);
            textPaint.setColor(COLOR_INITIAL_TEXT);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float ty = (top + side * 0.5f) - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(initial, left + side * 0.5f, ty, textPaint);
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
        root.setBackgroundColor(Color.parseColor("#000000"));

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
                        Color.parseColor("#FF000000"),
                        Color.parseColor("#D8000000"),
                        Color.parseColor("#88000000"),
                        Color.parseColor("#24000000"),
                        Color.parseColor("#00000000")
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
                        Color.parseColor("#FF000000"),
                        Color.parseColor("#C8000000"),
                        Color.parseColor("#00000000")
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
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        spotLp.rightMargin = dp(act, 48);
        spotLp.topMargin = dp(act, 34);
        root.addView(spotBox, spotLp);

        // ==================== CAMADA 3: MARCA TOPO-ESQUERDA + SELETOR INFERIOR ESTILO NETFLIX TV ====================
        final LinearLayout brandRow = new LinearLayout(act);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(act);
        mark.setImageResource(R.drawable.ic_brand_s_gold);
        brandRow.addView(mark, new LinearLayout.LayoutParams(dp(act, 28), dp(act, 28)));
        TextView brand = new TextView(act);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#F5F7FC"));
        brand.setTextSize(17f);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brand.setPadding(dp(act, 10), 0, 0, 0);
        brandRow.addView(brand);
        FrameLayout.LayoutParams brLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        brLp.leftMargin = dp(act, 44);
        brLp.topMargin = dp(act, 32);
        root.addView(brandRow, brLp);

        final LinearLayout bottomDeck = new LinearLayout(act);
        bottomDeck.setOrientation(LinearLayout.VERTICAL);
        bottomDeck.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        bottomDeck.setClipChildren(false);
        bottomDeck.setClipToPadding(false);
        bottomDeck.setPadding(dp(act, 44), dp(act, 18), dp(act, 44), dp(act, 44));

        final TextView heading = new TextView(act);
        heading.setText("");
        heading.setVisibility(View.GONE);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(22f);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setShadowLayer(10f, 0f, 2f, Color.parseColor("#AA000000"));
        heading.setPadding(0, 0, 0, dp(act, 22));
        bottomDeck.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout profilesCol = new LinearLayout(act);
        profilesCol.setOrientation(LinearLayout.HORIZONTAL);
        profilesCol.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        profilesCol.setClipChildren(false);
        profilesCol.setClipToPadding(false);
        bottomDeck.addView(profilesCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(bottomDeck, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        // Alias kept for bringToFront compatibility in slideshow
        final View rail = bottomDeck;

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
            brandRow.bringToFront();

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
                if (!alive[0]) return;
                final Bitmap bgBmp = downloadBitmap(nextItem.backdropUrl, Bitmap.Config.RGB_565);
                if (!alive[0]) return;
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

        int initialActiveIdx = 0;
        try {
            String activeId = ProfileManager.getActiveProfileId(act);
            List<ProfileManager.Profile> initList = ProfileManager.getDisplayProfiles(act);
            if (activeId != null && initList != null) {
                for (int i = 0; i < initList.size(); i++) {
                    ProfileManager.Profile pr = initList.get(i);
                    if (pr != null && activeId.equals(pr.id)) {
                        initialActiveIdx = i;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        final int[] lastProfileFocusIdx = { initialActiveIdx };
        final boolean[] editMode = { false };
        final boolean[] launching = { false };
        final List<android.animation.ValueAnimator> allAuraPulses = new ArrayList<>();
        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            profilesCol.removeAllViews();
            List<ProfileManager.Profile> curList = ProfileManager.getDisplayProfiles(act);
            final List<View> focusTiles = new ArrayList<>();
            int tileDp = 108;
            int gapDp = 24;

            for (int i = 0; i < curList.size(); i++) {
                final int tileIdx = i;
                final ProfileManager.Profile pr = curList.get(i);

                final LinearLayout cell = new LinearLayout(act);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setClipChildren(false);
                cell.setClipToPadding(false);

                final FrameLayout focusBox = new FrameLayout(act);
                focusBox.setFocusable(true);
                focusBox.setClickable(true);
                focusBox.setClipChildren(false);
                focusBox.setClipToPadding(false);
                if (Build.VERSION.SDK_INT >= 26) focusBox.setDefaultFocusHighlightEnabled(false);

                final AvatarCrestView avatar = new AvatarCrestView(act, pr.color, pr.name, pr.avatar);
                focusBox.addView(avatar, new FrameLayout.LayoutParams(dp(act, tileDp), dp(act, tileDp), Gravity.CENTER));

                if (editMode[0]) {
                    View editScrim = new View(act);
                    GradientDrawable sGd = new GradientDrawable();
                    sGd.setColor(Color.parseColor("#99000000"));
                    sGd.setCornerRadius(dp(act, 12));
                    editScrim.setBackground(sGd);
                    focusBox.addView(editScrim, new FrameLayout.LayoutParams(dp(act, tileDp), dp(act, tileDp), Gravity.CENTER));

                    ImageView pencilIv = new ImageView(act);
                    pencilIv.setImageResource(R.drawable.ic_edit_pencil_24);
                    pencilIv.setColorFilter(Color.WHITE);
                    focusBox.addView(pencilIv, new FrameLayout.LayoutParams(dp(act, 34), dp(act, 34), Gravity.CENTER));
                }

                // Borda de foco D-Pad (3dp branco nítido estilo Netflix TV)
                final View focusRing = new View(act);
                GradientDrawable ringGd = new GradientDrawable();
                ringGd.setColor(Color.TRANSPARENT);
                ringGd.setCornerRadius(dp(act, 13));
                ringGd.setStroke(dp(act, 3), Color.WHITE);
                focusRing.setBackground(ringGd);
                focusRing.setAlpha(0f);
                focusBox.addView(focusRing, new FrameLayout.LayoutParams(
                        dp(act, tileDp + 6), dp(act, tileDp + 6), Gravity.CENTER));

                cell.addView(focusBox, new LinearLayout.LayoutParams(dp(act, tileDp + 6), dp(act, tileDp + 6)));

                final TextView tvName = new TextView(act);
                tvName.setText(pr.isKids ? (pr.name + " · Kids") : pr.name);
                tvName.setTextColor(Color.parseColor(pr.isKids ? "#7DD3FC" : "#B3B3B8"));
                tvName.setTextSize(15f);
                tvName.setGravity(Gravity.CENTER);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                tvName.setPadding(0, dp(act, 10), 0, 0);
                cell.addView(tvName, new LinearLayout.LayoutParams(dp(act, tileDp + 16), ViewGroup.LayoutParams.WRAP_CONTENT));

                focusBox.setOnFocusChangeListener((v, has) -> {
                    focusBox.animate().scaleX(has ? 1.12f : 1.0f).scaleY(has ? 1.12f : 1.0f).setDuration(160L).start();
                    focusRing.animate().alpha(has ? 1f : 0f).setDuration(140L).start();
                    tvName.setTextColor(Color.parseColor(has ? "#FFFFFF" : (pr.isKids ? "#7DD3FC" : "#9E9EA3")));
                    if (has) {
                        if (lastProfileFocusIdx[0] != tileIdx && items.size() > 1) {
                            slideHandler.removeCallbacks(cycleTask[0]);
                            slideHandler.post(cycleTask[0]);
                        }
                        lastProfileFocusIdx[0] = tileIdx;
                    }
                });

                focusBox.setOnClickListener(v -> {
                    if (editMode[0]) {
                        slideHandler.removeCallbacks(cycleTask[0]);
                        ProfileEditActivity.launch(act, pr.id, () -> {
                            if (!act.isFinishing() && !act.isDestroyed() && dlg.isShowing()) {
                                renderRef[0].run();
                                if (items.size() > 1) slideHandler.postDelayed(cycleTask[0], 6000L);
                            }
                        });
                        return;
                    }
                    if (launching[0]) return;
                    launching[0] = true;

                    android.content.SharedPreferences stateSp = act.getSharedPreferences(
                            "surubim_profile_picker_state", Context.MODE_PRIVATE);
                    boolean isFirstAccess = !stateSp.getBoolean("has_completed_first_load", false);
                    if (isFirstAccess) {
                        android.content.SharedPreferences catSp = ApiClient.prefs(act);
                        if (catSp.getBoolean("loaded_1", false) && catSp.getBoolean("loaded_2", false)) {
                            stateSp.edit().putBoolean("has_completed_first_load", true).apply();
                        }
                        try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
                        showSwitchOverlayAndRun(act, pr, onSelected, isStartup);
                        return;
                    }

                    // 2º+ acesso: transição cinematográfica estilo Netflix TV (avatar expande ao centro + aro minimalista -> revela Home)
                    alive[0] = false;
                    slideHandler.removeCallbacksAndMessages(null);
                    if (activeFadeIn[0] != null) activeFadeIn[0].cancel();
                    if (activeFadeOut[0] != null) activeFadeOut[0].cancel();

                    int[] avLoc = new int[2];
                    int[] rootLoc = new int[2];
                    avatar.getLocationInWindow(avLoc);
                    root.getLocationInWindow(rootLoc);
                    int avW = avatar.getWidth() > 0 ? avatar.getWidth() : dp(act, tileDp);
                    int avH = avatar.getHeight() > 0 ? avatar.getHeight() : dp(act, tileDp);
                    int rootW = root.getWidth() > 0 ? root.getWidth() : act.getResources().getDisplayMetrics().widthPixels;
                    int rootH = root.getHeight() > 0 ? root.getHeight() : act.getResources().getDisplayMetrics().heightPixels;
                    float startX = avLoc[0] - rootLoc[0];
                    float startY = avLoc[1] - rootLoc[1];
                    float targetX = (rootW - avW) * 0.5f;
                    float targetY = (rootH - avH) * 0.42f;

                    final View zoomVeil = new View(act);
                    zoomVeil.setBackgroundColor(Color.parseColor("#FF000000"));
                    zoomVeil.setAlpha(0f);
                    root.addView(zoomVeil, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    final AvatarCrestView flyAvatar = new AvatarCrestView(act, pr.color, pr.name, pr.avatar);
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(avW, avH, Gravity.TOP | Gravity.START);
                    flyAvatar.setTranslationX(startX);
                    flyAvatar.setTranslationY(startY);
                    root.addView(flyAvatar, flp);

                    final ProfileSpinnerRingView spinner = new ProfileSpinnerRingView(act, pr.isKids ? "#38BDF8" : "#E5B85C");
                    spinner.setAlpha(0f);
                    int spinSz = dp(act, 34);
                    FrameLayout.LayoutParams spinLp = new FrameLayout.LayoutParams(spinSz, spinSz, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                    spinLp.topMargin = Math.round(targetY + avH * 1.46f * 0.72f + dp(act, 28));
                    root.addView(spinner, spinLp);

                    avatar.setVisibility(View.INVISIBLE);

                    android.animation.TimeInterpolator easeOut = (Build.VERSION.SDK_INT >= 21)
                            ? new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
                            : new DecelerateInterpolator(2.2f);

                    zoomVeil.animate().alpha(1f).setDuration(260L).setInterpolator(easeOut).start();
                    brandRow.animate().alpha(0f).setDuration(180L).start();
                    spotBox.animate().alpha(0f).setDuration(180L).start();
                    profilesCol.animate().alpha(0f).setDuration(180L).start();

                    flyAvatar.animate()
                            .translationX(targetX)
                            .translationY(targetY)
                            .scaleX(1.46f)
                            .scaleY(1.46f)
                            .setDuration(380L)
                            .setInterpolator(easeOut)
                            .withEndAction(() -> {
                                if (!dlg.isShowing() || act.isFinishing() || act.isDestroyed()) return;
                                spinner.startSpin();
                                spinner.animate().alpha(1f).setDuration(200L).start();
                                Runnable finishAnim = () -> {
                                    if (!dlg.isShowing() || act.isFinishing() || act.isDestroyed()) return;
                                    spinner.animate().alpha(0f).setDuration(180L).withEndAction(spinner::stopSpin).start();
                                    flyAvatar.animate()
                                            .scaleX(1.70f)
                                            .scaleY(1.70f)
                                            .alpha(0f)
                                            .setDuration(240L)
                                            .setInterpolator(easeOut)
                                            .start();
                                    root.animate()
                                            .alpha(0f)
                                            .setDuration(260L)
                                            .withEndAction(() -> {
                                                spinner.stopSpin();
                                                try { if (dlg.isShowing()) dlg.dismiss(); } catch (Exception ignored) {}
                                                if (!act.isFinishing() && !act.isDestroyed()) {
                                                    ProfileManager.switchToProfile(act, pr.id, onSelected);
                                                }
                                            })
                                            .start();
                                };
                                slideHandler.postDelayed(finishAnim, 420L);
                            })
                            .start();
                });

                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) cLp.leftMargin = dp(act, gapDp);
                profilesCol.addView(cell, cLp);
                focusTiles.add(focusBox);
            }

            // Tile quadrado cinza "Editar" (lápis) -> "Pronto" (X)
            final int editTileIdx = curList.size();
            final LinearLayout editCell = new LinearLayout(act);
            editCell.setOrientation(LinearLayout.VERTICAL);
            editCell.setGravity(Gravity.CENTER_HORIZONTAL);
            editCell.setClipChildren(false);
            editCell.setClipToPadding(false);

            final FrameLayout editFocusBox = new FrameLayout(act);
            editFocusBox.setFocusable(true);
            editFocusBox.setClickable(true);
            editFocusBox.setClipChildren(false);
            editFocusBox.setClipToPadding(false);
            if (Build.VERSION.SDK_INT >= 26) editFocusBox.setDefaultFocusHighlightEnabled(false);

            FrameLayout editSquare = new FrameLayout(act);
            GradientDrawable eBg = new GradientDrawable();
            eBg.setColor(Color.parseColor("#2C2C2E"));
            eBg.setCornerRadius(dp(act, 12));
            editSquare.setBackground(eBg);

            ImageView editIcon = new ImageView(act);
            editIcon.setImageResource(editMode[0] ? R.drawable.ic_close_24 : R.drawable.ic_edit_pencil_24);
            editIcon.setColorFilter(Color.WHITE);
            editSquare.addView(editIcon, new FrameLayout.LayoutParams(dp(act, 34), dp(act, 34), Gravity.CENTER));
            editFocusBox.addView(editSquare, new FrameLayout.LayoutParams(dp(act, tileDp), dp(act, tileDp), Gravity.CENTER));

            final View editRing = new View(act);
            GradientDrawable erGd = new GradientDrawable();
            erGd.setColor(Color.TRANSPARENT);
            erGd.setCornerRadius(dp(act, 13));
            erGd.setStroke(dp(act, 3), Color.WHITE);
            editRing.setBackground(erGd);
            editRing.setAlpha(0f);
            editFocusBox.addView(editRing, new FrameLayout.LayoutParams(
                    dp(act, tileDp + 6), dp(act, tileDp + 6), Gravity.CENTER));

            editCell.addView(editFocusBox, new LinearLayout.LayoutParams(dp(act, tileDp + 6), dp(act, tileDp + 6)));

            final TextView tvEditLbl = new TextView(act);
            tvEditLbl.setText(editMode[0] ? "Pronto" : "Editar");
            tvEditLbl.setTextColor(Color.parseColor("#9E9EA3"));
            tvEditLbl.setTextSize(15f);
            tvEditLbl.setGravity(Gravity.CENTER);
            tvEditLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tvEditLbl.setPadding(0, dp(act, 10), 0, 0);
            editCell.addView(tvEditLbl, new LinearLayout.LayoutParams(dp(act, tileDp + 16), ViewGroup.LayoutParams.WRAP_CONTENT));

            editFocusBox.setOnFocusChangeListener((v, has) -> {
                editFocusBox.animate().scaleX(has ? 1.12f : 1.0f).scaleY(has ? 1.12f : 1.0f).setDuration(160L).start();
                editRing.animate().alpha(has ? 1f : 0f).setDuration(140L).start();
                tvEditLbl.setTextColor(Color.parseColor(has ? "#FFFFFF" : "#9E9EA3"));
                if (has) lastProfileFocusIdx[0] = editTileIdx;
            });

            editFocusBox.setOnClickListener(v -> {
                editMode[0] = !editMode[0];
                if (editMode[0]) {
                    int activeIdx = 0;
                    try {
                        String activeId = ProfileManager.getActiveProfileId(act);
                        List<ProfileManager.Profile> cur = ProfileManager.getDisplayProfiles(act);
                        if (activeId != null && cur != null) {
                            for (int i = 0; i < cur.size(); i++) {
                                if (cur.get(i) != null && activeId.equals(cur.get(i).id)) {
                                    activeIdx = i;
                                    break;
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                    lastProfileFocusIdx[0] = activeIdx;
                } else {
                    lastProfileFocusIdx[0] = editTileIdx;
                }
                renderRef[0].run();
            });

            LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            eLp.leftMargin = dp(act, gapDp);
            profilesCol.addView(editCell, eLp);
            focusTiles.add(editFocusBox);

            // Trava D-Pad determinística (zero vazamento de foco em UP/DOWN/LEFT/RIGHT)
            for (int k = 0; k < focusTiles.size(); k++) {
                final int idx = k;
                focusTiles.get(k).setOnKeyListener((v, keyCode, ev) -> {
                    if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                    if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        if (idx > 0) focusTiles.get(idx - 1).requestFocus();
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        if (idx + 1 < focusTiles.size()) focusTiles.get(idx + 1).requestFocus();
                        return true;
                    }
                    return false;
                });
            }

            if (editMode[0]) {
                heading.setText("Editar perfis");
                heading.setVisibility(View.VISIBLE);
            } else {
                heading.setText("");
                heading.setVisibility(View.GONE);
            }
            final int targetIdx = Math.max(0, Math.min(lastProfileFocusIdx[0], focusTiles.size() - 1));
            if (!focusTiles.isEmpty()) {
                final View targetTile = focusTiles.get(targetIdx);
                targetTile.requestFocus();
                profilesCol.post(() -> {
                    if (alive[0] && dlg.isShowing() && targetTile.isAttachedToWindow()) {
                        targetTile.requestFocus();
                    }
                });
            }
        };

        dlg.setOnDismissListener(d -> {
            alive[0] = false;
            slideHandler.removeCallbacksAndMessages(null);
            if (activeFadeIn[0] != null) { activeFadeIn[0].cancel(); activeFadeIn[0] = null; }
            if (activeFadeOut[0] != null) { activeFadeOut[0].cancel(); activeFadeOut[0] = null; }
            imgA.animate().cancel();
            imgB.animate().cancel();
            imgA.setImageDrawable(null);
            imgB.setImageDrawable(null);
            ivTitleLogo.setImageDrawable(null);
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
        try { dlg.show(); } catch (Throwable ignored) { return; }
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
        try { ed.show(); } catch (Throwable ignored) {}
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
    /**
     * Aro circular minimalista 60fps desenhado em Canvas (zero alocação em onDraw)
     * para a breve transição de carregamento após expandir o avatar na TV.
     */
    private static final class ProfileSpinnerRingView extends View {
        private final android.graphics.Paint trackPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint arcPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF oval = new android.graphics.RectF();
        private android.animation.ValueAnimator spinAnim;
        private float angle = 0f;

        ProfileSpinnerRingView(Context ctx, String accentHex) {
            super(ctx);
            float stroke = Math.max(2f, ctx.getResources().getDisplayMetrics().density * 2.6f);
            trackPaint.setStyle(android.graphics.Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(0x28FFFFFF);

            arcPaint.setStyle(android.graphics.Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            arcPaint.setColor(Color.parseColor(accentHex));
        }

        void startSpin() {
            if (spinAnim != null) spinAnim.cancel();
            spinAnim = android.animation.ValueAnimator.ofFloat(0f, 360f);
            spinAnim.setDuration(820L);
            spinAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            spinAnim.setInterpolator(new android.view.animation.LinearInterpolator());
            spinAnim.addUpdateListener(a -> {
                angle = (Float) a.getAnimatedValue();
                invalidate();
            });
            spinAnim.start();
        }

        void stopSpin() {
            if (spinAnim != null) {
                spinAnim.cancel();
                spinAnim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stopSpin();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = arcPaint.getStrokeWidth() * 0.75f;
            oval.set(pad, pad, w - pad, h - pad);
            canvas.drawArc(oval, 0f, 360f, false, trackPaint);
            canvas.drawArc(oval, angle - 90f, 105f, false, arcPaint);
        }
    }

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
