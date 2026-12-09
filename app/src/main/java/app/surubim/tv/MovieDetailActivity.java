package app.surubim.tv;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

/**
 * Tela de Detalhes de Filme — SURUBIM TV Pro (v1.2.3):
 * - Carregamento suave paciente (~3s) aguardando backdrop HD 1280x720 + metadados TMDB + logo PNG
 * - Pílulas de metadados limpas (Ano, Duração, Nota, Categoria) + elenco + sinopse confortável
 * - Botões cinema originais (branco luminoso + vidro obsidian fosco) sem nada genérico
 */
public class MovieDetailActivity extends AppCompatActivity {

    private String movieTitle = "";
    private String movieUrl = "";
    private String movieLogo = "";
    private String movieGroup = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator smoothInterp = new DecelerateInterpolator(1.8f);

    private FrameLayout loaderOverlay;
    private boolean revealed = false;

    private ImageView ivBackdrop;
    private ImageView ivTitleLogo;
    private TextView tvTitle;
    private LinearLayout metaPillsRow;
    private TextView tvOverview;
    private TextView tvCast;
    private TextView btnPlay;
    private TextView btnFav;
    private TextView btnClearProg;
    private LinearLayout sagaSection;
    private TextView tvSagaHdr;
    private LinearLayout sagaRow;
    private LinearLayout similarSection;
    private LinearLayout similarRow;
    private ScrollView detailScrollRef;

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

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#05070C"));

