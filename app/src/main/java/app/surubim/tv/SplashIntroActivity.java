package app.surubim.tv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Abertura Cinematografica Oficial do 1o Acesso (antes mesmo do login):
 * - Se ja estiver logado: encaminha direto para a HomeActivity (que faz a vinheta + pre-carregamento completo da Home).
 * - Se for o primeiro acesso sem login: exibe a vinheta oficial com transformacao do S em 64 feixes + som marcante
 *   e entra suavemente na tela de Ativar TV / Login mantendo a cauda do audio continua.
 */
public class SplashIntroActivity extends AppCompatActivity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TvSurubimIntroView introView;
    private boolean finished = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        QrBitmapHelper.init(this);

        SharedPreferences sp = ApiClient.prefs(this);
        String savedToken = sp.getString("token", "");
        if (savedToken != null && !savedToken.isEmpty()) {
            startActivity(new Intent(this, HomeActivity.class));
            overridePendingTransition(0, 0);
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#05070C"));

        introView = new TvSurubimIntroView(this);
        root.addView(introView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // Marca completa -> retracao -> S centralizado + arco (~1.8s) -> transformacao 64 feixes + som marcante -> LoginActivity
        handler.postDelayed(() -> {
            if (finished || isFinishing() || isDestroyed()) return;
            introView.triggerFinale(() -> {
                if (finished || isFinishing() || isDestroyed()) return;
                finished = true;
                introView.stopIntro();
                HomeActivity.markIntroShown();
                Intent i = new Intent(SplashIntroActivity.this, LoginActivity.class);
                startActivity(i);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                finish();
            });
        }, 4300L);
    }

    @Override
    public void onBackPressed() {
        // Ignora Back durante a vinheta curta de abertura
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (introView != null) introView.stopIntro();
        super.onDestroy();
    }
}
