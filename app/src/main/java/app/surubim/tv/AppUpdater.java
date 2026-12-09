package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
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
 * e abre o instalador nativo do Android/Fire TV com interface 100% Cinema (zero AlertDialog genérico).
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

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }

    private static TextView makeCinemaPill(Activity act, String label, boolean primary) {
        final TextView tv = new TextView(act);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(act, 22), 0, dp(act, 22), 0);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", primary ? Typeface.BOLD : Typeface.NORMAL));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable focusedBg = new GradientDrawable();
        focusedBg.setCornerRadius(dp(act, 10));
        focusedBg.setColor(Color.parseColor("#FFFFFF"));

        final GradientDrawable idleBg = new GradientDrawable();
        idleBg.setCornerRadius(dp(act, 10));
        if (primary) {
            idleBg.setColor(Color.parseColor("#E6EDF7"));
        } else {
            idleBg.setColor(Color.parseColor("#18FFFFFF"));
            idleBg.setStroke(dp(act, 1), Color.parseColor("#33FFFFFF"));
        }

        final DecelerateInterpolator interp = new DecelerateInterpolator(2f);
        tv.setBackground(idleBg);
        tv.setTextColor(Color.parseColor(primary ? "#05070C" : "#E2E8F0"));
        tv.setOnFocusChangeListener((v, has) -> {
            tv.setBackground(has ? focusedBg : idleBg);
            tv.setTextColor(Color.parseColor(has ? "#05070C" : (primary ? "#05070C" : "#E2E8F0")));
            tv.animate().cancel();
            tv.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f)
                    .setDuration(140L).setInterpolator(interp).start();
        });
        return tv;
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
                        ProCinemaDialog.showConfirm(
                                act,
                                "ATUALIZAÇÃO",
                                "Atualização disponível",
                                "Nova versão " + name + " (build " + remote + ") disponível.\nDeseja baixar e instalar agora?",
                                "Baixar e instalar",
                                () -> downloadAndInstall(act, url, name),
                                "Depois",
                                null
                        );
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

    private static final AtomicBoolean DOWNLOAD_IN_PROGRESS = new AtomicBoolean(false);

    public static void downloadAndInstall(final Activity act, final String apkUrl, final String versionName) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (!DOWNLOAD_IN_PROGRESS.compareAndSet(false, true)) {
            Toast.makeText(act, "Download da atualização já está em andamento.", Toast.LENGTH_SHORT).show();
            return;
        }

        final AtomicBoolean cancelled = new AtomicBoolean(false);

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCancelable(false);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#C405070C")));
        }

        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#C405070C"));

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(act, 36), dp(act, 30), dp(act, 36), dp(act, 28));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#F50B101C"));
        cardBg.setCornerRadius(dp(act, 20));
        cardBg.setStroke(dp(act, 1), Color.parseColor("#30FFFFFF"));
        card.setBackground(cardBg);

        TextView eb = new TextView(act);
        eb.setText("ATUALIZAÇÃO DO SISTEMA");
        eb.setTextColor(Color.parseColor("#E8BC66"));
        eb.setTextSize(11f);
        eb.setLetterSpacing(0.22f);
        eb.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(eb);

        TextView tvTitle = new TextView(act);
        tvTitle.setText("Atualizando Surubim TV" + (versionName != null && !versionName.isEmpty() ? " (" + versionName + ")" : ""));
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(21f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(0, dp(act, 8), 0, dp(act, 10));
        card.addView(tvTitle);

        final TextView tvMsg = new TextView(act);
        tvMsg.setText("Conectando ao servidor...");
        tvMsg.setTextColor(Color.parseColor("#CBD5E1"));
        tvMsg.setTextSize(14f);
        card.addView(tvMsg);

        final ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setMax(100);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 8));
        lp.topMargin = dp(act, 18);
        lp.bottomMargin = dp(act, 24);
        card.addView(pb, lp);

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);

        final TextView btnCancel = makeCinemaPill(act, "Cancelar", false);
        btnCancel.setOnClickListener(v -> cancelled.set(true));
        btnRow.addView(btnCancel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 42)));
        card.addView(btnRow);

        root.addView(card, new FrameLayout.LayoutParams(dp(act, 480), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dlg.setContentView(root);
        if (act.isFinishing() || act.isDestroyed()) {
            DOWNLOAD_IN_PROGRESS.set(false);
            return;
        }
        dlg.show();
        btnCancel.post(btnCancel::requestFocus);

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                File dir = new File(act.getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, "Surubim-TV.apk");
                if (outFile.exists()) outFile.delete();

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

                act.runOnUiThread(() -> {
                    if (dlg.isShowing()) dlg.dismiss();
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        launchInstaller(act, outFile);
                    }
                });
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : "Falha no download";
                act.runOnUiThread(() -> {
                    if (dlg.isShowing()) dlg.dismiss();
                    Toast.makeText(act, "Erro ao baixar atualização: " + msg, Toast.LENGTH_LONG).show();
                });
            } finally {
                if (conn != null) conn.disconnect();
                DOWNLOAD_IN_PROGRESS.set(false);
            }
        }).start();
    }

    private static void launchInstaller(final Activity act, final File apkFile) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                if (!act.getPackageManager().canRequestPackageInstalls()) {
                    ProCinemaDialog.showConfirm(
                            act,
                            "PERMISSÃO NECESSÁRIA",
                            "Permitir instalação",
                            "Ative a permissão 'Instalar apps desconhecidos' para o Surubim TV e depois volte aqui para concluir a instalação.",
                            "Abrir permissão",
                            () -> {
                                try {
                                    Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:" + act.getPackageName()));
                                    act.startActivity(perm);
                                } catch (Exception ex) {
                                    Toast.makeText(act, "Ative em Configurações > Meu Fire TV > Opções para desenvolvedores > Instalar apps desconhecidos.", Toast.LENGTH_LONG).show();
                                }
                                showRetryInstallDialog(act, apkFile);
                            },
                            "Instalar agora",
                            () -> startApkIntent(act, apkFile)
                    );
                    return;
                }
            } catch (Exception ignored) {}
        }
        startApkIntent(act, apkFile);
    }

    private static void showRetryInstallDialog(final Activity act, final File apkFile) {
        if (act.isFinishing() || act.isDestroyed()) return;
        ProCinemaDialog.showConfirm(
                act,
                "ATUALIZAÇÃO PRONTA",
                "Concluir instalação",
                "Assim que ativar a permissão, selecione 'Instalar agora' para concluir a atualização.",
                "Instalar agora",
                () -> startApkIntent(act, apkFile),
                "Cancelar",
                null
        );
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
}
