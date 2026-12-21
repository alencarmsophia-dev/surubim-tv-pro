package app.surubim.tv;

import android.content.Context;
import android.content.Intent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.lang.ref.WeakReference;
import android.app.Activity;
import android.content.SharedPreferences;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Atualizador nativo do SURUBIM TV Pro direto via repositorio publico surubim-downloads (custo R$ 0):
 * - Consulta https://api.github.com/repos/alencarmsophia-dev/surubim-downloads/releases/tags/tv-pro-latest
 * - Extrai o build (runNumber + 100) do titulo "Surubim TV Pro vX.Y.Z (build N)" ou da tag "-bN"
 * - Baixa e instala Surubim-TV-Pro.apk em 1 clique pelo proprio app (mesmo com o codigo-fonte privado)
 */
public class ProUpdaterHelper {

    private static final String RELEASES_API_PROD = "https://api.github.com/repos/alencarmsophia-dev/surubim-downloads/releases/tags/tv-pro-latest";
    private static final String RELEASES_HTML_PROD = "https://github.com/alencarmsophia-dev/surubim-downloads/releases/tag/tv-pro-latest";
    private static final String FALLBACK_APK_PROD = "https://github.com/alencarmsophia-dev/surubim-downloads/releases/download/tv-pro-latest/Surubim-TV-Pro.apk";
    private static final String RELEASES_API_BETA = "https://api.github.com/repos/alencarmsophia-dev/surubim-downloads/releases/tags/tv-pro-beta";
    private static final String RELEASES_HTML_BETA = "https://github.com/alencarmsophia-dev/surubim-downloads/releases/tag/tv-pro-beta";
    private static final String FALLBACK_APK_BETA = "https://github.com/alencarmsophia-dev/surubim-downloads/releases/download/tv-pro-beta/Surubim-TV-Beta.apk";
    private static final Pattern HTML_TITLE_RE = Pattern.compile("<title>([^<]+)</title>", Pattern.CASE_INSENSITIVE);
    private static final int MAX_JSON_BYTES = 512 * 1024;

    private static boolean isTrustedApkUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            String path = uri.getPath();
            if (scheme == null || !"https".equalsIgnoreCase(scheme)) return false;
            if (host == null || path == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            boolean trustedHost = "github.com".equals(h)
                    || "objects.githubusercontent.com".equals(h)
                    || "release-assets.githubusercontent.com".equals(h);
            return trustedHost && path.toLowerCase(Locale.ROOT).endsWith(".apk");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void runOnUiSafe(final Activity act, final Runnable action) {
        if (act == null || act.isFinishing() || act.isDestroyed() || action == null) return;
        act.runOnUiThread(() -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            action.run();
        });
    }

