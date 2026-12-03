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
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Carrega /epg.json sob demanda (1x por sessao) para exibir "Agora: <programa>" nos canais Ao Vivo.
 */
public final class TvEpgHelper {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean loaded = false;
    private static volatile boolean loading = false;
    private static volatile Map<String, JSONArray> channels = null;

    private TvEpgHelper() {}

    public static void ensureLoaded(final Runnable onReady) {
        if (loaded) return;
        if (loading) return;
        loading = true;
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/epg.json").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject root = new JSONObject(sb.toString());
                    JSONObject chs = root.optJSONObject("channels");
                    if (chs != null && chs.length() > 0) {
                        Map<String, JSONArray> map = new HashMap<>();
                        Iterator<String> it = chs.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            JSONArray arr = chs.optJSONArray(k);
                            if (arr != null && arr.length() > 0) map.put(k, arr);
                        }
                        if (!map.isEmpty()) {
                            channels = map;
                            if (onReady != null) MAIN.post(onReady);
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.disconnect();
                loaded = true;
                loading = false;
            }
        }).start();
    }

    private static String normKey(String raw) {
        if (raw == null) return "";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\b(4k|uhd|fhd|hd|sd|h265|hevc|brasil|br|alt|backup|bkp|op\\s*\\d+)\\b", " ")
                .replaceAll("[^a-z0-9+]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return s;
    }

    public static String getNow(String channelName) {
        Map<String, JSONArray> map = channels;
        if (map == null || map.isEmpty() || channelName == null) return "";
        String k = normKey(channelName);
        if (k.isEmpty() || k.matches("^(24h|24\\s*h|24\\s*horas)\\b.*")) return "";
        JSONArray list = map.get(k);
        if (list == null) {
            if (k.contains("sport tv")) list = map.get(k.replace("sport tv", "sportv"));
            else if (k.contains("caze tv") || k.contains("cazetv")) list = map.get("cazetv");
            else if (k.equals("tv globo") || k.startsWith("globo ")) list = map.get("globo");
            else if (k.startsWith("premiere")) list = map.get("premiere");
        }
        if (list == null) return "";
        long now = System.currentTimeMillis() / 1000L;
        for (int i = 0; i < list.length(); i++) {
            JSONArray p = list.optJSONArray(i);
            if (p == null || p.length() < 3) continue;
            long st = p.optLong(0, 0L);
            long en = p.optLong(1, 0L);
            if (now >= st && now < en) {
                String title = p.optString(2, "").trim();
                if (!title.isEmpty()) return "Agora: " + title;
            }
        }
        return "";
    }
}
