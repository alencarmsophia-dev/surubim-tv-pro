package app.surubim.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Atualizador nativo do SURUBIM TV Pro direto via GitHub Releases (custo R$ 0 na Vercel/Supabase):
 * - Consulta https://api.github.com/repos/alencarmsophia-dev/surubim-tv-pro/releases/latest
 * - Compara build (runNumber + 100) com AppUpdater.installedVersionCode(act)
 * - Baixa e instala Surubim-TV-Pro.apk em 1 clique pelo próprio app
 */
public class ProUpdaterHelper {

    private static final String RELEASES_API = "https://api.github.com/repos/alencarmsophia-dev/surubim-tv-pro/releases/latest";
    private static final Pattern BUILD_NUM_RE = Pattern.compile("-b(\\d+)$");

    public static void checkAuto(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        SharedPreferences sp = ApiClient.prefs(act);
        long now = System.currentTimeMillis();
        // Checa no máximo a cada 10 minutos para facilitar testes rápidos sem gastar rede à toa
        if (now - sp.getLong("pro_upd_last", 0L) < 10L * 60L * 1000L) return;
        fetchLatest(act, false);
    }

    public static void checkManual(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        Toast.makeText(act, "Verificando atualizações do Surubim TV Pro...", Toast.LENGTH_SHORT).show();
        fetchLatest(act, true);
    }

    private static void fetchLatest(final Activity act, final boolean manual) {
        final SharedPreferences sp = ApiClient.prefs(act);
        final long now = System.currentTimeMillis();
        AppExecutors.io(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "SurubimTVPro");
                if (c.getResponseCode() != 200) {
                    if (manual) act.runOnUiThread(() -> Toast.makeText(act, "Não foi possível verificar agora.", Toast.LENGTH_SHORT).show());
                    return;
                }
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                String tag = j.optString("tag_name", "");
                String relName = j.optString("name", tag);
                long remoteCode = 0L;
                Matcher m = BUILD_NUM_RE.matcher(tag);
                if (m.find()) {
                    try { remoteCode = Long.parseLong(m.group(1)) + 100L; } catch (Exception ignored) {}
                }
                String apkUrl = "";
                JSONArray assets = j.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a == null) continue;
                        String n = a.optString("name", "");
                        String dl = a.optString("browser_download_url", "");
                        if (n.endsWith(".apk") && dl.startsWith("https://")) {
                            apkUrl = dl;
                            break;
                        }
                    }
                }
                if (remoteCode <= 0L || apkUrl.isEmpty()) {
                    if (manual) act.runOnUiThread(() -> Toast.makeText(act, "Nenhuma atualização publicada ainda.", Toast.LENGTH_SHORT).show());
                    return;
                }
                sp.edit().putLong("pro_upd_last", now).apply();
                long localCode = AppUpdater.installedVersionCode(act);
                boolean snoozed = !manual && sp.getLong("pro_upd_skip", 0L) == remoteCode && now < sp.getLong("pro_upd_until", 0L);

                final long fCode = remoteCode;
                final String fName = relName;
                final String fUrl = apkUrl;

                if (remoteCode > localCode && !snoozed) {
                    act.runOnUiThread(() -> showUpdateDialog(act, fCode, fName, fUrl));
                } else if (manual) {
                    act.runOnUiThread(() -> Toast.makeText(act, "Surubim TV Pro já está na última versão (" + fName + ").", Toast.LENGTH_LONG).show());
                }
            } catch (Exception e) {
                if (manual) act.runOnUiThread(() -> Toast.makeText(act, "Erro ao verificar atualização.", Toast.LENGTH_SHORT).show());
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        });
    }

    private static void showUpdateDialog(final Activity act, final long code, final String name, final String url) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        Runnable snooze = () -> ApiClient.prefs(act).edit()
                .putLong("pro_upd_skip", code)
                .putLong("pro_upd_until", System.currentTimeMillis() + 12L * 3600L * 1000L)
                .apply();
        new AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Atualização do Surubim TV Pro")
                .setMessage("Nova versão disponível (" + name + "). Deseja baixar e instalar agora direto pelo aplicativo?")
                .setPositiveButton("Baixar e instalar", (d, w) -> {
                    snooze.run();
                    AppUpdater.downloadAndInstall(act, url, name);
                })
                .setNegativeButton("Depois", (d, w) -> snooze.run())
                .show();
    }
}
