package app.surubim.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.SoftReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Busca Inteligente em 2 Camadas (R$ 0):
 *  - Camada 1 (100% local, <15ms): normalizacao PT-BR (sem acentos/pontuacao),
 *    equivalencia de numeros romanos <-> arabicos (I..XX <-> 1..20), tolerancia a
 *    stopwords e distancia de Damerau-Levenshtein limitada (1-2 erros de digitacao).
 *  - Camada 2 (sob demanda via TMDB gratuito): disparada apenas quando a Camada 1
 *    encontra < 3 resultados em Filmes/Series, traduzindo EN <-> PT-BR e sinonimos
 *    com cache em memoria e protecao contra HTTP 429.
 */
public final class SmartSearchHelper {

    private static final String[] TMDB_KEYS = new String[] {
            "1924847c6443ccece618e3d11fd1157c",
            "2e4bd757fb3c9abfc765e99a37fd8cec",
            "b95bdc9e0ea55b5e22569d1caf0a47c9"
    };
    private static final String PREF_BACKOFF = "sb_smart_tmdb_backoff_until";
    private static final Pattern DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern DEDUP_BRACKETS = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern DEDUP_NOISE = Pattern.compile("(?i)\\b(4k|8k|uhd|fhd|hd|sd|h265|h264|hevc|dublado|dub|legendado|leg|dual|audio|nacional|completo|cam|hdcam|ts|telesync|webrip|bluray|cinema|lancamento|qualidade|ptbr|br|19\\d{2}|20[0-3]\\d)\\b");
    private static final Pattern LOW_QUAL = Pattern.compile("(?i)\\b(cam|hdcam|ts|telesync|cinema|qualidade)\\b");
    private static final Pattern HIGH_QUAL = Pattern.compile("(?i)\\b(4k|uhd|fhd|1080)\\b");

    private static String canonicalDedupKey(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String nfd = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String s = DIACRITICS.matcher(nfd).replaceAll("");
        s = DEDUP_BRACKETS.matcher(s).replaceAll(" ");
        s = DEDUP_NOISE.matcher(s).replaceAll(" ");
        s = NON_ALNUM.matcher(s.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
        if (s.isEmpty()) return normalize(raw);
        return joinSpace(tokenize(s, false));
    }

    private static int qualityRank(String raw) {
        if (raw == null) return 0;
        if (LOW_QUAL.matcher(raw).find()) return -20;
        if (HIGH_QUAL.matcher(raw).find()) return 10;
        return 6;
    }

    private static final Map<String, String> ROMAN_MAP = new HashMap<>();
    private static final Set<String> STOP_WORDS = new HashSet<>();

    static {
        ROMAN_MAP.put("i", "1");   ROMAN_MAP.put("ii", "2");   ROMAN_MAP.put("iii", "3");
        ROMAN_MAP.put("iv", "4");  ROMAN_MAP.put("v", "5");    ROMAN_MAP.put("vi", "6");
        ROMAN_MAP.put("vii", "7"); ROMAN_MAP.put("viii", "8"); ROMAN_MAP.put("ix", "9");
        ROMAN_MAP.put("x", "10");  ROMAN_MAP.put("xi", "11");  ROMAN_MAP.put("xii", "12");
        ROMAN_MAP.put("xiii", "13"); ROMAN_MAP.put("xiv", "14"); ROMAN_MAP.put("xv", "15");
        ROMAN_MAP.put("xvi", "16"); ROMAN_MAP.put("xvii", "17"); ROMAN_MAP.put("xviii", "18");
        ROMAN_MAP.put("xix", "19"); ROMAN_MAP.put("xx", "20");

        String[] stops = {
                "o", "a", "os", "as", "de", "da", "do", "das", "dos", "e", "em",
                "no", "na", "um", "uma", "para", "pra", "por", "com",
                "the", "of", "and", "in", "to", "an"
        };
        Collections.addAll(STOP_WORDS, stops);
    }

    private static final class IndexEntry {
        final long id;
        final String rawName;
        final String norm;
        final String canon;
        final String[] tokens;

        IndexEntry(long id, String rawName, String norm, String canon, String[] tokens) {
            this.id = id;
            this.rawName = rawName;
            this.norm = norm;
            this.canon = canon;
            this.tokens = tokens;
        }
    }

    private static final class CachedIndex {
        final int expectedCount;
        final List<IndexEntry> entries;

        CachedIndex(int expectedCount, List<IndexEntry> entries) {
            this.expectedCount = expectedCount;
            this.entries = entries;
        }
    }

    private static final class PreparedQuery {
        final String qNorm;
        final String qCanon;
        final String[] qTokens;
        final int bonus;

        PreparedQuery(String qNorm, String qCanon, String[] qTokens, int bonus) {
            this.qNorm = qNorm;
            this.qCanon = qCanon;
            this.qTokens = qTokens;
            this.bonus = bonus;
        }
    }

    private static final class ScoredEntry implements Comparable<ScoredEntry> {
        final IndexEntry entry;
        final int score;

        ScoredEntry(IndexEntry entry, int score) {
            this.entry = entry;
            this.score = score;
        }

        @Override
        public int compareTo(ScoredEntry o) {
            if (o.score != this.score) return Integer.compare(o.score, this.score);
            int qa = qualityRank(this.entry.rawName), qb = qualityRank(o.entry.rawName);
            if (qb != qa) return Integer.compare(qb, qa);
            return Integer.compare(this.entry.norm.length(), o.entry.norm.length());
        }
    }

    private static final Map<Integer, SoftReference<CachedIndex>> INDEX_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, List<String>> TMDB_ALIAS_CACHE = new ConcurrentHashMap<>();

    private SmartSearchHelper() {}

    public static void invalidateCache() {
        INDEX_CACHE.clear();
    }

    public static String normalize(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = Normalizer.normalize(s, Normalizer.Form.NFD);
        String noAcc = DIACRITICS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT);
        return NON_ALNUM.matcher(noAcc).replaceAll(" ").trim();
    }