    static boolean isBetaApp(Context ctx) {
        try {
            return ctx != null && ctx.getPackageName() != null && ctx.getPackageName().endsWith(".beta");
        } catch (Throwable ignored) {
            return false;
        }
    }
    private static final Pattern NAME_BUILD_RE = Pattern.compile("build\\s+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_BUILD_RE = Pattern.compile("-b(\\d+)$");
    private static final AtomicBoolean CHECKING = new AtomicBoolean(false);

    public static void checkAuto(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        SharedPreferences sp = ApiClient.prefs(act);
        long now = System.currentTimeMillis();
        if (now - sp.getLong("pro_upd_last", 0L) < 10L * 60L * 1000L) return;
        fetchLatest(act, false);
    }

    public static void checkManual(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        Toast.makeText(act, isBetaApp(act) ? "Verificando atualizações do Surubim Beta..." : "Verificando atualizações do Surubim TV Pro...", Toast.LENGTH_SHORT).show();
        fetchLatest(act, true);
    }

    private static String fetchTitleFromReleasePage(String htmlUrl) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(htmlUrl).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android TV) SurubimTVPro");
            if (c.getResponseCode() != 200) return "";
            StringBuilder sb = new StringBuilder(20480);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[4096];
                int n;
                while ((n = br.read(buf)) > 0 && sb.length() < 49152) {
                    sb.append(buf, 0, n);
                    if (sb.indexOf("</title>") >= 0 || sb.indexOf("</TITLE>") >= 0) break;
                }
            }
            Matcher m = HTML_TITLE_RE.matcher(sb.toString());
            if (m.find()) {
                String t = m.group(1).trim();
                int dot = t.indexOf("·");
                if (dot > 0) t = t.substring(0, dot).trim();
                if (t.startsWith("Release ")) t = t.substring(8).trim();
                return t;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
        return "";
    }

    private static void fetchLatest(final Activity act, final boolean manual) {
        if (!CHECKING.compareAndSet(false, true)) {
            if (manual) Toast.makeText(act, "Já estamos verificando atualizações…", Toast.LENGTH_SHORT).show();
            return;
        }
        final Context appCtx = act.getApplicationContext();
        final long localCode = AppUpdater.installedVersionCode(act);
        final WeakReference<Activity> actRef = new WeakReference<>(act);
        final SharedPreferences sp = ApiClient.prefs(appCtx);
        final long now = System.currentTimeMillis();
        final boolean beta = isBetaApp(appCtx);
        final String apiUrl = beta ? RELEASES_API_BETA : RELEASES_API_PROD;
        final String htmlUrl = beta ? RELEASES_HTML_BETA : RELEASES_HTML_PROD;
        final String fallbackUrl = beta ? FALLBACK_APK_BETA : FALLBACK_APK_PROD;
        AppExecutors.io(() -> {
            HttpURLConnection c = null;
            int lastHttp = 0;
            try {
                String tag = "";
                String relName = "";
                String body = "";
                String apkUrl = "";
                long remoteCode = 0L;

                // 1a tentativa: pagina HTML publica do GitHub (sem limite de 60 req/h por IP em CGNAT!)
                String htmlTitle = fetchTitleFromReleasePage(htmlUrl);
                if (!htmlTitle.isEmpty()) {
                    long htmlCode = extractBuildCode(htmlTitle, "", "");
                    if (htmlCode > 0L) {
                        relName = htmlTitle;
                        remoteCode = htmlCode;
                        apkUrl = fallbackUrl;
                    }
                }

                // 2a tentativa (fallback): API JSON oficial do GitHub
                if (remoteCode <= 0L) {
                    c = (HttpURLConnection) new URL(apiUrl).openConnection();
                    c.setConnectTimeout(12000);
                    c.setReadTimeout(14000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "SurubimTVPro");
                    lastHttp = c.getResponseCode();
                    if (lastHttp != 200) {
                        if (lastHttp == 403 || lastHttp == 429 || (lastHttp >= 500 && lastHttp < 600)) {
                            sp.edit().putLong("pro_upd_last", now).apply();
                        }
                        final int codeShow = lastHttp;
                        Activity a = actRef.get();
                        if (manual && a != null) runOnUiSafe(a, () -> Toast.makeText(a, "Não foi possível verificar agora (HTTP " + codeShow + ").", Toast.LENGTH_SHORT).show());
                        return;
                    }
                    StringBuilder sb = new StringBuilder(16384);
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        char[] buf = new char[4096];
                        int n;
                        int total = 0;
                        while ((n = br.read(buf)) > 0) {
                            total += n;
                            if (total > MAX_JSON_BYTES) {
                                throw new java.io.IOException("Resposta JSON acima do limite");
                            }
                            sb.append(buf, 0, n);
                        }
                    }
                    JSONObject j = new JSONObject(sb.toString());
                    tag = j.optString("tag_name", "");
                    relName = j.optString("name", tag);
                    body = j.optString("body", "");
                    remoteCode = extractBuildCode(relName, tag, body);

                    JSONArray assets = j.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String n = a.optString("name", "");
                            String dl = a.optString("browser_download_url", "");
                            if (n.toLowerCase(Locale.ROOT).endsWith(".apk") && isTrustedApkUrl(dl)) {
                                apkUrl = dl;
                                break;
                            }
                        }
                    }
                    if (apkUrl.isEmpty()) apkUrl = fallbackUrl;
                }

                if (remoteCode <= 0L) {
                    Activity a0 = actRef.get();
                    if (manual && a0 != null) runOnUiSafe(a0, () -> Toast.makeText(a0, "Nenhuma atualização publicada ainda.", Toast.LENGTH_SHORT).show());
                    return;
                }
                sp.edit().putLong("pro_upd_last", now).apply();
                boolean snoozed = !manual && sp.getLong("pro_upd_skip", 0L) == remoteCode && now < sp.getLong("pro_upd_until", 0L);

                final long fCode = remoteCode;
                final String fName = relName;
                final String fUrl = apkUrl;
                final String fNotes = summarizeReleaseBody(body);

                Activity a = actRef.get();
                if (remoteCode > localCode && !snoozed && a != null) {
                    runOnUiSafe(a, () -> showUpdateDialog(a, fCode, fName, fUrl, fNotes));
                } else if (manual && a != null) {
                    final String appNm = beta ? "Surubim TV Pro Beta" : "Surubim TV Pro";
                    runOnUiSafe(a, () -> Toast.makeText(a, appNm + " já está na última versão (" + fName + ").", Toast.LENGTH_LONG).show());
                }
            } catch (Exception e) {
                android.util.Log.w("ProUpdater", "fetchLatest error", e);
                Activity a = actRef.get();
                if (manual && a != null) runOnUiSafe(a, () -> Toast.makeText(a, "Erro ao verificar atualização.", Toast.LENGTH_SHORT).show());
            } finally {
                CHECKING.set(false);
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        });
    }

    private static long extractBuildCode(String relName, String tag, String body) {
        if (relName != null) {
            Matcher m = NAME_BUILD_RE.matcher(relName);
            if (m.find()) {
                try { return Long.parseLong(m.group(1)) + 100L; } catch (Exception ignored) {}
            }
        }
        if (tag != null) {
            Matcher m = TAG_BUILD_RE.matcher(tag);
            if (m.find()) {
                try { return Long.parseLong(m.group(1)) + 100L; } catch (Exception ignored) {}
            }
        }
        if (body != null) {
            Matcher m = NAME_BUILD_RE.matcher(body);
            if (m.find()) {
                try { return Long.parseLong(m.group(1)) + 100L; } catch (Exception ignored) {}
            }
        }
        return 0L;
    }

    private static final String PREF_SEEN_WHATS_NEW = "pro_seen_whats_new_ver";

    private static final String[][] CURRENT_WHATS_NEW = new String[][] {
        { "DETALHES", "Nova tela de filmes e séries com layout redesenhado, episódios em formato horizontal e leitura limpa da sinopse" },
        { "NAVEGAÇÃO", "Melhorias de fluidez no controle remoto, ajustes visuais na tela inicial e troca de perfis mais suave" },
        { "PLAYER E ESPORTES", "Troca rápida de canais mesmo em carregamento lento, botão de próximo episódio e ajustes na Central de Esportes" },
        { "ESTABILIDADE", "Otimizações gerais de memória para TVs mais simples, correções de falhas e atualização direta pelas Configurações" }
    };

    public static boolean maybeShowWhatsNew(final Activity act) {
        if (!SurubimTvApp.isActivityInForeground(act)) return false;
        SharedPreferences sp = ApiClient.prefs(act);
        String curVer = AppUpdater.installedVersionName(act);
        if (curVer == null || curVer.trim().isEmpty()) return false;
        String seen = sp.getString(PREF_SEEN_WHATS_NEW, "");
        if (curVer.equals(seen)) return false;
        sp.edit().putString(PREF_SEEN_WHATS_NEW, curVer).apply();
        showWhatsNewNow(act);
        return true;
    }

    public static void showWhatsNewNow(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        String curVer = AppUpdater.installedVersionName(act);
        String badge = "NOVIDADES · v" + (curVer != null && !curVer.isEmpty() ? curVer : "1.11.24");
        String appTitle = isBetaApp(act) ? "Surubim TV Pro Beta" : "Surubim TV Pro";
        ProCinemaDialog.showWhatsNew(act, badge, "O que há de novo no " + appTitle, CURRENT_WHATS_NEW, null);
    }

    private static String summarizeReleaseBody(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        String[] lines = body.replace("\r", "").split("\n");
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (String raw : lines) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            s = s.replaceFirst("^[-*•]+\\s*", "").trim();
            if (s.length() < 4) continue;
            if (s.length() > 95) s = s.substring(0, 92) + "...";
            if (count > 0) out.append("\n");
            out.append("• ").append(s);
            count++;
            if (count >= 4) break;
        }
        return out.toString();
    }

    public static void showReadyUpdateInSettings(final Activity act, final long code, final String name, final String url, final String notes) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final String safeUrl = isTrustedApkUrl(url) ? url : (isBetaApp(act) ? FALLBACK_APK_BETA : FALLBACK_APK_PROD);
        final String appTitle = isBetaApp(act) ? "Surubim TV Pro Beta" : "Surubim TV Pro";
        String msg = "A versão " + name + " já foi verificada e está pronta para baixar e instalar sem perder seus dados.";
        if (notes != null && !notes.isEmpty()) {
            msg = msg + "\n\nNovidades:\n" + notes;
        }
        ProCinemaDialog.showConfirm(
                act,
                "ATUALIZAÇÃO PRONTA",
                "Instalar " + appTitle,
                msg,
                "Confirmar e baixar",
                () -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (code > 0L) {
                        ApiClient.prefs(act).edit()
                                .putLong("pro_upd_skip", code)
                                .putLong("pro_upd_until", System.currentTimeMillis() + 12L * 3600L * 1000L)
                                .apply();
                    }
                    if (isTrustedApkUrl(safeUrl)) {
                        AppUpdater.downloadAndInstall(act, safeUrl, name);
                    }
                },
                "Agora não",
                null
        );
    }

    private static void showUpdateDialog(final Activity act, final long code, final String name, final String url, final String notes) {
        if (!SurubimTvApp.isActivityInForeground(act)) return;
        Runnable snooze = () -> ApiClient.prefs(act).edit()
                .putLong("pro_upd_skip", code)
                .putLong("pro_upd_until", System.currentTimeMillis() + 12L * 3600L * 1000L)
                .apply();
        final String safeUrl = isTrustedApkUrl(url) ? url : (isBetaApp(act) ? FALLBACK_APK_BETA : FALLBACK_APK_PROD);

        // Se já estiver em Configurações, confirma e baixa direto lá dentro
        if (act instanceof SettingsActivity) {
            showReadyUpdateInSettings(act, code, name, safeUrl, notes);
            return;
        }

        String msg = "A versão " + name + " está disponível. Toque em atualizar para abrir a central de atualização pronta para instalar.";
        if (notes != null && !notes.isEmpty()) {
            msg = msg + "\n\nNovidades:\n" + notes;
        }
        String appTitle = isBetaApp(act) ? "Surubim TV Pro Beta" : "Surubim TV Pro";
        ProCinemaDialog.showConfirm(
                act,
                "ATUALIZAÇÃO DISPONÍVEL",
                "Nova versão do " + appTitle,
                msg,
                "Ir para atualização",
                () -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    snooze.run();
                    Intent i = new Intent(act, SettingsActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    i.putExtra("open_section_system", true);
                    i.putExtra("auto_update_ready", true);
                    i.putExtra("upd_code", code);
                    i.putExtra("upd_name", name != null ? name : "");
                    i.putExtra("upd_url", safeUrl);
                    i.putExtra("upd_notes", notes != null ? notes : "");
                    act.startActivity(i);
                    act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                },
                "Depois",
                snooze
        );
    }
}
