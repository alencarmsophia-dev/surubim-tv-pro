package app.surubim.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import java.util.concurrent.atomic.AtomicInteger;
import android.util.LruCache;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cliente TMDb leve e estratégico para TV:
 * - Usa chaves entregues no login (com rotação automática em caso de 429).
 * - Rate-limit estrito (~9 req/s, bem abaixo do limite de 50 req/s do TMDb).
 * - Cache persistente em SQLite (tmdb_cache): cada título é buscado só 1 vez.
 * - Cancela requisições de cards reciclados durante rolagem rápida.
 */
public class TmdbClient {
    private static final String IMG_POSTER = "https://image.tmdb.org/t/p/w500";
    private static final String IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280";
    private static final long MIN_INTERVAL_MS = 24L; // rotacao multi-chaves ultra-rapida

    private static final Pattern YEAR_RE = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern BRACKETS_RE = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern NOISE_RE = Pattern.compile("(?i)\\b(4k|8k|uhd|fhd|hd|sd|h265|h264|hevc|dublado|dub|legendado|leg|dual|audio|nacional|completo|cam|hdcam|webrip|bluray|cinema|lancamento|lançamento|qualidade|ts|telesync|pt-br|ptbr|br)\\b");
    private static final Pattern SE_RE = Pattern.compile("(?i)\\b(s\\d{1,2}e\\d{1,3}|t\\d{1,2}e\\d{1,3}|temporada\\s*\\d+)\\b.*$");
    private static final Pattern LEAD_JUNK = Pattern.compile("^[\\s•·∙●○▪▫.\\-|►▸»]+");

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(AppExecutors.isLowMemoryDevice() ? 4 : 6, r -> {
        Thread t = new Thread(() -> {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            r.run();
        }, "TmdbMovie");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService EXEC_PRIORITY = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "TmdbFocusPriority");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService EXEC_SERIES = Executors.newFixedThreadPool(AppExecutors.isLowMemoryDevice() ? 4 : 6, r -> {
        Thread t = new Thread(() -> {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            r.run();
        }, "TmdbSeries");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object RATE_LOCK = new Object();
    private static final Object SERIES_RATE_LOCK = new Object();
    private static long lastRequestAt = 0L;
    private static long lastSeriesRequestAt = 0L;
    private static int keyIdx = 0;
    private static int seriesKeyIdx = 0;
    private static final AtomicInteger tmdbGen = new AtomicInteger(0);
    private static final LruCache<String, CatalogDb.TmdbEntry> MEM_CACHE = new LruCache<>(1500);
    private static final Map<ImageView, String> PRO_REQ_TAGS = Collections.synchronizedMap(new WeakHashMap<>());

    public static void cancelPendingCategory() {
        tmdbGen.incrementAndGet();
    }

    public interface DetailsCallback {
        void onResult(CatalogDb.TmdbEntry entry);
    }

    private static final String[] BACKUP_TMDB_KEYS = new String[] { "1924847c6443ccece618e3d11fd1157c", "2e4bd757fb3c9abfc765e99a37fd8cec", "b95bdc9e0ea55b5e22569d1caf0a47c9" };
    private static volatile String cachedRawTmdbKeys = null;
    private static volatile List<String> cachedTmdbKeys = new ArrayList<>();

    public static void clearNegativeCaches() {
        cachedRawTmdbKeys = null;
        try {
            Map<String, CatalogDb.TmdbEntry> snap = MEM_CACHE.snapshot();
            for (Map.Entry<String, CatalogDb.TmdbEntry> e : snap.entrySet()) {
                CatalogDb.TmdbEntry v = e.getValue();
                if (v == null || ((v.poster == null || v.poster.isEmpty()) && (v.backdrop == null || v.backdrop.isEmpty()))) {
                    MEM_CACHE.remove(e.getKey());
                }
            }
        } catch (Throwable ignored) {}
        try {
            Map<String, String> lsnap = LOGO_URL_CACHE.snapshot();
            for (Map.Entry<String, String> e : lsnap.entrySet()) {
                if (e.getValue() == null || e.getValue().isEmpty()) {
                    LOGO_URL_CACHE.remove(e.getKey());
                }
            }
        } catch (Throwable ignored) {}
    }

    private static List<String> getKeys(Context ctx) {
        String raw = ApiClient.prefs(ctx).getString("tmdb_keys", "");
        if (raw == null) raw = "";
        if (raw.equals(cachedRawTmdbKeys) && !cachedTmdbKeys.isEmpty()) return cachedTmdbKeys;
        List<String> keys = new ArrayList<>();
        try {
            if (raw.startsWith("[")) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, "").trim();
                    if (!k.isEmpty() && !keys.contains(k)) keys.add(k);
                }
            }
        } catch (Exception ignored) {}
        for (String bk : BACKUP_TMDB_KEYS) {
            if (bk != null && !bk.isEmpty() && !keys.contains(bk)) keys.add(bk);
        }
        cachedRawTmdbKeys = raw;
        cachedTmdbKeys = keys;
        return keys;
    }

    private static String[] cleanTitleAndYear(String rawTitle) {
        if (rawTitle == null) return new String[]{"", ""};
        String year = "";
        Matcher ym = YEAR_RE.matcher(rawTitle);
        while (ym.find()) year = ym.group(1);

        String s = rawTitle;
        s = LEAD_JUNK.matcher(s).replaceFirst("");
        s = SE_RE.matcher(s).replaceAll(" ");
        s = BRACKETS_RE.matcher(s).replaceAll(" ");
        s = NOISE_RE.matcher(s).replaceAll(" ");
        if (!year.isEmpty()) s = s.replace(year, " ");
        s = s.replaceAll("[|_/:\\-]+", " ").replaceAll("\\s+", " ").trim();
        return new String[]{s, year};
    }

    private static void waitRateSlot(boolean isSeries) {
        if ("TmdbFocusPriority".equals(Thread.currentThread().getName())) return;
        if (isSeries) {
            synchronized (SERIES_RATE_LOCK) {
                long now = System.currentTimeMillis();
                long wait = (lastSeriesRequestAt + MIN_INTERVAL_MS) - now;
                if (wait > 0) {
                    try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
                }
                lastSeriesRequestAt = System.currentTimeMillis();
            }
        } else {
            synchronized (RATE_LOCK) {
                long now = System.currentTimeMillis();
                long wait = (lastRequestAt + MIN_INTERVAL_MS) - now;
                if (wait > 0) {
                    try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
                }
                lastRequestAt = System.currentTimeMillis();
            }
        }
    }

    /**
     * Separa as chaves TMDb por tipo:
     * - Filmes (type != 2): usa a 1ª chave (e se houver >= 3 chaves, rotaciona sem invadir a 2ª chave dedicada a Séries).
     * - Séries (type == 2): usa EXCLUSIVAMENTE a partir da 2ª chave (índice 1+) quando houver 2 ou mais chaves cadastradas.
     */
    private static List<String> getKeysForType(Context ctx, int type) {
        List<String> all = getKeys(ctx);
        if (all.size() < 2) return all;
        List<String> pool = new ArrayList<>();
        if (type == 2) {
            for (int i = 1; i < all.size(); i++) pool.add(all.get(i));
        } else {
            pool.add(all.get(0));
            for (int i = 2; i < all.size(); i++) pool.add(all.get(i));
        }
        return pool.isEmpty() ? all : pool;
    }


