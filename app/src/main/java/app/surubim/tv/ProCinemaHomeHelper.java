package app.surubim.tv;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Palco Cinematográfico Principal — SURUBIM TV Pro (v1.0.9):
 * - Tela própria elegante de 1º download com progresso por etapa e botão "Explorar Filmes agora"
 * - Hero HD 16:9 (somente backdrops HD w1280 via TMDB, nunca estica capa vertical) rolando junto com a página
 * - Hero estável (não troca nem pisca ao navegar nas fileiras abaixo)
 * - Zona da barra lateral esquerda 100% protegida (conteúdo nunca sobrepõe ícones)
 * - Top 10 em Alta via TMDB (cache 6h, 1 requisição, zero sobrecarga TMDB/OMDB)
 * - Fileira Serviços de Streaming + distribuição curada de filmes/séries + rolagem horizontal suave sem tremedeira
 */
public class ProCinemaHomeHelper {

    public static final int MODE_HOME = 0;
    public static final int MODE_MOVIES = 1;
    public static final int MODE_SERIES = 2;

    public interface HostCallbacks {
        void onFocusSidebar();
        void onOpenCategory(int type);
        void onOpenSports();
        void onOpenPair();
        void onOpenContinueItem(CatalogDb.Item it);
        void onOpenDetails(CatalogDb.Item it);
        void onShowContinueOptions(CatalogDb.Item it);
    }

    private final Activity act;
    private final HostCallbacks cb;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator smoothInterp = new DecelerateInterpolator(1.6f);

    private int currentMode = MODE_HOME;

    private FrameLayout rootStage;
    private ScrollView rowsScroll;
    private LinearLayout rowsContainer;

    // Hero (agora DENTRO do rowsContainer para sair suavemente de cena ao rolar para baixo!)
    private FrameLayout heroStage;
    private ImageView ivHeroBg;
    private ImageView ivHeroLogo;
    private TextView tvHeroTitle;
    private TextView tvHeroMeta;
    private TextView tvHeroOverview;
    private TextView btnHeroPlay;
    private TextView btnHeroDetails;
    private LinearLayout dotsRow;

    // Seções
    private LinearLayout cwSection;
    private LinearLayout cwRow;
    private LinearLayout top10Section;
    private LinearLayout top10Row;
    private LinearLayout streamingSection;
    private LinearLayout streamingRow;
    private LinearLayout moviesSection;
    private LinearLayout moviesRow;
    private LinearLayout seriesSection;
    private LinearLayout seriesRow;
    private LinearLayout liveSection;
    private LinearLayout liveRow;
    private LinearLayout dynamicRowsBox;

    // Pílula discreta de sync em segundo plano (quando o usuário já está navegando nos Filmes)
    private TextView tvBgSyncPill;

    // Overlay dedicado e elegante de 1º Download
    private FrameLayout syncOverlay;
    private TextView tvSyncTitle;
    private TextView tvSyncSub;
    private View syncBarFill;
    private TextView tvStepMovies;
    private TextView tvStepSeries;
    private TextView tvStepLive;
    private TextView btnExploreMoviesNow;
    private volatile boolean userDismissedSyncOverlay = false;
    private volatile boolean autoImportRunning = false;

    private final List<CatalogDb.Item> heroItems = new ArrayList<>();
    private CatalogDb.Item activeHeroItem = null;
    private int heroIdx = 0;

    private final Runnable autoCarouselTick = new Runnable() {
        @Override public void run() {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (heroItems.size() > 1 && rowsScroll != null && rowsScroll.getScrollY() < dp(120)) {
                heroIdx = (heroIdx + 1) % heroItems.size();
                bindHeroItem(heroItems.get(heroIdx), true);
                renderDots();
            }
            handler.postDelayed(this, 10500L);
        }
    };

    public ProCinemaHomeHelper(Activity act, HostCallbacks cb) {
        this.act = act;
        this.cb = cb;
    }

