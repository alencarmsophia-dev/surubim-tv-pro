package app.surubim.tv;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cliente ultra-leve de /api/esportes para TV (cache local de 3 minutos em RAM + deduplicacao in-flight).
 * So consulta a rede quando o usuario abre a Central de Jogos — zero peso na Home.
 */
public class TvSportsGuideHelper {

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
        public String dateBrt;
        public String timeBrt;
        public String venue;
        public List<String> channels = new ArrayList<>();
        private String cachedChannelsText;

        public String channelsText() {
            if (cachedChannelsText != null) return cachedChannelsText;
            if (channels.isEmpty()) {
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
            if (channels.isEmpty()) {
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
    }

    public interface Callback {
        void onLoaded(GuideData data);
    }

    private static final long CACHE_TTL_MS = 180_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static volatile GuideData cachedData = null;
    private static volatile long cachedAtMs = 0L;
    private static boolean inFlight = false;
    private static final List<Callback> waiters = new ArrayList<>();

    public static GuideData getFreshCacheOrNull() {
        GuideData d = cachedData;
        if (d != null && (System.currentTimeMillis() - cachedAtMs) < CACHE_TTL_MS) {
            return d;
        }
        return null;
    }

    public static void fetchAsync(final Callback cb) {
        if (cb == null) return;
        GuideData fresh = getFreshCacheOrNull();
        if (fresh != null) {
            MAIN.post(() -> cb.onLoaded(fresh));
            return;
        }
        synchronized (LOCK) {
            waiters.add(cb);
            if (inFlight) return;
            inFlight = true;
        }
        AppExecutors.io(() -> {
            GuideData out = new GuideData();
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/esportes").openConnection();
                c.setConnectTimeout(6500);
                c.setReadTimeout(7500);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder(16384);
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject j = new JSONObject(sb.toString());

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
                                    Match m = parseMatch(up.optJSONObject(k), lg.color, lg.logo, lg.sport);
                                    if (m != null) lg.upcoming.add(m);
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
                            Match m = parseMatch(mo, col, lgLogo, null);
                            if (m != null) out.matches.add(m);
                        }
                    }

                    if (!out.matches.isEmpty() || !out.leagues.isEmpty()) {
                        cachedData = out;
                        cachedAtMs = System.currentTimeMillis();
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            final GuideData res = (cachedData != null && out.matches.isEmpty() && out.leagues.isEmpty()) ? cachedData : out;
            final List<Callback> pending;
            synchronized (LOCK) {
                pending = new ArrayList<>(waiters);
                waiters.clear();
                inFlight = false;
            }
            MAIN.post(() -> {
                for (Callback w : pending) {
                    try { w.onLoaded(res); } catch (Exception ignored) {}
                }
            });
        });
    }

    private static Match parseMatch(JSONObject o, String fallbackColor, String fallbackLeagueLogo, String fallbackSport) {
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
        m.homeScore = o.optString("home_score", "0");
        m.awayScore = o.optString("away_score", "0");
        m.status = o.optString("status", "pre");
        m.clock = o.optString("clock", "");
        m.dateBrt = o.optString("date_brt", "");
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
}
