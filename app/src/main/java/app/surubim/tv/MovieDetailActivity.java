package app.surubim.tv;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Tela de Detalhes de Filme — SURUBIM TV Pro (Etapa 3, estilo cinema full-bleed):
 * - Backdrop HD em tela cheia com degradê obsidian lateral
 * - Logo oficial PNG sem fundo + metadados + sinopse limpa
 * - Botões empilhados à esquerda: Assistir/Continuar, Minha Lista e Limpar progresso
 */
public class MovieDetailActivity extends AppCompatActivity {

    private String movieTitle = "";
    private String movieUrl = "";
    private String movieLogo = "";
    private String movieGroup = "";

    private ImageView ivBackdrop;
    private ImageView ivTitleLogo;
    private TextView tvTitle;
    private TextView tvMeta;
    private TextView tvOverview;
    private TextView tvCast;
    private TextView btnPlay;
    private TextView btnFav;
    private TextView btnClearProg;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String t = getIntent().getStringExtra("title");
        movieTitle = t != null ? CatalogDb.stripYear2000(t) : "Filme";
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieUrl == null) movieUrl = "";
        if (movieLogo == null) movieLogo = "";
        if (movieGroup == null) movieGroup = "";

        TmdbClient.prefetchTitleLogoAsync(this, 1, movieTitle, movieGroup);
        buildUi();
        loadDetails();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshButtons();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#05070C"));

        // Backdrop full-bleed
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0.92f);
        root.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Degradê lateral obsidian (funde o texto à esquerda com a cena à direita)
        int sw = getResources().getDisplayMetrics().widthPixels;
        View leftScrim = new View(this);
        leftScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#F005070C"),
                        Color.parseColor("#B805070C"),
                        Color.parseColor("#4405070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        root.addView(leftScrim, new FrameLayout.LayoutParams(
                Math.round(sw * 0.72f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        View botScrim = new View(this);
        botScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{ Color.parseColor("#D805070C"), Color.parseColor("#0005070C") }
        ));
        root.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(180), Gravity.BOTTOM));

        // Coluna editorial esquerda
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setPadding(dp(58), dp(36), dp(32), dp(36));
        col.setClipChildren(false);
        col.setClipToPadding(false);

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        col.addView(ivTitleLogo, new LinearLayout.LayoutParams(dp(380), dp(92)));

        tvTitle = new TextView(this);
        tvTitle.setText(movieTitle);
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(34f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(12f, 0f, 3f, Color.parseColor("#CC000000"));
        col.addView(tvTitle, new LinearLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT));

        tvMeta = new TextView(this);
        tvMeta.setText("Filme" + (!movieGroup.isEmpty() ? ("  ·  " + movieGroup) : ""));
        tvMeta.setTextColor(Color.parseColor("#E8BC66"));
        tvMeta.setTextSize(13.5f);
        tvMeta.setLetterSpacing(0.04f);
        tvMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvMeta.setPadding(0, dp(12), 0, dp(12));
        col.addView(tvMeta);

        tvOverview = new TextView(this);
        tvOverview.setText("");
        tvOverview.setTextColor(Color.parseColor("#DCE3F0"));
        tvOverview.setTextSize(14f);
        tvOverview.setMaxLines(4);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setLineSpacing(dp(3), 1f);
        col.addView(tvOverview, new LinearLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT));

        tvCast = new TextView(this);
        tvCast.setTextColor(Color.parseColor("#94A3B8"));
        tvCast.setTextSize(12f);
        tvCast.setMaxLines(1);
        tvCast.setEllipsize(TextUtils.TruncateAt.END);
        tvCast.setPadding(0, dp(8), 0, dp(22));
        tvCast.setVisibility(View.GONE);
        col.addView(tvCast, new LinearLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botões empilhados à esquerda (estilo Arcane)
        btnPlay = makeStackBtn("▶  ASSISTIR", true);
        btnPlay.setOnClickListener(v -> launchPlayer());
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(dp(236), dp(46));
        b1Lp.topMargin = dp(8);
        col.addView(btnPlay, b1Lp);

        btnFav = makeStackBtn("+  MINHA LISTA", false);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(dp(236), dp(44));
        b2Lp.topMargin = dp(10);
        col.addView(btnFav, b2Lp);

        btnClearProg = makeStackBtn("✕  LIMPAR PROGRESSO", false);
        btnClearProg.setVisibility(View.GONE);
        btnClearProg.setOnClickListener(v -> {
            CatalogDb.get(this).clearProgress(movieUrl);
            CloudSyncHelper.pushAsync(this);
            Toast.makeText(this, "Progresso limpo.", Toast.LENGTH_SHORT).show();
            refreshButtons();
            btnPlay.requestFocus();
        });
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(dp(236), dp(44));
        b3Lp.topMargin = dp(10);
        col.addView(btnClearProg, b3Lp);

        root.addView(col, new FrameLayout.LayoutParams(
                Math.round(sw * 0.56f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        setContentView(root);
        btnPlay.requestFocus();
    }

    private void loadDetails() {
        ivBackdrop.setAlpha(0f);
        TmdbClient.fetchDetails(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed() || entry == null) return;
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                ProCinemaHomeHelper.loadHdBackdropStatic(this, entry.backdrop, ivBackdrop, true, null);
            }
            StringBuilder meta = new StringBuilder("Filme");
            if (!movieGroup.isEmpty()) meta.append("  ·  ").append(movieGroup);
            if (entry.year != null && !entry.year.isEmpty()) meta.append("  ·  ").append(entry.year);
            if (entry.runtime != null && !entry.runtime.isEmpty()) meta.append("  ·  ").append(entry.runtime);
            if (entry.rating != null && !entry.rating.isEmpty()) meta.append("  ·  ★ ").append(entry.rating);
            tvMeta.setText(meta.toString());
            if (entry.overview != null && !entry.overview.isEmpty()) tvOverview.setText(entry.overview);
            if (entry.castText != null && !entry.castText.isEmpty()) {
                tvCast.setText("Elenco: " + entry.castText);
                tvCast.setVisibility(View.VISIBLE);
            }
        });
        TmdbClient.fetchTitleLogoAsync(this, 1, movieTitle, movieGroup, bmp -> {
            if (isFinishing() || isDestroyed()) return;
            if (bmp != null && !bmp.isRecycled()) {
                ivTitleLogo.setImageBitmap(bmp);
                ivTitleLogo.setVisibility(View.VISIBLE);
                tvTitle.setVisibility(View.GONE);
            }
        });
    }

    private void refreshButtons() {
        CatalogDb db = CatalogDb.get(this);
        long saved = db.getProgress(movieUrl);
        if (saved > 15000L) {
            btnPlay.setText("▶  CONTINUAR  " + fmtTime(saved));
            btnClearProg.setVisibility(View.VISIBLE);
        } else {
            btnPlay.setText("▶  ASSISTIR");
            btnClearProg.setVisibility(View.GONE);
        }
        CatalogDb.Item tmp = buildItem();
        boolean fav = db.isFavorite(tmp);
        btnFav.setText(fav ? "★  NA MINHA LISTA" : "+  MINHA LISTA");
    }

    private CatalogDb.Item buildItem() {
        CatalogDb.Item tmp = new CatalogDb.Item();
        tmp.type = 1;
        tmp.name = movieTitle;
        tmp.url = movieUrl;
        tmp.logo = movieLogo;
        tmp.grp = movieGroup;
        return tmp;
    }

    private void toggleFav() {
        boolean nowFav = CatalogDb.get(this).toggleFavorite(buildItem());
        CloudSyncHelper.pushAsync(this);
        btnFav.setText(nowFav ? "★  NA MINHA LISTA" : "+  MINHA LISTA");
        Toast.makeText(this, nowFav ? "Adicionado à Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
    }

    private void launchPlayer() {
        if (movieUrl.isEmpty()) {
            Toast.makeText(this, "Link indisponível.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", movieTitle);
        i.putExtra("url", movieUrl);
        i.putExtra("type", 1);
        i.putExtra("group", movieGroup);
        i.putExtra("logo", movieLogo);
        startActivity(i);
    }

    private TextView makeStackBtn(String text, final boolean primary) {
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tv.setPadding(dp(22), 0, dp(22), 0);
        tv.setTextSize(13f);
        tv.setLetterSpacing(0.06f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        final android.view.animation.DecelerateInterpolator interp = new android.view.animation.DecelerateInterpolator(1.8f);
        final Runnable paint = () -> {
            boolean f = tv.hasFocus();
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(11));
            if (primary) {
                gd.setColor(Color.parseColor(f ? "#FFFFFF" : "#D9E2EC"));
                tv.setTextColor(Color.parseColor("#05070C"));
            } else {
                gd.setColor(Color.parseColor(f ? "#38FFFFFF" : "#18FFFFFF"));
                gd.setStroke(dp(1), Color.parseColor(f ? "#D8FFFFFF" : "#2AFFFFFF"));
                tv.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#CBD5E1"));
            }
            tv.setBackground(gd);
        };
        paint.run();
        tv.setOnFocusChangeListener((v, has) -> {
            paint.run();
            tv.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(200L).setInterpolator(interp).start();
            if (Build.VERSION.SDK_INT >= 21) tv.setZ(has ? 8f : 1f);
        });
        return tv;
    }

    private String fmtTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0) return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(java.util.Locale.US, "%02d:%02d", m, s);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
