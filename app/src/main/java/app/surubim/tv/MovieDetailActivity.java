package app.surubim.tv;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.regex.Pattern;

/**
 * Tela de detalhes do Filme (TMDb + OMDb): mostra backdrop, pôster, nota, ano,
 * duração, sinopse e elenco antes de iniciar a reprodução.
 */
public class MovieDetailActivity extends AppCompatActivity {
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");

    private String movieTitle = "Filme";
    private String movieUrl = "";
    private String movieLogo = "";
    private String movieGroup = "";

    private ImageView ivBackdrop, ivPoster;
    private ProgressBar pbPoster;
    private TextView tvMeta, tvOverview, tvCast;
    private Button btnPlay, btnRestart, btnFav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String t = getIntent().getStringExtra("title");
        if (t != null && !t.isEmpty()) movieTitle = t;
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieUrl == null || movieUrl.isEmpty()) { finish(); return; }
        TmdbClient.prefetchTitleLogoAsync(this, 1, movieTitle, movieGroup != null ? movieGroup : "");

        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setBackgroundColor(Color.parseColor("#080A0F"));

        // Backdrop full-bleed do TMDb com degradê cinematográfico
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0.32f);
        wrapper.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View fade = new View(this);
        fade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#55080A0F"), Color.parseColor("#CC080A0F"), Color.parseColor("#F5080A0F")}));
        wrapper.addView(fade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(44), dp(28), dp(44), dp(32));
        wrapper.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Botão Voltar no topo
        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_card);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setFocusable(true);
        btnBack.setOnClickListener(v -> finish());
        root.addView(btnBack, new LinearLayout.LayoutParams(dp(44), dp(40)));

        // Corpo centralizado: Pôster grande (esquerda) + Detalhes (direita)
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setBackgroundResource(R.drawable.bg_card);
        posterBox.setPadding(dp(3), dp(3), dp(3), dp(3));
        ivPoster = new ImageView(this);
        ivPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPoster.setBackgroundColor(Color.parseColor("#111622"));
        posterBox.addView(ivPoster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pbPoster = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        posterBox.addView(pbPoster, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(196), dp(290));
        plp.rightMargin = dp(32);
        body.addView(posterBox, plp);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = new TextView(this);
        String grpClean = cleanGroup(movieGroup);
        kicker.setText(grpClean.isEmpty() ? "FILME" : ("FILME  ·  " + grpClean.toUpperCase()));
        kicker.setTextColor(Color.parseColor("#D9A441"));
        kicker.setTextSize(11);
        kicker.setLetterSpacing(0.16f);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(kicker);

        TextView title = new TextView(this);
        title.setText(movieTitle);
        title.setTextColor(Color.WHITE);
        title.setTextSize(30);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(0, dp(6), 0, dp(8));
        info.addView(title);

        tvMeta = new TextView(this);
        tvMeta.setText("Buscando informações...");
        tvMeta.setTextColor(Color.parseColor("#A5AEC0"));
        tvMeta.setTextSize(14);
        info.addView(tvMeta);

        tvOverview = new TextView(this);
        tvOverview.setTextColor(Color.parseColor("#DCE2EE"));
        tvOverview.setTextSize(14);
        tvOverview.setLineSpacing(dp(3), 1f);
        tvOverview.setMaxLines(5);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setPadding(0, dp(14), 0, 0);
        tvOverview.setVisibility(View.GONE);
        info.addView(tvOverview);

        tvCast = new TextView(this);
        tvCast.setTextColor(Color.parseColor("#8A94A6"));
        tvCast.setTextSize(12);
        tvCast.setMaxLines(2);
        tvCast.setEllipsize(TextUtils.TruncateAt.END);
        tvCast.setPadding(0, dp(10), 0, 0);
        tvCast.setVisibility(View.GONE);
        info.addView(tvCast);

        // Botões de ação: Assistir + Favoritar
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(22), 0, 0);

        btnPlay = new Button(this);
        btnPlay.setText("Assistir filme");
        btnPlay.setAllCaps(false);
        btnPlay.setTextColor(Color.parseColor("#14110A"));
        btnPlay.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnPlay.setTextSize(14);
        btnPlay.setBackgroundResource(R.drawable.bg_btn);
        btnPlay.setPadding(dp(26), 0, dp(26), 0);
        btnPlay.setFocusable(true);
        btnPlay.setOnClickListener(v -> launchPlayer());
        actions.addView(btnPlay, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));

        btnFav = new Button(this);
        btnFav.setText("+ Favoritos");
        btnFav.setAllCaps(false);
        btnFav.setTextColor(Color.parseColor("#E6ECF8"));
        btnFav.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnFav.setTextSize(14);
        btnFav.setBackground(makeFavBtnBg());
        btnFav.setPadding(dp(22), 0, dp(22), 0);
        btnFav.setFocusable(true);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        flp.leftMargin = dp(12);
        actions.addView(btnFav, flp);

        info.addView(actions);
        body.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        setContentView(wrapper);
        btnPlay.requestFocus();

        // Carrega pôster, sinopse, nota, duração e elenco (TMDb + OMDb)
        TmdbClient.loadCardPoster(this, 1, movieTitle, movieGroup, movieLogo, ivPoster, pbPoster);
        TmdbClient.fetchDetails(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry == null) {
                tvMeta.setText("");
                return;
            }
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                ImageLoader.get(MovieDetailActivity.this).load(entry.backdrop, ivBackdrop);
            }
            StringBuilder meta = new StringBuilder();
            if (entry.year != null && !entry.year.isEmpty()) meta.append(entry.year);
            if (entry.rating != null && !entry.rating.isEmpty()) {
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append("★ ").append(entry.rating);
            }
            if (entry.runtime != null && !entry.runtime.isEmpty()) {
                if (meta.length() > 0) meta.append("  ·  ");
                meta.append(entry.runtime);
            }
            tvMeta.setText(meta.length() > 0 ? meta.toString() : "Disponível para assistir");
            if (entry.overview != null && !entry.overview.trim().isEmpty()) {
                tvOverview.setText(entry.overview.trim());
                tvOverview.setVisibility(View.VISIBLE);
            }
            if (entry.castText != null && !entry.castText.trim().isEmpty()) {
                tvCast.setText("Elenco: " + entry.castText.trim());
                tvCast.setVisibility(View.VISIBLE);
            }
        });

        refreshProgressAndFav();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshProgressAndFav();
    }

    private void refreshProgressAndFav() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            long saved = db.getProgress(movieUrl);
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean fav = db.isFavorite(tmp);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnPlay.setText(saved > 10000 ? ("Continuar (" + (saved / 60000) + " min)") : "Assistir filme");
                btnFav.setText(fav ? "✓ Nos Favoritos" : "+ Favoritos");
                btnFav.setTextColor(Color.parseColor(fav ? "#E6BE6A" : "#E6ECF8"));
            });
        });
    }

    private void toggleFav() {
        AppExecutors.io(() -> {
            CatalogDb.Item tmp = new CatalogDb.Item();
            tmp.type = 1; tmp.name = movieTitle; tmp.url = movieUrl; tmp.logo = movieLogo; tmp.grp = movieGroup;
            boolean nowFav = CatalogDb.get(this).toggleFavorite(tmp);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                btnFav.setText(nowFav ? "✓ Nos Favoritos" : "+ Favoritos");
                btnFav.setTextColor(Color.parseColor(nowFav ? "#E6BE6A" : "#E6ECF8"));
                Toast.makeText(this, nowFav ? "Salvo em Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void launchPlayer() {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", movieTitle);
        i.putExtra("url", movieUrl);
        i.putExtra("type", 1);
        i.putExtra("group", movieGroup);
        i.putExtra("logo", movieLogo);
        startActivity(i);
    }

    private static final Pattern CAT_PREFIX_RE = Pattern.compile("(?i)^(?:canais|canal|filmes|filme|s[eé]ries|s[eé]rie|tv|ao\\s+vivo)\\s*(?:[|\\-–—:•·/]+\\s*)+");

    private static String cleanGroup(String raw) {
        if (raw == null) return "";
        String c = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        String stripped = CAT_PREFIX_RE.matcher(c).replaceFirst("").trim();
        if (!stripped.isEmpty()) c = stripped;
        c = LEAD_DOTS.matcher(c).replaceFirst("").trim();
        return c.isEmpty() ? raw.trim() : c;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private StateListDrawable makeFavBtnBg() {
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(Color.parseColor("#242E44"));
        foc.setCornerRadius(dp(22));
        foc.setStroke(dp(1) + 1, Color.parseColor("#D9A441"));
        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#CC141B2B"));
        norm.setCornerRadius(dp(22));
        norm.setStroke(dp(1), Color.parseColor("#33415C"));
        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        return sld;
    }

}
