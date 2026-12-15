package app.surubim.tv;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ProgressBar;
import android.view.animation.DecelerateInterpolator;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Tela de Detalhes de Série — SURUBIM TV Pro (Etapa 3, estilo Arcane full-bleed):
 * - Backdrop HD em tela cheia + logo PNG transparente + metadados + sinopse limpa
 * - Botões empilhados à esquerda: Continuar Tx Ey, Mais episódios, Minha Lista e Limpar progresso
 * - Gaveta de temporadas e episódios limpa sob demanda
 */
public class SeriesActivity extends AppCompatActivity {

    private String seriesName = "";
    private String seriesLogo = "";
    private String seriesBackdropUrl = "";
    private final List<CatalogDb.Item> allEpisodes = new ArrayList<>();
    private Map<String, Long> progressMap;
    private Map<String, CatalogDb.ProgressEntry> progressInfoMap;
    private CatalogDb.Item resumeEpisode = null;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator smoothInterp = new DecelerateInterpolator(1.8f);
    private FrameLayout loaderOverlay;
    private boolean revealed = false;
    private ImageView ivBackdrop;
    private ImageView ivTitleLogo;
    private TextView tvTitle;
    private LinearLayout metaPillsRow;
    private String lastYear = "";
    private String lastRating = "";
    private int totalSeasons = 0;
    private TextView tvOverview;
    private TextView btnResume;
    private TextView btnEpisodes;
    private TextView btnFav;
    private TextView btnClear;
    private LinearLayout similarSection;
    private LinearLayout similarRow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String sn = getIntent().getStringExtra("series_name");
        seriesName = sn != null ? sn : "Série";
        String lg = getIntent().getStringExtra("logo");
        seriesLogo = lg != null ? lg : "";