    private static String normTmdb(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    private static String extractYearHint(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = Pattern.compile("(?:^|\\D)((?:19|20)\\d{2})(?:\\D|$)").matcher(text);
        String last = "";
        while (m.find()) {
            try {
                int y = Integer.parseInt(m.group(1));
                if (y >= 1920 && y <= 2035) last = m.group(1);
            } catch (Exception ignored) {}
        }
        return last;
    }

    private static boolean isSpecialOrDocTitle(String normTitle) {
        if (normTitle == null || normTitle.isEmpty()) return false;
        return normTitle.contains("anniversary") || normTitle.contains("aniversario")
                || normTitle.contains("reunion") || normTitle.contains("reencontro")
                || normTitle.contains("making of") || normTitle.contains("behind the scenes")
                || normTitle.contains("bastidores") || normTitle.contains("especial")
                || normTitle.contains("special") || normTitle.contains("documentario")
                || normTitle.contains("documentary") || normTitle.contains("tributo")
                || normTitle.contains("tribute") || normTitle.contains("20th")
                || normTitle.contains("25th") || normTitle.contains("10th");
    }

    private static boolean hasDocumentaryGenre(JSONObject r) {
        if (r == null) return false;
        JSONArray g = r.optJSONArray("genre_ids");
        if (g == null) return false;
        for (int i = 0; i < g.length(); i++) {
            if (g.optInt(i, -1) == 99) return true;
        }
        return false;
    }

    private static JSONObject pickBestTmdbResult(JSONArray results, String cleanQuery, String queryYear, boolean isTv) {
        if (results == null || results.length() == 0) return null;
        String qNorm = normTmdb(cleanQuery);
        if (qNorm.isEmpty()) return null;
        String[] qToks = qNorm.split(" ");
        boolean queryWantsSpecial = isSpecialOrDocTitle(qNorm);

        JSONObject best = null;
        int bestScore = -99999;

        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r == null) continue;
            // Se vier de /search/multi, nunca misturar Filme com Série!
            String mt = r.optString("media_type", "");
            if (!mt.isEmpty()) {
                if (isTv && !"tv".equalsIgnoreCase(mt)) continue;
                if (!isTv && !"movie".equalsIgnoreCase(mt)) continue;
            }
            String t1 = normTmdb(isTv ? r.optString("name", "") : r.optString("title", ""));
            String t2 = normTmdb(isTv ? r.optString("original_name", "") : r.optString("original_title", ""));
            boolean exact = qNorm.equals(t1) || qNorm.equals(t2);

            int score = 0;
            if (exact) {
                score += 1000;
            } else {
                double bestRatio = 0.0;
                String[] cands = new String[]{t1, t2};
                for (String c : cands) {
                    if (c.isEmpty()) continue;
                    String[] rToks = c.split(" ");
                    int hits = 0;
                    for (String qt : qToks) {
                        for (String rt : rToks) {
                            if (qt.equals(rt)) { hits++; break; }
                        }
                    }
                    int maxLen = Math.max(qToks.length, rToks.length);
                    double ratio = maxLen > 0 ? ((double) hits / maxLen) : 0.0;
                    if (ratio > bestRatio) bestRatio = ratio;
                }
                if (bestRatio < 0.72) continue; // Rejeita sequencias/subtitulos diferentes
                score += (int) Math.round(bestRatio * 600.0);
            }

            // Rejeita/penaliza especiais de aniversário, making-of e documentários quando o título pedido não é especial
            if (!queryWantsSpecial && (isSpecialOrDocTitle(t1) || isSpecialOrDocTitle(t2) || hasDocumentaryGenre(r))) {
                score -= 950;
            }

            String dt = isTv ? r.optString("first_air_date", "") : r.optString("release_date", "");
            String rYear = (dt != null && dt.length() >= 4) ? dt.substring(0, 4) : "";
            int rYearInt = 0;
            if (!rYear.isEmpty()) {
                try { rYearInt = Integer.parseInt(rYear); } catch (Exception ignored) {}
            }
            if (queryYear != null && !queryYear.isEmpty() && rYearInt > 0) {
                try {
                    int yd = Math.abs(Integer.parseInt(queryYear) - rYearInt);
                    if (yd == 0) score += 600;
                    else if (yd == 1) score += 180;
                    else if (yd == 2) score -= 280;
                    else score -= 650;
                } catch (Exception ignored) {}
            } else if (exact && rYearInt >= 2025) {
                // Séries e filmes recém-lançados com título exato têm prioridade sobre versões antigas/especiais
                score += 240;
            } else if (exact && rYearInt >= 2023) {
                score += 110;
            }

            int votes = r.optInt("vote_count", 0);
            score += Math.min(90, (int) Math.round(Math.log(votes + 1.0) * 14.0));
            if (!r.optString("backdrop_path", "").isEmpty() && !"null".equals(r.optString("backdrop_path", ""))) score += 18;
            if (!r.optString("poster_path", "").isEmpty() && !"null".equals(r.optString("poster_path", ""))) score += 12;

            if (score > bestScore) {
                bestScore = score;
                best = r;
            }
        }
        if (best != null && queryYear != null && !queryYear.isEmpty()) {
            String bdt = isTv ? best.optString("first_air_date", "") : best.optString("release_date", "");
            String by = (bdt != null && bdt.length() >= 4) ? bdt.substring(0, 4) : "";
            if (!by.isEmpty()) {
                try {
                    if (Math.abs(Integer.parseInt(queryYear) - Integer.parseInt(by)) >= 5) return null;
                } catch (Exception ignored) {}
            }
        }
        return bestScore >= 420 ? best : null;
    }

    private static CatalogDb.TmdbEntry queryTmdbSync(Context ctx, int type, String rawTitle) {
        return queryTmdbSync(ctx, type, rawTitle, "");
    }

    private static CatalogDb.TmdbEntry queryTmdbSync(Context ctx, int type, String rawTitle, String groupHint) {
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        final boolean isSeries = (type == 2);
        // Nunca forçar o ano do nome da categoria (ex.: "Lançamentos 2026"), pois listas colocam clássicos lá e o TMDB mistura remakes
        if (clean.length() < 2) return null;

        final String kind = isSeries ? "tv" : "movie";
        final String cacheKey = "v7:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));

        CatalogDb.TmdbEntry memHit = MEM_CACHE.get(cacheKey);
        if (memHit != null && ((memHit.poster != null && !memHit.poster.isEmpty()) || (memHit.backdrop != null && !memHit.backdrop.isEmpty()))) {
            return memHit;
        }
        CatalogDb.TmdbEntry cached = CatalogDb.get(ctx).getTmdbCache(cacheKey);
        if (cached != null && ((cached.poster != null && !cached.poster.isEmpty()) || (cached.backdrop != null && !cached.backdrop.isEmpty()))) {
            MEM_CACHE.put(cacheKey, cached);
            return cached;
        }

        List<String> keys = getKeysForType(ctx, type);
        if (keys.isEmpty()) return null;

        int maxAttempts = Math.max(2, Math.min(keys.size(), 4));
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String apiKey;
            if (isSeries) {
                synchronized (SERIES_RATE_LOCK) {
                    apiKey = keys.get((seriesKeyIdx + attempt) % keys.size());
                }
            } else {
                synchronized (RATE_LOCK) {
                    apiKey = keys.get((keyIdx + attempt) % keys.size());
                }
            }
            waitRateSlot(isSeries);
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(clean, "UTF-8");
                StringBuilder urlStr = new StringBuilder("https://api.themoviedb.org/3/search/")
                        .append(kind)
                        .append("?api_key=").append(apiKey)
                        .append("&language=pt-BR&include_adult=false&query=").append(q);
                if (!year.isEmpty()) {
                    urlStr.append(type == 2 ? "&first_air_date_year=" : "&year=").append(year);
                }
                conn = (HttpURLConnection) new URL(urlStr.toString()).openConnection();
                conn.setConnectTimeout(5800);
                conn.setReadTimeout(7500);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500 || code == 401 || code == 403) {
                    if (isSeries) {
                        synchronized (SERIES_RATE_LOCK) { seriesKeyIdx = (seriesKeyIdx + 1) % keys.size(); }
                    } else {
                        synchronized (RATE_LOCK) { keyIdx = (keyIdx + 1) % keys.size(); }
                    }
                    if (code == 429) { try { Thread.sleep(280L); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (code != 200) continue;

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject json = new JSONObject(sb.toString());
                JSONArray results = json.optJSONArray("results");
                JSONObject best = (results != null && results.length() > 0)
                        ? pickBestTmdbResult(results, clean, year, type == 2) : null;

                // Fallback 1: se tinha ano e falhou (muito comum em Séries!), tenta sem filtro de ano
                if (best == null && !year.isEmpty()) {
                    JSONArray r2 = searchTmdbRaw(apiKey, kind, clean, "");
                    if (r2 != null && r2.length() > 0) best = pickBestTmdbResult(r2, clean, "", type == 2);
                }
                // Fallback 1B: tenta em en-US no mesmo tipo (séries/filmes recém-lançados que ainda não têm ficha pt-BR)
                if (best == null) {
                    JSONArray rEn = searchTmdbRawLang(apiKey, kind, "en-US", clean, "");
                    if (rEn != null && rEn.length() > 0) best = pickBestTmdbResult(rEn, clean, year, type == 2);
                }
                // Fallback 2: tenta /search/multi filtrando estritamente pelo mesmo tipo (tv vs movie)
                if (best == null) {
                    JSONArray rMulti = searchTmdbRaw(apiKey, "multi", clean, "");
                    if (rMulti != null && rMulti.length() > 0) {
                        best = pickBestTmdbResult(rMulti, clean, "", type == 2);
                    }
                }
                // Fallback 3: tenta título simplificado no mesmo tipo (tv vs movie)
                if (best == null) {
                    String shortQ = simplifyTitleForRetry(clean);
                    if (!shortQ.isEmpty() && !shortQ.equalsIgnoreCase(clean)) {
                        JSONArray rShort = searchTmdbRaw(apiKey, kind, shortQ, "");
                        if (rShort != null && rShort.length() > 0) best = pickBestTmdbResult(rShort, shortQ, "", type == 2);
                    }
                }
                // Fallback 4: API reserva OMDB (já configurada nas chaves do login!)
                if (best == null) {
                    CatalogDb.TmdbEntry omdbHit = queryOmdbBackupPoster(ctx, clean, type == 2);
                    if (omdbHit != null && omdbHit.poster != null && !omdbHit.poster.isEmpty()) {
                        MEM_CACHE.put(cacheKey, omdbHit);
                        CatalogDb.get(ctx).saveTmdbCache(cacheKey, omdbHit);
                        return omdbHit;
                    }
                    return null;
                }
                CatalogDb.TmdbEntry entry = new CatalogDb.TmdbEntry();
                String pp = best.optString("poster_path", "");
                String bp = best.optString("backdrop_path", "");
                entry.poster = (pp != null && !pp.isEmpty() && !"null".equals(pp)) ? (IMG_POSTER + pp) : "";
                entry.backdrop = (bp != null && !bp.isEmpty() && !"null".equals(bp)) ? (IMG_BACKDROP + bp) : "";
                entry.overview = best.optString("overview", "");
                String dt = type == 2 ? best.optString("first_air_date", "") : best.optString("release_date", "");
                entry.year = (dt != null && dt.length() >= 4) ? dt.substring(0, 4) : year;
                double vote = best.optDouble("vote_average", 0);
                entry.rating = vote > 0.1 ? String.format(Locale.US, "%.1f", vote) : "";
                MEM_CACHE.put(cacheKey, entry);
                CatalogDb.get(ctx).saveTmdbCache(cacheKey, entry);
                return entry;
            } catch (Exception ignored) {
                if (isSeries) {
                    synchronized (SERIES_RATE_LOCK) { seriesKeyIdx = (seriesKeyIdx + 1) % keys.size(); }
                } else {
                    synchronized (RATE_LOCK) { keyIdx = (keyIdx + 1) % keys.size(); }
                }
                if (attempt + 1 < maxAttempts) {
                    try { Thread.sleep(320L * (attempt + 1)); } catch (InterruptedException ie) {}
                    continue;
                }
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    /**
     * Carrega a capa do TMDb para um card de Filme/Série com placeholder de carregamento antes.
     * Se o card for reciclado durante a rolagem, cancela silenciosamente sem gastar requisição!
     */
    public static void loadCardPoster(final Context ctx, final int type, final String title,
                                      final String fallbackLogo, final ImageView iv, final View loadingView) {
        loadCardPoster(ctx, type, title, "", fallbackLogo, iv, loadingView);
    }

    public static void loadCardPoster(final Context ctx, final int type, final String title, final String groupHint,
                                      final String fallbackLogo, final ImageView iv, final View loadingView) {
        final String reqId = type + "|" + (title != null ? title : "") + "|" + (fallbackLogo != null ? fallbackLogo : "");
        iv.setTag(reqId);
        iv.setImageDrawable(null);
        if (loadingView != null) loadingView.setVisibility(View.VISIBLE);

        // Canais ao vivo ou sem chaves TMDb: carrega logo do provedor direto.
        // Filmes com pôster de catálogo válido mantêm o pôster direto; Séries priorizam pôster vertical oficial do TMDb (chave dedicada #2 + cache SQLite) para evitar capturas 16:9 cortadas!
        boolean hasCatalogPoster = fallbackLogo != null && (fallbackLogo.startsWith("http://") || fallbackLogo.startsWith("https://"));
        if (type == 0 || (type == 1 && hasCatalogPoster) || getKeysForType(ctx, type).isEmpty()) {
            ImageLoader.get(ctx).load(fallbackLogo, iv);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            return;
        }

        // 1. Fast-path síncrono em RAM (0ms, sem fila, sem SQLite, sem piscar spinner!)
        String[] tyFast = cleanTitleAndYear(title);
        String yrFast = tyFast[1];
        String fastKey = (type == 2 ? "v7:tv:" : "v7:movie:") + tyFast[0].toLowerCase(Locale.ROOT) + (yrFast.isEmpty() ? "" : (":" + yrFast));
        CatalogDb.TmdbEntry memFast = MEM_CACHE.get(fastKey);
        if (memFast != null) {
            String chosenFast = (memFast.poster != null && !memFast.poster.isEmpty()) ? memFast.poster : fallbackLogo;
            ImageLoader.get(ctx).load(chosenFast, iv);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
            return;
        }
        // Mostra preview imediato do catálogo enquanto busca o pôster vertical oficial em background
        if (hasCatalogPoster) {
            ImageLoader.get(ctx).load(fallbackLogo, iv);
            if (loadingView != null) loadingView.setVisibility(View.GONE);
        }

        final int myGen = tmdbGen.get();
        (type == 2 ? EXEC_SERIES : EXEC).execute(() -> {
            // Se o usuário trocou de categoria ou o card foi reciclado, aborta em 0ms ANTES da API!
            if (myGen != tmdbGen.get() || !reqId.equals(iv.getTag())) return;
            CatalogDb.TmdbEntry entry = queryTmdbSync(ctx, type, title, groupHint);
            if (myGen != tmdbGen.get() || !reqId.equals(iv.getTag())) return;
            final String chosen = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                    ? entry.poster : fallbackLogo;
            MAIN.post(() -> {
                if (!reqId.equals(iv.getTag())) return;
                if (chosen != null && !chosen.isEmpty() && (!hasCatalogPoster || !chosen.equals(fallbackLogo))) {
                    ImageLoader.get(ctx).load(chosen, iv);
                }
                if (loadingView != null) loadingView.setVisibility(View.GONE);
            });
        });
    }

    private static List<String> getOmdbKeys(Context ctx) {
        List<String> keys = new ArrayList<>();
        try {
            String raw = ApiClient.prefs(ctx).getString("omdb_keys", "");
            if (raw != null && raw.startsWith("[")) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, "").trim();
                    if (!k.isEmpty()) keys.add(k);
                }
            }
        } catch (Exception ignored) {}
        return keys;
    }

    private static void enrichWithOmdbSync(Context ctx, int type, String rawTitle, CatalogDb.TmdbEntry entry) {
        enrichWithOmdbSync(ctx, type, rawTitle, "", entry);
    }

    private static void enrichWithOmdbSync(Context ctx, int type, String rawTitle, String groupHint, CatalogDb.TmdbEntry entry) {
        if (entry == null) return;
        if (entry.castText != null && !entry.castText.isEmpty() && entry.overview != null && !entry.overview.isEmpty()) return;
        List<String> omdbKeys = getOmdbKeys(ctx);
        if (omdbKeys.isEmpty()) return;
        String[] ty = cleanTitleAndYear(rawTitle);
        String hintYear = ty[1];
        String clean = ty[0], year = (entry.year != null && !entry.year.isEmpty()) ? entry.year : hintYear;
        if (clean.length() < 2) return;
        final String kind = (type == 2) ? "tv" : "movie";
        final String cacheKey = "v7:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (hintYear.isEmpty() ? "" : (":" + hintYear));

        for (int i = 0; i < Math.min(omdbKeys.size(), 3); i++) {
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(clean, "UTF-8");
                StringBuilder u = new StringBuilder("https://www.omdbapi.com/?apikey=").append(omdbKeys.get(i))
                        .append("&t=").append(q)
                        .append("&type=").append(type == 2 ? "series" : "movie");
                if (!year.isEmpty()) u.append("&y=").append(year);
                conn = (HttpURLConnection) new URL(u.toString()).openConnection();
                conn.setConnectTimeout(4200);
                conn.setReadTimeout(5500);
                if (conn.getResponseCode() != 200) continue;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                if (!"True".equalsIgnoreCase(j.optString("Response", ""))) return;
                if (!year.isEmpty()) {
                    String oy = extractYearHint(j.optString("Year", ""));
                    if (!oy.isEmpty()) {
                        try {
                            if (Math.abs(Integer.parseInt(year) - Integer.parseInt(oy)) > 2) return;
                        } catch (Exception ignored) {}
                    }
                }
                String actors = j.optString("Actors", "");
                if (!actors.isEmpty() && !"N/A".equalsIgnoreCase(actors)) entry.castText = actors;
                String runtime = j.optString("Runtime", "");
                if (!runtime.isEmpty() && !"N/A".equalsIgnoreCase(runtime)) entry.runtime = runtime;
                String plot = j.optString("Plot", "");
                if ((entry.overview == null || entry.overview.trim().isEmpty()) && !plot.isEmpty() && !"N/A".equalsIgnoreCase(plot)) {
                    entry.overview = plot;
                }
                if ((entry.rating == null || entry.rating.isEmpty())) {
                    String ir = j.optString("imdbRating", "");
                    if (!ir.isEmpty() && !"N/A".equalsIgnoreCase(ir)) entry.rating = ir;
                }
                MEM_CACHE.put(cacheKey, entry);
                CatalogDb.get(ctx).saveTmdbCache(cacheKey, entry);
                return;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
    }

    public static void fetchDetails(final Context ctx, final int type, final String title, final DetailsCallback cb) {
        fetchDetails(ctx, type, title, "", cb);
    }

    public static CatalogDb.TmdbEntry getCachedDetails(int type, String rawTitle, String groupHint) {
        if ((type != 1 && type != 2) || rawTitle == null || rawTitle.trim().isEmpty()) return null;
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        if (clean.length() < 2) return null;
        String kind = (type == 2) ? "tv" : "movie";
        String cacheKey = "v7:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));
        CatalogDb.TmdbEntry hit = MEM_CACHE.get(cacheKey);
        if (hit != null && ((hit.poster != null && !hit.poster.isEmpty()) || (hit.backdrop != null && !hit.backdrop.isEmpty()))) {
            return hit;
        }
        return null;
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.List<DetailsCallback>> DETAILS_IN_FLIGHT =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static String detailsDedupKey(int type, String rawTitle) {
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        String kind = (type == 2) ? "tv" : "movie";
        return "v7:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));
    }

    private static void dispatchDetailsQuery(final Context ctx, final int type, final String title,
                                             final String groupHint, final DetailsCallback cb,
                                             final boolean priority, final boolean withOmdb) {
        if (cb == null) return;
        if (ctx == null || (type != 1 && type != 2) || title == null || title.trim().isEmpty()) {
            MAIN.post(() -> cb.onResult(new CatalogDb.TmdbEntry()));
            return;
        }
        CatalogDb.TmdbEntry fast = getCachedDetails(type, title, groupHint);
        if (fast != null && (!withOmdb || (fast.castText != null && !fast.castText.isEmpty()))) {
            MAIN.post(() -> cb.onResult(fast));
            return;
        }
        final String dKey = detailsDedupKey(type, title) + (withOmdb ? ":full" : ":fast");
        java.util.List<DetailsCallback> waiters = new java.util.ArrayList<>();
        waiters.add(cb);
        java.util.List<DetailsCallback> existing = DETAILS_IN_FLIGHT.putIfAbsent(dKey, waiters);
        if (existing != null) {
            synchronized (existing) {
                if (DETAILS_IN_FLIGHT.get(dKey) == existing) {
                    existing.add(cb);
                    return;
                }
            }
            // Corrida rara de finalização: re-insere
            DETAILS_IN_FLIGHT.put(dKey, waiters);
        }
        final Context app = ctx.getApplicationContext();
        final ExecutorService pool = priority ? EXEC_PRIORITY : (type == 2 ? EXEC_SERIES : EXEC);
        pool.execute(() -> {
            CatalogDb.TmdbEntry entry = null;
            try {
                entry = queryTmdbSync(app, type, title, groupHint);
                if (entry == null) entry = new CatalogDb.TmdbEntry();
                if (withOmdb) {
                    enrichWithOmdbSync(app, type, title, groupHint, entry);
                }
            } catch (Throwable ignored) {
                if (entry == null) entry = new CatalogDb.TmdbEntry();
            }
            final CatalogDb.TmdbEntry fin = entry;
            java.util.List<DetailsCallback> doneList = DETAILS_IN_FLIGHT.remove(dKey);
            if (doneList != null) {
                final java.util.List<DetailsCallback> snap;
                synchronized (doneList) {
                    snap = new java.util.ArrayList<>(doneList);
                }
                MAIN.post(() -> {
                    for (DetailsCallback w : snap) {
                        try { w.onResult(fin); } catch (Throwable ignored) {}
                    }
                });
            } else {
                MAIN.post(() -> cb.onResult(fin));
            }
        });
    }

    public static void fetchDetails(final Context ctx, final int type, final String title, final String groupHint, final DetailsCallback cb) {
        dispatchDetailsQuery(ctx, type, title, groupHint, cb, true, false);
    }

    /**
     * Busca rápida para Home, Top 10, Filmes, Séries e pré-aquecimento:
     * consulta RAM -> SQLite -> TMDB sem travar os workers esperando OMDb e deduplicando em voo.
     */
    public static void fetchDetailsFast(final Context ctx, final int type, final String title, final String groupHint, final DetailsCallback cb) {
        dispatchDetailsQuery(ctx, type, title, groupHint, cb, false, false);
    }

    /**
     * Via expressa para o item focado no momento: pula a fila de pré-aquecimento em segundo plano
     * e entrega sinopse/banner imediatamente sem esperar OMDb!
     */
    public static void fetchDetailsPriority(final Context ctx, final int type, final String title, final String groupHint, final DetailsCallback cb) {
        dispatchDetailsQuery(ctx, type, title, groupHint, cb, true, false);
    }


    public interface LogoCallback {
        void onLogo(android.graphics.Bitmap bitmap);
    }

    private static final LruCache<String, String> LOGO_URL_CACHE = new LruCache<>(200);
    private static final LruCache<String, android.graphics.Bitmap> LOGO_BMP_CACHE = new LruCache<>(AppExecutors.isLowMemoryDevice() ? 48 : 80);
    private static final java.util.Set<String> LOGO_IN_FLIGHT = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    public static void trimMemoryCaches() {
        try { LOGO_BMP_CACHE.trimToSize(8); } catch (Throwable ignored) {}
    }

    public static android.graphics.Bitmap getCachedTitleLogo(int type, String rawTitle, String groupHint) {
        if ((type != 1 && type != 2) || rawTitle == null || rawTitle.trim().isEmpty()) return null;
        String[] ty = cleanTitleAndYear(rawTitle);
        String clean = ty[0];
        String year = ty[1];
        boolean isSeries = (type == 2);
        if (clean.length() < 2) return null;
        String kind = isSeries ? "tv" : "movie";
        String key = "logo4_br:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));
        android.graphics.Bitmap bmp = LOGO_BMP_CACHE.get(key);
        return (bmp != null && !bmp.isRecycled()) ? bmp : null;
    }

    public static void prefetchTitleLogoAsync(Context ctx, int type, String rawTitle, String groupHint) {
        if (ctx == null || (type != 1 && type != 2) || rawTitle == null || rawTitle.trim().isEmpty()) return;
        if (getCachedTitleLogo(type, rawTitle, groupHint) != null) return;
        String dedupKey = type + ":" + rawTitle.trim().toLowerCase(Locale.ROOT);
        if (!LOGO_IN_FLIGHT.add(dedupKey)) return;
        fetchTitleLogoAsync(ctx, type, rawTitle, groupHint, bmp -> LOGO_IN_FLIGHT.remove(dedupKey));
    }

    public static void fetchTitleLogoPriority(final Context ctx, final int type, final String rawTitle,
                                              final String groupHint, final LogoCallback cb) {
        fetchTitleLogoInternal(ctx, type, rawTitle, groupHint, cb, true);
    }

    public static void fetchTitleLogoAsync(final Context ctx, final int type, final String rawTitle,
                                           final String groupHint, final LogoCallback cb) {
        fetchTitleLogoInternal(ctx, type, rawTitle, groupHint, cb, false);
    }

    private static void fetchTitleLogoInternal(final Context ctx, final int type, final String rawTitle,
                                               final String groupHint, final LogoCallback cb, final boolean priority) {
        if (ctx == null || cb == null || (type != 1 && type != 2) || rawTitle == null || rawTitle.trim().isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onLogo(null));
            return;
        }
        final Context app = ctx.getApplicationContext();
        final String[] ty = cleanTitleAndYear(rawTitle);
        final String clean = ty[0];
        String year = ty[1];
        final boolean isSeries = (type == 2);
        if (clean.length() < 2) {
            MAIN.post(() -> cb.onLogo(null));
            return;
        }
        final String kind = isSeries ? "tv" : "movie";
        final String finalYear = year;
        final String key = "logo4_br:" + kind + ":" + clean.toLowerCase(Locale.ROOT) + (finalYear.isEmpty() ? "" : (":" + finalYear));

        android.graphics.Bitmap memBmp = LOGO_BMP_CACHE.get(key);
        if (memBmp != null && !memBmp.isRecycled()) {
            MAIN.post(() -> cb.onLogo(memBmp));
            return;
        }

        (priority ? EXEC_PRIORITY : (isSeries ? EXEC_SERIES : EXEC)).execute(() -> {
            try {
                // 1. Verifica cache persistente em disco primeiro (<10ms, zero chamada na API!)
                android.graphics.Bitmap diskBmp = readLogoFromDisk(app, key);
                if (diskBmp != null) {
                    LOGO_BMP_CACHE.put(key, diskBmp);
                    final android.graphics.Bitmap resDisk = diskBmp;
                    MAIN.post(() -> cb.onLogo(resDisk));
                    return;
                }
                String logoUrl = LOGO_URL_CACHE.get(key);
                if (logoUrl == null || logoUrl.isEmpty()) {
                    logoUrl = queryLogoUrlSync(app, type, kind, clean, finalYear);
                    if (logoUrl != null && !logoUrl.isEmpty()) {
                        LOGO_URL_CACHE.put(key, logoUrl);
                    }
                }
                if (logoUrl == null || logoUrl.isEmpty()) {
                    MAIN.post(() -> cb.onLogo(null));
                    return;
                }
                android.graphics.Bitmap bmp = downloadLogoBitmapSync(logoUrl);
                if (bmp != null) {
                    LOGO_BMP_CACHE.put(key, bmp);
                    writeLogoToDisk(app, key, bmp);
                }
                final android.graphics.Bitmap resBmp = bmp;
                MAIN.post(() -> cb.onLogo(resBmp));
            } catch (Exception ignored) {
                MAIN.post(() -> cb.onLogo(null));
            }
        });
    }

    private static String queryLogoUrlSync(Context ctx, int type, String kind, String clean, String year) {
        List<String> keys = getKeysForType(ctx, type);
        if (keys.isEmpty()) return "";
        boolean isSeries = (type == 2);
        int maxAttempts = Math.max(2, Math.min(keys.size(), 3));
        int tmdbId = 0;
        String workingKey = keys.get(0);

        for (int attempt = 0; attempt < maxAttempts && tmdbId <= 0; attempt++) {
            if (isSeries) {
                synchronized (SERIES_RATE_LOCK) { workingKey = keys.get((seriesKeyIdx + attempt) % keys.size()); }
            } else {
                synchronized (RATE_LOCK) { workingKey = keys.get((keyIdx + attempt) % keys.size()); }
            }
            waitRateSlot(isSeries);
            HttpURLConnection conn = null;
            try {
                String q = URLEncoder.encode(clean, "UTF-8");
                StringBuilder urlStr = new StringBuilder("https://api.themoviedb.org/3/search/")
                        .append(kind)
                        .append("?api_key=").append(workingKey)
                        .append("&language=pt-BR&include_adult=false&query=").append(q);
                if (!year.isEmpty()) {
                    urlStr.append(isSeries ? "&first_air_date_year=" : "&year=").append(year);
                }
                conn = (HttpURLConnection) new URL(urlStr.toString()).openConnection();
                conn.setConnectTimeout(5800);
                conn.setReadTimeout(7500);
                int code = conn.getResponseCode();
                if (code == 429 || code >= 500 || code == 401 || code == 403) {
                    if (attempt + 1 < maxAttempts) { try { Thread.sleep(280L * (attempt + 1)); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (code != 200) return "";
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONArray results = new JSONObject(sb.toString()).optJSONArray("results");
                JSONObject best = (results != null && results.length() > 0) ? pickBestTmdbResult(results, clean, year, isSeries) : null;
                if (best == null) {
                    JSONArray rEn = searchTmdbRawLang(workingKey, kind, "en-US", clean, "");
                    if (rEn != null && rEn.length() > 0) best = pickBestTmdbResult(rEn, clean, year, isSeries);
                }
                if (best != null) {
                    tmdbId = best.optInt("id", 0);
                } else {
                    return "";
                }
            } catch (Exception ignored) {
                if (attempt + 1 < maxAttempts) {
                    try { Thread.sleep(320L * (attempt + 1)); } catch (InterruptedException ie) {}
                    continue;
                }
                return "";
            } finally {
                if (conn != null) try { conn.disconnect(); } catch (Exception ignored) {}
            }
        }
        if (tmdbId <= 0) return "";

        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String apiKey = (attempt == 0) ? workingKey : keys.get((attempt) % keys.size());
            waitRateSlot(isSeries);
            HttpURLConnection c2 = null;
            try {
                String imgUrl = "https://api.themoviedb.org/3/" + kind + "/" + tmdbId
                        + "/images?api_key=" + apiKey + "&include_image_language=pt-BR,en,null";
                c2 = (HttpURLConnection) new URL(imgUrl).openConnection();
                c2.setConnectTimeout(7000);
                c2.setReadTimeout(9000);
                int code = c2.getResponseCode();
                if (code == 429 || code >= 500 || code == 401 || code == 403) {
                    if (attempt + 1 < maxAttempts) { try { Thread.sleep(280L * (attempt + 1)); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (code != 200) return "";
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c2.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONArray logos = new JSONObject(sb.toString()).optJSONArray("logos");
                if (logos == null || logos.length() == 0) return "";
                String bestPt = "", bestEn = "", bestNull = "";
                double bestPtScore = -1, bestEnScore = -1, bestNullScore = -1;
                for (int i = 0; i < logos.length(); i++) {
                    JSONObject lo = logos.optJSONObject(i);
                    if (lo == null) continue;
                    String fp = lo.optString("file_path", "");
                    if (fp.isEmpty() || fp.toLowerCase(Locale.ROOT).endsWith(".svg")) continue;
                    String lang = lo.isNull("iso_639_1") ? "" : lo.optString("iso_639_1", "");
                    String country = lo.isNull("iso_3166_1") ? "" : lo.optString("iso_3166_1", "");
                    // Nunca usa logo de Portugal (pt-PT, ex: Vaiana, O Panda do Kung Fu)
                    if ("pt".equalsIgnoreCase(lang) && "PT".equalsIgnoreCase(country)) continue;
                    double sc = lo.optDouble("vote_average", 0.0) * 10.0 + Math.min(10.0, lo.optInt("vote_count", 0))
                            + (lo.optDouble("aspect_ratio", 1.0) >= 1.4 ? 5.0 : 0.0)
                            + ("BR".equalsIgnoreCase(country) ? 50.0 : 0.0);
                    if ("pt".equalsIgnoreCase(lang) && sc > bestPtScore) { bestPtScore = sc; bestPt = fp; }
                    else if ("en".equalsIgnoreCase(lang) && sc > bestEnScore) { bestEnScore = sc; bestEn = fp; }
                    else if (lang.isEmpty() && sc > bestNullScore) { bestNullScore = sc; bestNull = fp; }
                }
                String chosen = !bestPt.isEmpty() ? bestPt : (!bestEn.isEmpty() ? bestEn : bestNull);
                return chosen.isEmpty() ? "" : ("https://image.tmdb.org/t/p/w500" + chosen);
            } catch (Exception ignored) {
                if (attempt + 1 < maxAttempts) {
                    try { Thread.sleep(320L * (attempt + 1)); } catch (InterruptedException ie) {}
                    continue;
                }
                return "";
            } finally {
                if (c2 != null) try { c2.disconnect(); } catch (Exception ignored) {}
            }
        }
        return "";
    }

    private static android.graphics.Bitmap downloadLogoBitmapSync(String urlStr) {
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(7500);
                c.setReadTimeout(9500);
                c.setInstanceFollowRedirects(true);
                int code = c.getResponseCode();
                if (code == 429 || code >= 500) {
                    if (attempt == 0) { try { Thread.sleep(350L); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (code != 200) return null;
                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
                try (java.io.InputStream is = c.getInputStream()) {
                    android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(is, null, opts);
                    if (bmp != null) return bmp;
                }
            } catch (Exception ignored) {
                if (attempt == 0) {
                    try { Thread.sleep(350L); } catch (InterruptedException ie) {}
                    continue;
                }
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        }
        return null;
    }


    public static final class TrendingItem {
        public final String title;
        public final String originalTitle;
        public final int mediaType; // 1 = movie, 2 = tv
        public final String year;
        public TrendingItem(String title, String originalTitle, int mediaType, String year) {
            this.title = title != null ? title : "";
            this.originalTitle = originalTitle != null ? originalTitle : "";
            this.mediaType = mediaType;
            this.year = year != null ? year : "";
        }
    }

    public interface TrendingItemsCallback {
        void onItems(List<TrendingItem> items);
    }

    public interface TrendingCallback {
        void onTitles(List<String> titles);
    }

    private static final java.util.Set<Integer> TRENDING_REFRESH_IN_FLIGHT =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<Integer, Boolean>());

    /**
     * Busca Top 10 em Alta no TMDB com Stale-While-Revalidate + rotação de chaves + retentativa:
     * - Se houver cache salvo (mesmo > 4h), entrega imediatamente em 0ms (Top 10 nunca some!)
     *   e renova silenciosamente em segundo plano na fila prioritária.
     * - Se não houver cache ou internet oscilar, tenta até 3 vezes rodando todas as chaves TMDB.
     */
    public static void fetchTrendingItems(final Context ctx, final int mode, final TrendingItemsCallback cb) {
        if (ctx == null || cb == null) return;
        final Context app = ctx.getApplicationContext();
        final String cacheKey = "tmdb_trend_v2_items_" + mode;
        final String tsKey = "tmdb_trend_v2_ts_" + mode;
        final android.content.SharedPreferences sp = ApiClient.prefs(app);
        long lastTs = sp.getLong(tsKey, 0L);
        String cached = sp.getString(cacheKey, "");
        final List<TrendingItem> cachedList = (!cached.isEmpty()) ? parseTrendingItemsArray(cached) : new ArrayList<>();
        boolean isFresh = !cachedList.isEmpty() && (System.currentTimeMillis() - lastTs) < 4L * 3600L * 1000L;

        if (!cachedList.isEmpty()) {
            MAIN.post(() -> cb.onItems(cachedList));
            if (isFresh) return;
            // Stale-while-revalidate: atualiza silenciosamente em background sem travar a Home
            if (!TRENDING_REFRESH_IN_FLIGHT.add(mode)) return;
            EXEC_PRIORITY.execute(() -> {
                try {
                    fetchTrendingItemsNetworkSync(app, sp, mode, cacheKey, tsKey);
                } finally {
                    TRENDING_REFRESH_IN_FLIGHT.remove(mode);
                }
            });
            return;
        }

        EXEC_PRIORITY.execute(() -> {
            List<TrendingItem> fresh = fetchTrendingItemsNetworkSync(app, sp, mode, cacheKey, tsKey);
            final List<TrendingItem> res = !fresh.isEmpty() ? fresh : cachedList;
            MAIN.post(() -> cb.onItems(res));
        });
    }

    private static List<TrendingItem> fetchTrendingItemsNetworkSync(Context app, android.content.SharedPreferences sp,
                                                                    int mode, String cacheKey, String tsKey) {
        List<TrendingItem> out = new ArrayList<>();
        List<String> keys = getKeys(app);
        if (keys.isEmpty()) return out;
        String media = (mode == 1) ? "movie" : (mode == 2 ? "tv" : "all");
        int maxAttempts = Math.max(2, Math.min(keys.size(), 4));
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String apiKey;
            synchronized (RATE_LOCK) { apiKey = keys.get((keyIdx + attempt) % keys.size()); }
            HttpURLConnection c = null;
            try {
                String url = "https://api.themoviedb.org/3/trending/" + media + "/week?api_key=" + apiKey + "&language=pt-BR";
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(6500);
                c.setReadTimeout(8500);
                int code = c.getResponseCode();
                if (code == 429 || code >= 500 || code == 401 || code == 403) {
                    synchronized (RATE_LOCK) { keyIdx = (keyIdx + 1) % keys.size(); }
                    if (attempt + 1 < maxAttempts) { try { Thread.sleep(350L * (attempt + 1)); } catch (InterruptedException ignored) {} }
                    continue;
                }
                if (code != 200) continue;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                JSONArray arr = j.optJSONArray("results");
                JSONArray saveArr = new JSONArray();
                java.util.HashSet<String> dedup = new java.util.HashSet<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length() && out.size() < 24; i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String mtStr = o.optString("media_type", "");
                        int mType;
                        if ("tv".equalsIgnoreCase(mtStr)) mType = 2;
                        else if ("movie".equalsIgnoreCase(mtStr)) mType = 1;
                        else mType = (mode == 2) ? 2 : 1;
                        if ("person".equalsIgnoreCase(mtStr)) continue;

                        String t = (mType == 2) ? o.optString("name", "") : o.optString("title", "");
                        if (t.isEmpty()) t = o.optString("title", o.optString("name", ""));
                        String orig = (mType == 2) ? o.optString("original_name", "") : o.optString("original_title", "");
                        String dt = (mType == 2) ? o.optString("first_air_date", "") : o.optString("release_date", "");
                        String yr = (dt != null && dt.length() >= 4) ? dt.substring(0, 4) : "";
                        t = t.trim();
                        orig = orig.trim();
                        String dk = mType + ":" + t.toLowerCase(Locale.ROOT);
                        if (!t.isEmpty() && dedup.add(dk)) {
                            out.add(new TrendingItem(t, orig, mType, yr));
                            JSONObject jo = new JSONObject();
                            jo.put("t", t);
                            jo.put("o", orig);
                            jo.put("m", mType);
                            jo.put("y", yr);
                            saveArr.put(jo);
                        }
                    }
                }
                if (!out.isEmpty()) {
                    sp.edit().putString(cacheKey, saveArr.toString()).putLong(tsKey, System.currentTimeMillis()).apply();
                    return out;
                }
            } catch (Exception ignored) {
                synchronized (RATE_LOCK) { keyIdx = (keyIdx + 1) % keys.size(); }
                if (attempt + 1 < maxAttempts) {
                    try { Thread.sleep(380L * (attempt + 1)); } catch (InterruptedException ie) {}
                }
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        }
        return out;
    }

    private static List<TrendingItem> parseTrendingItemsArray(String raw) {
        List<TrendingItem> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String t = o.optString("t", "").trim();
                if (!t.isEmpty()) {
                    out.add(new TrendingItem(t, o.optString("o", "").trim(), o.optInt("m", 1), o.optString("y", "").trim()));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /**
     * Busca lista Top 10 em Alta no TMDB com cache local de 6 horas (1 única chamada, zero sobrecarga).
     * mode: 0=all, 1=movie, 2=tv
     */
    public static void fetchTrendingTitles(final Context ctx, final int mode, final TrendingCallback cb) {
        if (ctx == null || cb == null) return;
        final String cacheKey = "tmdb_trend_v1_" + mode;
        final String tsKey = "tmdb_trend_ts_" + mode;
        final android.content.SharedPreferences sp = ApiClient.prefs(ctx);
        long lastTs = sp.getLong(tsKey, 0L);
        String cached = sp.getString(cacheKey, "");
        final List<String> cachedList = (!cached.isEmpty()) ? parseStringArray(cached) : new ArrayList<>();
        if (!cachedList.isEmpty() && (System.currentTimeMillis() - lastTs) < 6L * 3600L * 1000L) {
            MAIN.post(() -> cb.onTitles(cachedList));
            return;
        }
        EXEC_PRIORITY.execute(() -> {
            List<String> out = new ArrayList<>();
            List<String> keys = getKeys(ctx);
            int maxAttempts = Math.max(2, Math.min(keys.size(), 3));
            String media = (mode == 1) ? "movie" : (mode == 2 ? "tv" : "all");
            for (int attempt = 0; attempt < maxAttempts && !keys.isEmpty(); attempt++) {
                HttpURLConnection c = null;
                try {
                    String apiKey;
                    synchronized (RATE_LOCK) { apiKey = keys.get((keyIdx + attempt) % keys.size()); }
                    String url = "https://api.themoviedb.org/3/trending/" + media + "/week?api_key=" + apiKey + "&language=pt-BR";
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(6500);
                    c.setReadTimeout(8500);
                    int code = c.getResponseCode();
                    if (code == 429 || code >= 500 || code == 401 || code == 403) {
                        if (attempt + 1 < maxAttempts) { try { Thread.sleep(350L * (attempt + 1)); } catch (InterruptedException ignored) {} }
                        continue;
                    }
                    if (code == 200) {
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = br.readLine()) != null) sb.append(line);
                        }
                        JSONObject j = new JSONObject(sb.toString());
                        JSONArray arr = j.optJSONArray("results");
                        JSONArray saveArr = new JSONArray();
                        if (arr != null) {
                            for (int i = 0; i < arr.length() && out.size() < 20; i++) {
                                JSONObject o = arr.optJSONObject(i);
                                if (o == null) continue;
                                String t = o.optString("title", "");
                                if (t.isEmpty()) t = o.optString("name", "");
                                t = t.trim();
                                if (!t.isEmpty() && !out.contains(t)) {
                                    out.add(t);
                                    saveArr.put(t);
                                }
                            }
                        }
                        if (!out.isEmpty()) {
                            sp.edit().putString(cacheKey, saveArr.toString()).putLong(tsKey, System.currentTimeMillis()).apply();
                            break;
                        }
                    }
                } catch (Exception ignored) {
                    if (attempt + 1 < maxAttempts) { try { Thread.sleep(350L * (attempt + 1)); } catch (InterruptedException ie) {} }
                } finally {
                    if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
                }
            }
            final List<String> res = !out.isEmpty() ? out : cachedList;
            MAIN.post(() -> cb.onTitles(res));
        });
    }

    private static List<String> parseStringArray(String raw) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                String s = a.optString(i, "").trim();
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }


    /**
     * Carrega pôster oficial HD (w500) do TMDB tanto para Filmes quanto para Séries
     * (com preview rápido + cache RAM/SQLite para nunca sobrecarregar a API).
     */
    public static void loadProPoster(final Context ctx, final int type, final String title,
                                     final String groupHint, final String fallbackLogo, final ImageView iv) {
        if (ctx == null || iv == null) return;
        final String reqId = "pro|" + type + "|" + (title != null ? title : "") + "|" + (fallbackLogo != null ? fallbackLogo : "");
        PRO_REQ_TAGS.put(iv, reqId);

        boolean hasFallback = fallbackLogo != null && (fallbackLogo.startsWith("http://") || fallbackLogo.startsWith("https://"));
        if (type == 0) {
            if (hasFallback) ImageLoader.get(ctx).load(fallbackLogo, iv);
            return;
        }

        String[] tyFast = cleanTitleAndYear(title);
        String yrFast = tyFast[1];
        String fastKey = (type == 2 ? "v7:tv:" : "v7:movie:") + tyFast[0].toLowerCase(Locale.ROOT) + (yrFast.isEmpty() ? "" : (":" + yrFast));
        CatalogDb.TmdbEntry memFast = MEM_CACHE.get(fastKey);
        if (memFast != null && memFast.poster != null && !memFast.poster.isEmpty()) {
            String pUrl = memFast.poster.replace("/t/p/w342", "/t/p/w500");
            ImageLoader.get(ctx).load(pUrl, iv);
            return;
        }

        if (hasFallback) {
            ImageLoader.get(ctx).load(fallbackLogo, iv);
        }

        (type == 2 ? EXEC_SERIES : EXEC).execute(() -> {
            if (!reqId.equals(PRO_REQ_TAGS.get(iv))) return;
            CatalogDb.TmdbEntry entry = queryTmdbSync(ctx, type, title, groupHint);
            if (!reqId.equals(PRO_REQ_TAGS.get(iv))) return;
            final String chosen = (entry != null && entry.poster != null && !entry.poster.isEmpty())
                    ? entry.poster.replace("/t/p/w342", "/t/p/w500") : fallbackLogo;
            MAIN.post(() -> {
                if (!reqId.equals(PRO_REQ_TAGS.get(iv))) return;
                if (chosen != null && !chosen.isEmpty()) {
                    ImageLoader.get(ctx).load(chosen, iv);
                }
            });
        });
    }

    private static JSONArray searchTmdbRawLang(String apiKey, String endpoint, String lang, String query, String year) {
        HttpURLConnection conn = null;
        try {
            String q = URLEncoder.encode(query, "UTF-8");
            StringBuilder u = new StringBuilder("https://api.themoviedb.org/3/search/")
                    .append(endpoint)
                    .append("?api_key=").append(apiKey)
                    .append("&language=").append(lang)
                    .append("&include_adult=false&query=").append(q);
            if (year != null && !year.isEmpty()) {
                u.append("tv".equals(endpoint) ? "&first_air_date_year=" : "&year=").append(year);
            }
            conn = (HttpURLConnection) new URL(u.toString()).openConnection();
            conn.setConnectTimeout(4200);
            conn.setReadTimeout(5500);
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return new JSONObject(sb.toString()).optJSONArray("results");
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static JSONArray searchTmdbRaw(String apiKey, String endpoint, String query, String year) {
        HttpURLConnection conn = null;
        try {
            String q = URLEncoder.encode(query, "UTF-8");
            StringBuilder u = new StringBuilder("https://api.themoviedb.org/3/search/")
                    .append(endpoint)
                    .append("?api_key=").append(apiKey)
                    .append("&language=pt-BR&include_adult=false&query=").append(q);
            if (year != null && !year.isEmpty()) {
                u.append("tv".equals(endpoint) ? "&first_air_date_year=" : "&year=").append(year);
            }
            conn = (HttpURLConnection) new URL(u.toString()).openConnection();
            conn.setConnectTimeout(4200);
            conn.setReadTimeout(5500);
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return new JSONObject(sb.toString()).optJSONArray("results");
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static JSONObject firstWithPoster(JSONArray arr) {
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String pp = o.optString("poster_path", "");
            if (pp != null && !pp.isEmpty() && !"null".equals(pp)) return o;
        }
        return arr.length() > 0 ? arr.optJSONObject(0) : null;
    }

    private static String simplifyTitleForRetry(String clean) {
        if (clean == null) return "";
        String[] words = clean.trim().split("\\s+");
        if (words.length <= 2) return clean;
        return words[0] + " " + words[1];
    }

    private static CatalogDb.TmdbEntry queryOmdbBackupPoster(Context ctx, String cleanTitle, boolean isSeries) {
        List<String> omdbKeys = getOmdbKeys(ctx);
        if (omdbKeys == null || omdbKeys.isEmpty()) return null;
        HttpURLConnection c = null;
        try {
            String q = URLEncoder.encode(cleanTitle, "UTF-8");
            String url = "https://www.omdbapi.com/?apikey=" + omdbKeys.get(0)
                    + "&t=" + q + "&type=" + (isSeries ? "series" : "movie");
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(9000);
            c.setReadTimeout(5000);
            if (c.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            JSONObject j = new JSONObject(sb.toString());
            if (!"True".equalsIgnoreCase(j.optString("Response", ""))) return null;
            String p = j.optString("Poster", "");
            if (p == null || p.isEmpty() || "N/A".equalsIgnoreCase(p)) return null;
            CatalogDb.TmdbEntry e = new CatalogDb.TmdbEntry();
            e.poster = p;
            e.backdrop = "";
            e.overview = "N/A".equalsIgnoreCase(j.optString("Plot", "")) ? "" : j.optString("Plot", "");
            String yr = j.optString("Year", "");
            e.year = yr.length() >= 4 ? yr.substring(0, 4) : "";
            String rt = j.optString("imdbRating", "");
            e.rating = (!rt.isEmpty() && !"N/A".equalsIgnoreCase(rt)) ? rt : "";
            return e;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
    }


    public interface BackdropUrlCallback {
        void onUrl(String hdUrl);
    }

    public static void fetchFirstTrendingBackdropUrl(final Context ctx, final BackdropUrlCallback cb) {
        if (ctx == null || cb == null) return;
        final android.content.SharedPreferences sp = ApiClient.prefs(ctx);
        String cached = sp.getString("tmdb_onb_bg", "");
        long ts = sp.getLong("tmdb_onb_bg_ts", 0L);
        if (!cached.isEmpty() && (System.currentTimeMillis() - ts) < 6L * 3600L * 1000L) {
            MAIN.post(() -> cb.onUrl(cached));
            return;
        }
        EXEC.execute(() -> {
            String found = "";
            HttpURLConnection c = null;
            try {
                List<String> keys = getKeys(ctx);
                if (!keys.isEmpty()) {
                    String url = "https://api.themoviedb.org/3/trending/all/week?api_key=" + keys.get(0) + "&language=pt-BR";
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(9000);
                    c.setReadTimeout(5000);
                    if (c.getResponseCode() == 200) {
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = br.readLine()) != null) sb.append(line);
                        }
                        JSONArray arr = new JSONObject(sb.toString()).optJSONArray("results");
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.optJSONObject(i);
                                if (o == null) continue;
                                String bp = o.optString("backdrop_path", "");
                                if (bp != null && bp.startsWith("/")) {
                                    found = "https://image.tmdb.org/t/p/w1280" + bp;
                                    break;
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
            if (!found.isEmpty()) {
                sp.edit().putString("tmdb_onb_bg", found).putLong("tmdb_onb_bg_ts", System.currentTimeMillis()).apply();
            }
            final String res = found;
            MAIN.post(() -> cb.onUrl(res));
        });
    }


    private static java.io.File logoCacheFile(Context ctx, String key) {
        java.io.File dir = new java.io.File(ctx.getCacheDir(), "logo_pro");
        if (!dir.exists()) dir.mkdirs();
        String fname = "lg_" + Integer.toHexString(key.hashCode()) + "_" + Math.abs((long) key.length()) + ".png";
        return new java.io.File(dir, fname);
    }

    private static android.graphics.Bitmap readLogoFromDisk(Context ctx, String key) {
        try {
            java.io.File f = logoCacheFile(ctx, key);
            if (!f.exists() || f.length() < 64) return null;
            f.setLastModified(System.currentTimeMillis());
            android.graphics.BitmapFactory.Options b = new android.graphics.BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), b);
            int sample = 1;
            while (b.outWidth > 0 && (b.outWidth / sample) > 640) sample *= 2;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;
            return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void writeLogoToDisk(Context ctx, String key, android.graphics.Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) return;
        try {
            java.io.File f = logoCacheFile(ctx, key);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            }
            java.io.File dir = f.getParentFile();
            if (dir != null) {
                java.io.File[] all = dir.listFiles();
                if (all != null && all.length > 140) {
                    java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                    for (int i = 0; i < all.length - 120; i++) {
                        try { all[i].delete(); } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    public static void clearLogoCache(Context ctx) {
        LOGO_BMP_CACHE.evictAll();
        if (ctx == null) return;
        try {
            java.io.File dir = new java.io.File(ctx.getCacheDir(), "logo_pro");
            if (dir.exists() && dir.isDirectory()) {
                java.io.File[] files = dir.listFiles();
                if (files != null) for (java.io.File f : files) try { f.delete(); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    // ==================== ORDEM DA SAGA / COLEÇÕES AUTOMÁTICAS (TMDB /collection) ====================
    public static final class CollectionPart {
        public final String title;
        public final String originalTitle;
        public final String year;
        public final String releaseDate;
        public final int order;

        public CollectionPart(String title, String originalTitle, String year, String releaseDate, int order) {
            this.title = title;
            this.originalTitle = originalTitle;
            this.year = year;
            this.releaseDate = releaseDate;
            this.order = order;
        }
    }

    public static final class CollectionResult {
        public final String name;
        public final List<CollectionPart> parts;

        public CollectionResult(String name, List<CollectionPart> parts) {
            this.name = name;
            this.parts = parts;
        }
    }

    public interface CollectionCallback {
        void onCollection(CollectionResult result);
    }

    private static final LruCache<String, CollectionResult> COLLECTION_CACHE = new LruCache<>(64);
    private static final CollectionResult EMPTY_COLLECTION = new CollectionResult("", new ArrayList<CollectionPart>());

    public static void fetchMovieCollectionAsync(final Context ctx, final String rawTitle,
                                                 final String groupHint, final CollectionCallback cb) {
        if (ctx == null || cb == null || rawTitle == null || rawTitle.trim().isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onCollection(null));
            return;
        }
        final String[] ty = cleanTitleAndYear(rawTitle);
        final String clean = ty[0];
        final String year = ty[1];
        if (clean.length() < 2) {
            MAIN.post(() -> cb.onCollection(null));
            return;
        }
        final String cacheKey = "col:" + clean.toLowerCase(Locale.ROOT) + (year.isEmpty() ? "" : (":" + year));
        CollectionResult cached = COLLECTION_CACHE.get(cacheKey);
        if (cached != null) {
            final CollectionResult out = (cached.parts == null || cached.parts.isEmpty()) ? null : cached;
            MAIN.post(() -> cb.onCollection(out));
            return;
        }

        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            CollectionResult found = null;
            try {
                List<String> keys = getKeys(app);
                int maxTries = Math.min(3, keys.size());
                for (int ki = 0; ki < maxTries && found == null; ki++) {
                    String apiKey = keys.get(ki);
                    JSONArray arr = searchTmdbRaw(apiKey, "movie", clean, year);
                    if ((arr == null || arr.length() == 0) && !year.isEmpty()) {
                        arr = searchTmdbRaw(apiKey, "movie", clean, "");
                    }
                    if (arr != null && arr.length() > 0) {
                        int movieId = arr.getJSONObject(0).optInt("id", 0);
                        if (movieId > 0) {
                            JSONObject det = fetchSimpleJson("https://api.themoviedb.org/3/movie/"
                                    + movieId + "?api_key=" + apiKey + "&language=pt-BR");
                            if (det != null) {
                                JSONObject colObj = det.optJSONObject("belongs_to_collection");
                                if (colObj != null && colObj.optInt("id", 0) > 0) {
                                    int colId = colObj.optInt("id", 0);
                                    String colName = colObj.optString("name", "").trim();
                                    JSONObject colJson = fetchSimpleJson("https://api.themoviedb.org/3/collection/"
                                            + colId + "?api_key=" + apiKey + "&language=pt-BR");
                                    if (colJson != null) {
                                        if (colName.isEmpty()) colName = colJson.optString("name", "").trim();
                                        JSONArray partsArr = colJson.optJSONArray("parts");
                                        if (partsArr != null && partsArr.length() >= 2) {
                                            List<JSONObject> sorted = new ArrayList<>();
                                            for (int i = 0; i < partsArr.length(); i++) {
                                                JSONObject po = partsArr.optJSONObject(i);
                                                if (po != null && !po.optString("title", "").trim().isEmpty()) {
                                                    sorted.add(po);
                                                }
                                            }
                                            java.util.Collections.sort(sorted, (a, b) -> {
                                                String da = a.optString("release_date", "");
                                                String db = b.optString("release_date", "");
                                                if (da.isEmpty() && db.isEmpty()) return 0;
                                                if (da.isEmpty()) return 1;
                                                if (db.isEmpty()) return -1;
                                                return da.compareTo(db);
                                            });
                                            List<CollectionPart> parts = new ArrayList<>();
                                            for (int i = 0; i < sorted.size(); i++) {
                                                JSONObject po = sorted.get(i);
                                                String pt = po.optString("title", "").trim();
                                                String ot = po.optString("original_title", "").trim();
                                                String rd = po.optString("release_date", "").trim();
                                                String yr = rd.length() >= 4 ? rd.substring(0, 4) : "";
                                                parts.add(new CollectionPart(pt, ot, yr, rd, i + 1));
                                            }
                                            if (parts.size() >= 2) {
                                                found = new CollectionResult(colName, parts);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
            COLLECTION_CACHE.put(cacheKey, found != null ? found : EMPTY_COLLECTION);
            final CollectionResult fin = found;
            MAIN.post(() -> cb.onCollection(fin));
        });
    }

    private static JSONObject fetchSimpleJson(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6500);
            conn.setReadTimeout(7500);
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return new JSONObject(sb.toString());
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) {}
        }
    }

}