        // Backdrop HD 1280x720 full-bleed
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0f);
        root.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int sw = getResources().getDisplayMetrics().widthPixels;
        View leftScrim = new View(this);
        leftScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#EE05070C"),
                        Color.parseColor("#B005070C"),
                        Color.parseColor("#3805070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        root.addView(leftScrim, new FrameLayout.LayoutParams(
                Math.round(sw * 0.72f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        View botScrim = new View(this);
        botScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{ Color.parseColor("#E005070C"), Color.parseColor("#0005070C") }
        ));
        root.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190), Gravity.BOTTOM));

        // Coluna editorial esquerda
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setPadding(dp(60), dp(36), dp(32), dp(36));
        col.setClipChildren(false);
        col.setClipToPadding(false);

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        col.addView(ivTitleLogo, new LinearLayout.LayoutParams(dp(390), dp(96)));

        tvTitle = new TextView(this);
        tvTitle.setText(movieTitle);
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(34f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(12f, 0f, 3f, Color.parseColor("#CC000000"));
        col.addView(tvTitle, new LinearLayout.LayoutParams(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT));

        metaPillsRow = new LinearLayout(this);
        metaPillsRow.setOrientation(LinearLayout.HORIZONTAL);
        metaPillsRow.setGravity(Gravity.CENTER_VERTICAL);
        metaPillsRow.setPadding(0, dp(14), 0, dp(14));
        col.addView(metaPillsRow);
        renderMetaPills(null);

        tvOverview = new TextView(this);
        tvOverview.setText("");
        tvOverview.setTextColor(Color.parseColor("#DCE3F0"));
        tvOverview.setTextSize(14.5f);
        tvOverview.setMaxLines(4);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setFocusable(true);
        tvOverview.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tvOverview.setDefaultFocusHighlightEnabled(false);
        tvOverview.setOnFocusChangeListener((v, has) -> tvOverview.setTextColor(Color.parseColor(has ? "#FFFFFF" : "#DCE3F0")));
        tvOverview.setOnClickListener(v -> {
            String full = tvOverview.getText() != null ? tvOverview.getText().toString() : "";
            if (!full.isEmpty()) ProCinemaDialog.showInfo(this, "SINOPSE COMPLETA", movieTitle, full);
        });
        col.addView(tvOverview, new LinearLayout.LayoutParams(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT));

        tvCast = new TextView(this);
        tvCast.setTextColor(Color.parseColor("#94A3B8"));
        tvCast.setTextSize(12.5f);
        tvCast.setMaxLines(2);
        tvCast.setEllipsize(TextUtils.TruncateAt.END);
        tvCast.setPadding(0, dp(10), 0, dp(24));
        tvCast.setVisibility(View.GONE);
        col.addView(tvCast, new LinearLayout.LayoutParams(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT));

        btnPlay = makeStackBtn("▶  Assistir", true);
        btnPlay.setOnClickListener(v -> launchPlayer());
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(dp(256), dp(46));
        b1Lp.topMargin = dp(8);
        col.addView(btnPlay, b1Lp);

        btnFav = makeStackBtn("+  Minha Lista", false);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(dp(256), dp(44));
        b2Lp.topMargin = dp(10);
        col.addView(btnFav, b2Lp);

        btnClearProg = makeStackBtn("✕  Limpar progresso", false);
        btnClearProg.setVisibility(View.GONE);
        btnClearProg.setOnClickListener(v -> {
            final String targetUrl = movieUrl;
            AppExecutors.io(() -> {
                CatalogDb.get(this).clearProgress(targetUrl);
                CloudSyncHelper.pushAsync(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "Progresso limpo.", Toast.LENGTH_SHORT).show();
                    refreshButtons();
                    btnPlay.requestFocus();
                });
            });
        });
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(dp(256), dp(44));
        b3Lp.topMargin = dp(10);
        col.addView(btnClearProg, b3Lp);

        // Ordem da Saga / Coleções Automáticas (exibida acima de Semelhantes quando >= 2 filmes da saga existem no catálogo)
        sagaSection = new LinearLayout(this);
        sagaSection.setOrientation(LinearLayout.VERTICAL);
        sagaSection.setPadding(0, dp(34), 0, dp(8));
        sagaSection.setVisibility(View.GONE);
        sagaSection.setClipChildren(false);
        sagaSection.setClipToPadding(false);

        TextView sagaEyebrow = new TextView(this);
        sagaEyebrow.setText("ORDEM DA SAGA");
        sagaEyebrow.setTextColor(Color.parseColor("#E5B85C"));
        sagaEyebrow.setTextSize(11f);
        sagaEyebrow.setLetterSpacing(0.16f);
        sagaEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        sagaEyebrow.setPadding(dp(2), 0, 0, dp(2));
        sagaSection.addView(sagaEyebrow);

        tvSagaHdr = new TextView(this);
        tvSagaHdr.setText("Coleção Completa");
        tvSagaHdr.setTextColor(Color.parseColor("#F8FAFC"));
        tvSagaHdr.setTextSize(17f);
        tvSagaHdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSagaHdr.setPadding(dp(2), 0, 0, dp(12));
        sagaSection.addView(tvSagaHdr);

        HorizontalScrollView sagaScroll = new HorizontalScrollView(this);
        sagaScroll.setFocusable(false);
        sagaScroll.setHorizontalScrollBarEnabled(false);
        sagaScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sagaScroll.setClipChildren(false);
        sagaScroll.setClipToPadding(false);
        sagaRow = new LinearLayout(this);
        sagaRow.setOrientation(LinearLayout.HORIZONTAL);
        sagaRow.setClipChildren(false);
        sagaRow.setClipToPadding(false);
        sagaRow.setPadding(dp(2), dp(8), dp(40), dp(12));
        sagaScroll.addView(sagaRow);
        sagaSection.addView(sagaScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sagaSection, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        similarSection = new LinearLayout(this);
        similarSection.setOrientation(LinearLayout.VERTICAL);
        similarSection.setPadding(0, dp(36), 0, dp(16));
        similarSection.setVisibility(View.GONE);
        similarSection.setClipChildren(false);
        similarSection.setClipToPadding(false);

        TextView simHdr = new TextView(this);
        simHdr.setText("Você também pode gostar");
        simHdr.setTextColor(Color.parseColor("#F1F5F9"));
        simHdr.setTextSize(16f);
        simHdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        simHdr.setPadding(dp(2), 0, 0, dp(12));
        similarSection.addView(simHdr);

        HorizontalScrollView simScroll = new HorizontalScrollView(this);
        simScroll.setFocusable(false);
        simScroll.setHorizontalScrollBarEnabled(false);
        simScroll.setClipChildren(false);
        simScroll.setClipToPadding(false);
        similarRow = new LinearLayout(this);
        similarRow.setOrientation(LinearLayout.HORIZONTAL);
        similarRow.setClipChildren(false);
        similarRow.setClipToPadding(false);
        similarRow.setPadding(dp(2), dp(8), dp(40), dp(12));
        simScroll.addView(similarRow);
        similarSection.addView(simScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(similarSection, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView detailScroll = new ScrollView(this);
        detailScroll.setFocusable(false);
        detailScrollRef = detailScroll;
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.setClipChildren(false);
        detailScroll.setClipToPadding(false);
        detailScroll.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(detailScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Overlay de carregamento paciente (~3s) para entrada cinematográfica já 100% pronta
        loaderOverlay = buildPatientOverlay("Carregando filme...");
        root.addView(loaderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private FrameLayout buildPatientOverlay(String text) {
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(Color.parseColor("#05070C"));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_brand_s_gold);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(54), dp(54));
        llp.bottomMargin = dp(18);
        box.addView(logo, llp);

        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            pb.setIndeterminateTintList(ColorStateList.valueOf(Color.parseColor("#F1F5F9")));
        }
        box.addView(pb, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView lbl = new TextView(this);
        lbl.setText("Aguarde...");
        lbl.setGravity(Gravity.CENTER);
        lbl.setSingleLine(true);
        lbl.setTextColor(Color.parseColor("#94A3B8"));
        lbl.setTextSize(13.5f);
        lbl.setLetterSpacing(0.08f);
        lbl.setPadding(0, dp(14), 0, 0);
        box.addView(lbl, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));

        ov.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return ov;
    }

    private void revealSmooth() {
        if (revealed || isFinishing() || isDestroyed()) return;
        revealed = true;
        if (loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            loaderOverlay.animate().alpha(0f).setDuration(360L).setInterpolator(smoothInterp).withEndAction(() -> {
                loaderOverlay.setVisibility(View.GONE);
                if (btnPlay != null) btnPlay.requestFocus();
            }).start();
        }
    }

    private void renderMetaPills(CatalogDb.TmdbEntry entry) {
        metaPillsRow.removeAllViews();
        addMetaPill("Filme", false);
        if (entry != null && entry.year != null && !entry.year.isEmpty()) addMetaPill(entry.year, false);
        if (entry != null && entry.runtime != null && !entry.runtime.isEmpty()) addMetaPill(entry.runtime, false);
        if (entry != null && entry.rating != null && !entry.rating.isEmpty()) addMetaPill("★ " + entry.rating, true);
        if (!movieGroup.isEmpty()) addMetaPill(movieGroup, false);
    }

    private void addMetaPill(String text, boolean highlight) {
        TextView p = new TextView(this);
        p.setText(text);
        p.setTextColor(Color.parseColor(highlight ? "#F8FAFC" : "#CBD5E1"));
        p.setTextSize(12f);
        p.setTypeface(Typeface.create("sans-serif-medium", highlight ? Typeface.BOLD : Typeface.NORMAL));
        p.setPadding(dp(11), dp(4), dp(11), dp(4));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(99));
        g.setColor(Color.parseColor(highlight ? "#2CFFFFFF" : "#16FFFFFF"));
        g.setStroke(dp(1), Color.parseColor(highlight ? "#55FFFFFF" : "#22FFFFFF"));
        p.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (metaPillsRow.getChildCount() > 0) lp.leftMargin = dp(8);
        metaPillsRow.addView(p, lp);
    }

    private void loadDetails() {
        // Trava paciente máxima de 3,0 segundos para nunca travar em redes lentas
        handler.postDelayed(this::revealSmooth, 1800L);

        loadMovieSagaAsync();
        loadSimilarMoviesAsync();
        TmdbClient.fetchDetails(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                renderMetaPills(entry);
                if (entry.overview != null && !entry.overview.isEmpty()) tvOverview.setText(entry.overview);
                if (entry.castText != null && !entry.castText.isEmpty()) {
                    tvCast.setText("Elenco: " + entry.castText);
                    tvCast.setVisibility(View.VISIBLE);
                }
                String artUrl = (entry.backdrop != null && !entry.backdrop.isEmpty()) ? entry.backdrop
                        : ((entry.poster != null && !entry.poster.isEmpty()) ? entry.poster : movieLogo);
                if (artUrl != null && !artUrl.isEmpty()) {
                    ProCinemaHomeHelper.loadHdBackdropStatic(this, artUrl, ivBackdrop, false, () ->
                            handler.postDelayed(this::revealSmooth, 60L));
                    return;
                }
            }
            if (movieLogo != null && !movieLogo.isEmpty()) {
                ProCinemaHomeHelper.loadHdBackdropStatic(this, movieLogo, ivBackdrop, false, () ->
                        handler.postDelayed(this::revealSmooth, 60L));
                return;
            }
            handler.postDelayed(this::revealSmooth, 80L);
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
        final android.content.Context appCtx = getApplicationContext();
        final String u = movieUrl;
        final CatalogDb.Item tmp = buildItem();
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(appCtx);
            final long saved = db.getProgress(u);
            final boolean fav = db.isFavorite(tmp);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved > 15000L) {
                    btnPlay.setText("▶  Continuar  " + fmtTime(saved));
                    btnClearProg.setVisibility(View.VISIBLE);
                } else {
                    btnPlay.setText("▶  Assistir");
                    btnClearProg.setVisibility(View.GONE);
                }
                btnFav.setText(fav ? "★  Na Minha Lista" : "+  Minha Lista");
            });
        });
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
        final CatalogDb.Item favItem = buildItem();
        AppExecutors.io(() -> {
            final boolean nowFav = CatalogDb.get(this).toggleFavorite(favItem);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnFav.setText(nowFav ? "★  Na Minha Lista" : "+  Minha Lista");
                Toast.makeText(this, nowFav ? "Adicionado à Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        });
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
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private TextView makeStackBtn(String text, final boolean primary) {
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tv.setPadding(dp(22), 0, dp(22), 0);
        tv.setTextSize(primary ? 14f : 13.5f);
        tv.setLetterSpacing(0.03f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        final Runnable paint = () -> {
            boolean f = tv.hasFocus();
            GradientDrawable gd;
            if (primary && f) {
                gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{ Color.parseColor("#F6D98E"), Color.parseColor("#D9A441") });
                gd.setCornerRadius(dp(24));
                tv.setTextColor(Color.parseColor("#05070C"));
            } else {
                gd = new GradientDrawable();
                gd.setCornerRadius(dp(24));
                if (primary) {
                    gd.setColor(Color.parseColor("#1FE5B85C"));
                    gd.setStroke(dp(1), Color.parseColor("#80E5B85C"));
                    tv.setTextColor(Color.parseColor("#FDF8EC"));
                } else {
                    gd.setColor(Color.parseColor(f ? "#24FFFFFF" : "#10FFFFFF"));
                    gd.setStroke(dp(1), Color.parseColor(f ? "#E5B85C" : "#22FFFFFF"));
                    tv.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#CBD5E1"));
                }
            }
            tv.setBackground(gd);
        };
        paint.run();
        tv.setOnFocusChangeListener((v, has) -> {
            paint.run();
            tv.animate().cancel();
            tv.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(190L).setInterpolator(smoothInterp).start();
            if (Build.VERSION.SDK_INT >= 21) tv.setZ(has ? 10f : 1f);
        });
        return tv;
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private static String normSagaKey(String s) {
        if (s == null) return "";
        String clean = CatalogDb.stripYear2000(s);
        String n = java.text.Normalizer.normalize(clean, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return n;
    }

    private void loadMovieSagaAsync() {
        TmdbClient.fetchMovieCollectionAsync(this, movieTitle, movieGroup, res -> {
            if (isFinishing() || isDestroyed() || res == null || res.parts == null || res.parts.size() < 2) return;
            AppExecutors.io(() -> {
                CatalogDb db = CatalogDb.get(this);
                boolean kids = ProfileManager.isKidsMode(this);
                boolean hideAdult = !kids && AdultContentFilter.isEnabled(this);
                final List<CatalogDb.Item> matchedItems = new ArrayList<>();
                final List<TmdbClient.CollectionPart> matchedParts = new ArrayList<>();
                final java.util.LinkedHashSet<String> usedUrls = new java.util.LinkedHashSet<>();

                for (TmdbClient.CollectionPart part : res.parts) {
                    CatalogDb.Item best = null;
                    String pNorm = normSagaKey(part.title);
                    String oNorm = normSagaKey(part.originalTitle);
                    String[] queries = (!part.originalTitle.isEmpty() && !part.originalTitle.equalsIgnoreCase(part.title))
                            ? new String[]{ part.title, part.originalTitle }
                            : new String[]{ part.title };
                    for (String q : queries) {
                        if (q == null || q.trim().length() < 2) continue;
                        List<CatalogDb.Item> hits = db.searchByType(1, q.trim(), 12);
                        if (hits == null) continue;
                        for (CatalogDb.Item cand : hits) {
                            if (cand == null || cand.url == null || usedUrls.contains(cand.url)) continue;
                            if (kids && !KidsContentFilter.isAllowed(cand)) continue;
                            if (hideAdult && AdultContentFilter.isAdultItem(cand)) continue;
                            String cNorm = normSagaKey(cand.name);
                            if (cNorm.equals(pNorm) || (!oNorm.isEmpty() && cNorm.equals(oNorm))
                                    || (pNorm.length() >= 5 && (cNorm.startsWith(pNorm + " ") || cNorm.contains(pNorm)))) {
                                best = cand;
                                break;
                            }
                        }
                        if (best != null) break;
                    }
                    if (best != null) {
                        usedUrls.add(best.url);
                        matchedItems.add(best);
                        matchedParts.add(part);
                    }
                }

                if (matchedItems.size() < 2) return;
                final String curNorm = normSagaKey(movieTitle);
                handler.post(() -> {
                    if (isFinishing() || isDestroyed() || sagaRow == null || sagaSection == null) return;
                    sagaRow.removeAllViews();
                    if (tvSagaHdr != null) {
                        tvSagaHdr.setText(res.name != null && !res.name.isEmpty() ? res.name : "Coleção Completa");
                    }
                    sagaSection.setVisibility(View.VISIBLE);

                    for (int i = 0; i < matchedItems.size(); i++) {
                        final CatalogDb.Item it = matchedItems.get(i);
                        final TmdbClient.CollectionPart part = matchedParts.get(i);
                        final boolean isLast = (i == matchedItems.size() - 1);
                        final boolean isCurrent = normSagaKey(it.name).equals(curNorm)
                                || (movieUrl != null && movieUrl.equals(it.url));

                        final FrameLayout card = new FrameLayout(this);
                        card.setFocusable(true);
                        card.setClickable(true);
                        card.setBackgroundColor(Color.parseColor("#111726"));
                        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                        if (Build.VERSION.SDK_INT >= 21) {
                            card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                                @Override public void getOutline(View v, android.graphics.Outline o) {
                                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
                                }
                            });
                            card.setClipToOutline(true);
                        }

                        ImageView iv = new ImageView(this);
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        card.addView(iv, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                        TmdbClient.loadProPoster(this, 1, it.name, it.grp, it.logo, iv);

                        // Gradiente sutil no topo e base para leitura dos selos cronológicos
                        View scrim = new View(this);
                        scrim.setBackground(new GradientDrawable(
                                GradientDrawable.Orientation.BOTTOM_TOP,
                                new int[]{ Color.parseColor("#DD05070C"), Color.parseColor("#0005070C") }
                        ));
                        card.addView(scrim, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, dp(64), Gravity.BOTTOM));

                        // Selo cronológico (#1 · 2001)
                        TextView badge = new TextView(this);
                        String bText = "#" + part.order + (part.year != null && !part.year.isEmpty() ? (" · " + part.year) : "");
                        badge.setText(bText);
                        badge.setTextColor(Color.parseColor(isCurrent ? "#05070C" : "#F6D98E"));
                        badge.setTextSize(11f);
                        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
                        GradientDrawable bBg = new GradientDrawable();
                        bBg.setColor(Color.parseColor(isCurrent ? "#E5B85C" : "#CC05070C"));
                        bBg.setCornerRadius(dp(99));
                        bBg.setStroke(dp(1), Color.parseColor("#66E5B85C"));
                        badge.setBackground(bBg);
                        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
                        blp.leftMargin = dp(8);
                        blp.topMargin = dp(8);
                        card.addView(badge, blp);

                        if (isCurrent) {
                            TextView curPill = new TextView(this);
                            curPill.setText("VOCÊ ESTÁ AQUI");
                            curPill.setTextColor(Color.parseColor("#05070C"));
                            curPill.setTextSize(11f);
                            curPill.setLetterSpacing(0.08f);
                            curPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                            curPill.setPadding(dp(8), dp(3), dp(8), dp(3));
                            GradientDrawable cBg = new GradientDrawable();
                            cBg.setColor(Color.parseColor("#F6D98E"));
                            cBg.setCornerRadius(dp(99));
                            curPill.setBackground(cBg);
                            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                            clp.bottomMargin = dp(10);
                            card.addView(curPill, clp);
                        }

                        final Runnable paint = () -> {
                            boolean f = card.hasFocus();
                            GradientDrawable g = new GradientDrawable();
                            g.setColor(Color.TRANSPARENT);
                            g.setCornerRadius(dp(10));
                            g.setStroke(dp(f ? 3 : (isCurrent ? 2 : 1)),
                                    Color.parseColor(f ? "#F6D98E" : (isCurrent ? "#AAEBBC66" : "#1EFFFFFF")));
                            if (Build.VERSION.SDK_INT >= 23) card.setForeground(g);
                        };
                        paint.run();
                        card.setOnFocusChangeListener((v, has) -> {
                            paint.run();
                            v.animate().cancel();
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f)
                                    .setDuration(200L).setInterpolator(smoothInterp).start();
                        });
                        if (isLast) {
                            card.setOnKeyListener((v, kc, ev) -> ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                        }
                        card.setOnClickListener(v -> {
                            if (isCurrent) {
                                if (detailScrollRef != null) detailScrollRef.smoothScrollTo(0, 0);
                                return;
                            }
                            Intent ni = new Intent(this, MovieDetailActivity.class);
                            ni.putExtra("title", it.name);
                            ni.putExtra("url", it.url);
                            ni.putExtra("logo", it.logo);
                            ni.putExtra("group", it.grp);
                            startActivity(ni);
                            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                        });

                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(142), dp(210));
                        if (i > 0) lp.leftMargin = dp(14);
                        sagaRow.addView(card, lp);
                    }
                });
            });
        });
    }

    private void loadSimilarMoviesAsync() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> raw = !movieGroup.isEmpty() ? db.queryPage(1, movieGroup, 16, 0) : db.queryPage(1, null, 16, 0);
            final List<CatalogDb.Item> sim = new ArrayList<>();
            if (raw != null) {
                for (CatalogDb.Item it : raw) {
                    if (it == null || it.name == null) continue;
                    if (CatalogDb.stripYear2000(it.name).equalsIgnoreCase(movieTitle)) continue;
                    if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isAllowed(it)) continue;
                    if (AdultContentFilter.isEnabled(this) && AdultContentFilter.isAdultItem(it)) continue;
                    sim.add(it);
                    if (sim.size() >= 10) break;
                }
            }
            handler.post(() -> {
                if (isFinishing() || isDestroyed() || sim.isEmpty()) return;
                similarRow.removeAllViews();
                similarSection.setVisibility(View.VISIBLE);
                for (int i = 0; i < sim.size(); i++) {
                    final CatalogDb.Item it = sim.get(i);
                    final boolean isLast = (i == sim.size() - 1);
                    final FrameLayout card = new FrameLayout(this);
                    card.setFocusable(true);
                    card.setClickable(true);
                    card.setBackgroundColor(Color.parseColor("#111726"));
                    if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                    if (Build.VERSION.SDK_INT >= 21) {
                        card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                            @Override public void getOutline(View v, android.graphics.Outline o) {
                                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
                            }
                        });
                        card.setClipToOutline(true);
                    }
                    ImageView iv = new ImageView(this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    card.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    TmdbClient.loadProPoster(this, 1, it.name, it.grp, it.logo, iv);

                    final Runnable paint = () -> {
                        boolean f = card.hasFocus();
                        GradientDrawable g = new GradientDrawable();
                        g.setColor(Color.TRANSPARENT);
                        g.setCornerRadius(dp(10));
                        g.setStroke(dp(f ? 3 : 1), Color.parseColor(f ? "#F8FAFC" : "#1EFFFFFF"));
                        if (Build.VERSION.SDK_INT >= 23) card.setForeground(g);
                    };
                    paint.run();
                    card.setOnFocusChangeListener((v, has) -> {
                        paint.run();
                        v.animate().cancel();
            v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(200L).setInterpolator(smoothInterp).start();
                    });
                    if (isLast) {
                        card.setOnKeyListener((v, kc, ev) -> ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                    }
                    card.setOnClickListener(v -> {
                        Intent ni = new Intent(this, MovieDetailActivity.class);
                        ni.putExtra("title", it.name);
                        ni.putExtra("url", it.url);
                        ni.putExtra("logo", it.logo);
                        ni.putExtra("group", it.grp);
                        startActivity(ni);
                        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(136), dp(202));
                    if (i > 0) lp.leftMargin = dp(14);
                    similarRow.addView(card, lp);
                }
            });
        });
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