        TmdbClient.prefetchTitleLogoAsync(this, 2, seriesName, "");
        buildUi();
        loadTmdbDetails();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadEpisodesAsync();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#05070C"));

        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0.92f);
        root.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
        tvTitle.setText(CatalogDb.stripYear2000(seriesName));
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(34f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(12f, 0f, 3f, Color.parseColor("#CC000000"));
        col.addView(tvTitle, new LinearLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT));

        metaPillsRow = new LinearLayout(this);
        metaPillsRow.setOrientation(LinearLayout.HORIZONTAL);
        metaPillsRow.setGravity(Gravity.CENTER_VERTICAL);
        metaPillsRow.setPadding(0, dp(14), 0, dp(14));
        col.addView(metaPillsRow);
        renderSeriesMetaPills();

        tvOverview = new TextView(this);
        tvOverview.setText("");
        tvOverview.setTextColor(Color.parseColor("#DCE3F0"));
        tvOverview.setTextSize(14f);
        tvOverview.setMaxLines(4);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setFocusable(true);
        tvOverview.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tvOverview.setDefaultFocusHighlightEnabled(false);
        tvOverview.setOnFocusChangeListener((v, has) -> tvOverview.setTextColor(Color.parseColor(has ? "#FFFFFF" : "#DCE3F0")));
        tvOverview.setOnClickListener(v -> {
            String full = tvOverview.getText() != null ? tvOverview.getText().toString() : "";
            if (!full.isEmpty()) ProCinemaDialog.showInfo(this, "SINOPSE COMPLETA", CatalogDb.stripYear2000(seriesName), full);
        });
        col.addView(tvOverview, new LinearLayout.LayoutParams(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT));

        btnResume = makeStackBtn("▶   Assistir", true);
        btnResume.setOnClickListener(v -> {
            if (resumeEpisode != null) playEpisode(resumeEpisode);
            else if (!allEpisodes.isEmpty()) playEpisode(allEpisodes.get(0));
            else Toast.makeText(this, "Carregando episódios...", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(dp(256), dp(46));
        b1Lp.topMargin = dp(24);
        col.addView(btnResume, b1Lp);

        btnEpisodes = makeStackBtn("≡   Episódios", false);
        btnEpisodes.setOnClickListener(v -> openEpisodesDrawer());
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(dp(256), dp(44));
        b2Lp.topMargin = dp(10);
        col.addView(btnEpisodes, b2Lp);

        btnFav = makeStackBtn("+   Minha Lista", false);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(dp(256), dp(44));
        b3Lp.topMargin = dp(10);
        col.addView(btnFav, b3Lp);

        btnClear = makeStackBtn("✕   Limpar progresso", false);
        btnClear.setVisibility(View.GONE);
        btnClear.setOnClickListener(v -> {
            final String fb = allEpisodes.isEmpty() ? "" : allEpisodes.get(0).url;
            final String targetSeries = seriesName;
            AppExecutors.io(() -> {
                CatalogDb.get(this).clearProgressForSeries(targetSeries, fb);
                CloudSyncHelper.pushAsync(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "Progresso da série limpo.", Toast.LENGTH_SHORT).show();
                    loadEpisodesAsync();
                    btnResume.requestFocus();
                });
            });
        });
        LinearLayout.LayoutParams b4Lp = new LinearLayout.LayoutParams(dp(256), dp(44));
        b4Lp.topMargin = dp(10);
        col.addView(btnClear, b4Lp);

        similarSection = new LinearLayout(this);
        similarSection.setOrientation(LinearLayout.VERTICAL);
        similarSection.setPadding(0, dp(34), 0, dp(16));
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
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.setClipChildren(false);
        detailScroll.setClipToPadding(false);
        detailScroll.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(detailScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loaderOverlay = new FrameLayout(this);
        loaderOverlay.setBackgroundColor(Color.parseColor("#05070C"));
        LinearLayout lBox = new LinearLayout(this);
        lBox.setOrientation(LinearLayout.VERTICAL);
        lBox.setGravity(Gravity.CENTER);
        ImageView lLogo = new ImageView(this);
        lLogo.setImageResource(R.drawable.ic_brand_s_gold);
        LinearLayout.LayoutParams lllp = new LinearLayout.LayoutParams(dp(54), dp(54));
        lllp.bottomMargin = dp(18);
        lBox.addView(lLogo, lllp);
        ProgressBar lPb = new ProgressBar(this);
        lPb.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            lPb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#F1F5F9")));
        }
        lBox.addView(lPb, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView lTxt = new TextView(this);
        lTxt.setText("Aguarde...");
        lTxt.setGravity(Gravity.CENTER);
        lTxt.setSingleLine(true);
        lTxt.setTextColor(Color.parseColor("#94A3B8"));
        lTxt.setTextSize(13.5f);
        lTxt.setLetterSpacing(0.08f);
        lTxt.setPadding(0, dp(14), 0, 0);
        lBox.addView(lTxt, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));
        loaderOverlay.addView(lBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(loaderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void revealSeriesSmooth() {
        if (revealed || isFinishing() || isDestroyed()) return;
        revealed = true;
        if (loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            loaderOverlay.animate().alpha(0f).setDuration(360L).setInterpolator(smoothInterp).withEndAction(() -> {
                loaderOverlay.setVisibility(View.GONE);
                if (btnResume != null) btnResume.requestFocus();
            }).start();
        }
    }

    private void loadTmdbDetails() {
        handler.postDelayed(this::revealSeriesSmooth, 1800L);
        ivBackdrop.setAlpha(0f);
        TmdbClient.fetchDetails(this, 2, seriesName, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                if (entry.year != null) lastYear = entry.year;
                if (entry.rating != null) lastRating = entry.rating;
                renderSeriesMetaPills();
                if (entry.overview != null && !entry.overview.isEmpty()) tvOverview.setText(entry.overview);
                if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                    seriesBackdropUrl = entry.backdrop;
                    ProCinemaHomeHelper.loadHdBackdropStatic(this, entry.backdrop, ivBackdrop, false, () ->
                            handler.postDelayed(this::revealSeriesSmooth, 60L));
                    return;
                }
            }
            handler.postDelayed(this::revealSeriesSmooth, 80L);
        });
        TmdbClient.fetchTitleLogoAsync(this, 2, seriesName, "", bmp -> {
            if (isFinishing() || isDestroyed()) return;
            if (bmp != null && !bmp.isRecycled()) {
                ivTitleLogo.setImageBitmap(bmp);
                ivTitleLogo.setVisibility(View.VISIBLE);
                tvTitle.setVisibility(View.GONE);
            }
        });
    }

    private void loadEpisodesAsync() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            final List<CatalogDb.Item> eps = db.getEpisodes(seriesName);
            final Map<String, CatalogDb.ProgressEntry> progInfo = db.getProgressInfoMapForSeries(seriesName);
            final Map<String, Long> prog = new java.util.HashMap<>();
            boolean hasAnyProg = false;
            for (Map.Entry<String, CatalogDb.ProgressEntry> en : progInfo.entrySet()) {
                CatalogDb.ProgressEntry pe = en.getValue();
                if (pe != null) {
                    prog.put(en.getKey(), pe.posMs);
                    if (pe.completed || pe.posMs >= 5000L) hasAnyProg = true;
                }
            }
            final boolean isFav = db.isFavorite(buildFavItem(eps));
            final CatalogDb.Item chosen = db.resolveSeriesResumeEpisode(seriesName, eps, progInfo);
            final boolean fHasProg = hasAnyProg;

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                allEpisodes.clear();
                if (eps != null) allEpisodes.addAll(eps);
                Set<Integer> sCnt = new LinkedHashSet<>();
                for (CatalogDb.Item ep : allEpisodes) sCnt.add(ep.season > 0 ? ep.season : 1);
                totalSeasons = sCnt.size();
                renderSeriesMetaPills();
                String gHint = !allEpisodes.isEmpty() ? allEpisodes.get(0).grp : "";
                if (similarSection.getVisibility() != View.VISIBLE) loadSimilarSeriesAsync(gHint);
                progressInfoMap = progInfo;
                progressMap = prog;
                resumeEpisode = chosen;

                if (chosen != null) {
                    String tag = (chosen.season > 0 && chosen.episode > 0)
                            ? String.format(Locale.US, "T%d E%d", chosen.season, chosen.episode)
                            : "EP. 1";
                    CatalogDb.ProgressEntry cPe = progInfo != null ? progInfo.get(chosen.url) : null;
                    if (cPe == null && progInfo != null && chosen.season > 0 && chosen.episode > 0) {
                        cPe = progInfo.get("S" + chosen.season + "E" + chosen.episode);
                    }
                    String verb;
                    if (cPe != null && !cPe.completed && cPe.posMs >= 5000L) verb = "▶   Continuar ";
                    else if (cPe != null && cPe.completed) verb = "▶   Assistir novamente ";
                    else if (fHasProg) verb = "▶   Próximo ";
                    else verb = "▶   Assistir ";
                    btnResume.setText(verb + tag);
                }
                btnClear.setVisibility(fHasProg ? View.VISIBLE : View.GONE);
                btnFav.setText(isFav ? "★   Na Minha Lista" : "+   Minha Lista");
            });
        });
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private void loadSimilarSeriesAsync(final String groupHint) {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> raw = (groupHint != null && !groupHint.isEmpty())
                    ? db.queryPage(2, groupHint, 16, 0) : db.queryPage(2, null, 16, 0);
            final List<CatalogDb.Item> sim = new ArrayList<>();
            if (raw != null) {
                for (CatalogDb.Item it : raw) {
                    if (it == null) continue;
                    String sn = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    if (sn == null || sn.equalsIgnoreCase(seriesName)) continue;
                    if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isAllowed(it)) continue;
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
                    final String sn = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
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
                    TmdbClient.loadProPoster(this, 2, sn, it.grp, it.logo, iv);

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
                        v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(200L).setInterpolator(smoothInterp).start();
                    });
                    if (isLast) {
                        card.setOnKeyListener((v, kc, ev) -> ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                    }
                    card.setOnClickListener(v -> {
                        Intent ni = new Intent(this, SeriesActivity.class);
                        ni.putExtra("series_name", sn);
                        ni.putExtra("logo", it.logo);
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

    /**
     * Seletor de Temporadas e Episódios redesenhado no padrão Cinema Pro (2 colunas):
     * - Esquerda: lista vertical limpa de Temporadas com contagem de episódios
     * - Direita: cards amplos de Episódios (badge E01 + título + selo Assistido ✓ / Continuar + barra de progresso + ▶)
     */
    private void openEpisodesDrawer() {
        if (allEpisodes.isEmpty()) {
            Toast.makeText(this, "Nenhum episódio encontrado.", Toast.LENGTH_SHORT).show();
            return;
        }
        final Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#EB05070C")));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#EB05070C"));
        root.setPadding(dp(48), dp(28), dp(48), dp(24));

        // Cabeçalho editorial minimalista SURUBIM
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.BOTTOM);
        topBar.setPadding(0, 0, 0, dp(16));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        TextView eye = new TextView(this);
        eye.setText("TEMPORADAS & EPISÓDIOS");
        eye.setTextColor(Color.parseColor("#E5B85C"));
        eye.setTextSize(10.5f);
        eye.setLetterSpacing(0.18f);
        eye.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleBox.addView(eye);

        TextView hdr = new TextView(this);
        hdr.setText(CatalogDb.stripYear2000(seriesName));
        hdr.setTextColor(Color.parseColor("#F8FAFC"));
        hdr.setTextSize(24f);
        hdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.setPadding(0, dp(3), 0, 0);
        titleBox.addView(hdr);
        topBar.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView subCount = new TextView(this);
        subCount.setText(allEpisodes.size() + (allEpisodes.size() == 1 ? " episódio" : " episódios"));
        subCount.setTextColor(Color.parseColor("#F4D58D"));
        subCount.setTextSize(12f);
        subCount.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        subCount.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable scPill = new GradientDrawable();
        scPill.setCornerRadius(dp(99));
        scPill.setColor(Color.parseColor("#1CE5B85C"));
        scPill.setStroke(dp(1), Color.parseColor("#44E5B85C"));
        subCount.setBackground(scPill);
        topBar.addView(subCount);
        root.addView(topBar);

        View topDiv = new View(this);
        topDiv.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        tdLp.bottomMargin = dp(18);
        root.addView(topDiv, tdLp);

        // Corpo em 2 colunas: Temporadas (esquerda) + Episódios (direita)
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // --- COLUNA ESQUERDA: TEMPORADAS ---
        ScrollView sScroll = new ScrollView(this);
        sScroll.setVerticalScrollBarEnabled(false);
        sScroll.setClipChildren(false);
        sScroll.setClipToPadding(false);
        final LinearLayout sCol = new LinearLayout(this);
        sCol.setOrientation(LinearLayout.VERTICAL);
        sCol.setClipChildren(false);
        sCol.setClipToPadding(false);
        sCol.setPadding(dp(2), dp(4), dp(22), dp(16));
        sScroll.addView(sCol);
        body.addView(sScroll, new LinearLayout.LayoutParams(dp(232), ViewGroup.LayoutParams.MATCH_PARENT));

        // --- COLUNA DIREITA: EPISÓDIOS ---
        ScrollView epScroll = new ScrollView(this);
        epScroll.setVerticalScrollBarEnabled(false);
        epScroll.setClipChildren(false);
        epScroll.setClipToPadding(false);
        final LinearLayout epList = new LinearLayout(this);
        epList.setOrientation(LinearLayout.VERTICAL);
        epList.setClipChildren(false);
        epList.setClipToPadding(false);
        epList.setPadding(dp(4), dp(4), dp(8), dp(24));
        epScroll.addView(epList);
        body.addView(epScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        Set<Integer> seasonSet = new LinkedHashSet<>();
        for (CatalogDb.Item ep : allEpisodes) seasonSet.add(ep.season > 0 ? ep.season : 1);
        final List<Integer> seasons = new ArrayList<>(seasonSet);
        final int[] curSeason = { resumeEpisode != null && resumeEpisode.season > 0 ? resumeEpisode.season : seasons.get(0) };

        final LinearLayout[] sCards = new LinearLayout[seasons.size()];
        final View[] firstEpRef = { null };
        final Runnable[] renderEps = new Runnable[1];

        renderEps[0] = () -> {
            for (int k = 0; k < sCards.length; k++) {
                boolean sel = seasons.get(k) == curSeason[0];
                styleSeasonCard(sCards[k], sel, sCards[k].hasFocus());
            }
            epList.removeAllViews();
            firstEpRef[0] = null;
            int epCounter = 0;

            for (final CatalogDb.Item ep : allEpisodes) {
                int s = ep.season > 0 ? ep.season : 1;
                if (s != curSeason[0]) continue;
                epCounter++;
                final int epNum = ep.episode > 0 ? ep.episode : epCounter;

                final FrameLayout epCard = new FrameLayout(this);
                epCard.setFocusable(true);
                epCard.setClickable(true);
                if (Build.VERSION.SDK_INT >= 26) epCard.setDefaultFocusHighlightEnabled(false);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(18), dp(10));

                CatalogDb.ProgressEntry pe = null;
                if (progressInfoMap != null) {
                    pe = progressInfoMap.get(ep.url);
                    if (pe == null && ep.season > 0 && ep.episode > 0) {
                        pe = progressInfoMap.get("S" + ep.season + "E" + ep.episode);
                    }
                }
                Long saved = pe != null ? Long.valueOf(pe.posMs) : (progressMap != null ? progressMap.get(ep.url) : null);
                long epDur = pe != null ? pe.durMs : 0L;
                boolean watched = (pe != null && pe.completed) || (saved != null && epDur > 60000L && CatalogDb.isCompletedProgress(saved, epDur));
                boolean inProg = saved != null && saved >= 5000L && !watched;

                // Miniatura 16:9 cinematográfica do episódio (capa do ep ou backdrop HD da série)
                FrameLayout thumbWrap = new FrameLayout(this);
                GradientDrawable thBg = new GradientDrawable();
                thBg.setCornerRadius(dp(10));
                thBg.setColor(Color.parseColor("#090E1A"));
                thumbWrap.setBackground(thBg);
                if (Build.VERSION.SDK_INT >= 21) {
                    thumbWrap.setOutlineProvider(new android.view.ViewOutlineProvider() {
                        @Override public void getOutline(View view, android.graphics.Outline outline) {
                            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
                        }
                    });
                    thumbWrap.setClipToOutline(true);
                }

                ImageView ivThumb = new ImageView(this);
                ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                String thumbUrl = (ep.logo != null && ep.logo.startsWith("http")) ? ep.logo
                        : ((seriesBackdropUrl != null && !seriesBackdropUrl.isEmpty()) ? seriesBackdropUrl : seriesLogo);
                if (thumbUrl != null && thumbUrl.startsWith("http")) {
                    ImageLoader.get(this).load(thumbUrl, ivThumb);
                }
                thumbWrap.addView(ivThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                // Vinheta escura sutil na base da miniatura para leitura do badge
                View thScrim = new View(this);
                thScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{ Color.parseColor("#1405070C"), Color.parseColor("#C405070C") }));
                thumbWrap.addView(thScrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                // Círculo de Play centralizado na capa (acende em dourado SURUBIM no foco)
                final TextView playBadge = new TextView(this);
                playBadge.setText("▶");
                playBadge.setTextSize(11.5f);
                playBadge.setGravity(Gravity.CENTER);
                playBadge.setPadding(dp(2), 0, 0, 0);
                thumbWrap.addView(playBadge, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));

                // Pílula numérica E01 no canto inferior esquerdo da capa
                TextView badge = new TextView(this);
                badge.setText(String.format(Locale.US, "E%02d", epNum));
                badge.setTextColor(Color.parseColor("#F4D58D"));
                badge.setTextSize(10.5f);
                badge.setLetterSpacing(0.06f);
                badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                badge.setPadding(dp(7), dp(2), dp(7), dp(2));
                GradientDrawable bBg = new GradientDrawable();
                bBg.setCornerRadius(dp(6));
                bBg.setColor(Color.parseColor("#CC05070C"));
                badge.setBackground(bBg);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
                blp.leftMargin = dp(7);
                blp.bottomMargin = dp(7);
                thumbWrap.addView(badge, blp);

                // Barra de progresso integrada na base da miniatura (proporcional à duração real dur_ms!)
                if (watched || inProg) {
                    View barBg = new View(this);
                    barBg.setBackgroundColor(Color.parseColor("#38FFFFFF"));
                    thumbWrap.addView(barBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM));

                    View barFill = new View(this);
                    barFill.setBackgroundColor(Color.parseColor(watched ? "#4ADE80" : "#E5B85C"));
                    float rawFrac = (epDur > 0L && saved != null) ? ((float) saved / (float) epDur) : ((saved != null ? saved : 0L) / 2700000f);
                    float frac = watched ? 1f : Math.min(0.95f, Math.max(0.08f, rawFrac));
                    thumbWrap.addView(barFill, new FrameLayout.LayoutParams(
                            Math.round(dp(152) * frac), dp(3), Gravity.BOTTOM | Gravity.START));
                }

                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(152), dp(86));
                tlp.rightMargin = dp(18);
                row.addView(thumbWrap, tlp);

                // Bloco editorial de texto (título + status)
                LinearLayout txt = new LinearLayout(this);
                txt.setOrientation(LinearLayout.VERTICAL);

                TextView name = new TextView(this);
                name.setText(cleanEpisodeTitle(ep));
                name.setTextColor(Color.parseColor("#F8FAFC"));
                name.setTextSize(15.5f);
                name.setMaxLines(2);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setLineSpacing(dp(2), 1f);
                name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                txt.addView(name);

                TextView meta = new TextView(this);
                if (watched) {
                    meta.setText("Assistido  ·  Temporada " + s);
                    meta.setTextColor(Color.parseColor("#86EFAC"));
                } else if (inProg) {
                    meta.setText("Continuar em " + fmtEpTime(saved) + "  ·  Temporada " + s);
                    meta.setTextColor(Color.parseColor("#E5B85C"));
                } else {
                    meta.setText("Temporada " + s + "  ·  Episódio " + String.format(Locale.US, "%02d", epNum));
                    meta.setTextColor(Color.parseColor("#8B98B0"));
                }
                meta.setTextSize(12f);
                meta.setPadding(0, dp(5), 0, 0);
                txt.addView(meta);
                row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                epCard.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                final Runnable paintEp = () -> {
                    boolean f = epCard.hasFocus();
                    GradientDrawable g = new GradientDrawable();
                    g.setCornerRadius(dp(14));
                    g.setColor(Color.parseColor(f ? "#1D2638" : "#0D1320"));
                    g.setStroke(dp(f ? 2 : 1), Color.parseColor(f ? "#E5B85C" : "#18FFFFFF"));
                    epCard.setBackground(g);

                    GradientDrawable pb = new GradientDrawable();
                    pb.setShape(GradientDrawable.OVAL);
                    if (f) {
                        pb.setColor(Color.parseColor("#E5B85C"));
                        playBadge.setTextColor(Color.parseColor("#05070C"));
                    } else {
                        pb.setColor(Color.parseColor("#8C05070C"));
                        pb.setStroke(dp(1), Color.parseColor("#55FFFFFF"));
                        playBadge.setTextColor(Color.parseColor("#F8FAFC"));
                    }
                    playBadge.setBackground(pb);
                };
                paintEp.run();
                epCard.setOnFocusChangeListener((v, has) -> {
                    paintEp.run();
                    v.animate().scaleX(has ? 1.015f : 1f).scaleY(has ? 1.015f : 1f)
                            .setDuration(160L).setInterpolator(smoothInterp).start();
                });
                // Seta esquerda em qualquer episódio volta para a temporada ativa na coluna esquerda!
                epCard.setOnKeyListener((v, kc, ev) -> {
                    if (ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                        for (int k = 0; k < seasons.size(); k++) {
                            if (seasons.get(k) == curSeason[0] && sCards[k] != null) {
                                sCards[k].requestFocus();
                                return true;
                            }
                        }
                    }
                    return false;
                });
                epCard.setOnClickListener(v -> {
                    dlg.dismiss();
                    playEpisode(ep);
                });

                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(106));
                elp.bottomMargin = dp(12);
                epList.addView(epCard, elp);
                if (firstEpRef[0] == null) firstEpRef[0] = epCard;
            }
            epScroll.scrollTo(0, 0);
        };

        for (int i = 0; i < seasons.size(); i++) {
            final int sNum = seasons.get(i);
            int cntForSeason = 0;
            for (CatalogDb.Item ep : allEpisodes) {
                if ((ep.season > 0 ? ep.season : 1) == sNum) cntForSeason++;
            }

            final LinearLayout sc = new LinearLayout(this);
            sc.setOrientation(LinearLayout.VERTICAL);
            sc.setPadding(dp(16), dp(12), dp(16), dp(12));
            sc.setFocusable(true);
            sc.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) sc.setDefaultFocusHighlightEnabled(false);

            TextView st1 = new TextView(this);
            st1.setText("Temporada " + sNum);
            st1.setTextSize(14.5f);
            st1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            sc.addView(st1);

            TextView st2 = new TextView(this);
            st2.setText(cntForSeason + (cntForSeason == 1 ? " episódio" : " episódios"));
            st2.setTextSize(11.5f);
            st2.setPadding(0, dp(2), 0, 0);
            sc.addView(st2);

            sCards[i] = sc;
            sc.setOnFocusChangeListener((v, has) -> {
                styleSeasonCard(sc, sNum == curSeason[0], has);
                if (has && curSeason[0] != sNum) {
                    curSeason[0] = sNum;
                    renderEps[0].run();
                }
            });
            sc.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (firstEpRef[0] != null) firstEpRef[0].requestFocus();
                    return true;
                }
                return false;
            });
            sc.setOnClickListener(v -> {
                curSeason[0] = sNum;
                renderEps[0].run();
                if (firstEpRef[0] != null) firstEpRef[0].requestFocus();
            });

            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = dp(8);
            sCol.addView(sc, slp);
        }

        renderEps[0].run();
        dlg.setContentView(root);
        dlg.show();
        if (firstEpRef[0] != null) {
            final View ff = firstEpRef[0];
            epList.post(ff::requestFocus);
        }
    }

    private void styleSeasonCard(LinearLayout sc, boolean selected, boolean focused) {
        GradientDrawable g;
        TextView t1 = (TextView) sc.getChildAt(0);
        TextView t2 = (TextView) sc.getChildAt(1);
        if (focused) {
            g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{ Color.parseColor("#F6D98E"), Color.parseColor("#D9A441") });
            g.setCornerRadius(dp(14));
            t1.setTextColor(Color.parseColor("#05070C"));
            t2.setTextColor(Color.parseColor("#2A200C"));
        } else if (selected) {
            g = new GradientDrawable();
            g.setCornerRadius(dp(14));
            g.setColor(Color.parseColor("#1EE5B85C"));
            g.setStroke(dp(1), Color.parseColor("#88E5B85C"));
            t1.setTextColor(Color.parseColor("#FDF8EC"));
            t2.setTextColor(Color.parseColor("#E5B85C"));
        } else {
            g = new GradientDrawable();
            g.setCornerRadius(dp(14));
            g.setColor(Color.parseColor("#0D1320"));
            g.setStroke(dp(1), Color.parseColor("#16FFFFFF"));
            t1.setTextColor(Color.parseColor("#CBD5E1"));
            t2.setTextColor(Color.parseColor("#64748B"));
        }
        sc.setBackground(g);
    }

    private String fmtEpTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long m = sec / 60L;
        long s = sec % 60L;
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private String cleanEpisodeTitle(CatalogDb.Item ep) {
        if (ep == null || ep.name == null) return "Episódio";
        String n = CatalogDb.stripYear2000(ep.name).trim();
        return n.isEmpty() ? ("Episódio " + Math.max(1, ep.episode)) : n;
    }

    private void playEpisode(CatalogDb.Item ep) {
        if (ep == null || ep.url == null || ep.url.isEmpty()) return;
        String prefix = (ep.season > 0 && ep.episode > 0)
                ? String.format(Locale.US, "T%02d · E%02d — ", ep.season, ep.episode) : "";
        String epTitle = (ep.name != null && !ep.name.trim().isEmpty()) ? ep.name.trim() : seriesName;
        Intent i = new Intent(SeriesActivity.this, PlayerActivity.class);
        i.putExtra("title", prefix + epTitle);
        i.putExtra("url", ep.url);
        i.putExtra("type", 2);
        i.putExtra("group", ep.grp != null ? ep.grp : "");
        i.putExtra("logo", (ep.logo != null && !ep.logo.isEmpty()) ? ep.logo : seriesLogo);
        i.putExtra("series_name", seriesName);
        if (ep.season > 0) i.putExtra("season", ep.season);
        if (ep.episode > 0) i.putExtra("episode", ep.episode);
        CatalogDb.ProgressEntry pePlay = null;
        if (progressInfoMap != null) {
            pePlay = progressInfoMap.get(ep.url);
            if (pePlay == null && ep.season > 0 && ep.episode > 0) {
                pePlay = progressInfoMap.get("S" + ep.season + "E" + ep.episode);
            }
        }
        if (pePlay != null && !pePlay.completed && pePlay.posMs >= 5000L) {
            i.putExtra("start_ms", pePlay.posMs);
        } else if (pePlay == null && progressMap != null && progressMap.containsKey(ep.url)) {
            Long pos = progressMap.get(ep.url);
            if (pos != null && pos >= 5000L) i.putExtra("start_ms", pos.longValue());
        }
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private CatalogDb.Item buildFavItem(List<CatalogDb.Item> eps) {
        CatalogDb.Item tmp = new CatalogDb.Item();
        tmp.type = 2;
        tmp.name = seriesName;
        tmp.seriesName = seriesName;
        tmp.logo = seriesLogo;
        tmp.url = (eps != null && !eps.isEmpty()) ? eps.get(0).url : ("series://" + seriesName);
        return tmp;
    }

    private void toggleFav() {
        final CatalogDb.Item favItem = buildFavItem(allEpisodes);
        AppExecutors.io(() -> {
            final boolean nowFav = CatalogDb.get(this).toggleFavorite(favItem);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnFav.setText(nowFav ? "★   Na Minha Lista" : "+   Minha Lista");
                Toast.makeText(this, nowFav ? "Adicionada à Minha Lista" : "Removida da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        });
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

        final android.view.animation.DecelerateInterpolator interp = new android.view.animation.DecelerateInterpolator(1.8f);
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
            tv.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(190L).setInterpolator(interp).start();
            if (Build.VERSION.SDK_INT >= 21) tv.setZ(has ? 10f : 1f);
        });
        return tv;
    }

    private void styleSeasonPill(TextView tv, boolean selected, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(99));
        if (focused) {
            g.setColor(Color.parseColor("#FFFFFF"));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else if (selected) {
            g.setColor(Color.parseColor("#30FFFFFF"));
            g.setStroke(dp(1), Color.parseColor("#AAFFFFFF"));
            tv.setTextColor(Color.parseColor("#FFFFFF"));
        } else {
            g.setColor(Color.parseColor("#14FFFFFF"));
            g.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
            tv.setTextColor(Color.parseColor("#94A3B8"));
        }
        tv.setBackground(g);
    }

    private void styleEpRow(LinearLayout row, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        if (focused) {
            g.setColor(Color.parseColor("#2AFFFFFF"));
            g.setStroke(dp(2), Color.parseColor("#F1F5F9"));
        } else {
            g.setColor(Color.parseColor("#121723"));
            g.setStroke(dp(1), Color.parseColor("#1EFFFFFF"));
        }
        row.setBackground(g);
    }

    private void renderSeriesMetaPills() {
        if (metaPillsRow == null) return;
        metaPillsRow.removeAllViews();
        addSeriesPill("Série", false);
        if (lastYear != null && !lastYear.isEmpty()) addSeriesPill(lastYear, false);
        if (lastRating != null && !lastRating.isEmpty()) addSeriesPill("★ " + lastRating, true);
        if (totalSeasons > 0) addSeriesPill(totalSeasons + (totalSeasons == 1 ? " temporada" : " temporadas"), false);
    }

    private void addSeriesPill(String text, boolean highlight) {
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