    private static String canonToken(String t) {
        String r = ROMAN_MAP.get(t);
        return r != null ? r : t;
    }

    private static String[] tokenize(String normStr, boolean dropStops) {
        if (normStr == null || normStr.isEmpty()) return new String[0];
        String[] parts = normStr.split(" ");
        List<String> all = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (!p.isEmpty()) all.add(canonToken(p));
        }
        if (!dropStops || all.size() <= 1) {
            return all.toArray(new String[0]);
        }
        List<String> filt = new ArrayList<>(all.size());
        for (String t : all) {
            if (!STOP_WORDS.contains(t)) filt.add(t);
        }
        return (filt.isEmpty() ? all : filt).toArray(new String[0]);
    }

    private static String joinSpace(String[] arr) {
        if (arr.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(arr[i]);
        }
        return sb.toString();
    }

    // Damerau-Levenshtein limitado (dist <= 2) com fast-path O(n) para dist == 1
    private static int editDist(String a, String b, int maxDist, int[] p2, int[] p1, int[] cur) {
        int la = a.length(), lb = b.length();
        int diff = la - lb;
        if (diff > maxDist || diff < -maxDist) return maxDist + 1;
        if (a.equals(b)) return 0;
        if (la == 0) return lb;
        if (lb == 0) return la;

        if (maxDist == 1) {
            int i = 0, j = 0;
            while (i < la && j < lb && a.charAt(i) == b.charAt(j)) { i++; j++; }
            if (i == la || j == lb) return (la - i) + (lb - j);
            if (la == lb) {
                if (i + 1 < la && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)) {
                    i += 2;
                    while (i < la && a.charAt(i) == b.charAt(i)) i++;
                    return i == la ? 1 : 2;
                }
                i++;
                while (i < la && a.charAt(i) == b.charAt(i)) i++;
                return i == la ? 1 : 2;
            }
            if (la > lb) i++; else j++;
            while (i < la && j < lb && a.charAt(i) == b.charAt(j)) { i++; j++; }
            return (i == la && j == lb) ? 1 : 2;
        }

        if (lb >= cur.length) return maxDist + 1;
        for (int j = 0; j <= lb; j++) p1[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            int rowMin = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lb; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                int del = p1[j] + 1;
                int ins = cur[j - 1] + 1;
                int sub = p1[j - 1] + cost;
                int v = Math.min(Math.min(del, ins), sub);
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    int tr = p2[j - 2] + 1;
                    if (tr < v) v = tr;
                }
                cur[j] = v;
                if (v < rowMin) rowMin = v;
            }
            if (rowMin > maxDist) return maxDist + 1;
            int[] tmp = p2; p2 = p1; p1 = cur; cur = tmp;
        }
        return p1[lb];
    }

    private static int scoreEntry(IndexEntry e, PreparedQuery pq, boolean allowFuzzy, int[] p2, int[] p1, int[] cur) {
        String sn = e.norm;
        if (sn.isEmpty()) return 0;
        String sc = e.canon;
        int base;
        if (sn.equals(pq.qNorm) || sc.equals(pq.qCanon)) {
            base = 1000;
        } else if (sn.startsWith(pq.qNorm) || sc.startsWith(pq.qCanon)) {
            base = 880;
        } else if (pq.qNorm.length() >= 3 && (sn.contains(" " + pq.qNorm) || sc.contains(" " + pq.qCanon))) {
            base = 790;
        } else if (pq.qNorm.length() >= 4 && (sn.contains(pq.qNorm) || sc.contains(pq.qCanon))) {
            base = 720;
        } else {
            String[] its = e.tokens;
            String[] qts = pq.qTokens;
            int qLen = qts.length;
            if (its.length == 0 || qLen == 0) return 0;
            // Exige todas as palavras da busca (ou quase todas em buscas longas >= 4 palavras)
            int need = (qLen <= 3) ? qLen : (qLen - 1);
            int matched = 0;
            int tokenPts = 0;
            for (int qi = 0; qi < qLen; qi++) {
                String qt = qts[qi];
                int qtLen = qt.length();
                int best = 0;
                for (String it : its) {
                    if (it.equals(qt)) { best = 100; break; }
                    if (qtLen >= 3 && it.startsWith(qt)) {
                        if (84 > best) best = 84;
                        continue;
                    }
                    // Fuzzy (1 erro de digitação) SOMENTE no fallback quando a busca direta não achar nada
                    if (allowFuzzy && qtLen >= 5 && !it.isEmpty() && it.charAt(0) == qt.charAt(0)) {
                        int d = editDist(qt, it, 1, p2, p1, cur);
                        if (d == 1 && 58 > best) best = 58;
                    }
                }
                if (best > 0) {
                    matched++;
                    tokenPts += best;
                } else if (matched + (qLen - 1 - qi) < need) {
                    return 0;
                }
            }
            if (matched < need) return 0;
            base = Math.round((float) tokenPts / qLen) * 5;
            if (matched == qLen) base += 90;
        }
        int lenBonus = Math.max(0, 40 - Math.min(40, sn.length() >> 1));
        return base + lenBonus + pq.bonus;
    }

    private static List<IndexEntry> getOrBuildIndex(CatalogDb db, int type) {
        int currentCount = db.countByType(type);
        SoftReference<CachedIndex> ref = INDEX_CACHE.get(type);
        CachedIndex cached = (ref != null) ? ref.get() : null;
        if (cached != null && cached.expectedCount == currentCount) {
            return cached.entries;
        }
        List<Object[]> rows = db.loadSearchIndexRows(type);
        List<IndexEntry> entries = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            long id = (Long) r[0];
            String rawName = (String) r[1];
            String n = normalize(rawName);
            String[] toks = tokenize(n, false);
            entries.add(new IndexEntry(id, rawName, n, joinSpace(toks), toks));
        }
        INDEX_CACHE.put(type, new SoftReference<>(new CachedIndex(currentCount, entries)));
        return entries;
    }

    public static List<CatalogDb.Item> searchByType(CatalogDb db, int type, List<String> queries, int limit) {
        if (db == null || queries == null || queries.isEmpty() || limit <= 0) return Collections.emptyList();
        List<PreparedQuery> pqs = new ArrayList<>(queries.size());
        for (int i = 0; i < queries.size(); i++) {
            String qn = normalize(queries.get(i));
            if (qn.length() < 2) continue;
            String[] allToks = tokenize(qn, false);
            String[] qToks = tokenize(qn, true);
            pqs.add(new PreparedQuery(qn, joinSpace(allToks), qToks, i == 0 ? 120 : 0));
        }
        if (pqs.isEmpty()) return Collections.emptyList();

        List<IndexEntry> pool = getOrBuildIndex(db, type);
        if (pool.isEmpty()) return Collections.emptyList();

        int[] p2 = new int[64];
        int[] p1 = new int[64];
        int[] cur = new int[64];
        // Passo 1: somente correspondência direta (exata, prefixo ou todas as palavras)
        List<ScoredEntry> scored = new ArrayList<>();
        for (IndexEntry e : pool) {
            int best = 0;
            for (PreparedQuery pq : pqs) {
                int s = scoreEntry(e, pq, false, p2, p1, cur);
                if (s > best) best = s;
            }
            if (best > 0) scored.add(new ScoredEntry(e, best));
        }
        // Passo 2: tolerância a 1 erro de digitação APENAS se Passo 1 não encontrar nada
        if (scored.isEmpty()) {
            for (IndexEntry e : pool) {
                int best = 0;
                for (PreparedQuery pq : pqs) {
                    int s = scoreEntry(e, pq, true, p2, p1, cur);
                    if (s > best) best = s;
                }
                if (best > 0) scored.add(new ScoredEntry(e, best));
            }
            if (scored.size() > 15) {
                Collections.sort(scored);
                scored = new ArrayList<>(scored.subList(0, 15));
            }
        }
        if (scored.isEmpty()) return Collections.emptyList();
        Collections.sort(scored);

        Set<String> seenDedup = new HashSet<>();
        if (type == 2) {
            List<String> names = new ArrayList<>(Math.min(limit, scored.size()));
            for (ScoredEntry se : scored) {
                if (names.size() >= limit) break;
                String dk = canonicalDedupKey(se.entry.rawName);
                if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
                names.add(se.entry.rawName);
            }
            return db.fetchSeriesByNames(names);
        } else {
            List<Long> ids = new ArrayList<>(Math.min(limit, scored.size()));
            for (ScoredEntry se : scored) {
                if (ids.size() >= limit) break;
                if (type == 1) {
                    String dk = canonicalDedupKey(se.entry.rawName);
                    if (!dk.isEmpty() && !seenDedup.add(dk)) continue;
                }
                ids.add(se.entry.id);
            }
            return db.fetchItemsByIds(type, ids);
        }
    }

    public static List<CatalogDb.Item> searchByType(CatalogDb db, int type, String query, int limit) {
        return searchByType(db, type, Collections.singletonList(query), limit);
    }

    public static List<CatalogDb.Item> searchAll(CatalogDb db, List<String> queries, int limit) {
        List<CatalogDb.Item> out = new ArrayList<>();
        if (db == null || queries == null || queries.isEmpty()) return out;
        out.addAll(searchByType(db, 1, queries, Math.max(12, limit / 2)));
        out.addAll(searchByType(db, 2, queries, Math.max(12, limit / 3)));
        out.addAll(searchByType(db, 0, queries, Math.max(8, limit / 4)));
        return out;
    }

    public static List<CatalogDb.Item> searchAll(CatalogDb db, String query, int limit) {
        return searchAll(db, Collections.singletonList(query), limit);
    }

    /**
     * Camada 2 (sob demanda): consulta 1 unica vez o endpoint gratuito /search/multi
     * da TMDB para obter titulos traduzidos (PT-BR <-> idioma original).
     */
    public static List<String> fetchTmdbAliasesSync(Context ctx, String rawQuery) {
        String qNorm = normalize(rawQuery);
        if (qNorm.length() < 3) return Collections.emptyList();
        List<String> cached = TMDB_ALIAS_CACHE.get(qNorm);
        if (cached != null) return cached;

        SharedPreferences sp = (ctx != null) ? ApiClient.prefs(ctx) : null;
        if (sp != null) {
            long until = sp.getLong(PREF_BACKOFF, 0L);
            if (until > System.currentTimeMillis()) return Collections.emptyList();
        }

        for (int k = 0; k < TMDB_KEYS.length; k++) {
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://api.themoviedb.org/3/search/multi?api_key=" + TMDB_KEYS[k]
                        + "&language=pt-BR&include_adult=false&page=1&query="
                        + URLEncoder.encode(rawQuery.trim(), "UTF-8");
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(7500);
                conn.setReadTimeout(8500);
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                if (code == 429) {
                    if (k + 1 < TMDB_KEYS.length) continue;
                    if (sp != null) sp.edit().putLong(PREF_BACKOFF, System.currentTimeMillis() + 3600_000L).apply();
                    return Collections.emptyList();
                }
                if (code != 200) return Collections.emptyList();

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject json = new JSONObject(sb.toString());
                JSONArray results = json.optJSONArray("results");
                if (results == null) {
                    TMDB_ALIAS_CACHE.put(qNorm, Collections.emptyList());
                    return Collections.emptyList();
                }

                Set<String> seenNorm = new HashSet<>();
                seenNorm.add(qNorm);
                LinkedHashSet<String> aliases = new LinkedHashSet<>();
                for (int i = 0; i < results.length() && aliases.size() < 6; i++) {
                    JSONObject it = results.optJSONObject(i);
                    if (it == null) continue;
                    String mt = it.optString("media_type", "");
                    if (!"movie".equals(mt) && !"tv".equals(mt)) continue;
                    String[] cands = new String[] {
                            it.optString("title", ""),
                            it.optString("name", ""),
                            it.optString("original_title", ""),
                            it.optString("original_name", "")
                    };
                    for (String c : cands) {
                        String t = c == null ? "" : c.trim();
                        String tn = normalize(t);
                        if (tn.length() >= 2 && seenNorm.add(tn)) {
                            aliases.add(t);
                        }
                    }
                }
                List<String> out = new ArrayList<>(aliases);
                TMDB_ALIAS_CACHE.put(qNorm, out);
                return out;
            } catch (Exception ignored) {
                return Collections.emptyList();
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return Collections.emptyList();
    }
}
