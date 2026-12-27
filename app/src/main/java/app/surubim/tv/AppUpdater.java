package app.surubim.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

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
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Instalador próprio do Surubim TV: baixa o APK diretamente em cache privado
 * e abre o instalador nativo do Android/Fire TV sem depender do navegador Silk.
 */
public class AppUpdater {

    public static long installedVersionCode(Activity act) {
        try {
            PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    public static String installedVersionName(Activity act) {
        try {
            PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "?";
        } catch (Exception e) {
            return "?";
        }
    }

    public static void checkManual(final Activity act) {
        Toast.makeText(act, "Verificando atualizações...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/tv-version.json?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() != 200) {
                    act.runOnUiThread(() -> Toast.makeText(act, "Não foi possível verificar agora.", Toast.LENGTH_LONG).show());
                    return;
                }
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                final long remote = j.optLong("versionCode", 0);
                final String name = j.optString("name", "");
                final String url = j.optString("url", ApiClient.SITE + "/Surubim-TV.apk");
                final long local = installedVersionCode(act);
                act.runOnUiThread(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (remote > local && url.startsWith("https://")) {
                        new AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Atualização disponível")
                                .setMessage("Nova versão " + name + " (build " + remote + ") disponível.\nDeseja baixar e instalar agora?")
                                .setPositiveButton("Baixar e instalar", (d, w) -> downloadAndInstall(act, url, name))
                                .setNegativeButton("Depois", null)
                                .show();
                    } else {
                        Toast.makeText(act, "Surubim TV já está na última versão (" + installedVersionName(act) + " · build " + local + ").", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                act.runOnUiThread(() -> Toast.makeText(act, "Sem conexão para verificar atualização.", Toast.LENGTH_LONG).show());
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    public static void downloadAndInstall(final Activity act, final String apkUrl, final String versionName) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        // Libera bitmaps em RAM antes de baixar/instalar para evitar pico de memoria (watchdog) em TVs TCL
        AppExecutors.trimAllMemoryCaches();

        final AtomicBoolean cancelled = new AtomicBoolean(false);
        float density = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * density);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, Math.round(14 * density), pad, Math.round(10 * density));

        final TextView tvMsg = new TextView(act);
        tvMsg.setText("Conectando ao servidor...");
        tvMsg.setTextColor(Color.WHITE);
        tvMsg.setTextSize(14);
        box.addView(tvMsg);

        final ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setMax(100);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(14 * density);
        box.addView(pb, lp);

        final AlertDialog dlg = new AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Atualizando Surubim TV" + (versionName != null && !versionName.isEmpty() ? " (" + versionName + ")" : ""))
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("Cancelar", (d, w) -> cancelled.set(true))
                .create();
        dlg.show();

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                File dir = new File(act.getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, "Surubim-TV.apk");
                if (outFile.exists()) outFile.delete();

                // Garante espaco livre minimo (45 MB) na memoria interna da TV antes de baixar + descompactar o APK
                long minSpace = 45L * 1024L * 1024L;
                if (act.getCacheDir().getUsableSpace() < minSpace) {
                    clearImageDiskCachesForUpdate(act);
                }
                if (act.getCacheDir().getUsableSpace() < 35L * 1024L * 1024L) {
                    throw new Exception("Espaço insuficiente na TV. Libere pelo menos 50 MB nas configurações e tente novamente.");
                }

                String curUrl = apkUrl + (apkUrl.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis();
                for (int hops = 0; hops < 5; hops++) {
                    conn = (HttpURLConnection) new URL(curUrl).openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    int code = conn.getResponseCode();
                    if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (loc == null || loc.isEmpty()) throw new Exception("Redirecionamento inválido");
                        curUrl = new URL(new URL(curUrl), loc).toString();
                        continue;
                    }
                    if (code != 200) throw new Exception("HTTP " + code);
                    break;
                }

                final long total = conn.getContentLengthLong();
                long downloaded = 0;
                long lastUi = 0;
                byte[] buf = new byte[16384];

                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(outFile)) {
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        if (cancelled.get()) {
                            outFile.delete();
                            act.runOnUiThread(() -> {
                                if (dlg.isShowing()) dlg.dismiss();
                                Toast.makeText(act, "Atualização cancelada.", Toast.LENGTH_SHORT).show();
                            });
                            return;
                        }
                        fos.write(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUi >= 150) {
                            lastUi = now;
                            final long dNow = downloaded;
                            act.runOnUiThread(() -> {
                                if (total > 0) {
                                    int pct = (int) Math.min(100, (dNow * 100L) / total);
                                    pb.setIndeterminate(false);
                                    pb.setProgress(pct);
                                    tvMsg.setText(String.format(Locale.US, "Baixando... %d%% (%.1f / %.1f MB)",
                                            pct, dNow / (1024f * 1024f), total / (1024f * 1024f)));
                                } else {
                                    tvMsg.setText(String.format(Locale.US, "Baixando... %.1f MB", dNow / (1024f * 1024f)));
                                }
                            });
                        }
                    }
                    fos.flush();
                }

                // Valida cabeçalho ZIP/APK ("PK") e tamanho mínimo para nunca tentar instalar erro HTML
                if (outFile.length() < 100_000) {
                    outFile.delete();
                    throw new Exception("Arquivo APK incompleto ou inválido.");
                }
                byte[] magic = new byte[2];
                try (FileInputStream fis = new FileInputStream(outFile)) {
                    if (fis.read(magic) != 2 || magic[0] != 'P' || magic[1] != 'K') {
                        outFile.delete();
                        throw new Exception("O arquivo baixado não é um APK válido.");
                    }
                }

                // Libera RAM novamente antes de abrir o instalador nativo (dex2oat consome memoria extra na TV)
                AppExecutors.trimAllMemoryCaches();
                act.runOnUiThread(() -> {
                    if (dlg.isShowing()) {
                        try { dlg.dismiss(); } catch (Throwable ignored) {}
                    }
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        launchInstaller(act, outFile);
                    }
                });
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : "Falha no download";
                act.runOnUiThread(() -> {
                    if (dlg.isShowing()) {
                        try { dlg.dismiss(); } catch (Throwable ignored) {}
                    }
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        Toast.makeText(act, "Erro ao baixar atualização: " + msg, Toast.LENGTH_LONG).show();
                    }
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static void launchInstaller(final Activity act, final File apkFile) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                if (!act.getPackageManager().canRequestPackageInstalls()) {
                    new AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Permitir instalação")
                            .setMessage("Ative a permissão 'Instalar apps desconhecidos' para o Surubim TV e depois volte aqui e selecione 'Instalar agora'.")
                            .setPositiveButton("Abrir permissão", (d, w) -> {
                                try {
                                    Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:" + act.getPackageName()));
                                    act.startActivity(perm);
                                } catch (Exception ex) {
                                    Toast.makeText(act, "Ative em Configurações > Meu Fire TV > Opções para desenvolvedores > Instalar apps desconhecidos.", Toast.LENGTH_LONG).show();
                                }
                                showRetryInstallDialog(act, apkFile);
                            })
                            .setNeutralButton("Instalar agora", (d, w) -> startApkIntent(act, apkFile))
                            .setNegativeButton("Cancelar", null)
                            .show();
                    return;
                }
            } catch (Exception ignored) {}
        }
        startApkIntent(act, apkFile);
    }

    private static void showRetryInstallDialog(final Activity act, final File apkFile) {
        if (act.isFinishing() || act.isDestroyed()) return;
        new AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Atualização pronta")
                .setMessage("Assim que ativar a permissão, selecione 'Instalar agora' para concluir a atualização.")
                .setPositiveButton("Instalar agora", (d, w) -> startApkIntent(act, apkFile))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static void startApkIntent(Activity act, File apkFile) {
        try {
            Uri uri;
            if (Build.VERSION.SDK_INT >= 24) {
                uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apkFile);
            } else {
                apkFile.setReadable(true, false);
                uri = Uri.fromFile(apkFile);
            }
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(act, "Não foi possível abrir o instalador: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void clearImageDiskCachesForUpdate(Activity act) {
        String[] dirs = new String[]{"posters", "card_pro", "hd_pro", "tmdb_logos"};
        for (String name : dirs) {
            try {
                File d = new File(act.getCacheDir(), name);
                File[] files = d.listFiles();
                if (files != null) {
                    for (File f : files) {
                        try { f.delete(); } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {}
        }
    }
}
