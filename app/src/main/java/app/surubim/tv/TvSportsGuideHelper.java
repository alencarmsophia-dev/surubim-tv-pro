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
import java.util.List;

/**
 * Cliente ultra-leve de /api/esportes para Fire TV (cache local de 3 minutos em RAM).
 * Só consulta a rede quando o usuário abre a Central de Jogos — zero peso na Home.
 */
public class TvSportsGuideHelper {

    public static class Match {
        public String league;
        public String home;
        public String away;
        public String homeScore;
        public String awayScore;
        public String status; // "live", "pre", "post"
        public String clock;
        public String dateBrt;
        public String timeBrt;
        public String venue;
        public List<String> channels = new ArrayList<>();

        public String channelsText() {
            if (channels.isEmpty()) return "Canais de Esportes";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < channels.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(channels.get(i));
            }
            return sb.toString();
        }
    }

    public static class League {
        public String id;
        public String name;
        public String shortName;
        public String color;
        public int liveCount;
        public int upcomingCount;
        public List<String> channels = new ArrayList<>();
        public List<Match> upcoming = new ArrayList<>();

        public String channelsText() {
            if (channels.isEmpty()) return "Canais de Esportes";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < channels.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(channels.get(i));
            }
            return sb.toString();
        }
    }

    public static class GuideData {
        public final List<Match> matches = new ArrayList<>();
        public final List<League> leagues = new ArrayList<>();
    }

    public interface Callback {
        void onLoaded(GuideData data);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static GuideData cachedData = null;
    private static long cachedAtMs = 0L;

    public static void fetchAsync(final Callback cb) {
        final long now = System.currentTimeMillis();
        if (cachedData != null && (now - cachedAtMs) < 180_000L) {
            MAIN.post(() -> cb.onLoaded(cachedData));
            return;
        }
        new Thread(() -> {
            GuideData out = new GuideData();
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/esportes").openConnection();
                c.setConnectTimeout(9000);
                c.setReadTimeout(9000);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject j = new JSONObject(sb.toString());
                    JSONArray arr = j.optJSONArray("matches");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            Match m = parseMatch(arr.optJSONObject(i));
                            if (m != null) out.matches.add(m);
                        }
                    }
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
                            lg.liveCount = lo.optInt("live_count", 0);
                            lg.upcomingCount = lo.optInt("upcoming_count", 0);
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
                                    Match m = parseMatch(up.optJSONObject(k));
                                    if (m != null) lg.upcoming.add(m);
                                }
                            }
                            out.leagues.add(lg);
                        }
                    }
                    cachedData = out;
                    cachedAtMs = System.currentTimeMillis();
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
            final GuideData res = (cachedData != null && out.matches.isEmpty() && out.leagues.isEmpty()) ? cachedData : out;
            MAIN.post(() -> cb.onLoaded(res));
        }).start();
    }

    private static Match parseMatch(JSONObject o) {
        if (o == null) return null;
        Match m = new Match();
        m.league = o.optString("league", "Esportes");
        m.home = o.optString("home", "");
        m.away = o.optString("away", "");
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
