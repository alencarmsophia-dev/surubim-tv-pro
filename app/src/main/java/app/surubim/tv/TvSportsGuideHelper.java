package app.surubim.tv;

import java.util.concurrent.atomic.AtomicInteger;
import java.io.ByteArrayOutputStream;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/**
 * Motor esportivo ultra-leve e custo R$ 0 para SURUBIM TV Pro:
 * - Jogos de hoje via /api/esportes (cache 3 min RAM + cache em disco offline)
 * - Agenda real dos proximos 6 dias direto da ESPN publica (GZIP + BRT + 30 min cache em disco)
 * - Filtra 100% jogos encerrados (post/final/ft/ended)
 * - Chave de data YYYYMMDD imune a virada de ano
 */
public class TvSportsGuideHelper {

    public static class DaySlot {
        public final int offset;
        public final String dateKey;     // YYYYMMDD
        public final String dateBrt;     // DD/MM
        public final String weekdayShort;// "Hoje", "Seg", "Ter"...
        public final String dayNumber;   // "20", "21"...
        public final String headerLabel; // "HOJE", "SEG 21/12"

        public DaySlot(int offset, String dateKey, String dateBrt, String weekdayShort, String dayNumber, String headerLabel) {
            this.offset = offset;
            this.dateKey = dateKey;
            this.dateBrt = dateBrt;
            this.weekdayShort = weekdayShort;
            this.dayNumber = dayNumber;
            this.headerLabel = headerLabel;
        }
    }

    public static class Match {
        public String league;
        public String leagueFull;
        public String leagueLogo;
        public String leagueColor;
        public String sport; // "futebol", "basquete", "lutas", etc.
        public String home;
        public String away;
        public String homeLogo;
        public String awayLogo;
        public String homeScore;
        public String awayScore;
        public String status; // "live", "pre", "post"
        public String clock;
        public String dateBrt;  // DD/MM
        public String dateKey;  // YYYYMMDD
        public String timeBrt;  // HH:mm
        public String venue;
        public List<String> channels = new ArrayList<>();
        private String cachedChannelsText;

        public void invalidateChannelsCache() {
            cachedChannelsText = null;
        }

        public Match copy() {
            Match m = new Match();
            m.league = league;
            m.leagueFull = leagueFull;
            m.leagueLogo = leagueLogo;
            m.leagueColor = leagueColor;
            m.sport = sport;
            m.home = home;
            m.away = away;
            m.homeLogo = homeLogo;
            m.awayLogo = awayLogo;
            m.homeScore = homeScore;
            m.awayScore = awayScore;
            m.status = status;
            m.clock = clock;
            m.dateBrt = dateBrt;
            m.dateKey = dateKey;
            m.timeBrt = timeBrt;
            m.venue = venue;
            m.channels = (channels != null) ? new ArrayList<>(channels) : new ArrayList<>();
            m.cachedChannelsText = cachedChannelsText;
            return m;
        }

