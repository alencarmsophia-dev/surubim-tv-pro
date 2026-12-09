package app.surubim.tv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

public class LoginActivity extends AppCompatActivity {
    private EditText etUser, etPass;
    private TextView btnEnter, btnNewQr;
    private TextView tvStatus, tvQrCode, tvQrHint;
    private ImageView ivQr;
    private ProgressBar progressBar;

    private String qrCode = "", qrSecret = "";
    private boolean pollingActive = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!pollingActive || qrCode.isEmpty() || qrSecret.isEmpty()) return;
            pollQrOnce();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SharedPreferences sp = ApiClient.prefs(this);
        String savedToken = sp.getString("token", "");
        if (!savedToken.isEmpty() && !getIntent().getBooleanExtra("force_login", false)) {
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#080A0F"));
        root.setPadding(dp(44), dp(30), dp(44), dp(30));

        // Coluna esquerda: Login rápido por QR Code (celular)
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        left.setBackgroundResource(R.drawable.bg_home_tile);
        left.setPadding(dp(28), dp(24), dp(28), dp(24));

        TextView kicker = new TextView(this);
        kicker.setText("ENTRAR COM O CELULAR");
        kicker.setTextColor(Color.parseColor("#D9A441"));
        kicker.setTextSize(11);
        kicker.setLetterSpacing(0.16f);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        left.addView(kicker);

        TextView qrSub = new TextView(this);
        qrSub.setText("Aponte a câmera ou acesse surubim-online.vercel.app/ativar.html");
        qrSub.setTextColor(Color.parseColor("#8A94A6"));
        qrSub.setTextSize(12);
        qrSub.setGravity(Gravity.CENTER);
        qrSub.setPadding(0, dp(6), 0, dp(14));
        left.addView(qrSub);

        LinearLayout qrFrame = new LinearLayout(this);
        qrFrame.setBackgroundColor(Color.WHITE);
        qrFrame.setPadding(dp(8), dp(8), dp(8), dp(8));
        qrFrame.setGravity(Gravity.CENTER);
        ivQr = new ImageView(this);
        ivQr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrFrame.addView(ivQr, new LinearLayout.LayoutParams(dp(168), dp(168)));
        left.addView(qrFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tvQrCode = new TextView(this);
        tvQrCode.setText("------");
        tvQrCode.setTextColor(Color.parseColor("#D9A441"));
        tvQrCode.setTextSize(26);
        tvQrCode.setLetterSpacing(0.18f);
        tvQrCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvQrCode.setPadding(0, dp(14), 0, dp(4));
        left.addView(tvQrCode);

        tvQrHint = new TextView(this);
        tvQrHint.setText("Gerando código...");
        tvQrHint.setTextColor(Color.parseColor("#7D879A"));
        tvQrHint.setTextSize(12);
        tvQrHint.setGravity(Gravity.CENTER);
        left.addView(tvQrHint);

        btnNewQr = new TextView(this);
        btnNewQr.setText("Novo código");
        btnNewQr.setGravity(Gravity.CENTER);
        btnNewQr.setTextColor(Color.parseColor("#DCE2EE"));
        btnNewQr.setTextSize(12.5f);
        btnNewQr.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnNewQr.setBackgroundResource(R.drawable.bg_card);
        btnNewQr.setPadding(dp(20), 0, dp(20), 0);
        btnNewQr.setFocusable(true);
        btnNewQr.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnNewQr.setDefaultFocusHighlightEnabled(false);
        btnNewQr.setOnClickListener(v -> startQrSession());
        LinearLayout.LayoutParams qblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        qblp.topMargin = dp(10);
        left.addView(btnNewQr, qblp);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(360), ViewGroup.LayoutParams.WRAP_CONTENT);
        leftLp.rightMargin = dp(28);
        root.addView(left, leftLp);

        // Coluna direita: Login manual com controle remoto
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_home_tile);
        card.setPadding(dp(32), dp(26), dp(32), dp(26));
        root.addView(card, new LinearLayout.LayoutParams(dp(390), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView accTitle = new TextView(this);
        accTitle.setText("Ou entre manualmente");
        accTitle.setTextColor(Color.WHITE);
        accTitle.setTextSize(19);
        accTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        card.addView(accTitle);

        card.addView(makeLabel("USUÁRIO"));
        etUser = makeInput("Digite seu usuário", false);
        etUser.setText(sp.getString("username", ""));
        card.addView(etUser);

        card.addView(makeLabel("SENHA"));
        etPass = makeInput("Digite sua senha", true);
        card.addView(etPass);

        btnEnter = new TextView(this);
        btnEnter.setText("Entrar");
        btnEnter.setGravity(Gravity.CENTER);
        btnEnter.setTextColor(Color.parseColor("#14110A"));
        btnEnter.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnEnter.setTextSize(15f);
        btnEnter.setBackgroundResource(R.drawable.bg_btn);
        btnEnter.setFocusable(true);
        btnEnter.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnEnter.setDefaultFocusHighlightEnabled(false);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        btnLp.topMargin = dp(20);
        card.addView(btnEnter, btnLp);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.topMargin = dp(12);
        card.addView(progressBar, pbLp);

        tvStatus = new TextView(this);
        tvStatus.setTextColor(Color.parseColor("#8A94A6"));
        tvStatus.setTextSize(13);
        tvStatus.setPadding(0, dp(10), 0, 0);
        card.addView(tvStatus);

        setContentView(root);
        btnEnter.setOnClickListener(v -> doLogin());
        startQrSession();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!qrCode.isEmpty() && !qrSecret.isEmpty() && !pollingActive) {
            pollingActive = true;
            handler.postDelayed(pollTask, 4000);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        pollingActive = false;
        handler.removeCallbacks(pollTask);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pollingActive = false;
        handler.removeCallbacksAndMessages(null);
    }

    private void startQrSession() {
        pollingActive = false;
        handler.removeCallbacks(pollTask);
        qrCode = "";
        qrSecret = "";
        tvQrCode.setText("------");
        tvQrHint.setText("Gerando código...");
        ivQr.setImageBitmap(null);

        new Thread(() -> {
            ApiClient.ApiResult res = ApiClient.qrCreate(this);
            if (res.code != 200 || res.json == null) {
                runOnUiThread(() -> tvQrHint.setText("Sem conexão para gerar QR Code."));
                return;
            }
            String code = res.json.optString("code", "");
            String secret = res.json.optString("secret", "");
            String url = res.json.optString("url", "");
            if (code.length() != 6 || secret.isEmpty() || url.isEmpty()) return;
            Bitmap bmp = QrCode.renderBitmap(url, dp(180));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                qrCode = code;
                qrSecret = secret;
                if (bmp != null) ivQr.setImageBitmap(bmp);
                tvQrCode.setText(code.substring(0, 3) + " " + code.substring(3));
                tvQrHint.setText("Aguardando confirmação no celular (5 min)...");
                pollingActive = true;
                handler.postDelayed(pollTask, 4000);
            });
        }).start();
    }

    private void pollQrOnce() {
        final String c = qrCode, s = qrSecret;
        new Thread(() -> {
            ApiClient.ApiResult res = ApiClient.qrPoll(this, c, s);
            runOnUiThread(() -> {
                if (!pollingActive || isFinishing() || isDestroyed()) return;
                if (res.code == 403) {
                    pollingActive = false;
                    tvQrHint.setText(res.error != null ? res.error : "Limite de aparelhos atingido.");
                    return;
                }
                if (res.code == 200 && res.json != null) {
                    String st = res.json.optString("status", "pending");
                    if ("expired".equals(st)) {
                        pollingActive = false;
                        tvQrHint.setText("Código expirado. Selecione Novo código.");
                        return;
                    }
                    if ("approved".equals(st)) {
                        pollingActive = false;
                        finishLoginWithJson(res.json, "");
                        return;
                    }
                }
                handler.postDelayed(pollTask, 4000);
            });
        }).start();
    }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#7D879A"));
        tv.setTextSize(11);
        tv.setLetterSpacing(0.12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(14), 0, dp(6));
        return tv;
    }

    private EditText makeInput(String hint, boolean password) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#545D70"));
        et.setTextColor(Color.WHITE);
        et.setTextSize(15);
        et.setSingleLine(true);
        et.setPadding(dp(14), dp(11), dp(14), dp(11));
        et.setBackgroundResource(R.drawable.bg_card);
        et.setInputType(password
                ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        return et;
    }

    private void doLogin() {
        final String u = etUser.getText().toString().trim().toLowerCase();
        final String p = etPass.getText().toString();
        if (u.isEmpty() || p.isEmpty()) {
            tvStatus.setTextColor(Color.parseColor("#E06C6C"));
            tvStatus.setText("Informe usuário e senha.");
            return;
        }
        setBusy(true, "Conectando...");
        new Thread(() -> {
            ApiClient.ApiResult res = ApiClient.login(this, u, p);
            if (res.code != 200 || res.json == null) {
                runOnUiThread(() -> {
                    setBusy(false, res.error != null ? res.error : "Usuário ou senha inválidos.");
                    tvStatus.setTextColor(Color.parseColor("#E06C6C"));
                });
                return;
            }
            runOnUiThread(() -> finishLoginWithJson(res.json, u));
        }).start();
    }

    private void finishLoginWithJson(JSONObject json, String fallbackUser) {
        try {
            String token = json.getString("token");
            int version = json.optInt("version", 1);
            String pkgName = json.optString("name", "Surubim");
            JSONObject uObj = json.optJSONObject("user");
            String uname = (uObj != null && !uObj.optString("username", "").isEmpty()) ? uObj.optString("username", "") : fallbackUser;
            String userNote = uObj != null ? uObj.optString("note", "") : "";
            String expAt = uObj != null ? uObj.optString("expires_at", "") : "";
            org.json.JSONArray tmdbArr = json.optJSONArray("tmdb_keys");
            String tmdbJson = tmdbArr != null ? tmdbArr.toString() : "";
            org.json.JSONArray omdbArr = json.optJSONArray("omdb_keys");
            String omdbJson = omdbArr != null ? omdbArr.toString() : "";

            CatalogDb.get(this).clearItemsOnly();
            ApiClient.prefs(this).edit()
                    .putString("token", token)
                    .putString("username", uname)
                    .putString("pkg_name", pkgName)
                    .putString("user_note", "null".equals(userNote) ? "" : userNote)
                    .putString("expires_at", "null".equals(expAt) ? "" : expAt)
                    .putString("tmdb_keys", tmdbJson)
                    .putString("omdb_keys", omdbJson)
                    .putInt("version", version)
                    .putBoolean("loaded_0", false)
                    .putBoolean("loaded_1", false)
                    .putBoolean("loaded_2", false)
                    .remove("dual_profiles_json")
                    .remove("active_profile_id")
                    .remove("prof_snap_p1")
                    .remove("prof_snap_p2")
                    .remove("prof_live_p1")
                    .remove("prof_live_p2")
                    .apply();

            pollingActive = false;
            handler.removeCallbacksAndMessages(null);
            startActivity(new Intent(this, HomeActivity.class));
            finish();
        } catch (Exception e) {
            setBusy(false, "Não foi possível entrar: " + e.getMessage());
            tvStatus.setTextColor(Color.parseColor("#E06C6C"));
        }
    }

    private void setBusy(boolean busy, String msg) {
        btnEnter.setEnabled(!busy);
        etUser.setEnabled(!busy);
        etPass.setEnabled(!busy);
        progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        tvStatus.setTextColor(Color.parseColor("#8A94A6"));
        tvStatus.setText(msg);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