    public FrameLayout buildStage() {
        rootStage = new FrameLayout(act);
        rootStage.setBackgroundColor(Color.parseColor("#05070C"));
        rootStage.setClipChildren(true);
        rootStage.setClipToPadding(true);

        // ==================== SCROLL VERTICAL COM MARGEM SEGURA DA SIDEBAR (68dp) ====================
        rowsScroll = new ScrollView(act);
        rowsScroll.setVerticalScrollBarEnabled(false);
        rowsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rowsScroll.setBackgroundColor(Color.parseColor("#05070C"));
        rowsScroll.setClipChildren(true);
        rowsScroll.setClipToPadding(true);

        rowsContainer = new LinearLayout(act);
        rowsContainer.setOrientation(LinearLayout.VERTICAL);
        rowsContainer.setBackgroundColor(Color.parseColor("#05070C"));
        rowsContainer.setClipChildren(false);
        rowsContainer.setClipToPadding(false);
        rowsContainer.setPadding(0, 0, 0, dp(48));

        // ==================== HERO DENTRO DO SCROLL (ROLA JUNTO E DESAPARECE AO DESCER!) ====================
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int heroH = Math.max(dp(320), Math.min(dp(400), Math.round(screenH * 0.56f)));

        heroStage = new FrameLayout(act);
        heroStage.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor("#0E1422"), Color.parseColor("#080B12"), Color.parseColor("#05070C") }
        ));
        heroStage.setClipChildren(true);

        ivHeroBg = new ImageView(act);
        ivHeroBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivHeroBg.setAlpha(0f);
        heroStage.addView(ivHeroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Gradiente cinematográfico esquerdo para legibilidade perfeita do texto/logo
        View leftGrad = new View(act);
        leftGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#FA05070C"),
                        Color.parseColor("#DC05070C"),
                        Color.parseColor("#7805070C"),
                        Color.parseColor("#1405070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroStage.addView(leftGrad, new FrameLayout.LayoutParams(
                Math.round(act.getResources().getDisplayMetrics().widthPixels * 0.64f),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // Gradiente inferior fundindo 100% com o fundo #05070C das fileiras
        View botGrad = new View(act);
        botGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#CC05070C"),
                        Color.parseColor("#4405070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroStage.addView(botGrad, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(heroH * 0.50f), Gravity.BOTTOM));

        // Conteúdo textual e botões do Hero
        LinearLayout heroInfo = new LinearLayout(act);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setGravity(Gravity.BOTTOM);
        heroInfo.setPadding(dp(24), dp(28), dp(36), dp(22));
        heroInfo.setClipChildren(false);

        ivHeroLogo = new ImageView(act);
        ivHeroLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivHeroLogo.setAdjustViewBounds(true);
        ivHeroLogo.setVisibility(View.GONE);
        heroInfo.addView(ivHeroLogo, new LinearLayout.LayoutParams(dp(330), dp(74)));

        tvHeroTitle = new TextView(act);
        tvHeroTitle.setText("SURUBIM TV PRO");
        tvHeroTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvHeroTitle.setTextSize(30f);
        tvHeroTitle.setMaxLines(2);
        tvHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroTitle.setShadowLayer(12f, 0f, 3f, Color.parseColor("#CC000000"));
        heroInfo.addView(tvHeroTitle, new LinearLayout.LayoutParams(dp(470), ViewGroup.LayoutParams.WRAP_CONTENT));

        tvHeroMeta = new TextView(act);
        tvHeroMeta.setText("Cinema  ·  Destaques em Alta");
        tvHeroMeta.setTextColor(Color.parseColor("#E8BC66"));
        tvHeroMeta.setTextSize(13f);
        tvHeroMeta.setLetterSpacing(0.04f);
        tvHeroMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroMeta.setPadding(0, dp(8), 0, dp(6));
        heroInfo.addView(tvHeroMeta);

        tvHeroOverview = new TextView(act);
        tvHeroOverview.setText("Catálogo organizado com filmes, séries e canais ao vivo.");
        tvHeroOverview.setTextColor(Color.parseColor("#CBD5E1"));
        tvHeroOverview.setTextSize(13f);
        tvHeroOverview.setMaxLines(2);
        tvHeroOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroOverview.setLineSpacing(dp(2), 1f);
        heroInfo.addView(tvHeroOverview, new LinearLayout.LayoutParams(dp(470), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout heroBtns = new LinearLayout(act);
        heroBtns.setOrientation(LinearLayout.HORIZONTAL);
        heroBtns.setPadding(0, dp(16), 0, dp(12));
        heroBtns.setClipChildren(false);

        btnHeroPlay = makeHeroActionBtn("Assistir", true);
        btnHeroPlay.setOnKeyListener(this::handleLeftToSidebar);
        btnHeroPlay.setOnClickListener(v -> {
            if (activeHeroItem != null) cb.onOpenContinueItem(activeHeroItem);
            else cb.onOpenCategory(1);
        });
        heroBtns.addView(btnHeroPlay, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)));

        btnHeroDetails = makeHeroActionBtn("Detalhes", false);
        btnHeroDetails.setOnClickListener(v -> {
            if (activeHeroItem != null) cb.onOpenDetails(activeHeroItem);
            else cb.onOpenCategory(2);
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        dlp.leftMargin = dp(12);
        heroBtns.addView(btnHeroDetails, dlp);
        heroInfo.addView(heroBtns);

        dotsRow = new LinearLayout(act);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER_VERTICAL);
        heroInfo.addView(dotsRow);

        heroStage.addView(heroInfo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));

        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heroH);
        heroLp.bottomMargin = dp(10);
        rowsContainer.addView(heroStage, heroLp);

        // ==================== ÁREA DE FILEIRAS (FUNDO SÓLIDO LIMPO #05070C) ====================
        LinearLayout shelvesWrap = new LinearLayout(act);
        shelvesWrap.setOrientation(LinearLayout.VERTICAL);
        shelvesWrap.setBackgroundColor(Color.parseColor("#05070C"));
        shelvesWrap.setPadding(dp(20), dp(4), dp(28), dp(24));
        shelvesWrap.setClipChildren(false);
        shelvesWrap.setClipToPadding(false);

        // --- FILEIRA 1: CONTINUAR ASSISTINDO (16:9) ---
        cwRow = new LinearLayout(act);
        cwSection = buildRowSection("Continuar Assistindo", cwRow);
        cwSection.setVisibility(View.GONE);
        shelvesWrap.addView(cwSection);

        // --- FILEIRA 2: TOP 10 EM ALTA (TMDB) ---
        top10Row = new LinearLayout(act);
        top10Section = buildRowSection("Top 10 em Alta", top10Row);
        top10Section.setVisibility(View.GONE);
        shelvesWrap.addView(top10Section);

        // --- FILEIRA 3: SERVIÇOS DE STREAMING ---
        streamingRow = new LinearLayout(act);
        streamingSection = buildRowSection("Serviços de Streaming", streamingRow);
        buildStreamingCards();
        shelvesWrap.addView(streamingSection);

        // --- FILEIRA 4: FILMES EM DESTAQUE ---
        moviesRow = new LinearLayout(act);
        moviesSection = buildRowSection("Filmes em Destaque", moviesRow);
        moviesSection.setVisibility(View.GONE);
        shelvesWrap.addView(moviesSection);

        // --- FILEIRA 5: SÉRIES EM DESTAQUE ---
        seriesRow = new LinearLayout(act);
        seriesSection = buildRowSection("Séries em Destaque", seriesRow);
        seriesSection.setVisibility(View.GONE);
        shelvesWrap.addView(seriesSection);

        // Container para fileiras dinâmicas por categoria real do catálogo
        dynamicRowsBox = new LinearLayout(act);
        dynamicRowsBox.setOrientation(LinearLayout.VERTICAL);
        dynamicRowsBox.setClipChildren(false);
        dynamicRowsBox.setClipToPadding(false);
        shelvesWrap.addView(dynamicRowsBox);

        // --- FILEIRA FINAL: CANAIS AO VIVO ---
        liveRow = new LinearLayout(act);
        liveSection = buildRowSection("Canais ao Vivo", liveRow);
        liveSection.setVisibility(View.GONE);
        shelvesWrap.addView(liveSection);

        rowsContainer.addView(shelvesWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rowsScroll.addView(rowsContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Margem esquerda fixa = largura exata da sidebar recolhida (68dp) -> ZERO sobreposição!
        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        scrollLp.leftMargin = dp(68);
        rootStage.addView(rowsScroll, scrollLp);

        // ==================== PÍLULA DISCRETA DE SYNC EM SEGUNDO PLANO ====================
        tvBgSyncPill = new TextView(act);
        tvBgSyncPill.setTextColor(Color.parseColor("#E8BC66"));
        tvBgSyncPill.setTextSize(12f);
        tvBgSyncPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvBgSyncPill.setPadding(dp(14), dp(7), dp(14), dp(7));
        GradientDrawable bgPill = new GradientDrawable();
        bgPill.setColor(Color.parseColor("#E60D121D"));
        bgPill.setCornerRadius(dp(99));
        bgPill.setStroke(dp(1), Color.parseColor("#66E8BC66"));
        tvBgSyncPill.setBackground(bgPill);
        tvBgSyncPill.setVisibility(View.GONE);
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        pillLp.topMargin = dp(18);
        pillLp.rightMargin = dp(104);
        rootStage.addView(tvBgSyncPill, pillLp);

        // ==================== OVERLAY DEDICADO E ELEGANTE DE 1º DOWNLOAD ====================
        syncOverlay = buildFirstSyncOverlay();
        syncOverlay.setVisibility(View.GONE);
        rootStage.addView(syncOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return rootStage;
    }

    private FrameLayout buildFirstSyncOverlay() {
        FrameLayout ov = new FrameLayout(act);
        ov.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#0D121E"), Color.parseColor("#070A12"), Color.parseColor("#05070C") }
        ));
        ov.setClickable(true);
        ov.setFocusable(false);

        LinearLayout center = new LinearLayout(act);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        center.setPadding(dp(44), dp(36), dp(44), dp(36));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#CC0C111C"));
        cardBg.setCornerRadius(dp(20));
        cardBg.setStroke(dp(1), Color.parseColor("#33E8BC66"));
        center.setBackground(cardBg);

        TextView brand = new TextView(act);
        brand.setText("SURUBIM TV PRO");
        brand.setTextColor(Color.parseColor("#E8BC66"));
        brand.setTextSize(12.5f);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        center.addView(brand);

        tvSyncTitle = new TextView(act);
        tvSyncTitle.setText("Preparando sua biblioteca");
        tvSyncTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvSyncTitle.setTextSize(26f);
        tvSyncTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSyncTitle.setPadding(0, dp(10), 0, dp(6));
        center.addView(tvSyncTitle);

        tvSyncSub = new TextView(act);
        tvSyncSub.setText("Organizando filmes, séries e canais em alta qualidade...");
        tvSyncSub.setTextColor(Color.parseColor("#94A3B8"));
        tvSyncSub.setTextSize(14f);
        tvSyncSub.setGravity(Gravity.CENTER);
        center.addView(tvSyncSub);

        // Barra de progresso dourada limpa
        FrameLayout barTrack = new FrameLayout(act);
        GradientDrawable trBg = new GradientDrawable();
        trBg.setColor(Color.parseColor("#22FFFFFF"));
        trBg.setCornerRadius(dp(99));
        barTrack.setBackground(trBg);

        syncBarFill = new View(act);
        GradientDrawable fillBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Color.parseColor("#D9A441"), Color.parseColor("#F2CA74") }
        );
        fillBg.setCornerRadius(dp(99));
        syncBarFill.setBackground(fillBg);
        barTrack.addView(syncBarFill, new FrameLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(440), dp(7));
        barLp.topMargin = dp(24);
        barLp.bottomMargin = dp(22);
        center.addView(barTrack, barLp);

        // 3 etapas lado a lado (Filmes · Séries · Canais ao Vivo)
        LinearLayout stepsRow = new LinearLayout(act);
        stepsRow.setOrientation(LinearLayout.HORIZONTAL);
        stepsRow.setGravity(Gravity.CENTER);

        tvStepMovies = makeSyncStepChip("Filmes · Aguardando");
        tvStepSeries = makeSyncStepChip("Séries · Aguardando");
        tvStepLive = makeSyncStepChip("Canais · Aguardando");

        stepsRow.addView(tvStepMovies);
        LinearLayout.LayoutParams s2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        s2.leftMargin = dp(10);
        stepsRow.addView(tvStepSeries, s2);
        LinearLayout.LayoutParams s3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        s3.leftMargin = dp(10);
        stepsRow.addView(tvStepLive, s3);
        center.addView(stepsRow);

        // Botão elegante "Explorar Filmes agora" (aparece assim que Filmes termina!)
        btnExploreMoviesNow = new TextView(act);
        btnExploreMoviesNow.setText("Explorar Filmes agora");
        btnExploreMoviesNow.setTextColor(Color.parseColor("#0A0D14"));
        btnExploreMoviesNow.setTextSize(14.5f);
        btnExploreMoviesNow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnExploreMoviesNow.setGravity(Gravity.CENTER);
        btnExploreMoviesNow.setPadding(dp(28), dp(12), dp(28), dp(12));
        btnExploreMoviesNow.setFocusable(true);
        btnExploreMoviesNow.setFocusableInTouchMode(true);
        btnExploreMoviesNow.setClickable(true);
        btnExploreMoviesNow.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= 26) btnExploreMoviesNow.setDefaultFocusHighlightEnabled(false);

        final Runnable paintExplore = () -> {
            boolean f = btnExploreMoviesNow.hasFocus();
            GradientDrawable gd = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{ Color.parseColor(f ? "#F6D483" : "#D9A441"), Color.parseColor(f ? "#E8BC66" : "#C49133") }
            );
            gd.setCornerRadius(dp(10));
            gd.setStroke(dp(f ? 2 : 1), Color.parseColor(f ? "#FFFFFF" : "#66FFFFFF"));
            btnExploreMoviesNow.setBackground(gd);
        };
        paintExplore.run();
        btnExploreMoviesNow.setOnFocusChangeListener((v, has) -> {
            paintExplore.run();
            v.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f).setDuration(140L).setInterpolator(smoothInterp).start();
        });
        btnExploreMoviesNow.setOnClickListener(v -> dismissSyncOverlayToBrowse());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(24);
        center.addView(btnExploreMoviesNow, btnLp);

        ov.addView(center, new FrameLayout.LayoutParams(
                dp(580), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return ov;
    }

    private TextView makeSyncStepChip(String label) {
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextColor(Color.parseColor("#94A3B8"));
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(12), dp(6), dp(12), dp(6));
        styleSyncStepChip(tv, 0);
        return tv;
    }

    private void styleSyncStepChip(TextView tv, int state) {
        // state: 0=aguardando, 1=baixando, 2=pronto
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(99));
        if (state == 2) {
            g.setColor(Color.parseColor("#2422C55E"));
            g.setStroke(dp(1), Color.parseColor("#6622C55E"));
            tv.setTextColor(Color.parseColor("#86EFAC"));
        } else if (state == 1) {
            g.setColor(Color.parseColor("#28D9A441"));
            g.setStroke(dp(1), Color.parseColor("#88E8BC66"));
            tv.setTextColor(Color.parseColor("#F2CA74"));
        } else {
            g.setColor(Color.parseColor("#14FFFFFF"));
            g.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
            tv.setTextColor(Color.parseColor("#94A3B8"));
        }
        tv.setBackground(g);
    }

    private void dismissSyncOverlayToBrowse() {
        userDismissedSyncOverlay = true;
        if (syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) {
            syncOverlay.animate().alpha(0f).setDuration(240L).withEndAction(() -> {
                syncOverlay.setVisibility(View.GONE);
                syncOverlay.setAlpha(1f);
                if (btnHeroPlay != null) btnHeroPlay.requestFocus();
            }).start();
        }
        if (autoImportRunning && tvBgSyncPill != null) {
            tvBgSyncPill.setVisibility(View.VISIBLE);
        }
    }

    public View getPrimaryFocusTarget() {
        if (syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE
                && btnExploreMoviesNow != null && btnExploreMoviesNow.getVisibility() == View.VISIBLE) {
            return btnExploreMoviesNow;
        }
        return btnHeroPlay;
    }

    public int getMode() {
        return currentMode;
    }

    public void setMode(int mode) {
        if (mode != MODE_HOME && mode != MODE_MOVIES && mode != MODE_SERIES) mode = MODE_HOME;
        if (currentMode == mode) {
            if (rowsScroll != null) rowsScroll.smoothScrollTo(0, 0);
            return;
        }
        currentMode = mode;
        if (rowsScroll != null) rowsScroll.scrollTo(0, 0);
        loadRowsAsync();
    }

    private void buildStreamingCards() {
        if (streamingRow == null) return;
        streamingRow.removeAllViews();
        final String[][] services = {
            { "NETFLIX", "#1E0608", "#4A0E14", "#E50914", "netflix" },
            { "prime video", "#071A2F", "#0E3A6B", "#00A8E1", "prime|amazon" },
            { "Disney+", "#061533", "#113370", "#4A90E2", "disney" },
            { "max", "#0A0E33", "#1B2475", "#7B8CFF", "max|hbo" },
            { "Apple TV+", "#12151C", "#252B38", "#F1F5F9", "apple" },
            { "Paramount+", "#061E47", "#0C4299", "#38BDF8", "paramount" },
            { "globoplay", "#2B080F", "#5C121E", "#FB7185", "globoplay|globo" },
            { "Crunchyroll", "#3B1804", "#7D350A", "#F97316", "crunchyroll|anime" }
        };
        for (int i = 0; i < services.length; i++) {
            final String label = services[i][0];
            final int cStart = Color.parseColor(services[i][1]);
            final int cEnd = Color.parseColor(services[i][2]);
            final int accent = Color.parseColor(services[i][3]);
            final String[] keys = services[i][4].split("\\|");
            final boolean isFirst = (i == 0);

            FrameLayout card = new FrameLayout(act);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
            card.setBackground(makeStreamingCardBg(cStart, cEnd, false));

            TextView tv = new TextView(act);
            tv.setText(label);
            tv.setTextColor(Color.parseColor("#F8FAFC"));
            tv.setTextSize(label.length() > 9 ? 16f : 18.5f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tv.setGravity(Gravity.CENTER);
            tv.setShadowLayer(8f, 0f, 2f, Color.parseColor("#AA000000"));
            card.addView(tv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View dot = new View(act);
            GradientDrawable dg = new GradientDrawable();
            dg.setColor(accent);
            dg.setCornerRadius(dp(99));
            dot.setBackground(dg);
            FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(28), dp(3), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            dlp.bottomMargin = dp(10);
            card.addView(dot, dlp);

            card.setOnFocusChangeListener((v, has) -> {
                card.setBackground(makeStreamingCardBg(cStart, cEnd, has));
                v.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                        .setDuration(150L).setInterpolator(smoothInterp).start();
                if (Build.VERSION.SDK_INT >= 21) v.setZ(has ? 8f : 0f);
                if (has) smoothCenterInRow(v);
            });
            card.setOnKeyListener((v, keyCode, ev) -> {
                if (isFirst && ev.getAction() == KeyEvent.ACTION_DOWN
                        && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (cb != null) cb.onFocusSidebar();
                    return true;
                }
                return false;
            });
            card.setOnClickListener(v -> openStreamingService(label, keys));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(174), dp(80));
            lp.rightMargin = dp(14);
            streamingRow.addView(card, lp);
        }
    }

    private GradientDrawable makeStreamingCardBg(int cStart, int cEnd, boolean focused) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{ cStart, cEnd });
        g.setCornerRadius(dp(14));
        g.setStroke(dp(focused ? 2 : 1), Color.parseColor(focused ? "#E8BC66" : "#26FFFFFF"));
        return g;
    }

    private void openStreamingService(final String label, final String[] keys) {
        final int modeSnap = currentMode;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
            int[] types = (modeSnap == MODE_MOVIES) ? new int[]{ 1 }
                    : (modeSnap == MODE_SERIES) ? new int[]{ 2 }
                    : new int[]{ 1, 2 };
            List<CatalogDb.Item> found = new ArrayList<>();
            LinkedHashSet<String> seen = new LinkedHashSet<>();

            for (int t : types) {
                List<String> grps = db.getGroups(t);
                if (grps != null) {
                    for (String g : grps) {
                        if (g == null) continue;
                        String gl = g.toLowerCase(Locale.ROOT);
                        boolean match = false;
                        for (String k : keys) {
                            if (gl.contains(k)) { match = true; break; }
                        }
                        if (match) {
                            List<CatalogDb.Item> page = db.queryPage(t, g, 40, 0);
                            if (page != null) {
                                for (CatalogDb.Item it : page) {
                                    String uid = it.type + "|" + (it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
                                    if (seen.add(uid)) found.add(it);
                                    if (found.size() >= 60) break;
                                }
                            }
                        }
                        if (found.size() >= 60) break;
                    }
                }
                if (found.size() < 12) {
                    for (String k : keys) {
                        List<CatalogDb.Item> sres = db.searchByType(t, k, 24);
                        if (sres != null) {
                            for (CatalogDb.Item it : sres) {
                                String uid = it.type + "|" + (it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
                                if (seen.add(uid)) found.add(it);
                                if (found.size() >= 60) break;
                            }
                        }
                        if (found.size() >= 60) break;
                    }
                }
            }

            final List<CatalogDb.Item> result = found;
            handler.post(() -> {
                if (act.isFinishing() || act.isDestroyed()) return;
                if (result.isEmpty()) {
                    Toast.makeText(act, "Nenhum título de " + label + " encontrado na lista atual.", Toast.LENGTH_SHORT).show();
                    return;
                }
                String suffix = (modeSnap == MODE_MOVIES) ? " · Filmes" : (modeSnap == MODE_SERIES) ? " · Séries" : "";
                ProCategoryGridDialog.showList(act, label + suffix, result, it -> {
                    if (cb != null) cb.onOpenDetails(it);
                });
            });
        });
    }

    /**
     * Seleciona filmes/séries com melhor distribuição entre lançamentos, populares e categorias reais
     * (evita mostrar um bloco monótono em ordem alfabética crua).
     */
    private List<CatalogDb.Item> pickCuratedItems(CatalogDb db, int type, int limit) {
        List<CatalogDb.Item> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<String> allGroups = db.getGroups(type);
        List<String> priority = new ArrayList<>();
        List<String> others = new ArrayList<>();

        if (allGroups != null) {
            for (String g : allGroups) {
                if (g == null || g.trim().isEmpty()) continue;
                String gl = g.toLowerCase(Locale.ROOT);
                if (gl.contains("lança") || gl.contains("lanca") || gl.contains("2026") || gl.contains("2025")
                        || gl.contains("2024") || gl.contains("destaque") || gl.contains("top")
                        || gl.contains("popular") || gl.contains("cinema") || gl.contains("ação") || gl.contains("acao")) {
                    priority.add(g);
                } else {
                    others.add(g);
                }
            }
        }

        List<String> ordered = new ArrayList<>(priority);
        ordered.addAll(others);

        int perGroup = Math.max(3, limit / Math.max(1, Math.min(5, ordered.size())));
        for (String g : ordered) {
            List<CatalogDb.Item> page = db.queryPage(type, g, perGroup + 2, 0);
            if (page == null) continue;
            int addedHere = 0;
            for (CatalogDb.Item it : page) {
                String uid = it.type + "|" + (it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
                if (seen.add(uid)) {
                    out.add(it);
                    addedHere++;
                }
                if (addedHere >= perGroup || out.size() >= limit) break;
            }
            if (out.size() >= limit) break;
        }

        if (out.size() < limit) {
            List<CatalogDb.Item> fallback = db.queryPage(type, null, limit * 2, 0);
            if (fallback != null) {
                for (CatalogDb.Item it : fallback) {
                    String uid = it.type + "|" + (it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
                    if (seen.add(uid)) out.add(it);
                    if (out.size() >= limit) break;
                }
            }
        }
        return out;
    }

    public void loadRowsAsync() {
        final int modeSnap = currentMode;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
            final int moviesCount = db.countByType(1);
            final int seriesCount = db.countByType(2);
            final int liveCount = db.countByType(0);

            final boolean needMovies = moviesCount == 0;
            final boolean needSeries = seriesCount == 0;
            final boolean needLive = liveCount == 0;

            if ((needMovies || needSeries || needLive) && !autoImportRunning) {
                autoImportAllMissingAsync(needMovies, needSeries, needLive, moviesCount == 0 && seriesCount == 0 && liveCount == 0);
            }

            final List<CatalogDb.Item> cw = (modeSnap == MODE_MOVIES) ? db.getContinueByType(1, 12)
                    : (modeSnap == MODE_SERIES) ? db.getContinueByType(2, 12)
                    : db.getContinueWatching(12);

            final List<CatalogDb.Item> movies = (modeSnap == MODE_SERIES) ? new ArrayList<>() : pickCuratedItems(db, 1, 18);
            final List<CatalogDb.Item> series = (modeSnap == MODE_MOVIES) ? new ArrayList<>() : pickCuratedItems(db, 2, 18);
            final List<CatalogDb.Item> live = (modeSnap == MODE_HOME) ? db.queryPage(0, null, 16, 0) : new ArrayList<>();

            // Categorias reais do catálogo conforme a aba (Home=2, Filmes/Séries=6)
            final List<String> extraTitles = new ArrayList<>();
            final List<List<CatalogDb.Item>> extraItems = new ArrayList<>();
            final List<Integer> extraTypes = new ArrayList<>();
            int grpType = (modeSnap == MODE_SERIES) ? 2 : 1;
            int maxExtra = (modeSnap == MODE_HOME) ? 2 : 6;
            List<String> groups = db.getGroups(grpType);
            if (groups != null) {
                for (String g : groups) {
                    if (g == null || g.trim().isEmpty()) continue;
                    List<CatalogDb.Item> gi = db.queryPage(grpType, g, 16, 0);
                    if (gi != null && gi.size() >= 4) {
                        extraTitles.add(g);
                        extraItems.add(gi);
                        extraTypes.add(grpType);
                        if (extraTitles.size() >= maxExtra) break;
                    }
                }
            }

            // Curadoria estável do Hero (6 destaques)
            final List<CatalogDb.Item> featured = new ArrayList<>();
            if (modeSnap != MODE_SERIES && movies != null && !movies.isEmpty()) {
                int lim = (modeSnap == MODE_MOVIES) ? 6 : 4;
                for (int i = 0; i < Math.min(lim, movies.size()); i++) featured.add(movies.get(i));
            }
            if (modeSnap != MODE_MOVIES && series != null && !series.isEmpty()) {
                int lim = (modeSnap == MODE_SERIES) ? 6 : 2;
                for (int i = 0; i < Math.min(lim, series.size()); i++) featured.add(series.get(i));
            }

            handler.post(() -> {
                if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap) return;
                renderContinueRow(cw, db);
                if (streamingSection != null) {
                    streamingSection.setVisibility((movies.isEmpty() && series.isEmpty()) ? View.GONE : View.VISIBLE);
                }
                if (modeSnap == MODE_SERIES) {
                    moviesSection.setVisibility(View.GONE);
                } else {
                    renderPosterRow(moviesSection, moviesRow, movies, 1);
                }
                if (modeSnap == MODE_MOVIES) {
                    seriesSection.setVisibility(View.GONE);
                } else {
                    renderPosterRow(seriesSection, seriesRow, series, 2);
                }
                if (modeSnap == MODE_HOME) {
                    renderLiveRow(live);
                } else {
                    liveSection.setVisibility(View.GONE);
                }

                dynamicRowsBox.removeAllViews();
                for (int i = 0; i < extraTitles.size(); i++) {
                    LinearLayout row = new LinearLayout(act);
                    LinearLayout sec = buildRowSection(extraTitles.get(i), row);
                    renderPosterRow(sec, row, extraItems.get(i), extraTypes.get(i));
                    dynamicRowsBox.addView(sec);
                }

                // Carrega Top 10 em Alta via TMDB (cache 6h, zero sobrecarga!)
                if (!movies.isEmpty() || !series.isEmpty()) {
                    loadTop10TmdbAsync(modeSnap, movies, series);
                } else {
                    top10Section.setVisibility(View.GONE);
                }

                // Atualiza Hero apenas se vazio ou mudou de aba (evita piscar à toa)
                if (!featured.isEmpty()) {
                    heroItems.clear();
                    heroItems.addAll(featured);
                    heroIdx = 0;
                    bindHeroItem(heroItems.get(0), false);
                    renderDots();
                    handler.removeCallbacks(autoCarouselTick);
                    handler.postDelayed(autoCarouselTick, 10500L);
                }
            });
        });
    }

    private void loadTop10TmdbAsync(final int modeSnap, final List<CatalogDb.Item> fallbackMovies, final List<CatalogDb.Item> fallbackSeries) {
        TmdbClient.fetchTrendingTitles(act, modeSnap, titles -> {
            if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap) return;
            AppExecutors.io(() -> {
                CatalogDb db = CatalogDb.get(act);
                List<CatalogDb.Item> top10 = new ArrayList<>();
                LinkedHashSet<String> seen = new LinkedHashSet<>();

                if (titles != null) {
                    for (String t : titles) {
                        if (top10.size() >= 10) break;
                        List<CatalogDb.Item> hits = null;
                        if (modeSnap != MODE_SERIES) hits = db.searchByType(1, t, 2);
                        if ((hits == null || hits.isEmpty()) && modeSnap != MODE_MOVIES) {
                            hits = db.searchByType(2, t, 2);
                        }
                        if (hits != null && !hits.isEmpty()) {
                            CatalogDb.Item best = hits.get(0);
                            String uid = best.type + "|" + (best.seriesName != null && !best.seriesName.isEmpty() ? best.seriesName : best.name);
                            if (seen.add(uid)) top10.add(best);
                        }
                    }
                }

                // Completa até 10 itens reais reproduzíveis caso algum título da semana ainda não esteja na lista
                if (top10.size() < 10 && fallbackMovies != null && modeSnap != MODE_SERIES) {
                    for (CatalogDb.Item it : fallbackMovies) {
                        String uid = it.type + "|" + it.name;
                        if (seen.add(uid)) top10.add(it);
                        if (top10.size() >= 10) break;
                    }
                }
                if (top10.size() < 10 && fallbackSeries != null && modeSnap != MODE_MOVIES) {
                    for (CatalogDb.Item it : fallbackSeries) {
                        String uid = it.type + "|" + (it.seriesName != null ? it.seriesName : it.name);
                        if (seen.add(uid)) top10.add(it);
                        if (top10.size() >= 10) break;
                    }
                }

                final List<CatalogDb.Item> finalTop10 = top10;
                handler.post(() -> {
                    if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap) return;
                    renderTop10Row(finalTop10);
                });
            });
        });
    }

    private void renderTop10Row(List<CatalogDb.Item> items) {
        top10Row.removeAllViews();
        if (items == null || items.isEmpty()) {
            top10Section.setVisibility(View.GONE);
            return;
        }
        top10Section.setVisibility(View.VISIBLE);
        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final int rank = i + 1;

            LinearLayout slot = new LinearLayout(act);
            slot.setOrientation(LinearLayout.HORIZONTAL);
            slot.setGravity(Gravity.BOTTOM);
            slot.setClipChildren(false);

            TextView num = new TextView(act);
            num.setText(String.valueOf(rank));
            num.setTextColor(Color.parseColor(rank <= 3 ? "#66E8BC66" : "#38CBD5E1"));
            num.setTextSize(rank == 10 ? 48f : 62f);
            num.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            num.setIncludeFontPadding(false);
            num.setGravity(Gravity.BOTTOM | Gravity.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    rank == 10 ? dp(54) : dp(42), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.rightMargin = dp(2);
            nlp.bottomMargin = dp(2);
            slot.addView(num, nlp);

            final FrameLayout card = makeGoldBorderCard(dp(124), dp(184), dp(8));
            ImageView img = new ImageView(act);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TmdbClient.loadCardPoster(act, it.type,
                    it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name,
                    it.grp, it.logo, img, null);

            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(8));
                num.setTextColor(Color.parseColor(has ? "#E8BC66" : (rank <= 3 ? "#66E8BC66" : "#38CBD5E1")));
                if (has) smoothCenterInRow(slot);
            });
            if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
            card.setOnClickListener(v -> cb.onOpenDetails(it));

            slot.addView(card, new LinearLayout.LayoutParams(dp(124), dp(184)));

            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!isFirst) slp.leftMargin = dp(12);
            top10Row.addView(slot, slp);
        }
    }

    private void autoImportAllMissingAsync(final boolean needMovies, final boolean needSeries, final boolean needLive, final boolean showFullOverlay) {
        autoImportRunning = true;
        userDismissedSyncOverlay = !showFullOverlay;

        handler.post(() -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (showFullOverlay && syncOverlay != null) {
                syncOverlay.setAlpha(1f);
                syncOverlay.setVisibility(View.VISIBLE);
                btnExploreMoviesNow.setVisibility(View.GONE);
                tvSyncTitle.setText("Preparando sua biblioteca");
                tvSyncSub.setText("Baixando catálogo pela primeira vez. Assim que os filmes terminarem, você já poderá navegar.");
                updateSyncBar(6);
                styleSyncStepChip(tvStepMovies, needMovies ? 1 : 2);
                tvStepMovies.setText(needMovies ? "Filmes · Iniciando..." : "Filmes · Pronto");
                styleSyncStepChip(tvStepSeries, needSeries ? 0 : 2);
                tvStepSeries.setText(needSeries ? "Séries · Aguardando" : "Séries · Pronto");
                styleSyncStepChip(tvStepLive, needLive ? 0 : 2);
                tvStepLive.setText(needLive ? "Canais · Aguardando" : "Canais · Pronto");
            } else if (tvBgSyncPill != null) {
                tvBgSyncPill.setText("Atualizando catálogo em segundo plano...");
                tvBgSyncPill.setVisibility(View.VISIBLE);
            }
        });

        AppExecutors.io(() -> {
            try {
                SharedPreferences sp = ApiClient.prefs(act);
                String tok = sp.getString("token", "");
                if (tok == null || tok.isEmpty()) return;

                ApiClient.ApiResult res = ApiClient.getSignedUrls(act, tok);
                if (res.code != 200 || res.json == null) return;
                JSONObject cat = res.json.getJSONObject("catalog");
                String url = cat.getString("url");
                long sz = cat.optLong("size", 0L);
                int ver = res.json.optInt("version", sp.getInt("version", 1));
                CatalogDb db = CatalogDb.get(act);

                int[] order = { 1, 2, 0 };
                String[] names = { "Filmes", "Séries", "Canais" };
                boolean[] flags = { needMovies, needSeries, needLive };

                for (int i = 0; i < order.length; i++) {
                    if (!flags[i] || act.isFinishing() || act.isDestroyed()) continue;
                    final int stepIdx = i;
                    final String nm = names[i];
                    final int t = order[i];

                    db.importOnlyType(url, t, sz, (n, pct) -> handler.post(() -> {
                        if (act.isFinishing() || act.isDestroyed()) return;
                        int p = Math.max(5, Math.min(99, pct));
                        int globalPct = (stepIdx * 33) + Math.round(p * 0.33f);
                        updateSyncBar(globalPct);
                        if (stepIdx == 0) {
                            styleSyncStepChip(tvStepMovies, 1);
                            tvStepMovies.setText("Filmes · " + p + "%");
                        } else if (stepIdx == 1) {
                            styleSyncStepChip(tvStepSeries, 1);
                            tvStepSeries.setText("Séries · " + p + "%");
                        } else {
                            styleSyncStepChip(tvStepLive, 1);
                            tvStepLive.setText("Canais · " + p + "%");
                        }
                        if (tvBgSyncPill != null && userDismissedSyncOverlay) {
                            tvBgSyncPill.setText("Baixando " + nm + " em segundo plano... " + p + "%");
                            tvBgSyncPill.setVisibility(View.VISIBLE);
                        }
                    }));

                    sp.edit().putBoolean("loaded_" + t, true).putInt("version", ver).apply();

                    handler.post(() -> {
                        if (act.isFinishing() || act.isDestroyed()) return;
                        if (stepIdx == 0) {
                            styleSyncStepChip(tvStepMovies, 2);
                            tvStepMovies.setText("Filmes · Pronto");
                            updateSyncBar(34);
                            // Filmes prontos! Libera botão elegante para navegar enquanto Séries/Canais baixam!
                            if (!userDismissedSyncOverlay && syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) {
                                tvSyncTitle.setText("Filmes prontos para assistir");
                                tvSyncSub.setText("Você já pode explorar os filmes agora enquanto terminamos de baixar séries e canais.");
                                btnExploreMoviesNow.setVisibility(View.VISIBLE);
                                btnExploreMoviesNow.setAlpha(0f);
                                btnExploreMoviesNow.animate().alpha(1f).setDuration(260L).start();
                                btnExploreMoviesNow.requestFocus();
                            }
                        } else if (stepIdx == 1) {
                            styleSyncStepChip(tvStepSeries, 2);
                            tvStepSeries.setText("Séries · Pronto");
                            updateSyncBar(68);
                        } else {
                            styleSyncStepChip(tvStepLive, 2);
                            tvStepLive.setText("Canais · Pronto");
                            updateSyncBar(100);
                        }
                    });

                    // Atualiza as fileiras da Home suavemente
                    loadRowsAsync();
                }
            } catch (Exception ignored) {
            } finally {
                autoImportRunning = false;
                handler.post(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (tvBgSyncPill != null) tvBgSyncPill.setVisibility(View.GONE);
                    if (syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) {
                        dismissSyncOverlayToBrowse();
                    }
                });
            }
        });
    }

    private void updateSyncBar(int pct) {
        if (syncBarFill == null) return;
        int clamped = Math.max(4, Math.min(100, pct));
        ViewGroup.LayoutParams lp = syncBarFill.getLayoutParams();
        if (lp != null) {
            lp.width = Math.round(dp(440) * (clamped / 100f));
            syncBarFill.setLayoutParams(lp);
        }
    }

    public void destroy() {
        handler.removeCallbacksAndMessages(null);
    }

    private LinearLayout buildRowSection(String title, LinearLayout rowContainer) {
        LinearLayout sec = new LinearLayout(act);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setClipChildren(false);
        sec.setClipToPadding(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(18);
        sec.setLayoutParams(slp);

        TextView tv = new TextView(act);
        tv.setText(title);
        tv.setTextColor(Color.parseColor("#E2E8F0"));
        tv.setTextSize(15f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(4), 0, 0, dp(8));
        sec.addView(tv);

        HorizontalScrollView hsv = new HorizontalScrollView(act);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setSmoothScrollingEnabled(true);
        hsv.setClipChildren(true);
        hsv.setClipToPadding(true);

        rowContainer.setOrientation(LinearLayout.HORIZONTAL);
        rowContainer.setClipChildren(false);
        rowContainer.setClipToPadding(false);
        rowContainer.setPadding(dp(4), dp(10), dp(32), dp(12));
        hsv.addView(rowContainer);
        sec.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sec;
    }

    private void smoothCenterInRow(View focusedView) {
        if (focusedView == null) return;
        View cur = focusedView;
        while (cur != null && cur.getParent() instanceof View) {
            View parent = (View) cur.getParent();
            if (parent instanceof HorizontalScrollView) {
                HorizontalScrollView hsv = (HorizontalScrollView) parent;
                int targetX = Math.max(0, focusedView.getLeft() - dp(48));
                hsv.smoothScrollTo(targetX, 0);
                return;
            }
            cur = parent;
        }
    }

    private void renderContinueRow(List<CatalogDb.Item> items, CatalogDb db) {
        cwRow.removeAllViews();
        if (items == null || items.isEmpty()) {
            cwSection.setVisibility(View.GONE);
            return;
        }
        cwSection.setVisibility(View.VISIBLE);
        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final FrameLayout card = makeGoldBorderCard(dp(206), dp(116), dp(8));

            ImageView img = new ImageView(act);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TmdbClient.loadCardPoster(act, it.type,
                    it.type == 2 && it.seriesName != null ? it.seriesName : it.name,
                    it.grp, it.logo, img, null);

            View scrim = new View(act);
            scrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{ Color.parseColor("#E605070C"), Color.parseColor("#0005070C") }
            ));
            card.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(56), Gravity.BOTTOM));

            TextView lbl = new TextView(act);
            lbl.setText(CatalogDb.stripYear2000(it.type == 2 && it.seriesName != null ? it.seriesName : it.name));
            lbl.setTextColor(Color.WHITE);
            lbl.setTextSize(12f);
            lbl.setMaxLines(1);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            llp.leftMargin = dp(10);
            llp.rightMargin = dp(10);
            llp.bottomMargin = dp(10);
            card.addView(lbl, llp);

            View barBg = new View(act);
            barBg.setBackgroundColor(Color.parseColor("#44FFFFFF"));
            card.addView(barBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM));

            View barFill = new View(act);
            barFill.setBackgroundColor(Color.parseColor("#E8BC66"));
            long savedMs = db != null ? db.getProgress(it.url) : 0L;
            int barW = savedMs > 0L ? Math.max(dp(26), Math.min(dp(194), (int) (dp(202) * Math.min(0.95f, Math.max(0.15f, (savedMs / 3600000f)))))) : dp(64);
            card.addView(barFill, new FrameLayout.LayoutParams(barW, dp(3), Gravity.BOTTOM | Gravity.START));

            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(8));
                if (has) smoothCenterInRow(card);
            });
            if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
            card.setOnClickListener(v -> cb.onOpenContinueItem(it));
            card.setOnLongClickListener(v -> { cb.onShowContinueOptions(it); return true; });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(206), dp(116));
            if (!isFirst) lp.leftMargin = dp(14);
            cwRow.addView(card, lp);
        }
    }

    private void renderPosterRow(LinearLayout section, LinearLayout row, List<CatalogDb.Item> items, int type) {
        row.removeAllViews();
        if (items == null || items.isEmpty()) {
            section.setVisibility(View.GONE);
            return;
        }
        section.setVisibility(View.VISIBLE);
        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final FrameLayout card = makeGoldBorderCard(dp(124), dp(184), dp(8));

            ImageView img = new ImageView(act);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TmdbClient.loadCardPoster(act, type,
                    type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name,
                    it.grp, it.logo, img, null);

            // NÃO troca o Hero ao mover nas setas -> navegação 100% suave e sem piscadeira!
            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(8));
                if (has) smoothCenterInRow(card);
            });
            if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
            card.setOnClickListener(v -> cb.onOpenDetails(it));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(124), dp(184));
            if (!isFirst) lp.leftMargin = dp(14);
            row.addView(card, lp);
        }

        // Card final "Ver todos" abrindo Grade 6 colunas limpa
        final String secTitle = (section.getChildCount() > 0 && section.getChildAt(0) instanceof TextView)
                ? ((TextView) section.getChildAt(0)).getText().toString()
                : (type == 2 ? "Séries" : "Filmes");
        final String grpFilter = (!items.isEmpty() && !secTitle.contains("Destaque")) ? items.get(0).grp : null;

        final FrameLayout moreCard = makeGoldBorderCard(dp(124), dp(184), dp(8));
        LinearLayout moreBox = new LinearLayout(act);
        moreBox.setOrientation(LinearLayout.VERTICAL);
        moreBox.setGravity(Gravity.CENTER);
        moreBox.setBackgroundColor(Color.parseColor("#121826"));

        TextView plus = new TextView(act);
        plus.setText("+");
        plus.setTextColor(Color.parseColor("#E8BC66"));
        plus.setTextSize(28f);
        plus.setGravity(Gravity.CENTER);
        moreBox.addView(plus);

        TextView moreLbl = new TextView(act);
        moreLbl.setText("Ver todos");
        moreLbl.setTextColor(Color.parseColor("#CBD5E1"));
        moreLbl.setTextSize(12f);
        moreLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        moreLbl.setGravity(Gravity.CENTER);
        moreLbl.setPadding(0, dp(4), 0, 0);
        moreBox.addView(moreLbl);

        moreCard.addView(moreBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        moreCard.setOnFocusChangeListener((v, has) -> {
            applyCardFocus(moreCard, has, dp(8));
            if (has) smoothCenterInRow(moreCard);
        });
        moreCard.setOnClickListener(v -> ProCategoryGridDialog.show(act, secTitle, type, grpFilter, it -> cb.onOpenDetails(it)));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(124), dp(184));
        mlp.leftMargin = dp(14);
        row.addView(moreCard, mlp);
    }

    private void renderLiveRow(List<CatalogDb.Item> items) {
        liveRow.removeAllViews();
        if (items == null || items.isEmpty()) {
            liveSection.setVisibility(View.GONE);
            return;
        }
        liveSection.setVisibility(View.VISIBLE);
        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final FrameLayout card = makeGoldBorderCard(dp(174), dp(96), dp(10));

            LinearLayout box = new LinearLayout(act);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setPadding(dp(12), dp(10), dp(12), dp(10));

            ImageView logo = new ImageView(act);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (it.logo != null && !it.logo.isEmpty()) ImageLoader.get(act).load(it.logo, logo);
            box.addView(logo, new LinearLayout.LayoutParams(dp(72), dp(42)));

            TextView name = new TextView(act);
            name.setText(it.name);
            name.setTextColor(Color.parseColor("#E2E8F0"));
            name.setTextSize(11.5f);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(6), 0, 0);
            box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            card.addView(box);
            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(10));
                if (has) smoothCenterInRow(card);
            });
            if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
            card.setOnClickListener(v -> cb.onOpenContinueItem(it));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(174), dp(96));
            if (!isFirst) lp.leftMargin = dp(14);
            liveRow.addView(card, lp);
        }
    }

    private void bindHeroItem(final CatalogDb.Item it, boolean animate) {
        if (it == null || act.isFinishing() || act.isDestroyed()) return;
        activeHeroItem = it;
        final String cleanTitle = CatalogDb.stripYear2000(
                it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
        final String typeLabel = it.type == 2 ? "Série" : (it.type == 1 ? "Filme" : "Ao Vivo");

        tvHeroTitle.setText(cleanTitle);
        tvHeroTitle.setVisibility(View.VISIBLE);
        ivHeroLogo.setVisibility(View.GONE);
        tvHeroMeta.setText(typeLabel + (it.grp != null && !it.grp.isEmpty() ? ("  ·  " + it.grp) : ""));
        tvHeroOverview.setText("");

        // NUNCA carrega it.logo (poster vertical pequeno) no fundo 16:9!
        // Carrega exclusivamente backdrop HD w1280 via TMDB (cacheado no SQLite)
        TmdbClient.fetchDetails(act, it.type, cleanTitle, it.grp, entry -> {
            if (activeHeroItem != it || entry == null || act.isFinishing() || act.isDestroyed()) return;
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                String hdUrl = entry.backdrop.replace("/t/p/w780", "/t/p/w1280");
                ivHeroBg.animate().cancel();
                ivHeroBg.setAlpha(animate ? 0.25f : 0.45f);
                ImageLoader.get(act).load(hdUrl, ivHeroBg);
                ivHeroBg.animate().alpha(0.90f).setDuration(420L).setInterpolator(smoothInterp).start();
            }
            StringBuilder meta = new StringBuilder(typeLabel);
            if (it.grp != null && !it.grp.isEmpty()) meta.append("  ·  ").append(it.grp);
            if (entry.year != null && !entry.year.isEmpty()) meta.append("  ·  ").append(entry.year);
            if (entry.rating != null && !entry.rating.isEmpty()) meta.append("  ·  ★ ").append(entry.rating);
            tvHeroMeta.setText(meta.toString());
            if (entry.overview != null && !entry.overview.isEmpty()) {
                tvHeroOverview.setText(entry.overview);
            }
        });

        TmdbClient.fetchTitleLogoAsync(act, it.type, cleanTitle, it.grp, bmp -> {
            if (activeHeroItem != it || act.isFinishing() || act.isDestroyed()) return;
            if (bmp != null && !bmp.isRecycled()) {
                ivHeroLogo.setImageBitmap(bmp);
                ivHeroLogo.setVisibility(View.VISIBLE);
                tvHeroTitle.setVisibility(View.GONE);
            }
        });
    }

    private void renderDots() {
        if (dotsRow == null) return;
        dotsRow.removeAllViews();
        int n = Math.min(7, heroItems.size());
        if (n <= 1) return;
        for (int i = 0; i < n; i++) {
            View dot = new View(act);
            boolean active = (i == (heroIdx % n));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(99));
            g.setColor(Color.parseColor(active ? "#E8BC66" : "#44FFFFFF"));
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(active ? dp(22) : dp(6), dp(5));
            if (i > 0) lp.leftMargin = dp(6);
            dotsRow.addView(dot, lp);
        }
    }

    private TextView makeHeroActionBtn(String label, final boolean primary) {
        final TextView btn = new TextView(act);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(22), 0, dp(22), 0);
        btn.setTextSize(13.5f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setFocusable(true);
        btn.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);

        final Runnable paint = () -> {
            boolean f = btn.hasFocus();
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(8));
            if (primary) {
                gd.setColor(Color.parseColor(f ? "#F2CA74" : "#D9A441"));
                btn.setTextColor(Color.parseColor("#0A0D14"));
            } else {
                gd.setColor(Color.parseColor(f ? "#38FFFFFF" : "#1CFFFFFF"));
                gd.setStroke(dp(1), Color.parseColor(f ? "#E8BC66" : "#33FFFFFF"));
                btn.setTextColor(Color.parseColor("#F8FAFC"));
            }
            btn.setBackground(gd);
        };
        paint.run();
        btn.setOnFocusChangeListener((v, has) -> {
            paint.run();
            btn.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(140L).setInterpolator(smoothInterp).start();
            if (has && rowsScroll != null) rowsScroll.smoothScrollTo(0, 0);
        });
        return btn;
    }

    private FrameLayout makeGoldBorderCard(int w, int h, int radius) {
        FrameLayout card = new FrameLayout(act);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        applyCardFocus(card, false, radius);
        return card;
    }

    private void applyCardFocus(FrameLayout card, boolean focused, int radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#111726"));
        gd.setCornerRadius(radius);
        gd.setStroke(dp(focused ? 2 : 1), Color.parseColor(focused ? "#E8BC66" : "#1EFFFFFF"));
        card.setBackground(gd);
        card.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                .setDuration(150L).setInterpolator(smoothInterp).start();
        if (Build.VERSION.SDK_INT >= 21) card.setZ(focused ? 6f : 1f);
    }

    private boolean handleLeftToSidebar(View v, int keyCode, KeyEvent ev) {
        if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            cb.onFocusSidebar();
            return true;
        }
        return false;
    }

    private int dp(int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