        public String channelsText() {
            if (cachedChannelsText != null) return cachedChannelsText;
            if (channels == null || channels.isEmpty()) {
                cachedChannelsText = "Ver canais";
                return cachedChannelsText;
            }
            StringBuilder sb = new StringBuilder();
            int limit = Math.min(2, channels.size());
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append(" · ");
                sb.append(channels.get(i));
            }
            cachedChannelsText = sb.toString();
            return cachedChannelsText;
        }
    }

    public static class League {
        public String id;
        public String name;
        public String shortName;
        public String color;
        public String logo;
        public String sport;
        public int liveCount;
        public int upcomingCount;
        public List<String> channels = new ArrayList<>();
        public List<Match> upcoming = new ArrayList<>();
        private String cachedChannelsText;

        public String channelsText() {
            if (cachedChannelsText != null) return cachedChannelsText;
            if (channels == null || channels.isEmpty()) {
                cachedChannelsText = "Canais de Esportes";
                return cachedChannelsText;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < channels.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(channels.get(i));
            }
            cachedChannelsText = sb.toString();
            return cachedChannelsText;
        }
    }

    public static class GuideData {
        public final List<Match> matches = new ArrayList<>();
        public final List<League> leagues = new ArrayList<>();
        public boolean fromOfflineCache = false;
    }

    public interface Callback {
        void onLoaded(GuideData data);
    }

    public interface WeekCallback {
        void onLoaded(List<Match> weekMatches);
    }

    private static final long TODAY_CACHE_TTL_MS = 180_000L;      // 3 min
    private static final long WEEK_CACHE_TTL_MS  = 30 * 60_000L;  // 30 min
    private static final String TODAY_CACHE_FILE = "tv_sports_today_v2.json";
    private static final String WEEK_CACHE_FILE  = "tv_sports_week_v3.json";
    private static final TimeZone TZ_BRT = TimeZone.getTimeZone("America/Sao_Paulo");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static volatile GuideData cachedData = null;
    private static volatile long cachedAtMs = 0L;
    private static boolean inFlight = false;
    private static final List<Callback> waiters = new ArrayList<>();

    private static final Object WEEK_LOCK = new Object();
    private static volatile List<Match> cachedWeek = null;
    private static volatile long cachedWeekAtMs = 0L;
    private static volatile String cachedWeekDayKey = "";
    private static boolean weekInFlight = false;
    private static final List<WeekCallback> weekWaiters = new ArrayList<>();

    private static final String[] WEEKDAYS_PT = {"", "Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb"};

    public static boolean isLive(Match m) {
        if (m == null || m.status == null) return false;
        String s = m.status.toLowerCase(Locale.ROOT).trim();
        return "live".equals(s) || "in".equals(s) || "ao_vivo".equals(s);
    }

    public static boolean isEnded(Match m) {
        if (m == null || m.status == null) return false;
        String s = m.status.toLowerCase(Locale.ROOT).trim();
        return "post".equals(s) || "final".equals(s) || "ft".equals(s)
                || "ended".equals(s) || "encerrado".equals(s) || "finished".equals(s);
    }

    public static boolean shouldShowScore(Match m) {
        if (m == null || !isLive(m)) return false;
        return m.homeScore != null && !m.homeScore.trim().isEmpty()
                && m.awayScore != null && !m.awayScore.trim().isEmpty();
    }

    public static List<DaySlot> build7DaySlots() {
        List<DaySlot> out = new ArrayList<>(7);
        Calendar cal = Calendar.getInstance(TZ_BRT);
        SimpleDateFormat fmtKey = new SimpleDateFormat("yyyyMMdd", Locale.US);
        fmtKey.setTimeZone(TZ_BRT);
        SimpleDateFormat fmtBr = new SimpleDateFormat("dd/MM", Locale.US);
        fmtBr.setTimeZone(TZ_BRT);

        for (int i = 0; i < 7; i++) {
            Date dt = cal.getTime();
            String key = fmtKey.format(dt);
            String br = fmtBr.format(dt);
            int dow = cal.get(Calendar.DAY_OF_WEEK);
            String wd = (i == 0) ? "Hoje" : ((dow >= 1 && dow <= 7) ? WEEKDAYS_PT[dow] : "");
            String num = String.format(Locale.US, "%02d", cal.get(Calendar.DAY_OF_MONTH));
            String hdr = (i == 0) ? "HOJE" : (wd.toUpperCase(Locale.ROOT) + " " + br);
            out.add(new DaySlot(i, key, br, wd, num, hdr));
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
        return out;
    }

    public static String todayDateKey() {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMdd", Locale.US);
        fmt.setTimeZone(TZ_BRT);
        return fmt.format(new Date());
    }

    public static GuideData getFreshCacheOrNull() {
        GuideData d = cachedData;
        if (d != null && (System.currentTimeMillis() - cachedAtMs) < TODAY_CACHE_TTL_MS) {
            return d;
        }
        return null;
    }

    public static GuideData getDiskCacheOrNull(Context ctx) {
        if (ctx == null) return null;
        String raw = readCacheFile(ctx, TODAY_CACHE_FILE);
        if (raw == null || raw.trim().isEmpty()) return null;
        GuideData d = parseTodayJson(raw);
        if (d != null && (!d.matches.isEmpty() || !d.leagues.isEmpty())) {
            d.fromOfflineCache = true;
            return d;
        }
        return null;
    }

    public static void fetchAsync(final Callback cb) {
        fetchAsync(null, false, cb);
    }

    public static void fetchAsync(final Context ctx, final boolean force, final Callback cb) {
        if (cb == null) return;
        if (!force) {
            GuideData fresh = getFreshCacheOrNull();
            if (fresh != null) {
                MAIN.post(() -> cb.onLoaded(fresh));
                return;
            }
        }
        synchronized (LOCK) {
            waiters.add(cb);
            if (inFlight) return;
            inFlight = true;
        }
        final Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        AppExecutors.io(() -> {
            GuideData out = null;
            try {
                String raw = httpGetGzipWithRetry(ApiClient.SITE + "/api/esportes", 2, 6500, 7500);
                if (raw != null && !raw.trim().isEmpty()) {
                    out = parseTodayJson(raw);
                    if (out != null && (!out.matches.isEmpty() || !out.leagues.isEmpty())) {
                        cachedData = out;
                        cachedAtMs = System.currentTimeMillis();
                        if (appCtx != null) writeCacheFile(appCtx, TODAY_CACHE_FILE, raw);
                    }
                }
                if (out == null || (out.matches.isEmpty() && out.leagues.isEmpty())) {
                    if (cachedData != null) {
                        out = cachedData;
                    } else if (appCtx != null) {
                        GuideData disk = getDiskCacheOrNull(appCtx);
                        if (disk != null) out = disk;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                final GuideData res = (out != null) ? out : new GuideData();
                final List<Callback> pending;
                synchronized (LOCK) {
                    pending = new ArrayList<>(waiters);
                    waiters.clear();
                    inFlight = false;
                }
                MAIN.post(() -> {
                    for (Callback w : pending) {
                        try { w.onLoaded(res); } catch (Throwable ignored) {}
                    }
                });
            }
        });
    }

    public static List<Match> getFreshWeekCacheOrNull() {
        List<Match> w = cachedWeek;
        String today = todayDateKey();
        if (w != null && today.equals(cachedWeekDayKey) && (System.currentTimeMillis() - cachedWeekAtMs) < WEEK_CACHE_TTL_MS) {
            return w;
        }
        return null;
    }

    public static void fetchUpcoming7DaysAsync(final Context ctx, final boolean force, final WeekCallback cb) {
        if (cb == null) return;
        final String todayKey = todayDateKey();
        if (!force) {
            List<Match> fresh = getFreshWeekCacheOrNull();
            if (fresh != null) {
                MAIN.post(() -> cb.onLoaded(fresh));
                return;
            }
        }
        synchronized (WEEK_LOCK) {
            weekWaiters.add(cb);
            if (weekInFlight) return;
            weekInFlight = true;
        }
        final Context appCtx = ctx != null ? ctx.getApplicationContext() : null;
        AppExecutors.io(() -> {
            List<Match> result = null;
            try {
                // 1. Verifica cache em disco valido (< 30 min e mesmo dia)
                if (!force && appCtx != null) {
                    File f = new File(appCtx.getCacheDir(), WEEK_CACHE_FILE);
                    if (f.exists() && (System.currentTimeMillis() - f.lastModified()) < WEEK_CACHE_TTL_MS) {
                        String rawDisk = readCacheFile(appCtx, WEEK_CACHE_FILE);
                        List<Match> parsed = parseWeekCacheJson(rawDisk, todayKey);
                        if (parsed != null && !parsed.isEmpty()) {
                            result = parsed;
                            cachedWeek = parsed;
                            cachedWeekAtMs = f.lastModified();
                            cachedWeekDayKey = todayKey;
                        }
                    }
                }

                // 2. Busca direta na ESPN publica (dias +1 a +6, zero custo no Vercel, sem bloquear pool de IO)
                if (result == null) {
                    List<DaySlot> slots = build7DaySlots();
                    final List<Match> gathered = new ArrayList<>();
                    final long deadlineMs = System.currentTimeMillis() + 14000L;
                    for (int i = 1; i <= 6; i++) {
                        if (System.currentTimeMillis() > deadlineMs) break;
                        final DaySlot slot = slots.get(i);
                        try {
                            gathered.addAll(fetchEspnDay("soccer/all", slot, "futebol"));
                            if (System.currentTimeMillis() > deadlineMs) break;
                            gathered.addAll(fetchEspnDay("basketball/nba", slot, "basquete"));
                            if (System.currentTimeMillis() > deadlineMs) break;
                            gathered.addAll(fetchEspnDay("mma/ufc", slot, "lutas"));
                        } catch (Exception ignored) {}
                    }

                    // Deduplica e ordena por data + horario
                    Map<String, Match> dedup = new LinkedHashMap<>();
                    for (Match m : gathered) {
                        if (m == null || isEnded(m)) continue;
                        String k = (m.dateKey != null ? m.dateKey : "") + "|"
                                + (m.home != null ? m.home.toLowerCase(Locale.ROOT).trim() : "") + "|"
                                + (m.away != null ? m.away.toLowerCase(Locale.ROOT).trim() : "");
                        if (!dedup.containsKey(k)) {
                            dedup.put(k, m);
                        }
                    }
                    List<Match> sorted = new ArrayList<>(dedup.values());
                    Collections.sort(sorted, (a, b) -> {
                        String da = a.dateKey != null ? a.dateKey : "99999999";
                        String db = b.dateKey != null ? b.dateKey : "99999999";
                        int c = da.compareTo(db);
                        if (c != 0) return c;
                        String ta = a.timeBrt != null ? a.timeBrt : "99:99";
                        String tb = b.timeBrt != null ? b.timeBrt : "99:99";
                        return ta.compareTo(tb);
                    });

                    if (!sorted.isEmpty()) {
                        result = sorted;
                        cachedWeek = sorted;
                        cachedWeekAtMs = System.currentTimeMillis();
                        cachedWeekDayKey = todayKey;
                        if (appCtx != null) {
                            writeCacheFile(appCtx, WEEK_CACHE_FILE, serializeWeekCacheJson(sorted, todayKey));
                        }
                    } else if (cachedWeek != null) {
                        result = cachedWeek;
                    } else if (appCtx != null) {
                        // Fallback offline mesmo se expirado
                        String rawDisk = readCacheFile(appCtx, WEEK_CACHE_FILE);
                        List<Match> stale = parseWeekCacheJson(rawDisk, null);
                        result = stale != null ? stale : new ArrayList<>();
                    } else {
                        result = new ArrayList<>();
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                final List<Match> finalList = result != null ? result : new ArrayList<>();
                final List<WeekCallback> pending;
                synchronized (WEEK_LOCK) {
                    pending = new ArrayList<>(weekWaiters);
                    weekWaiters.clear();
                    weekInFlight = false;
                }
                MAIN.post(() -> {
                    for (WeekCallback w : pending) {
                        try { w.onLoaded(finalList); } catch (Throwable ignored) {}
                    }
                });
            }
        });
    }

    private static List<Match> fetchEspnDay(String sportPath, DaySlot slot, String sportKey) {
        List<Match> out = new ArrayList<>();
        String url = "https://site.api.espn.com/apis/site/v2/sports/" + sportPath + "/scoreboard?dates=" + slot.dateKey;
        String raw = httpGetGzipWithRetry(url, 2, 5500, 7000);
        if (raw == null || raw.isEmpty()) return out;

        try {
            JSONObject root = new JSONObject(raw);
            JSONArray leaguesArr = root.optJSONArray("leagues");
            Map<String, String> leagueLogoBySlug = new HashMap<>();
            if (leaguesArr != null) {
                for (int i = 0; i < leaguesArr.length(); i++) {
                    JSONObject lo = leaguesArr.optJSONObject(i);
                    if (lo == null) continue;
                    String slug = lo.optString("slug", "").toLowerCase(Locale.ROOT);
                    JSONArray logos = lo.optJSONArray("logos");
                    String href = pickDarkLeagueLogo(logos);
                    if (!href.isEmpty() && !slug.isEmpty()) {
                        leagueLogoBySlug.put(slug, href);
                    }
                }
            }

            JSONArray events = root.optJSONArray("events");
            if (events == null) return out;

            SimpleDateFormat isoIn = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
            isoIn.setTimeZone(TimeZone.getTimeZone("UTC"));
            SimpleDateFormat isoInSec = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            isoInSec.setTimeZone(TimeZone.getTimeZone("UTC"));
            SimpleDateFormat fmtKey = new SimpleDateFormat("yyyyMMdd", Locale.US);
            fmtKey.setTimeZone(TZ_BRT);
            SimpleDateFormat fmtBr = new SimpleDateFormat("dd/MM", Locale.US);
            fmtBr.setTimeZone(TZ_BRT);
            SimpleDateFormat fmtTime = new SimpleDateFormat("HH:mm", Locale.US);
            fmtTime.setTimeZone(TZ_BRT);

            for (int i = 0; i < events.length(); i++) {
                JSONObject ev = events.optJSONObject(i);
                if (ev == null) continue;

                JSONArray comps = ev.optJSONArray("competitions");
                if (comps == null || comps.length() == 0) continue;
                JSONObject comp = comps.optJSONObject(0);
                if (comp == null) continue;

                JSONObject stObj = comp.optJSONObject("status");
                JSONObject stType = stObj != null ? stObj.optJSONObject("type") : null;
                String state = stType != null ? stType.optString("state", "pre").toLowerCase(Locale.ROOT) : "pre";
                if ("post".equals(state)) continue; // Zero jogos encerrados

                JSONArray competitors = comp.optJSONArray("competitors");
                if (competitors == null || competitors.length() < 2) continue;

                JSONObject homeObj = competitors.optJSONObject(0);
                JSONObject awayObj = competitors.optJSONObject(1);
                for (int c = 0; c < competitors.length(); c++) {
                    JSONObject co = competitors.optJSONObject(c);
                    if (co == null) continue;
                    String ha = co.optString("homeAway", "");
                    if ("home".equals(ha)) homeObj = co;
                    else if ("away".equals(ha)) awayObj = co;
                }

                String homeName = extractCompetitorName(homeObj);
                String awayName = extractCompetitorName(awayObj);
                if (homeName.isEmpty() || awayName.isEmpty()) continue;

                String slug = "";
                JSONObject season = ev.optJSONObject("season");
                if (season != null) slug = season.optString("slug", "");
                if (slug.isEmpty()) {
                    JSONObject lgObj = ev.optJSONObject("league");
                    if (lgObj != null) slug = lgObj.optString("slug", "");
                }
                if (slug.isEmpty() && leaguesArr != null && leaguesArr.length() == 1) {
                    JSONObject l0 = leaguesArr.optJSONObject(0);
                    if (l0 != null) slug = l0.optString("slug", "");
                }

                // Filtra apenas ligas relevantes no Brasil para manter agenda limpa e util
                String leagueName = resolveBrazilianLeagueName(slug, sportKey);
                if (leagueName == null) continue;

                String dateIso = ev.optString("date", "");
                String dateKey = slot.dateKey;
                String dateBrt = slot.dateBrt;
                String timeBrt = "";
                if (!dateIso.isEmpty()) {
                    Date parsedDt = null;
                    try { parsedDt = isoIn.parse(dateIso); } catch (Exception ignored) {}
                    if (parsedDt == null) {
                        try { parsedDt = isoInSec.parse(dateIso); } catch (Exception ignored) {}
                    }
                    if (parsedDt != null) {
                        dateKey = fmtKey.format(parsedDt);
                        dateBrt = fmtBr.format(parsedDt);
                        timeBrt = fmtTime.format(parsedDt);
                    }
                }

                Match m = new Match();
                m.league = leagueName;
                m.leagueFull = leagueName;
                String staticLogo = resolveStaticLeagueLogo(slug, leagueName, sportKey);
                String slugLogo = leagueLogoBySlug.get(slug.toLowerCase(Locale.ROOT));
                if (staticLogo.contains("amistoso-badge.png")) {
                    m.leagueLogo = staticLogo;
                } else if (slugLogo != null && !slugLogo.isEmpty()) {
                    m.leagueLogo = toDarkEspnLeagueLogo(slugLogo);
                } else {
                    m.leagueLogo = staticLogo;
                }
                m.leagueColor = "#D9A441";
                m.sport = sportKey;
                m.home = homeName;
                m.away = awayName;
                m.homeLogo = extractCompetitorLogo(homeObj);
                m.awayLogo = extractCompetitorLogo(awayObj);
                m.homeScore = homeObj != null ? homeObj.optString("score", "") : "";
                m.awayScore = awayObj != null ? awayObj.optString("score", "") : "";
                m.status = "in".equals(state) ? "live" : "pre";
                m.clock = "";
                m.dateKey = dateKey;
                m.dateBrt = dateBrt;
                m.timeBrt = timeBrt;
                m.venue = "";
                m.channels.addAll(resolveBrazilianChannelsForSlug(slug, sportKey));
                out.add(m);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String extractCompetitorName(JSONObject c) {
        if (c == null) return "";
        JSONObject team = c.optJSONObject("team");
        if (team != null) {
            String sn = team.optString("shortDisplayName", "").trim();
            if (!sn.isEmpty()) return sn;
            String dn = team.optString("displayName", "").trim();
            if (!dn.isEmpty()) return dn;
            String nm = team.optString("name", "").trim();
            if (!nm.isEmpty()) return nm;
        }
        JSONObject ath = c.optJSONObject("athlete");
        if (ath != null) {
            String sn = ath.optString("shortName", "").trim();
            if (!sn.isEmpty()) return sn;
            String fn = ath.optString("displayName", "").trim();
            if (!fn.isEmpty()) return fn;
        }
        return "";
    }

    private static String extractCompetitorLogo(JSONObject c) {
        if (c == null) return "";
        JSONObject team = c.optJSONObject("team");
        if (team != null) {
            String logo = team.optString("logo", "").trim();
            if (!logo.isEmpty()) return logo;
            JSONArray logos = team.optJSONArray("logos");
            if (logos != null && logos.length() > 0) {
                JSONObject l0 = logos.optJSONObject(0);
                if (l0 != null) return l0.optString("href", "").trim();
            }
        }
        return "";
    }


    private static String toDarkEspnLeagueLogo(String url) {
        if (url == null) return "";
        String u = url.trim();
        if (u.isEmpty()) return "";
        if (u.startsWith("http://a.espncdn.com/")) {
            u = "https://" + u.substring(7);
        }
        if (u.contains("/leaguelogos/soccer/500/")) {
            u = u.replace("/leaguelogos/soccer/500/", "/leaguelogos/soccer/500-dark/");
        }
        return u;
    }

    private static String pickDarkLeagueLogo(JSONArray logos) {
        if (logos == null || logos.length() == 0) return "";
        for (int j = 0; j < logos.length(); j++) {
            JSONObject lo = logos.optJSONObject(j);
            if (lo == null) continue;
            String href = lo.optString("href", "").trim();
            if (href.isEmpty()) continue;
            if (href.contains("-dark/")) return toDarkEspnLeagueLogo(href);
            JSONArray rel = lo.optJSONArray("rel");
            if (rel != null) {
                for (int r = 0; r < rel.length(); r++) {
                    if ("dark".equalsIgnoreCase(rel.optString(r, ""))) {
                        return toDarkEspnLeagueLogo(href);
                    }
                }
            }
        }
        JSONObject l0 = logos.optJSONObject(0);
        return l0 != null ? toDarkEspnLeagueLogo(l0.optString("href", "")) : "";
    }

    private static String resolveStaticLeagueLogo(String rawSlug, String leagueName, String sportKey) {
        if ("basquete".equals(sportKey)) {
            return "https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500-dark/nba.png&w=500&h=500&transparent=true";
        }
        if ("lutas".equals(sportKey)) {
            return "https://a.espncdn.com/i/teamlogos/leagues/500/ufc.png";
        }
        String s = ((rawSlug != null ? rawSlug : "") + " " + (leagueName != null ? leagueName : ""))
                .toLowerCase(Locale.ROOT).trim();
        if (s.contains("friendly") || s.contains("friendlies") || s.contains("amistoso")) {
            return "https://surubim-online.vercel.app/img/amistoso-badge.png";
        }
        if (s.contains("bra.1") || s.contains("brasileir")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/85.png";
        if (s.contains("bra.2") || s.contains("serie-b") || s.contains("série b")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2299.png";
        if (s.contains("bra.copa") || s.contains("copa-do-brasil") || s.contains("copa do brasil")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/528.png";
        if (s.contains("libertadores")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/58.png";
        if (s.contains("sudamericana") || s.contains("sul-americana")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/1208.png";
        if (s.contains("champions")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2.png";
        if (s.contains("europa.conf") || s.contains("conference")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/20296.png";
        if (s.contains("europa")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2310.png";
        if (s.contains("eng.1") || s.contains("premier")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/23.png";
        if (s.contains("eng.fa") || s.contains("fa-cup") || s.contains("copa da inglaterra")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/40.png";
        if (s.contains("eng.league_cup") || s.contains("efl-cup") || s.contains("carabao") || s.contains("copa da liga")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/41.png";
        if (s.contains("esp.2") || s.contains("laliga-2") || s.contains("laliga2") || s.contains("la liga 2") || s.contains("segunda-division")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/107.png";
        if (s.contains("esp.1") || s.contains("laliga") || s.contains("la-liga") || s.contains("la liga") || s.contains("espanhol")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/15.png";
        if (s.contains("copa_del_rey") || s.contains("copa-del-rey") || s.contains("copa do rei")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/80.png";
        if (s.contains("ita.1") || s.contains("italian") || s.contains("italiano")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/12.png";
        if (s.contains("coppa_italia") || s.contains("coppa-italia") || s.contains("copa da it")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2192.png";
        if (s.contains("ger.1") || s.contains("bundesliga") || s.contains("alem")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/10.png";
        if (s.contains("fra.1") || s.contains("ligue-1") || s.contains("ligue 1") || s.contains("franc")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/9.png";
        if (s.contains("por.1") || s.contains("portug") || s.contains("primeira-liga")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/14.png";
        if (s.contains("ned.1") || s.contains("eredivisie") || s.contains("holand")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/11.png";
        if (s.contains("ksa.1") || s.contains("saudi")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2488.png";
        if (s.contains("tur.1") || s.contains("turk") || s.contains("turco")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/18.png";
        if (s.contains("arg.1") || s.contains("argentin")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/1.png";
        if (s.contains("usa.1") || s.contains("mls")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/19.png";
        if (s.contains("mex.1") || s.contains("liga-mx") || s.contains("mexican")) return "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/22.png";
        return "";
    }

    private static String resolveBrazilianLeagueName(String rawSlug, String sportKey) {
        if ("basquete".equals(sportKey)) return "NBA";
        if ("lutas".equals(sportKey)) return "UFC";
        if (rawSlug == null || rawSlug.trim().isEmpty()) return null;
        String s = rawSlug.toLowerCase(Locale.ROOT).trim();
        if (s.contains("bra.1") || s.contains("brasileiro-serie-a") || s.contains("brasileirao")) return "Brasileirão";
        if (s.contains("bra.2") || s.contains("serie-b")) return "Série B";
        if (s.contains("bra.copa") || s.contains("copa-do-brasil")) return "Copa do Brasil";
        if (s.contains("paulista")) return "Paulistão";
        if (s.contains("carioca")) return "Carioca";
        if (s.contains("mineiro")) return "Mineiro";
        if (s.contains("gaucho")) return "Gaúcho";
        if (s.contains("libertadores")) return "Libertadores";
        if (s.contains("sudamericana") || s.contains("sul-americana")) return "Sul-Americana";
        if (s.contains("champions")) return "Champions";
        if (s.contains("europa.conf") || s.contains("conference-league")) return "Conference";
        if (s.contains("uefa.europa") || s.contains("europa-league")) return "Europa League";
        if (s.contains("eng.1") || s.contains("premier-league")) return "Premier League";
        if (s.contains("eng.fa") || s.contains("fa-cup")) return "Copa da Inglaterra";
        if (s.contains("eng.league_cup") || s.contains("efl-cup") || s.contains("carabao")) return "Copa da Liga";
        if (s.contains("esp.2") || s.contains("laliga-2") || s.contains("laliga2") || s.contains("segunda-division")) return "LaLiga 2";
        if (s.contains("esp.1") || s.contains("laliga") || s.contains("la-liga") || s.contains("spanish-primera")) return "La Liga";
        if (s.contains("copa_del_rey") || s.contains("copa-del-rey")) return "Copa do Rei";
        if (s.contains("ita.1") || s.contains("italian-serie-a") || s.contains("serie-a-tim")) return "Italiano";
        if (s.contains("coppa_italia") || s.contains("coppa-italia")) return "Copa da Itália";
        if (s.contains("ger.1") || s.contains("bundesliga")) return "Alemão";
        if (s.contains("fra.1") || s.contains("ligue-1")) return "Francês";
        if (s.contains("por.1") || s.contains("portuguese-liga") || s.contains("primeira-liga")) return "Português";
        if (s.contains("ned.1") || s.contains("eredivisie")) return "Eredivisie";
        if (s.contains("arg.1") || s.contains("argentine-liga") || s.contains("liga-profesional")) return "Argentino";
        if (s.contains("usa.1") || s.contains("major-league-soccer") || s.contains("-mls")) return "MLS";
        if (s.contains("ksa.1") || s.contains("saudi-pro")) return "Saudita";
        if (s.contains("fifa.world") || s.contains("world-cup")) return "Copa do Mundo";
        if (s.contains("conmebol.america") || s.contains("copa-america")) return "Copa América";
        if (s.contains("nations-league") || s.contains("uefa.nations")) return "Nations League";
        if (s.contains("friendly") || s.contains("amistoso")) return "Amistoso";
        return null;
    }

    private static List<String> resolveBrazilianChannelsForSlug(String rawSlug, String sportKey) {
        List<String> ch = new ArrayList<>();
        if ("basquete".equals(sportKey)) {
            ch.add("ESPN");
            ch.add("Disney+");
            ch.add("Prime Video");
            return ch;
        }
        if ("lutas".equals(sportKey)) {
            ch.add("UFC Fight Pass");
            ch.add("Combate");
            return ch;
        }
        String s = rawSlug != null ? rawSlug.toLowerCase(Locale.ROOT) : "";
        if (s.contains("bra.1") || s.contains("brasileiro-serie-a") || s.contains("brasileirao")) { ch.add("Premiere"); ch.add("SporTV"); ch.add("Globo"); }
        else if (s.contains("bra.2") || s.contains("serie-b")) { ch.add("SporTV"); ch.add("Premiere"); }
        else if (s.contains("bra.copa") || s.contains("copa-do-brasil")) { ch.add("SporTV"); ch.add("Premiere"); ch.add("Prime Video"); }
        else if (s.contains("paulista")) { ch.add("TNT"); ch.add("Max"); ch.add("CazéTV"); }
        else if (s.contains("carioca")) { ch.add("Band"); ch.add("BandSports"); }
        else if (s.contains("libertadores")) { ch.add("ESPN"); ch.add("Disney+"); ch.add("Paramount+"); }
        else if (s.contains("sudamericana") || s.contains("sul-americana")) { ch.add("ESPN"); ch.add("Disney+"); ch.add("Paramount+"); }
        else if (s.contains("champions")) { ch.add("TNT"); ch.add("Max"); }
        else if (s.contains("europa-league") || s.contains("uefa.europa")) { ch.add("CazéTV"); ch.add("Band"); }
        else if (s.contains("eng.1") || s.contains("premier-league") || s.contains("esp.1") || s.contains("laliga") || s.contains("ita.1") || s.contains("italian-serie-a")) { ch.add("ESPN"); ch.add("Disney+"); }
        else if (s.contains("ned.1") || s.contains("eredivisie") || s.contains("por.1") || s.contains("portuguese") || s.contains("primeira-liga") || s.contains("arg.1") || s.contains("argentine")) { ch.add("Disney+"); ch.add("ESPN"); }
        else if (s.contains("ger.1") || s.contains("bundesliga")) { ch.add("CazéTV"); ch.add("SporTV"); ch.add("ESPN 4"); }
        else if (s.contains("fra.1") || s.contains("ligue-1")) { ch.add("CazéTV"); }
        else if (s.contains("usa.1") || s.contains("major-league-soccer") || s.contains("-mls")) { ch.add("Apple TV"); }
        else if (s.contains("ksa.1") || s.contains("saudi-pro")) { ch.add("BandSports"); ch.add("Canal GOAT"); }
        else { ch.add("ESPN"); ch.add("Disney+"); }
        return ch;
    }

    private static GuideData parseTodayJson(String raw) {
        GuideData out = new GuideData();
        try {
            JSONObject j = new JSONObject(raw);
            String todayKey = todayDateKey();

            Map<String, String> leagueColorByName = new HashMap<>();
            Map<String, String> leagueLogoByName = new HashMap<>();

            JSONArray lArr = j.optJSONArray("leagues");
            if (lArr != null) {
                for (int i = 0; i < lArr.length(); i++) {
                    JSONObject lo = lArr.optJSONObject(i);
                    if (lo == null) continue;
                    League lg = new League();
                    lg.id = lo.optString("id", "");
                    lg.name = lo.optString("name", "Campeonato");
                    lg.shortName = lo.optString("short", lg.name);
                    lg.color = lo.optString("color", "#D9A441");
                    lg.logo = lo.optString("logo", "");
                    lg.sport = lo.optString("sport", "futebol").toLowerCase(Locale.ROOT).trim();
                    lg.liveCount = lo.optInt("live_count", 0);
                    lg.upcomingCount = lo.optInt("upcoming_count", 0);
                    if (lg.shortName != null && !lg.shortName.isEmpty()) {
                        leagueColorByName.put(lg.shortName.toLowerCase(Locale.ROOT), lg.color);
                        if (!lg.logo.isEmpty()) leagueLogoByName.put(lg.shortName.toLowerCase(Locale.ROOT), lg.logo);
                    }
                    if (lg.name != null && !lg.name.isEmpty()) {
                        leagueColorByName.put(lg.name.toLowerCase(Locale.ROOT), lg.color);
                        if (!lg.logo.isEmpty()) leagueLogoByName.put(lg.name.toLowerCase(Locale.ROOT), lg.logo);
                    }
                    JSONArray chs = lo.optJSONArray("channels");
                    if (chs != null) {
                        for (int k = 0; k < chs.length(); k++) {
                            String cn = chs.optString(k, "").trim();
                            if (!cn.isEmpty()) lg.channels.add(cn);
                        }
                    }
                    JSONArray up = lo.optJSONArray("upcoming");
                    if (up != null) {
                        for (int k = 0; k < up.length(); k++) {
                            Match m = parseMatch(up.optJSONObject(k), lg.color, lg.logo, lg.sport, todayKey);
                            if (m != null && !isEnded(m)) lg.upcoming.add(m);
                        }
                    }
                    out.leagues.add(lg);
                }
            }

            JSONArray arr = j.optJSONArray("matches");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject mo = arr.optJSONObject(i);
                    if (mo == null) continue;
                    String lgKey = mo.optString("league", "").toLowerCase(Locale.ROOT);
                    String lgFullKey = mo.optString("league_full", "").toLowerCase(Locale.ROOT);
                    String col = leagueColorByName.get(lgKey);
                    if (col == null) col = leagueColorByName.get(lgFullKey);
                    String lgLogo = leagueLogoByName.get(lgKey);
                    if (lgLogo == null) lgLogo = leagueLogoByName.get(lgFullKey);
                    Match m = parseMatch(mo, col, lgLogo, null, todayKey);
                    if (m != null && !isEnded(m)) out.matches.add(m);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static Match parseMatch(JSONObject o, String fallbackColor, String fallbackLeagueLogo, String fallbackSport, String fallbackDateKey) {
        if (o == null) return null;
        Match m = new Match();
        m.league = o.optString("league", "Esportes");
        m.leagueFull = o.optString("league_full", m.league);
        if (m.leagueFull == null || m.leagueFull.trim().isEmpty()) m.leagueFull = m.league;
        m.leagueLogo = o.optString("league_logo", "");
        if ((m.leagueLogo == null || m.leagueLogo.isEmpty()) && fallbackLeagueLogo != null) {
            m.leagueLogo = fallbackLeagueLogo;
        }
        m.leagueColor = o.optString("color", "");
        if ((m.leagueColor == null || m.leagueColor.isEmpty()) && fallbackColor != null) {
            m.leagueColor = fallbackColor;
        }
        String sp = o.optString("sport", "");
        if (sp == null || sp.trim().isEmpty()) sp = (fallbackSport != null ? fallbackSport : "futebol");
        m.sport = sp.toLowerCase(Locale.ROOT).trim();
        m.home = o.optString("home", "");
        m.away = o.optString("away", "");
        m.homeLogo = o.optString("home_logo", "");
        m.awayLogo = o.optString("away_logo", "");
        m.homeScore = o.optString("home_score", "");
        m.awayScore = o.optString("away_score", "");
        m.status = o.optString("status", "pre");
        m.clock = o.optString("clock", "");
        m.dateBrt = o.optString("date_brt", "");
        m.dateKey = o.optString("date_key", "");
        if (m.dateKey.isEmpty()) {
            m.dateKey = resolveDateKeyFromBrt(m.dateBrt, fallbackDateKey);
        }
        m.timeBrt = o.optString("time_brt", "");
        m.venue = o.optString("venue", "");
        JSONArray chs = o.optJSONArray("channels");
        if (chs != null) {
            for (int k = 0; k < chs.length(); k++) {
                String cn = chs.optString(k, "").trim();
                if (!cn.isEmpty()) m.channels.add(cn);
            }
        }
        return m;
    }

    private static String resolveDateKeyFromBrt(String dateBrt, String fallbackKey) {
        if (dateBrt == null || !dateBrt.contains("/")) return fallbackKey;
        try {
            String[] p = dateBrt.trim().split("/");
            if (p.length >= 2) {
                int dd = Integer.parseInt(p[0].replaceAll("\\D", ""));
                int mm = Integer.parseInt(p[1].replaceAll("\\D", ""));
                Calendar now = Calendar.getInstance(TZ_BRT);
                int year = now.get(Calendar.YEAR);
                int curMonth = now.get(Calendar.MONTH) + 1;
                if (curMonth == 12 && mm == 1) year++;
                else if (curMonth == 1 && mm == 12) year--;
                return String.format(Locale.US, "%04d%02d%02d", year, mm, dd);
            }
        } catch (Exception ignored) {}
        return fallbackKey;
    }

    private static String serializeWeekCacheJson(List<Match> list, String dayKey) {
        try {
            JSONObject root = new JSONObject();
            root.put("day_key", dayKey);
            JSONArray arr = new JSONArray();
            for (Match m : list) {
                JSONObject o = new JSONObject();
                o.put("league", m.league);
                o.put("league_full", m.leagueFull);
                o.put("league_logo", m.leagueLogo != null ? m.leagueLogo : "");
                o.put("color", m.leagueColor != null ? m.leagueColor : "#D9A441");
                o.put("sport", m.sport != null ? m.sport : "futebol");
                o.put("home", m.home);
                o.put("away", m.away);
                o.put("home_logo", m.homeLogo != null ? m.homeLogo : "");
                o.put("away_logo", m.awayLogo != null ? m.awayLogo : "");
                o.put("home_score", m.homeScore != null ? m.homeScore : "");
                o.put("away_score", m.awayScore != null ? m.awayScore : "");
                o.put("status", m.status != null ? m.status : "pre");
                o.put("date_key", m.dateKey != null ? m.dateKey : "");
                o.put("date_brt", m.dateBrt != null ? m.dateBrt : "");
                o.put("time_brt", m.timeBrt != null ? m.timeBrt : "");
                JSONArray chs = new JSONArray();
                if (m.channels != null) {
                    for (String c : m.channels) chs.put(c);
                }
                o.put("channels", chs);
                arr.put(o);
            }
            root.put("matches", arr);
            return root.toString();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static List<Match> parseWeekCacheJson(String raw, String expectedDayKey) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(raw);
            if (expectedDayKey != null && !expectedDayKey.equals(root.optString("day_key", ""))) {
                return null;
            }
            JSONArray arr = root.optJSONArray("matches");
            if (arr == null) return null;
            List<Match> out = new ArrayList<>(arr.length());
            String fallbackKey = todayDateKey();
            for (int i = 0; i < arr.length(); i++) {
                Match m = parseMatch(arr.optJSONObject(i), "#D9A441", "", "futebol", fallbackKey);
                if (m != null && !isEnded(m)) out.add(m);
            }
            return out;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String httpGetGzipWithRetry(String urlStr, int attempts, int connectMs, int readMs) {
        for (int a = 0; a < attempts; a++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(connectMs);
                c.setReadTimeout(readMs);
                c.setRequestProperty("Accept-Encoding", "gzip");
                c.setRequestProperty("Connection", "close");
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) SurubimTVPro/1.11");
                if (c.getResponseCode() == 200) {
                    InputStream rawIs = c.getInputStream();
                    InputStream is = rawIs;
                    try {
                        if ("gzip".equalsIgnoreCase(c.getContentEncoding())) {
                            is = new GZIPInputStream(rawIs);
                        }
                        StringBuilder sb = new StringBuilder(16384);
                        final int maxChars = 2 * 1024 * 1024;
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                            char[] buf = new char[4096];
                            int r;
                            while ((r = br.read(buf)) != -1) {
                                if (sb.length() + r > maxChars) {
                                    sb.append(buf, 0, Math.max(0, maxChars - sb.length()));
                                    break;
                                }
                                sb.append(buf, 0, r);
                            }
                        }
                        return sb.toString();
                    } finally {
                        try { if (is != null) is.close(); } catch (Throwable ignored) {}
                        if (is != rawIs) { try { if (rawIs != null) rawIs.close(); } catch (Throwable ignored) {} }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return null;
    }

    private static String readCacheFile(Context ctx, String name) {
        try {
            File f = new File(ctx.getCacheDir(), name);
            if (!f.exists() || f.length() == 0) return null;
            try (FileInputStream fis = new FileInputStream(f)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.min(f.length(), 256 * 1024));
                byte[] chunk = new byte[8192];
                int n, total = 0;
                while ((n = fis.read(chunk)) != -1) {
                    if (total + n > 1024 * 1024) break;
                    bos.write(chunk, 0, n);
                    total += n;
                }
                if (total > 0) return bos.toString("UTF-8");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static void writeCacheFile(Context ctx, String name, String content) {
        if (content == null || content.isEmpty()) return;
        try {
            File f = new File(ctx.getCacheDir(), name);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }
}
