package app.surubim.tv;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Palco Cinematográfico Principal — SURUBIM TV Pro (v1.1.0):
 * - Loader HD dedicado (ARGB_8888, 1280x720 real) para backdrops do Hero e Top 10 (ZERO borrão!)
 * - Top 10 estilo Netflix: card vertical expande suavemente em retângulo panorâmico HD ao focar e retrai ao sair
 * - Caixas maiores, menos poluídas, bordas elegantes sem recorte e ritmo suave sem tremedeira
 * - Zero conteúdos repetidos entre Top 10, Destaques e Categorias
 * - TMDB completo (w500 posters + w1280 backdrops + logos PNG) em Filmes e Séries com cache SQLite
 * - Carregamento paciente inicial aguardando Hero HD + fileiras prontas antes de revelar (zero gargalo)
 * - Fileira "Jogos de Hoje" integrada à Central de Esportes (/api/esportes)
 */
public class ProCinemaHomeHelper {

    public static final int MODE_HOME = 0;
    public static final int MODE_MOVIES = 1;
    public static final int MODE_SERIES = 2;

    private static final String ESPORTES_API = "https://surubim-online.vercel.app/api/esportes";

    public interface HostCallbacks {
        void onFocusSidebar();
        void onOpenCategory(int type);
        void onOpenSports();
        void onOpenPair();
        void onOpenContinueItem(CatalogDb.Item it);
        void onOpenDetails(CatalogDb.Item it);
        void onShowContinueOptions(CatalogDb.Item it);
        void onSyncLockChanged(boolean locked);
        default void onFirstSetupComplete() {}
    }

    private final Activity act;
    private final HostCallbacks cb;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Interpolator smoothInterp = (Build.VERSION.SDK_INT >= 21) ? new PathInterpolator(0.22f, 1f, 0.36f, 1f) : new DecelerateInterpolator(2.0f);

    // Cache em RAM dedicado para backdrops HD 1280x720 medido em KB (seguro em TVs 1 GB RAM)
    private static final LruCache<String, Bitmap> HD_CACHE = new LruCache<String, Bitmap>(
            AppExecutors.isLowMemoryDevice() ? (8 * 1024) : (18 * 1024)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return (value != null && !value.isRecycled()) ? Math.max(1, value.getByteCount() / 1024) : 1;
        }
    };
    private static final java.util.concurrent.atomic.AtomicInteger SHADOW_GEN = new java.util.concurrent.atomic.AtomicInteger(0);
    private static final Handler MAIN_H = new Handler(Looper.getMainLooper());
    private static final DecelerateInterpolator SHARED_INTERP = new DecelerateInterpolator(1.8f);
    private static final class LazyRowEntry {
        final View section;
        final Runnable loader;
        boolean loaded = false;
        LazyRowEntry(View s, Runnable l) { this.section = s; this.loader = l; }
    }
    private static final int MAX_IMG_BYTES = 6 * 1024 * 1024;
    private final List<LazyRowEntry> pendingLazyRows = new ArrayList<>();
    private final Runnable lazyScrollFlush = this::flushVisibleLazyRows;
    private android.view.ViewTreeObserver.OnScrollChangedListener lazyScrollListener;

    private static byte[] readBoundedBytes(InputStream rawIn, int maxBytes) throws java.io.IOException {
        if (rawIn == null) return null;
        ByteArrayOutputStream baos = new ByteArrayOutputStream(32768);
        int total = 0;
        try (InputStream is = rawIn) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) return null;
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }

    private int currentMode = MODE_HOME;

    private FrameLayout rootStage;
    private ScrollView rowsScroll;
    private LinearLayout rowsContainer;

    // Hero dentro do ScrollView (rola junto e sai de cena ao descer)
    private FrameLayout heroStage;
    private FrameLayout heroImgClip;
    private View spotlightLeftFeather, heroBotFeather, heroLeftGrad, heroBotGrad;
    private LinearLayout heroInfoBox;
    private int screenWidthPx;
    private ImageView ivHeroBg;
    private ImageView ivHeroBgB;
    private boolean heroBgUseB = false;
    private ImageView ivHeroLogo;
    private TextView tvKidsBadge;
    private TextView tvHeroTitle;
    private TextView tvHeroMeta;
    private TextView tvHeroOverview;
    private LinearLayout heroBtnsBox;
    private TextView btnHeroPlay;
    private TextView btnHeroDetails;
    private LinearLayout dotsRow;
    private int heroExpandedH;
    private int heroCompactH;
    private boolean stageCompact = false;
    private ValueAnimator stageHeightAnim;
    // Ambient Glow Cinematográfico (luz ambiente viva extraída do banner em foco)
    private View ambientGlowView;
    private GradientDrawable ambientGlowDrawable;
    private int currentGlowColor = Color.parseColor("#D9A441");
    private ValueAnimator glowColorAnim;
    private static final LruCache<String, Integer> GLOW_COLOR_CACHE = new LruCache<>(64);
    private final ArgbEvaluator argbEval = new ArgbEvaluator();

    private Runnable pendingStagePreview;
    private boolean justLeftHero = false;
    private boolean stageShowingStreamingBrand = false;
    private String activeStreamingBrandKey = null;
    private CatalogDb.Item activeStagePreviewItem;
    private View lastFocusedContentView = null;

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
    private LinearLayout sportsSection;
    private LinearLayout sportsRow;
    private LinearLayout dynamicRowsBox;

    // Pílula discreta de sync em segundo plano
    private TextView tvBgSyncPill;

    // Overlay de carregamento paciente na abertura (espera Hero HD + fileiras)
    private FrameLayout initialLoaderOverlay;
    private TextView tvLoaderStatus;
    private boolean initialRevealDone = false;
    private int loadEpoch = 0;
    private long minLoaderUntilMs = 0L;
    private boolean userNavigatedRows = false;
    private final boolean[] modeWarmLoaded = { false, false, false };
    private final Map<String, CatalogDb.TmdbEntry> top10DetailsCache = new ConcurrentHashMap<>();

    // Overlay dedicado de 1º Download da lista
    private FrameLayout syncOverlay;
    private ImageView ivSyncBackdrop;
    private ImageView ivSyncLogo;
    private TextView tvSyncCountsLine;
    private TextView tvSyncProfileBadge;
    private TextView tvSyncTitle;
    private TextView tvSyncSub;
    private TextView tvSyncPct;
    private View syncBarFill;
    private TextView tvCountMovies;
    private TextView tvCountSeries;
    private TextView tvCountLive;
    private TextView tvSyncTip;
    private TextView btnSyncRetry;
    private int tipIdx = 0;
    private final String[] syncTips = {
        "Dica: na tela inicial, pressione a seta esquerda em qualquer fileira para abrir Busca e Categorias.",
        "Dica: no Top 10 em Alta, pare em cima de um título para ver a prévia expandida em HD.",
        "Dica: acompanhe os Jogos de Hoje ao vivo direto pela tela inicial ou pela aba Esportes.",
        "Dica: sua biblioteca fica salva localmente — a partir da próxima entrada, tudo abre instantaneamente."
    };
    private final Runnable syncTipTick = new Runnable() {
        @Override public void run() {
            if (act == null || act.isFinishing() || act.isDestroyed() || syncOverlay == null || syncOverlay.getVisibility() != View.VISIBLE) return;
            tipIdx = (tipIdx + 1) % syncTips.length;
            if (tvSyncTip != null) {
                tvSyncTip.animate().alpha(0f).setDuration(220L).withEndAction(() -> {
                    if (act == null || act.isFinishing() || act.isDestroyed() || tvSyncTip == null) return;
                    tvSyncTip.setText(syncTips[tipIdx]);
                    tvSyncTip.animate().alpha(1f).setDuration(280L).start();
                }).start();
            }
            handler.postDelayed(this, 4800L);
        }
    };
    private static volatile boolean anyAutoImportRunning = false;
    private volatile boolean autoImportRunning = false;
    private volatile boolean restartToProfilesAfterSync = false;

    public void startFirstAccessPreparation() {
        restartToProfilesAfterSync = true;
        if (syncOverlay != null) {
            if (rootStage != null) rootStage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            syncOverlay.setAlpha(1f);
            syncOverlay.setVisibility(View.VISIBLE);
            syncOverlay.setFocusable(true);
            syncOverlay.setClickable(true);
            if (tvSyncProfileBadge != null) tvSyncProfileBadge.setVisibility(View.GONE);
            if (tvSyncTitle != null) tvSyncTitle.setText("Preparando sua conta");
            if (tvSyncSub != null) tvSyncSub.setText("Baixando e organizando seu catálogo pela primeira vez. Nas próximas entradas, tudo abre na hora.");
            if (tvSyncCountsLine != null) tvSyncCountsLine.setText("Baixando catálogo...");
            updateSyncBar(5);
            syncOverlay.requestFocus();
        }
        autoImportAllMissingAsync(true, true, true, true);
    }

    public static boolean isCatalogUpdateRunning() {
        return silentShadowRunning || anyAutoImportRunning;
    }

    private final List<CatalogDb.Item> heroItems = new ArrayList<>();
    private CatalogDb.Item activeHeroItem = null;
    private int heroIdx = 0;

    private final Runnable autoCarouselTick = new Runnable() {
        @Override public void run() {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (!stageCompact && heroItems.size() > 1 && (syncOverlay == null || syncOverlay.getVisibility() != View.VISIBLE)) {
                heroIdx = (heroIdx + 1) % heroItems.size();
                bindHeroItem(heroItems.get(heroIdx), true, null);
                renderDots();
            }
            handler.postDelayed(this, 12000L);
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

        rowsScroll = new CinemaScrollView(act);
        rowsScroll.setVerticalScrollBarEnabled(false);
        rowsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rowsScroll.setBackgroundColor(Color.parseColor("#05070C"));
        rowsScroll.setClipChildren(true);
        rowsScroll.setClipToPadding(true);
        rowsScroll.setFocusable(false);
        rowsScroll.setFocusableInTouchMode(false);
        rowsScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        lazyScrollListener = () -> {
            if (act == null || act.isFinishing() || act.isDestroyed()) return;
            if (!pendingLazyRows.isEmpty()) {
                handler.removeCallbacks(lazyScrollFlush);
                handler.postDelayed(lazyScrollFlush, 90L);
            }
        };
        rowsScroll.getViewTreeObserver().addOnScrollChangedListener(lazyScrollListener);

        rowsContainer = new LinearLayout(act);
        rowsContainer.setOrientation(LinearLayout.VERTICAL);
        rowsContainer.setBackgroundColor(Color.TRANSPARENT);
        rowsContainer.setClipChildren(false);
        rowsContainer.setClipToPadding(false);
        rowsContainer.setPadding(0, 0, 0, dp(56));

        // ==================== PALCO FIXO NO TOPO ESTILO MAX (78% HERO <-> 44% DINÂMICO) ====================
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        heroExpandedH = Math.max(dp(420), Math.round(screenH * 0.84f));
        screenWidthPx = act.getResources().getDisplayMetrics().widthPixels;
        heroCompactH = Math.max(dp(248), Math.round(screenH * 0.50f));

        heroStage = new FrameLayout(act);
        // Fundo sólido idêntico ao das fileiras (#05070C) para fusão 100% invisível sem retângulo visível
        heroStage.setBackgroundColor(Color.parseColor("#05070C"));
        heroStage.setClipChildren(true);
        heroStage.setClipToPadding(true);
        if (Build.VERSION.SDK_INT >= 21) {
            heroStage.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
            heroStage.setClipToOutline(true);
        }

        // Container com recorte por hardware + camada interna de imagens + degradês de fusão por cima!
        heroImgClip = new FrameLayout(act);
        heroImgClip.setClipChildren(true);
        heroImgClip.setClipToPadding(true);
        if (Build.VERSION.SDK_INT >= 21) {
            heroImgClip.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
            heroImgClip.setClipToOutline(true);
        }

        // Camada exclusiva das 2 imagens de crossfade (bringToFront nunca cobre os degradês acima)
        FrameLayout heroImgLayer = new FrameLayout(act);
        heroImgLayer.setClipChildren(true);
        heroImgLayer.setClipToPadding(true);

        ivHeroBg = new FocalCropImageView(act, 0.14f);
        ivHeroBg.setAlpha(0f);
        heroImgLayer.addView(ivHeroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ivHeroBgB = new FocalCropImageView(act, 0.14f);
        ivHeroBgB.setAlpha(0f);
        heroImgLayer.addView(ivHeroBgB, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        heroImgClip.addView(heroImgLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Sem camadas duplicadas dentro de heroImgClip: leftGrad e botGrad únicos preservam nitidez total do banner

        // Sombra bem sutil no topo para acabamento cinematográfico
        View imgTopFeather = new View(act);
        imgTopFeather.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#5505070C"), Color.parseColor("#0005070C") }
        ));
        heroImgClip.addView(imgTopFeather, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36), Gravity.TOP));

        // Fusão suave na borda esquerda (ativa APENAS no modo Spotlight 16:9 compacto; oculta na Hero full-bleed!)
        spotlightLeftFeather = new View(act);
        spotlightLeftFeather.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#CC05070C"),
                        Color.parseColor("#6605070C"),
                        Color.parseColor("#1805070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        spotlightLeftFeather.setVisibility(View.GONE);
        heroImgClip.addView(spotlightLeftFeather, new FrameLayout.LayoutParams(
                dp(118), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // Fusão suave ampla na base da imagem (148dp na Hero, 76dp no Spotlight compacto para não comer a arte!)
        heroBotFeather = new View(act);
        heroBotFeather.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#E005070C"),
                        Color.parseColor("#8805070C"),
                        Color.parseColor("#2E05070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroImgClip.addView(heroBotFeather, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(148), Gravity.BOTTOM));

        heroStage.addView(heroImgClip, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP | Gravity.END));

        View leftGrad = new View(act);
        heroLeftGrad = leftGrad;
        leftGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#9605070C"),
                        Color.parseColor("#6E05070C"),
                        Color.parseColor("#3805070C"),
                        Color.parseColor("#1205070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroStage.addView(leftGrad, new FrameLayout.LayoutParams(
                Math.round(act.getResources().getDisplayMetrics().widthPixels * 0.50f),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // Aura de Ambient Glow Cinematográfico (ABAIXO do degradê inferior para fusão 100% invisível sem corte retangular!)
        ambientGlowDrawable = new GradientDrawable();
        ambientGlowDrawable.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        ambientGlowDrawable.setGradientCenter(0.18f, 0.34f);
        ambientGlowDrawable.setGradientRadius(Math.max(dp(320), Math.round(screenWidthPx * 0.40f)));
        applyAmbientGlowColor(currentGlowColor);
        ambientGlowView = new View(act);
        ambientGlowView.setBackground(ambientGlowDrawable);
        ambientGlowView.setClickable(false);
        ambientGlowView.setFocusable(false);
        heroStage.addView(ambientGlowView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Degradê inferior leve ancorado na base do palco (zero linha preta e baixo overdraw)
        View botGrad = new View(act);
        heroBotGrad = botGrad;
        botGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#B005070C"),
                        Color.parseColor("#3805070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroStage.addView(botGrad, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(heroCompactH * 0.48f), Gravity.BOTTOM));

        heroInfoBox = new LinearLayout(act);
        LinearLayout heroInfo = heroInfoBox;
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setGravity(Gravity.BOTTOM);
        heroInfo.setPadding(dp(82), dp(20), dp(36), dp(22));
        heroInfo.setClipChildren(false);
        heroInfo.setClipToPadding(false);

        ivHeroLogo = new ImageView(act);
        ivHeroLogo.setScaleType(ImageView.ScaleType.FIT_START);
        // Selo vibrante SURUBIM KIDS (visível apenas no Perfil Kids)
        tvKidsBadge = new TextView(act);
        tvKidsBadge.setText("SURUBIM KIDS  ·  ATÉ 10 ANOS");
        tvKidsBadge.setTextColor(Color.parseColor("#E0F2FE"));
        tvKidsBadge.setTextSize(11f);
        tvKidsBadge.setLetterSpacing(0.14f);
        tvKidsBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvKidsBadge.setPadding(dp(12), dp(4), dp(12), dp(4));
        GradientDrawable kbBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Color.parseColor("#CC0284C7"), Color.parseColor("#CC0D9488") });
        kbBg.setCornerRadius(dp(99));
        kbBg.setStroke(dp(1), Color.parseColor("#887DD3FC"));
        tvKidsBadge.setBackground(kbBg);
        tvKidsBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams kbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kbLp.bottomMargin = dp(8);
        heroInfo.addView(tvKidsBadge, kbLp);

        ivHeroLogo.setAdjustViewBounds(true);
        ivHeroLogo.setVisibility(View.GONE);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(316), dp(78));
        logoLp.gravity = Gravity.START;
        logoLp.bottomMargin = dp(10);
        heroInfo.addView(ivHeroLogo, logoLp);

        tvHeroTitle = new TextView(act);
        tvHeroTitle.setText("");
        tvHeroTitle.setTextColor(Color.parseColor("#F4FFFFFF"));
        tvHeroTitle.setTextSize(26f);
        tvHeroTitle.setMaxLines(2);
        tvHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroTitle.setShadowLayer(10f, 0f, 2f, Color.parseColor("#B0000000"));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(dp(380), ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.bottomMargin = dp(4);
        heroInfo.addView(tvHeroTitle, titleLp);

        tvHeroMeta = new TextView(act);
        tvHeroMeta.setText("");
        tvHeroMeta.setTextColor(Color.parseColor("#C8FFFFFF"));
        tvHeroMeta.setTextSize(12f);
        tvHeroMeta.setLetterSpacing(0.02f);
        tvHeroMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvHeroMeta.setPadding(0, dp(4), 0, dp(6));
        heroInfo.addView(tvHeroMeta);

        tvHeroOverview = new TextView(act);
        tvHeroOverview.setText("");
        tvHeroOverview.setTextColor(Color.parseColor("#A8FFFFFF"));
        tvHeroOverview.setTextSize(12.5f);
        tvHeroOverview.setMaxLines(2);
        tvHeroOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroOverview.setLineSpacing(dp(2), 1f);
        heroInfo.addView(tvHeroOverview, new LinearLayout.LayoutParams(dp(380), ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botões empilhados estilo Max (SEM setas! Esquerda/Direita trocam o destaque direto)
        heroBtnsBox = new LinearLayout(act);
        heroBtnsBox.setOrientation(LinearLayout.VERTICAL);
        heroBtnsBox.setPadding(0, dp(14), 0, dp(4));
        heroBtnsBox.setClipChildren(false);
        heroBtnsBox.setClipToPadding(false);

        final View.OnKeyListener heroCarouselKeys = (v, keyCode, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (heroItems.size() > 1) stepHero(1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (heroItems.size() > 1 && heroIdx > 0) {
                    stepHero(-1);
                    return true;
                }
                return handleLeftToSidebar(v, keyCode, ev);
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (v == btnHeroPlay && btnHeroDetails != null && btnHeroDetails.getVisibility() == View.VISIBLE) {
                    btnHeroDetails.requestFocus();
                    return true;
                }
                if (v == btnHeroDetails) return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (v == btnHeroDetails && btnHeroPlay != null && btnHeroPlay.getVisibility() == View.VISIBLE) {
                    btnHeroPlay.requestFocus();
                    return true;
                }
                if (v == btnHeroPlay) {
                    focusFirstShelfCard();
                    return true;
                }
            }
            return false;
        };

        btnHeroDetails = makeHeroActionBtn("ⓘ  Ir para o título", false);
        btnHeroDetails.setOnKeyListener(heroCarouselKeys);
        btnHeroDetails.setOnFocusChangeListener((v, has) -> {
            styleHeroAction(btnHeroDetails, false, has);
            if (has) { lastFocusedContentView = btnHeroDetails; setStageCompact(false); }
        });
        btnHeroDetails.setOnClickListener(v -> {
            if (cb == null) return;
            if (activeHeroItem != null) cb.onOpenDetails(activeHeroItem);
            else cb.onOpenCategory(2);
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        dlp.bottomMargin = dp(8);
        heroBtnsBox.addView(btnHeroDetails, dlp);

        btnHeroPlay = makeHeroActionBtn("▶  Assistir agora", true);
        btnHeroPlay.setOnKeyListener(heroCarouselKeys);
        btnHeroPlay.setOnFocusChangeListener((v, has) -> {
            styleHeroAction(btnHeroPlay, true, has);
            if (has) { lastFocusedContentView = btnHeroPlay; setStageCompact(false); }
        });
        btnHeroPlay.setOnClickListener(v -> {
            if (cb == null) return;
            if (activeHeroItem != null) cb.onOpenContinueItem(activeHeroItem);
            else cb.onOpenCategory(1);
        });
        heroBtnsBox.addView(btnHeroPlay, new LinearLayout.LayoutParams(dp(186), dp(38)));

        heroInfo.addView(heroBtnsBox);

        heroStage.addView(heroInfo, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));

        // Bolinhas centralizadas na base do Hero (estilo Max)
        dotsRow = new LinearLayout(act);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams dotsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dotsLp.bottomMargin = dp(28);
        heroStage.addView(dotsRow, dotsLp);

        // ==================== FILEIRAS COM CAIXAS MAIORES E ZERO POLUIÇÃO ====================
        LinearLayout shelvesWrap = new LinearLayout(act);
        shelvesWrap.setOrientation(LinearLayout.VERTICAL);
        shelvesWrap.setBackgroundColor(Color.TRANSPARENT);
        shelvesWrap.setPadding(dp(76), dp(6), dp(40), dp(64));
        shelvesWrap.setClipChildren(false);
        shelvesWrap.setClipToPadding(false);

        // 1. Continuar Assistindo
        cwRow = new LinearLayout(act);
        cwSection = buildRowSection("Continuar Assistindo", cwRow);
        cwSection.setVisibility(View.GONE);
        shelvesWrap.addView(cwSection);

        // 2. Top 10 em Alta (Expansão retangular estilo Netflix!)
        top10Row = new LinearLayout(act);
        top10Section = buildRowSection("Top 10 em Alta", top10Row);
        top10Section.setVisibility(View.GONE);
        shelvesWrap.addView(top10Section);

        // 3. Serviços de Streaming
        streamingRow = new LinearLayout(act);
        streamingSection = buildRowSection("Serviços de Streaming", streamingRow);
        buildStreamingCards();
        shelvesWrap.addView(streamingSection);

        // 4. Filmes em Destaque (sem repetição com Top 10)
        moviesRow = new LinearLayout(act);
        moviesSection = buildRowSection("Filmes em Destaque", moviesRow);
        moviesSection.setVisibility(View.GONE);
        shelvesWrap.addView(moviesSection);

        // 5. Séries em Destaque (TMDB completo, sem repetição)
        seriesRow = new LinearLayout(act);
        seriesSection = buildRowSection("Séries em Destaque", seriesRow);
        seriesSection.setVisibility(View.GONE);
        shelvesWrap.addView(seriesSection);

        // 6. Categorias dinâmicas reais
        dynamicRowsBox = new LinearLayout(act);
        dynamicRowsBox.setOrientation(LinearLayout.VERTICAL);
        dynamicRowsBox.setClipChildren(false);
        dynamicRowsBox.setClipToPadding(false);
        shelvesWrap.addView(dynamicRowsBox);

        // 7. Jogos de Hoje (Central de Esportes ao vivo na Home!)
        sportsRow = new LinearLayout(act);
        sportsSection = buildRowSection("Jogos de Hoje · Ao Vivo", sportsRow);
        sportsSection.setVisibility(View.GONE);
        shelvesWrap.addView(sportsSection);

        rowsContainer.addView(shelvesWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rowsScroll.addView(rowsContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Palco Hero FIXO no topo + Fileiras rolando abaixo com transição suave de altura (78% <-> 44%)
        FrameLayout.LayoutParams heroStageLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heroExpandedH, Gravity.TOP);
        heroStageLp.leftMargin = 0;
        rootStage.addView(heroStage, heroStageLp);

        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        scrollLp.leftMargin = 0;
        scrollLp.topMargin = heroExpandedH - dp(14);
        rootStage.addView(rowsScroll, scrollLp);

        // Pílula discreta de sync em segundo plano
        tvBgSyncPill = new TextView(act);
        tvBgSyncPill.setTextColor(Color.parseColor("#E2E8F0"));
        tvBgSyncPill.setTextSize(12f);
        tvBgSyncPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvBgSyncPill.setPadding(dp(14), dp(7), dp(14), dp(7));
        GradientDrawable bgPill = new GradientDrawable();
        bgPill.setColor(Color.parseColor("#E60D121D"));
        bgPill.setCornerRadius(dp(99));
        bgPill.setStroke(dp(1), Color.parseColor("#44FFFFFF"));
        tvBgSyncPill.setBackground(bgPill);
        tvBgSyncPill.setVisibility(View.GONE);
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        pillLp.topMargin = dp(18);
        pillLp.rightMargin = dp(104);
        rootStage.addView(tvBgSyncPill, pillLp);

        // Loader paciente inicial (aguarda Hero HD + fileiras prontas para entrada suave sem gargalo)
        initialLoaderOverlay = buildInitialLoaderOverlay();
        rootStage.addView(initialLoaderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Overlay dedicado de 1º Download
        syncOverlay = buildFirstSyncOverlay();
        syncOverlay.setVisibility(View.GONE);
        rootStage.addView(syncOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return rootStage;
    }

    private FrameLayout buildInitialLoaderOverlay() {
        FrameLayout ov = new FrameLayout(act);
        ov.setBackgroundColor(Color.parseColor("#05070C"));
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(act);
        logo.setImageResource(R.drawable.ic_brand_s_gold);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(54), dp(54));
        llp.bottomMargin = dp(18);
        box.addView(logo, llp);

        ProgressBar pb = new ProgressBar(act);
        pb.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#F1F5F9")));
        }
        box.addView(pb, new LinearLayout.LayoutParams(dp(28), dp(28)));

        tvLoaderStatus = new TextView(act);
        tvLoaderStatus.setText("Aguarde...");
        tvLoaderStatus.setGravity(Gravity.CENTER);
        tvLoaderStatus.setSingleLine(true);
        tvLoaderStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvLoaderStatus.setTextSize(13.5f);
        tvLoaderStatus.setLetterSpacing(0.08f);
        tvLoaderStatus.setPadding(0, dp(14), 0, 0);
        box.addView(tvLoaderStatus, new LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT));

        ov.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return ov;
    }

    private Boolean lastLoadedKidsMode = null;

    public void enterFromProfileWithWarmup(long minWarmMs) {
        userNavigatedRows = false;
        boolean nowKids = ProfileManager.isKidsMode(act);
        // Se a vinheta inicial de 10s ja aqueceu este mesmo perfil/modo, evita recarregar e sobrecarregar a API!
        if (lastLoadedKidsMode != null && lastLoadedKidsMode.booleanValue() == nowKids && modeWarmLoaded[currentMode]) {
            long quickMs = Math.min(900L, Math.max(0L, minWarmMs));
            if (quickMs > 0L) {
                showPatientLoader("Preparando seu cinema...", quickMs);
                handler.postDelayed(this::revealInitialStageSmooth, quickMs);
            } else {
                revealInitialStageSmooth();
            }
            return;
        }
        if (lastLoadedKidsMode == null || lastLoadedKidsMode.booleanValue() != nowKids) {
            modeWarmLoaded[0] = false;
            modeWarmLoaded[1] = false;
            modeWarmLoaded[2] = false;
        } else {
            modeWarmLoaded[currentMode] = false;
        }
        showPatientLoader(nowKids ? "Preparando o Perfil Kids..." : "Preparando seu perfil...", Math.max(1100L, minWarmMs));
        loadRowsAsync();
    }

    private void showPatientLoader(String message) {
        showPatientLoader(message, 0L);
    }

    private void showPatientLoader(String message, long minWarmMs) {
        initialRevealDone = false;
        minLoaderUntilMs = (minWarmMs > 0L) ? (System.currentTimeMillis() + minWarmMs) : 0L;
        if (tvLoaderStatus != null) tvLoaderStatus.setText(message);
        if (initialLoaderOverlay != null) {
            if (heroStage != null) heroStage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            if (rowsScroll != null) rowsScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            initialLoaderOverlay.animate().cancel();
            initialLoaderOverlay.setAlpha(1f);
            initialLoaderOverlay.setVisibility(View.VISIBLE);
        }
    }

    private void revealInitialStageSmooth() {
        if (initialRevealDone) return;
        long now = System.currentTimeMillis();
        if (minLoaderUntilMs > now && initialLoaderOverlay != null && initialLoaderOverlay.getVisibility() == View.VISIBLE) {
            long wait = Math.min(4000L, minLoaderUntilMs - now);
            handler.removeCallbacks(delayedRevealTick);
            handler.postDelayed(delayedRevealTick, wait);
            return;
        }
        initialRevealDone = true;
        minLoaderUntilMs = 0L;
        final Runnable unlockAndFocusHero = () -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (syncOverlay == null || syncOverlay.getVisibility() != View.VISIBLE) {
                if (heroStage != null) heroStage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                if (rowsScroll != null) {
                    rowsScroll.setDescendantFocusability(stageCompact
                            ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                            : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                }
            }
            ensureHeroFocusIfAtTop();
        };
        if (initialLoaderOverlay != null && initialLoaderOverlay.getVisibility() == View.VISIBLE) {
            initialLoaderOverlay.animate().cancel();
            initialLoaderOverlay.animate().alpha(0f).setDuration(260L).setInterpolator(smoothInterp).withEndAction(() -> {
                initialLoaderOverlay.setVisibility(View.GONE);
                unlockAndFocusHero.run();
            }).start();
        } else {
            unlockAndFocusHero.run();
        }
    }

    private final Runnable delayedRevealTick = this::revealInitialStageSmooth;

    private long lastHeroStepMs = 0L;

    private void stepHero(int delta) {
        int sz = heroItems.size();
        if (sz <= 1) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastHeroStepMs < 180L) return;
        lastHeroStepMs = now;
        heroIdx = ((heroIdx + delta) % sz + sz) % sz;
        CatalogDb.Item nextIt = heroItems.get(heroIdx);
        if (nextIt == null) return;
        bindHeroItem(nextIt, true, null);
        renderDots();
        handler.removeCallbacks(autoCarouselTick);
        handler.postDelayed(autoCarouselTick, 11000L);
    }

    private GradientDrawable heroBtnPriFoc, heroBtnPriIdle, heroBtnSecFoc, heroBtnSecIdle;

    private void ensureHeroBtnDrawables() {
        if (heroBtnPriFoc != null) return;
        float r = dp(11);
        heroBtnPriFoc = new GradientDrawable();
        heroBtnPriFoc.setCornerRadius(r);
        heroBtnPriFoc.setColor(Color.parseColor("#FFFFFF"));

        heroBtnPriIdle = new GradientDrawable();
        heroBtnPriIdle.setCornerRadius(r);
        heroBtnPriIdle.setColor(Color.parseColor("#D6E2F0"));

        heroBtnSecFoc = new GradientDrawable();
        heroBtnSecFoc.setCornerRadius(r);
        heroBtnSecFoc.setColor(Color.parseColor("#38FFFFFF"));
        heroBtnSecFoc.setStroke(dp(1), Color.parseColor("#CCFFFFFF"));

        heroBtnSecIdle = new GradientDrawable();
        heroBtnSecIdle.setCornerRadius(r);
        heroBtnSecIdle.setColor(Color.TRANSPARENT);
    }

    private void styleHeroAction(TextView tv, boolean primary, boolean focused) {
        ensureHeroBtnDrawables();
        if (primary) {
            tv.setBackground(focused ? heroBtnPriFoc : heroBtnPriIdle);
            tv.setTextColor(Color.parseColor("#05070C"));
        } else {
            tv.setBackground(focused ? heroBtnSecFoc : heroBtnSecIdle);
            tv.setTextColor(Color.parseColor(focused ? "#FFFFFF" : "#E2E8F0"));
        }
        tv.animate().cancel();
        tv.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                .setDuration(180L).setInterpolator(smoothInterp).start();
    }

    private void setStageCompact(final boolean compact) {
        if (stageCompact == compact) return;
        stageCompact = compact;
        if (stageHeightAnim != null) {
            stageHeightAnim.cancel();
            stageHeightAnim = null;
        }

        // Arquitetura Spotlight 16:9 (60 FPS reais em 1 GB RAM):
        // - Hero (topo): palco full-bleed 70% limpo
        // - Fileiras (compacto): palco 44% com prévia 16:9 exata no canto superior direito (zero corte de rostos!)
        //   e fileiras sobre fundo sólido #05070C (zero overdraw!)
        // - Transição 100% na GPU via translationY (ZERO requestLayout() por frame!)
        final int targetStageH = compact ? heroCompactH : heroExpandedH;
        final int targetTop = compact ? (heroCompactH - dp(8)) : (heroExpandedH - dp(14));
        final int curTop = (rowsScroll != null && rowsScroll.getLayoutParams() instanceof FrameLayout.LayoutParams)
                ? ((FrameLayout.LayoutParams) rowsScroll.getLayoutParams()).topMargin
                : (compact ? (heroExpandedH - dp(14)) : (heroCompactH - dp(8)));

        if (heroStage != null && heroStage.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) heroStage.getLayoutParams();
            slp.height = targetStageH;
            heroStage.setLayoutParams(slp);
        }

        if (heroImgClip != null && heroImgClip.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) heroImgClip.getLayoutParams();
            if (compact) {
                int spotW = Math.min(Math.round(screenWidthPx * 0.72f), Math.round(heroCompactH * 16f / 9f));
                clp.width = spotW;
                clp.height = heroCompactH;
                clp.gravity = Gravity.TOP | Gravity.END;
                if (spotlightLeftFeather != null) spotlightLeftFeather.setVisibility(View.VISIBLE);
                if (heroBotFeather != null && heroBotFeather.getLayoutParams() != null) {
                    heroBotFeather.getLayoutParams().height = dp(76);
                    heroBotFeather.requestLayout();
                }
            } else {
                clp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                clp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                clp.gravity = Gravity.TOP | Gravity.END;
                if (spotlightLeftFeather != null) spotlightLeftFeather.setVisibility(View.GONE);
                if (heroBotFeather != null && heroBotFeather.getLayoutParams() != null) {
                    heroBotFeather.getLayoutParams().height = dp(148);
                    heroBotFeather.requestLayout();
                }
            }
            heroImgClip.setLayoutParams(clp);
        }

        if (compact) {
            justLeftHero = true;
            handler.removeCallbacks(autoCarouselTick);
            if (ivHeroBg != null) { ivHeroBg.animate().cancel(); ivHeroBg.setScaleX(1.0f); ivHeroBg.setScaleY(1.0f); }
            if (ivHeroBgB != null) { ivHeroBgB.animate().cancel(); ivHeroBgB.setScaleX(1.0f); ivHeroBgB.setScaleY(1.0f); }
            if (heroBtnsBox != null) heroBtnsBox.setVisibility(View.GONE);
            if (dotsRow != null) dotsRow.setVisibility(View.GONE);
            if (tvHeroOverview != null) tvHeroOverview.setMaxLines(2);
            if (heroInfoBox != null && heroInfoBox.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams ilp = (FrameLayout.LayoutParams) heroInfoBox.getLayoutParams();
                ilp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                ilp.gravity = Gravity.BOTTOM;
                heroInfoBox.setLayoutParams(ilp);
                heroInfoBox.setGravity(Gravity.BOTTOM);
                heroInfoBox.setPadding(dp(82), dp(8), dp(36), dp(12));
            }
            if (ivHeroLogo != null && ivHeroLogo.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) ivHeroLogo.getLayoutParams();
                llp.width = dp(324);
                llp.height = dp(84);
                llp.bottomMargin = dp(24);
                ivHeroLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ivHeroLogo.setLayoutParams(llp);
            }
            if (tvHeroTitle != null && tvHeroTitle.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) tvHeroTitle.getLayoutParams();
                tlp.bottomMargin = dp(14);
                tvHeroTitle.setTextSize(28f);
                tvHeroTitle.setLayoutParams(tlp);
            }
        } else {
            justLeftHero = false;
            stageShowingStreamingBrand = false;
            activeStreamingBrandKey = null;
            if (rowsScroll != null) rowsScroll.setBackgroundColor(Color.parseColor("#05070C"));
            if (heroInfoBox != null) heroInfoBox.setVisibility(View.VISIBLE);
            if (heroLeftGrad != null) heroLeftGrad.setVisibility(View.VISIBLE);
            if (heroBotGrad != null && heroBotGrad.getLayoutParams() != null) {
                heroBotGrad.getLayoutParams().height = Math.round(heroCompactH * 0.48f);
                heroBotGrad.requestLayout();
            }
            if (pendingStagePreview != null) {
                handler.removeCallbacks(pendingStagePreview);
                pendingStagePreview = null;
            }
            if (heroBtnsBox != null) heroBtnsBox.setVisibility(View.VISIBLE);
            if (dotsRow != null) dotsRow.setVisibility(View.VISIBLE);
            if (tvHeroOverview != null) tvHeroOverview.setMaxLines(2);
            if (heroInfoBox != null && heroInfoBox.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams ilp = (FrameLayout.LayoutParams) heroInfoBox.getLayoutParams();
                ilp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                ilp.gravity = Gravity.BOTTOM;
                heroInfoBox.setLayoutParams(ilp);
                heroInfoBox.setGravity(Gravity.BOTTOM);
                heroInfoBox.setPadding(dp(82), dp(20), dp(36), dp(22));
            }
            if (ivHeroLogo != null && ivHeroLogo.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) ivHeroLogo.getLayoutParams();
                llp.width = dp(316);
                llp.height = dp(78);
                llp.bottomMargin = dp(10);
                ivHeroLogo.setScaleType(ImageView.ScaleType.FIT_START);
                ivHeroLogo.setLayoutParams(llp);
            }
            if (tvHeroTitle != null && tvHeroTitle.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) tvHeroTitle.getLayoutParams();
                tlp.bottomMargin = dp(4);
                tvHeroTitle.setTextSize(26f);
                tvHeroTitle.setLayoutParams(tlp);
            }
            velvetScrollV(0);
            if (!heroItems.isEmpty()) {
                CatalogDb.Item hIt = heroItems.get(heroIdx % heroItems.size());
                if (activeStagePreviewItem != hIt) {
                    clearStaleStageBackdropImmediate();
                    bindHeroItem(hIt, false, null);
                }
                handler.removeCallbacks(autoCarouselTick);
                handler.postDelayed(autoCarouselTick, 11000L);
            }
        }

        if (rowsScroll != null && rowsScroll.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams rlp = (FrameLayout.LayoutParams) rowsScroll.getLayoutParams();
            rlp.topMargin = targetTop;
            rowsScroll.setLayoutParams(rlp);
            float startTy = curTop - targetTop;
            rowsScroll.animate().cancel();
            rowsScroll.setTranslationY(startTy);
            rowsScroll.animate().translationY(0f).setDuration(220L).setInterpolator(smoothInterp).start();
        }
    }

    private void focusFirstShelfCard() {
        List<View> shelves = getOrderedVisibleShelves();
        if (shelves.isEmpty()) return;
        final View firstShelf = shelves.get(0);
        userNavigatedRows = true;
        if (rowsScroll != null) {
            rowsScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            rowsScroll.scrollTo(0, 0);
        }
        setStageCompact(true);
        focusFirstCardOfShelf(firstShelf);
        if (rowsScroll != null) {
            rowsScroll.post(() -> {
                if (!act.isFinishing() && !act.isDestroyed() && rowsScroll != null) {
                    rowsScroll.scrollTo(0, 0);
                }
            });
        }
    }

    public boolean isStageCompact() {
        return stageCompact;
    }

    public boolean isHeroFocused() {
        return (btnHeroPlay != null && btnHeroPlay.hasFocus())
                || (btnHeroDetails != null && btnHeroDetails.hasFocus());
    }

    public boolean isRowsFocused() {
        return rowsScroll != null && rowsScroll.hasFocus();
    }

    public void ensureHeroFocusIfAtTop() {
        if (act.isFinishing() || act.isDestroyed()) return;
        if (stageCompact || userNavigatedRows) return;
        if (syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) return;
        if (initialLoaderOverlay != null && initialLoaderOverlay.getVisibility() == View.VISIBLE) return;
        if (isRowsFocused() || isHeroFocused()) return;
        if (heroStage != null) heroStage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (rowsScroll != null) rowsScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (btnHeroPlay != null && btnHeroPlay.getVisibility() == View.VISIBLE) {
            btnHeroPlay.post(() -> {
                if (!act.isFinishing() && !act.isDestroyed() && !stageCompact && !userNavigatedRows
                        && !isRowsFocused() && !isHeroFocused() && btnHeroPlay != null) {
                    btnHeroPlay.requestFocus();
                }
            });
        }
    }

    public boolean handleHeroKeyWhenFocusLost(int keyCode) {
        if (stageCompact || userNavigatedRows || isRowsFocused()) return false;
        if (syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) return false;
        if (initialLoaderOverlay != null && initialLoaderOverlay.getVisibility() == View.VISIBLE) return false;
        if (btnHeroPlay != null && btnHeroPlay.getVisibility() == View.VISIBLE) {
            if (heroStage != null) heroStage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            btnHeroPlay.requestFocus();
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (heroItems.size() > 1) stepHero(1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (heroItems.size() > 1 && heroIdx > 0) {
                stepHero(-1);
                return true;
            }
            if (cb != null) cb.onFocusSidebar();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            focusFirstShelfCard();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return true;
        }
        return false;
    }

    public void expandHeroAndFocusPlay() {
        userNavigatedRows = false;
        if (rowsScroll != null) {
            rowsScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        setStageCompact(false);
        velvetScrollV(0);
        if (btnHeroPlay != null) {
            btnHeroPlay.post(() -> {
                if (btnHeroPlay != null && !act.isFinishing() && !act.isDestroyed()) {
                    btnHeroPlay.requestFocus();
                }
            });
        }
    }

    private boolean isCardInTopVisibleShelf(View v) {
        if (v == null) return false;
        View topSec = null;
        LinearLayout[] secs = { cwSection, top10Section, streamingSection, moviesSection, seriesSection };
        for (LinearLayout s : secs) {
            if (s != null && s.getVisibility() == View.VISIBLE) { topSec = s; break; }
        }
        if (topSec == null && dynamicRowsBox != null && dynamicRowsBox.getChildCount() > 0) {
            topSec = dynamicRowsBox.getChildAt(0);
        }
        if (topSec == null) return false;
        android.view.ViewParent p = v.getParent();
        while (p != null) {
            if (p == topSec) return true;
            p = p.getParent();
        }
        return false;
    }

    private boolean isCardInBottomVisibleShelf(View v) {
        if (v == null) return false;
        View botSec = null;
        if (sportsSection != null && sportsSection.getVisibility() == View.VISIBLE) {
            botSec = sportsSection;
        } else if (dynamicRowsBox != null && dynamicRowsBox.getChildCount() > 0) {
            for (int k = dynamicRowsBox.getChildCount() - 1; k >= 0; k--) {
                View ch = dynamicRowsBox.getChildAt(k);
                if (ch != null && ch.getVisibility() == View.VISIBLE) { botSec = ch; break; }
            }
        }
        if (botSec == null) {
            LinearLayout[] secs = { seriesSection, moviesSection, streamingSection, top10Section, cwSection };
            for (LinearLayout s : secs) {
                if (s != null && s.getVisibility() == View.VISIBLE) { botSec = s; break; }
            }
        }
        if (botSec == null) return false;
        android.view.ViewParent p = v.getParent();
        while (p != null) {
            if (p == botSec) return true;
            p = p.getParent();
        }
        return false;
    }

    public void restoreLastFocus() {
        if (lastFocusedContentView != null && lastFocusedContentView.isShown()) {
            if (lastFocusedContentView.requestFocus()) return;
        }
        if (btnHeroPlay != null && btnHeroPlay.getVisibility() == View.VISIBLE) {
            btnHeroPlay.requestFocus();
        } else {
            focusFirstShelfCard();
        }
    }

    private void previewItemOnStage(final CatalogDb.Item it, final List<CatalogDb.Item> rowItems, final int idx) {
        final boolean leavingHero = !stageCompact || justLeftHero;
        setStageCompact(true);
        justLeftHero = false;
        if (it == null || it.type == 0) {
            if (stageShowingStreamingBrand) {
                stageShowingStreamingBrand = false;
                activeStreamingBrandKey = null;
                setHeroImgClipFullBleed(false);
            }
            return;
        }
        // Pré-aquecimento adaptativo: em TVs <= 2 GB (ex.: TCL), limita a +1 à frente para evitar picos de RAM/CPU na rolagem rápida
        boolean lowMem = AppExecutors.isLowMemoryDevice();
        prefetchStageForItem(it);
        if (rowItems != null) {
            int ahead = lowMem ? 1 : 3;
            for (int k = 1; k <= ahead; k++) {
                if (idx + k < rowItems.size()) prefetchStageForItem(rowItems.get(idx + k));
            }
            if (!lowMem && idx - 1 >= 0 && idx - 1 < rowItems.size()) {
                prefetchStageForItem(rowItems.get(idx - 1));
            }
        }
        if (pendingStagePreview != null) handler.removeCallbacks(pendingStagePreview);
        pendingStagePreview = () -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            bindStageVisual(it, true, null);
        };
        if (leavingHero) {
            // Troca imediata (0ms) ao sair do Hero principal para a primeira fileira — elimina o flash do banner antigo
            pendingStagePreview.run();
        } else {
            handler.postDelayed(pendingStagePreview, 110L);
        }
    }

    private void setHeroImgClipFullBleed(boolean fullBleed) {
        if (heroImgClip == null || !(heroImgClip.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        final boolean isStreamingShowcase = fullBleed && stageCompact;
        final int streamStageH = Math.round(act.getResources().getDisplayMetrics().heightPixels * 0.65f);

        if (heroStage != null && heroStage.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) heroStage.getLayoutParams();
            int wantStageH = isStreamingShowcase ? streamStageH : (stageCompact ? heroCompactH : heroExpandedH);
            if (slp.height != wantStageH) {
                slp.height = wantStageH;
                heroStage.setLayoutParams(slp);
            }
        }

        if (rowsScroll != null) {
            rowsScroll.setBackgroundColor(isStreamingShowcase ? Color.TRANSPARENT : Color.parseColor("#05070C"));
        }

        FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) heroImgClip.getLayoutParams();
        if (fullBleed || !stageCompact) {
            clp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            clp.height = isStreamingShowcase ? streamStageH : (stageCompact ? heroCompactH : ViewGroup.LayoutParams.MATCH_PARENT);
            clp.gravity = Gravity.TOP | Gravity.END;
            if (spotlightLeftFeather != null) spotlightLeftFeather.setVisibility(View.GONE);
        } else {
            int spotW = Math.min(Math.round(screenWidthPx * 0.72f), Math.round(heroCompactH * 16f / 9f));
            clp.width = spotW;
            clp.height = heroCompactH;
            clp.gravity = Gravity.TOP | Gravity.END;
            if (spotlightLeftFeather != null) spotlightLeftFeather.setVisibility(View.VISIBLE);
        }
        heroImgClip.setLayoutParams(clp);

        // No modo Streaming Hub: arte Full HD estende suavemente por trás do título "Serviços de Streaming" até o meio dos cards com fusão orgânica!
        if (heroInfoBox != null) {
            heroInfoBox.setVisibility(isStreamingShowcase ? View.GONE : View.VISIBLE);
        }
        if (heroLeftGrad != null) {
            heroLeftGrad.setVisibility(isStreamingShowcase ? View.GONE : View.VISIBLE);
        }
        if (heroBotFeather != null && heroBotFeather.getLayoutParams() != null) {
            heroBotFeather.getLayoutParams().height = isStreamingShowcase ? dp(115) : (stageCompact ? dp(76) : dp(148));
            heroBotFeather.requestLayout();
        }
        if (heroBotGrad != null && heroBotGrad.getLayoutParams() != null) {
            heroBotGrad.getLayoutParams().height = isStreamingShowcase
                    ? Math.round(streamStageH * 0.44f)
                    : Math.round(heroCompactH * 0.48f);
            heroBotGrad.requestLayout();
        }
    }

    private void fadeOutStaleStageBackdrop() {
        lastAppliedHeroUrl = null;
        if (ivHeroBg != null && ivHeroBg.getAlpha() > 0.02f) {
            startHeroBgFade(ivHeroBg, ivHeroBg.getAlpha(), 0f, 120L);
        }
        if (ivHeroBgB != null && ivHeroBgB.getAlpha() > 0.02f) {
            startHeroBgFade(ivHeroBgB, ivHeroBgB.getAlpha(), 0f, 120L);
        }
    }

    private void clearStaleStageBackdropImmediate() {
        stageSwapSeq++;
        lastAppliedHeroUrl = null;
        if (ivHeroBg != null) {
            cancelHeroBgAnims(ivHeroBg);
            ivHeroBg.setAlpha(0f);
        }
        if (ivHeroBgB != null) {
            cancelHeroBgAnims(ivHeroBgB);
            ivHeroBgB.setAlpha(0f);
        }
        if (ivHeroLogo != null) {
            ivHeroLogo.animate().cancel();
            ivHeroLogo.setVisibility(View.GONE);
        }
        if (tvHeroTitle != null) tvHeroTitle.setText("");
        if (tvHeroMeta != null) tvHeroMeta.setText("");
        if (tvHeroOverview != null) tvHeroOverview.setText("");
    }

    private void previewStreamingOnStage(final int heroResId, final int brandColor) {
        if (act.isFinishing() || act.isDestroyed()) return;
        if (pendingStagePreview != null) {
            handler.removeCallbacks(pendingStagePreview);
            pendingStagePreview = null;
        }
        setStageCompact(true);
        justLeftHero = false;
        activeStagePreviewItem = null;
        stageShowingStreamingBrand = true;
        final String brandKey = "brand_hero_" + heroResId;
        if (brandKey.equals(activeStreamingBrandKey)) return;
        activeStreamingBrandKey = brandKey;

        // Preenche 100% da área superior com a arte limpa do streaming (sem nome/legenda à esquerda e sombra inferior rebaixada)
        setHeroImgClipFullBleed(true);
        animateAmbientGlowTo(brandColor);

        final int mySeq = ++stageSwapSeq;
        final Runnable applyBrandBmp = () -> {
            if (mySeq != stageSwapSeq || act.isFinishing() || act.isDestroyed()) return;
            Bitmap bmp = HD_CACHE.get(brandKey);
            if (bmp == null || bmp.isRecycled()) return;
            final ImageView incoming = heroBgUseB ? ivHeroBgB : ivHeroBg;
            final ImageView outgoing = heroBgUseB ? ivHeroBg : ivHeroBgB;
            heroBgUseB = !heroBgUseB;

            lastAppliedHeroUrl = brandKey;
            cancelHeroBgAnims(incoming);
            incoming.setImageBitmap(bmp);
            incoming.setScaleX(1.0f);
            incoming.setScaleY(1.0f);
            incoming.setAlpha(0f);
            incoming.bringToFront();

            startHeroBgFade(incoming, 0f, 0.98f, 240L);
            if (outgoing != null && outgoing != incoming) {
                startHeroBgFade(outgoing, outgoing.getAlpha(), 0f, 200L);
            }
        };

        Bitmap cached = HD_CACHE.get(brandKey);
        if (cached != null && !cached.isRecycled()) {
            applyBrandBmp.run();
            return;
        }
        if (!HD_IN_FLIGHT.add(brandKey)) {
            AppExecutors.io(() -> {
                for (int w = 0; w < 15; w++) {
                    if (mySeq != stageSwapSeq) return;
                    Bitmap ready = HD_CACHE.get(brandKey);
                    if (ready != null && !ready.isRecycled()) {
                        MAIN_H.post(applyBrandBmp);
                        return;
                    }
                    if (!HD_IN_FLIGHT.contains(brandKey)) break;
                    try { Thread.sleep(60L); } catch (InterruptedException ignored) { break; }
                }
                if (mySeq == stageSwapSeq) {
                    MAIN_H.post(applyBrandBmp);
                }
            });
            return;
        }
        AppExecutors.io(() -> {
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = AppExecutors.isLowMemoryDevice()
                        ? Bitmap.Config.RGB_565
                        : Bitmap.Config.ARGB_8888;
                opts.inScaled = false;
                Bitmap bmp = BitmapFactory.decodeResource(act.getResources(), heroResId, opts);
                if (bmp != null) {
                    HD_CACHE.put(brandKey, bmp);
                }
            } catch (Throwable ignored) {
            } finally {
                HD_IN_FLIGHT.remove(brandKey);
            }
            MAIN_H.post(applyBrandBmp);
        });
    }

    private void prefetchStageForItem(final CatalogDb.Item it) {
        if (it == null || it.type == 0 || act.isFinishing() || act.isDestroyed() || CatalogDb.isPlaybackActive()) return;
        final String cn = CatalogDb.stripYear2000(
                it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
        TmdbClient.prefetchTitleLogoAsync(act, it.type, cn, it.grp);
        TmdbClient.fetchDetailsFast(act, it.type, cn, it.grp, entry -> {
            if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
                prefetchHdIntoCache(entry.backdrop);
                prefetchCardBackdropIntoCache(act, entry.backdrop);
            }
        });
    }

    private int stageSwapSeq = 0;
    private ObjectAnimator heroBgFadeA = null;
    private ObjectAnimator heroBgFadeB = null;
    private String lastAppliedHeroUrl = null;

    private void cancelHeroBgAnims(ImageView target) {
        if (target == null) return;
        target.animate().cancel();
        if (target == ivHeroBg && heroBgFadeA != null) {
            heroBgFadeA.cancel();
            heroBgFadeA = null;
        } else if (target == ivHeroBgB && heroBgFadeB != null) {
            heroBgFadeB.cancel();
            heroBgFadeB = null;
        }
    }

    private void startHeroBgFade(ImageView target, float fromAlpha, float toAlpha, long durMs) {
        if (target == null) return;
        cancelHeroBgAnims(target);
        ObjectAnimator anim = ObjectAnimator.ofFloat(target, "alpha", fromAlpha, toAlpha);
        anim.setDuration(durMs);
        anim.setInterpolator(smoothInterp);
        if (target == ivHeroBg) heroBgFadeA = anim;
        else if (target == ivHeroBgB) heroBgFadeB = anim;
        anim.start();
    }

    private void crossfadeHeroBackdrop(final String backdropUrl, final boolean animate, final Runnable onReady) {
        if (backdropUrl == null || backdropUrl.isEmpty()) {
            if (onReady != null) onReady.run();
            return;
        }
        final int mySeq = ++stageSwapSeq;
        final String hdUrl = backdropUrl.replace("/t/p/w780", "/t/p/w1280").replace("/t/p/w500", "/t/p/w1280").replace("/t/p/w300", "/t/p/w1280");

        final Runnable applyBmp = () -> {
            if (mySeq != stageSwapSeq || act.isFinishing() || act.isDestroyed()) return;
            Bitmap bmp = HD_CACHE.get(hdUrl);
            if (bmp == null || bmp.isRecycled()) {
                if (onReady != null) onReady.run();
                return;
            }
            final ImageView incoming = heroBgUseB ? ivHeroBgB : ivHeroBg;
            final ImageView outgoing = heroBgUseB ? ivHeroBg : ivHeroBgB;
            heroBgUseB = !heroBgUseB;

            if (hdUrl.equals(lastAppliedHeroUrl) && outgoing != null && outgoing.getAlpha() > 0.85f) {
                heroBgUseB = !heroBgUseB; // mantém a camada já visível sem piscar
                if (onReady != null) onReady.run();
                return;
            }
            lastAppliedHeroUrl = hdUrl;
            updateAmbientGlowFromBitmap(hdUrl, bmp);
            cancelHeroBgAnims(incoming);
            incoming.setImageBitmap(bmp);
            incoming.setScaleX(!stageCompact && animate ? 1.045f : 1.0f);
            incoming.setScaleY(!stageCompact && animate ? 1.045f : 1.0f);
            incoming.setAlpha(animate ? 0f : 0.96f);
            incoming.bringToFront();

            if (animate) {
                // Efeito Cinema 100% GPU: crossfade sedoso com cancelamento seguro (ZERO tela preta!)
                long inDur = stageCompact ? 220L : 460L;
                long outDur = stageCompact ? 180L : 420L;
                startHeroBgFade(incoming, 0f, 0.96f, inDur);
                if (outgoing != null && outgoing != incoming) {
                    startHeroBgFade(outgoing, outgoing.getAlpha(), 0f, outDur);
                }
                if (!stageCompact) {
                    incoming.animate().scaleX(1.0f).scaleY(1.0f)
                            .setDuration(900L).setInterpolator(smoothInterp)
                            .withEndAction(() -> {
                                if (!stageCompact && !act.isFinishing() && !act.isDestroyed()) {
                                    incoming.animate().scaleX(1.028f).scaleY(1.028f).setDuration(11000L).start();
                                }
                            }).start();
                }
            } else {
                if (outgoing != null && outgoing != incoming) {
                    cancelHeroBgAnims(outgoing);
                    outgoing.setAlpha(0f);
                }
                if (!stageCompact) {
                    incoming.animate().scaleX(1.028f).scaleY(1.028f).setDuration(11000L).start();
                }
            }
            if (onReady != null) onReady.run();
        };

        Bitmap cached = HD_CACHE.get(hdUrl);
        if (cached != null && !cached.isRecycled()) {
            applyBmp.run();
            return;
        }

        AppExecutors.io(() -> {
            Bitmap bmp = readHdFromDisk(act, hdUrl);
            if (bmp != null) {
                HD_CACHE.put(hdUrl, bmp);
            } else {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(hdUrl).openConnection();
                    c.setConnectTimeout(9500);
                    c.setReadTimeout(11000);
                    c.setInstanceFollowRedirects(true);
                    if (c.getResponseCode() == 200) {
                        byte[] data = readBoundedBytes(c.getInputStream(), MAX_IMG_BYTES);
                        if (data != null) {
                            bmp = decodeHdBytes(data);
                            if (bmp != null) {
                                HD_CACHE.put(hdUrl, bmp);
                                writeHdToDisk(act, hdUrl, data);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
                }
            }
            MAIN_H.post(applyBmp);
        });
    }



    private FrameLayout buildFirstSyncOverlay() {
        FrameLayout ov = new FrameLayout(act);
        ov.setBackgroundColor(Color.parseColor("#05070C"));
        ov.setClickable(true);
        ov.setFocusable(true);

        // Fundo sutil de cinema (halo dourado radial discreto sobre obsidian puro — zero bolhas ou caixas genericas)
        ivSyncBackdrop = new ImageView(act);
        ivSyncBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivSyncBackdrop.setAlpha(0f);
        ivSyncBackdrop.setVisibility(View.GONE);
        ov.addView(ivSyncBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View ambientGlow = new View(act);
        GradientDrawable glowBg = new GradientDrawable();
        glowBg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowBg.setGradientRadius(dp(420));
        glowBg.setColors(new int[]{ Color.parseColor("#20E8BC66"), Color.parseColor("#08E8BC66"), Color.parseColor("#0005070C") });
        ambientGlow.setBackground(glowBg);
        ov.addView(ambientGlow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout center = new LinearLayout(act);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        center.setPadding(dp(36), dp(24), dp(36), dp(24));

        // Emblema oficial S dourado do SURUBIM (protagonista da tela)
        ivSyncLogo = new ImageView(act);
        ivSyncLogo.setImageResource(R.drawable.ic_brand_s_gold);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(84), dp(84));
        logoLp.bottomMargin = dp(18);
        center.addView(ivSyncLogo, logoLp);

        TextView brand = new TextView(act);
        brand.setText("SURUBIM TV PRO");
        brand.setTextColor(Color.parseColor("#E8BC66"));
        brand.setTextSize(12.5f);
        brand.setLetterSpacing(0.32f);
        brand.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        center.addView(brand);

        tvSyncTitle = new TextView(act);
        tvSyncTitle.setText("Preparando sua conta");
        tvSyncTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvSyncTitle.setTextSize(26f);
        tvSyncTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSyncTitle.setPadding(0, dp(16), 0, dp(6));
        center.addView(tvSyncTitle);

        tvSyncSub = new TextView(act);
        tvSyncSub.setText("Configurando seu perfil pela primeira vez. Aguarde enquanto organizamos tudo para você.");
        tvSyncSub.setTextColor(Color.parseColor("#94A3B8"));
        tvSyncSub.setTextSize(13.5f);
        tvSyncSub.setGravity(Gravity.CENTER);
        tvSyncSub.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT);
        center.addView(tvSyncSub, subLp);

        // Barra fina e limpa em degradê dourado (440dp x 5dp)
        FrameLayout barTrack = new FrameLayout(act);
        GradientDrawable trBg = new GradientDrawable();
        trBg.setColor(Color.parseColor("#1EFFFFFF"));
        trBg.setCornerRadius(dp(99));
        barTrack.setBackground(trBg);

        syncBarFill = new View(act);
        GradientDrawable fillBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Color.parseColor("#D9A441"), Color.parseColor("#F7DF98") }
        );
        fillBg.setCornerRadius(dp(99));
        syncBarFill.setBackground(fillBg);
        barTrack.addView(syncBarFill, new FrameLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(440), dp(5));
        barLp.topMargin = dp(28);
        barLp.bottomMargin = dp(10);
        center.addView(barTrack, barLp);

        // Linha única discreta abaixo da barra: resumo à esquerda + porcentagem dourada à direita
        LinearLayout metaRow = new LinearLayout(act);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);

        tvSyncCountsLine = new TextView(act);
        tvSyncCountsLine.setText("Organizando seu perfil...");
        tvSyncCountsLine.setTextColor(Color.parseColor("#64748B"));
        tvSyncCountsLine.setTextSize(12f);
        metaRow.addView(tvSyncCountsLine, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvSyncPct = new TextView(act);
        tvSyncPct.setText("5%");
        tvSyncPct.setTextColor(Color.parseColor("#E8BC66"));
        tvSyncPct.setTextSize(12.5f);
        tvSyncPct.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        metaRow.addView(tvSyncPct);

        center.addView(metaRow, new LinearLayout.LayoutParams(dp(440), ViewGroup.LayoutParams.WRAP_CONTENT));

        // Mantidos nulos/invisíveis para compatibilidade sem poluição visual
        tvSyncProfileBadge = null;
        tvCountMovies = null;
        tvCountSeries = null;
        tvCountLive = null;
        tvSyncTip = null;

        btnSyncRetry = makeHeroActionBtn("Tentar novamente", true);
        btnSyncRetry.setVisibility(View.GONE);
        btnSyncRetry.setOnClickListener(v -> {
            btnSyncRetry.setVisibility(View.GONE);
            autoImportAllMissingAsync(true, true, true, true);
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        rlp.topMargin = dp(24);
        center.addView(btnSyncRetry, rlp);

        ov.addView(center, new FrameLayout.LayoutParams(
                dp(560), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return ov;
    }

    private void pulseSyncLogoSmooth() {
        if (ivSyncLogo == null || act.isFinishing() || act.isDestroyed()) return;
        ivSyncLogo.animate().cancel();
        ivSyncLogo.setScaleX(0.92f);
        ivSyncLogo.setScaleY(0.92f);
        ivSyncLogo.setAlpha(0.75f);
        ivSyncLogo.animate()
                .scaleX(1.04f).scaleY(1.04f).alpha(1f)
                .setDuration(420L)
                .setInterpolator(smoothInterp)
                .withEndAction(() -> {
                    if (ivSyncLogo != null) {
                        ivSyncLogo.animate().scaleX(1f).scaleY(1f).setDuration(320L).start();
                    }
                }).start();
    }

    private void finishOnboardingToHome() {
        handler.removeCallbacks(syncTipTick);
        if (cb != null) cb.onSyncLockChanged(false);
        final Runnable unlockContentAndFocus = () -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (initialLoaderOverlay != null && initialLoaderOverlay.getVisibility() == View.VISIBLE) {
                initialLoaderOverlay.animate().cancel();
                initialLoaderOverlay.setVisibility(View.GONE);
                initialLoaderOverlay.setAlpha(1f);
            }
            initialRevealDone = true;
            minLoaderUntilMs = 0L;
            if (rootStage != null) rootStage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (heroStage != null) heroStage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (rowsScroll != null) {
                rowsScroll.setDescendantFocusability(stageCompact
                        ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                        : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            }
            if (btnHeroPlay != null && btnHeroPlay.getVisibility() == View.VISIBLE) {
                btnHeroPlay.post(() -> {
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        btnHeroPlay.requestFocus();
                    }
                });
            } else {
                ensureHeroFocusIfAtTop();
            }
        };
        if (syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) {
            syncOverlay.animate().cancel();
            syncOverlay.animate().alpha(0f).setDuration(420L).setInterpolator(smoothInterp).withEndAction(() -> {
                syncOverlay.setVisibility(View.GONE);
                syncOverlay.setAlpha(1f);
                unlockContentAndFocus.run();
            }).start();
        } else {
            unlockContentAndFocus.run();
        }
    }

    public View getPrimaryFocusTarget() {
        return btnHeroPlay;
    }

    public int getMode() {
        return currentMode;
    }

    public void setMode(int mode) {
        if (mode != MODE_HOME && mode != MODE_MOVIES && mode != MODE_SERIES) mode = MODE_HOME;
        if (currentMode == mode) {
            velvetScrollV(0);
            return;
        }
        if (pendingStagePreview != null) {
            handler.removeCallbacks(pendingStagePreview);
            pendingStagePreview = null;
        }
        handler.removeCallbacks(autoCarouselTick);
        handler.removeCallbacks(lazyScrollFlush);
        handler.removeCallbacks(delayedRevealTick);
        pendingLazyRows.clear();
        lastFocusedContentView = null;
        activeHeroItem = null;
        currentMode = mode;
        userNavigatedRows = false;
        if (rowsScroll != null) rowsScroll.scrollTo(0, 0);
        String tabMsg = (mode == MODE_MOVIES) ? "Abrindo Filmes..."
                : (mode == MODE_SERIES) ? "Abrindo Séries..."
                : "Abrindo Início...";
        long minTabMs = modeWarmLoaded[mode] ? 240L : 700L;
        showPatientLoader(tabMsg, minTabMs);
        loadRowsAsync();
    }


    /**
     * Loader HD 1280x720 (ARGB_8888) compartilhado por Home, Detalhes de Filmes e Séries (ZERO borrão!).
     */

    private static volatile boolean silentShadowRunning = false;

    /**
     * Atualização 100% invisível em segundo plano (estratégia 2):
     * - O usuário continua navegando e assistindo normalmente enquanto o novo catálogo é montado em tabela sombra.
     * - manual=true: disparado pelo botão "Atualizar catálogo" em Ajustes.
     * - manual=false: checagem automática leve (no máximo a cada 30 min) se houver nova versão no servidor.
     */
    /**
     * Força recarregamento completo do catálogo do zero (como no primeiro acesso),
     * preservando login, favoritos e histórico de onde parou.
     */
    public static void forceFullCatalogReload(final Activity act, final String reasonToast) {
        if (!SurubimTvApp.isActivityInForeground(act)) return;
        SHADOW_GEN.incrementAndGet();
        silentShadowRunning = false;
        final android.content.Context appCtx = act.getApplicationContext();
        if (reasonToast != null && !reasonToast.isEmpty()) {
            Toast.makeText(act, reasonToast, Toast.LENGTH_LONG).show();
        }
        ApiClient.prefs(appCtx).edit()
                .putBoolean("loaded_0", false)
                .putBoolean("loaded_1", false)
                .putBoolean("loaded_2", false)
                .putInt("version", 0)
                .putLong("cat_silent_chk", 0L)
                .apply();
        TmdbClient.cancelPendingCategory();
        AppExecutors.io(() -> {
            try {
                CatalogDb.get(appCtx).clearItemsOnly();
            } catch (Exception ignored) {}
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!SurubimTvApp.isActivityInForeground(act)) return;
                android.content.Intent i = new android.content.Intent(act, HomeActivity.class);
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                act.startActivity(i);
                act.finish();
            });
        });
    }

    private static volatile boolean pendingAutoCatalogUpdate = false;
    private static final Handler AUTO_CAT_HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable pendingAutoCatTask = null;

    public static boolean hasPendingAutoCatalogUpdate() {
        return pendingAutoCatalogUpdate;
    }

    public static void scheduleAutoSilentCatalogUpdate(final Activity act, long delayMs) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        pendingAutoCatalogUpdate = true;
        if (silentShadowRunning || CatalogDb.isPlaybackActive()) return;
        if (pendingAutoCatTask != null) AUTO_CAT_HANDLER.removeCallbacks(pendingAutoCatTask);
        final java.lang.ref.WeakReference<Activity> ref = new java.lang.ref.WeakReference<>(act);
        pendingAutoCatTask = () -> {
            Activity a = ref.get();
            if (a == null || a.isFinishing() || a.isDestroyed()) return;
            if (CatalogDb.isPlaybackActive() || silentShadowRunning) return;
            if (!SurubimTvApp.isActivityInForeground(a)) return;
            startSilentCatalogUpdate(a, false);
        };
        AUTO_CAT_HANDLER.postDelayed(pendingAutoCatTask, Math.max(2000L, delayMs));
    }

    public static void startSilentCatalogUpdate(final Activity act, final boolean manual) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (!manual && CatalogDb.isPlaybackActive()) {
            pendingAutoCatalogUpdate = true;
            return;
        }
        if (silentShadowRunning) {
            if (manual) Toast.makeText(act, "Atualização do catálogo já está rodando em segundo plano.", Toast.LENGTH_SHORT).show();
            return;
        }
        final SharedPreferences sp = ApiClient.prefs(act);
        long now = System.currentTimeMillis();
        if (!manual && !pendingAutoCatalogUpdate && (now - sp.getLong("cat_silent_chk", 0L)) < 30L * 60L * 1000L) return;

        final String tok = sp.getString("token", "");
        if (tok == null || tok.isEmpty()) return;

        final int myShadowGen = SHADOW_GEN.incrementAndGet();
        final android.content.Context appCtx = act.getApplicationContext();
        final java.lang.ref.WeakReference<Activity> actWeak = new java.lang.ref.WeakReference<>(act);
        silentShadowRunning = true;
        if (manual) {
            Toast.makeText(act, "Atualizando catálogo em segundo plano — pode continuar navegando!", Toast.LENGTH_LONG).show();
        }
        final Handler mainH = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            try {
                if (SHADOW_GEN.get() != myShadowGen) return;
                if (!manual && CatalogDb.isPlaybackActive()) {
                    pendingAutoCatalogUpdate = true;
                    return;
                }
                ApiClient.ApiResult res = ApiClient.getSignedUrls(appCtx, tok);
                if (SHADOW_GEN.get() != myShadowGen) return;
                if (res.code != 200 || res.json == null) {
                    if (manual) mainH.post(() -> {
                        Activity a = actWeak.get();
                        if (a != null && !a.isFinishing() && !a.isDestroyed()) {
                            Toast.makeText(a, "Não foi possível verificar o catálogo agora.", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }
                String remotePkgId = res.json.optString("package_id", "").trim();
                String localPkgId = sp.getString("package_id", "").trim();
                if (!remotePkgId.isEmpty() && !"null".equals(remotePkgId)) {
                    if (!localPkgId.isEmpty() && !remotePkgId.equals(localPkgId)) {
                        sp.edit().putString("package_id", remotePkgId).apply();
                        pendingAutoCatalogUpdate = false;
                        mainH.post(() -> {
                            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                                forceFullCatalogReload(act, "Nova lista detectada — atualizando catálogo completo…");
                            }
                        });
                        return;
                    }
                    if (localPkgId.isEmpty()) {
                        sp.edit().putString("package_id", remotePkgId).apply();
                    }
                }
                int remoteVer = res.json.optInt("version", 0);
                int localVer = sp.getInt("version", 0);
                if (!manual && remoteVer > 0 && remoteVer <= localVer) {
                    pendingAutoCatalogUpdate = false;
                    sp.edit().putLong("cat_silent_chk", System.currentTimeMillis()).apply();
                    return; // Já está na última versão do catálogo!
                }
                if (!manual && CatalogDb.isPlaybackActive()) {
                    pendingAutoCatalogUpdate = true;
                    return;
                }
                JSONObject cat = res.json.getJSONObject("catalog");
                String url = cat.getString("url");
                long sz = cat.optLong("size", 0L);

                if (SHADOW_GEN.get() != myShadowGen) return;
                CatalogDb.get(appCtx).importAllInBackgroundShadow(url, sz, null);
                if (SHADOW_GEN.get() != myShadowGen) return;
                pendingAutoCatalogUpdate = false;
                SharedPreferences.Editor syncEd = sp.edit()
                        .putBoolean("loaded_0", true)
                        .putBoolean("loaded_1", true)
                        .putBoolean("loaded_2", true)
                        .putLong("cat_silent_chk", System.currentTimeMillis())
                        .putInt("version", remoteVer > 0 ? remoteVer : (localVer + 1));
                org.json.JSONArray tkSync = res.json.optJSONArray("tmdb_keys");
                if (tkSync != null && tkSync.length() > 0) syncEd.putString("tmdb_keys", tkSync.toString());
                org.json.JSONArray okSync = res.json.optJSONArray("omdb_keys");
                if (okSync != null && okSync.length() > 0) syncEd.putString("omdb_keys", okSync.toString());
                syncEd.apply();
                TmdbClient.clearNegativeCaches();
                HomeActivity.catalogUpdatedPendingRefresh = true;
                mainH.post(() -> {
                    Activity a = actWeak.get();
                    if (a != null && !a.isFinishing() && !a.isDestroyed()) {
                        if (a instanceof HomeActivity) {
                            ((HomeActivity) a).onCatalogUpdatedInPlace();
                        }
                        if (manual) {
                            Toast.makeText(a, "Catálogo atualizado com sucesso!", Toast.LENGTH_LONG).show();
                        }
                    }
                });
            } catch (CatalogDb.PlaybackPauseException paused) {
                // Pausado imediatamente porque o usuário abriu o Player — retoma automaticamente ao voltar para a Home
                pendingAutoCatalogUpdate = true;
            } catch (Exception e) {
                if (SHADOW_GEN.get() == myShadowGen) {
                    sp.edit().putLong("cat_silent_chk", System.currentTimeMillis()).apply();
                }
                if (manual) {
                    mainH.post(() -> {
                        Activity a = actWeak.get();
                        if (a != null && !a.isFinishing() && !a.isDestroyed()) {
                            Toast.makeText(a, "Falha na atualização em segundo plano. Seu catálogo atual foi mantido.", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            } finally {
                if (SHADOW_GEN.get() == myShadowGen) {
                    silentShadowRunning = false;
                }
            }
        }, "SurubimShadowSync");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    private static java.io.File hdCacheFile(android.content.Context ctx, String hdUrl) {
        java.io.File dir = new java.io.File(ctx.getCacheDir(), "hd_pro");
        if (!dir.exists()) dir.mkdirs();
        String key = Integer.toHexString(hdUrl.hashCode()) + "_" + Math.abs((long) hdUrl.length());
        return new java.io.File(dir, "hd_" + key + ".img");
    }

    private static Bitmap decodeHdBytes(byte[] data) {
        if (data == null || data.length < 32) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int inSample = 1;
            while ((o.outWidth / inSample) > 1280 || (o.outHeight / inSample) > 720) inSample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = inSample;
            o2.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        } catch (OutOfMemoryError oom) {
            HD_CACHE.evictAll();
            try {
                BitmapFactory.Options o3 = new BitmapFactory.Options();
                o3.inSampleSize = 2;
                o3.inPreferredConfig = Bitmap.Config.RGB_565;
                return BitmapFactory.decodeByteArray(data, 0, data.length, o3);
            } catch (Throwable ignored) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap readHdFromDisk(android.content.Context ctx, String hdUrl) {
        try {
            java.io.File f = hdCacheFile(ctx, hdUrl);
            if (!f.exists() || f.length() < 32 || f.length() > MAX_IMG_BYTES) return null;
            f.setLastModified(System.currentTimeMillis());
            byte[] data = new byte[(int) f.length()];
            try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < data.length && (n = fis.read(data, off, data.length - off)) > 0) off += n;
            }
            return decodeHdBytes(data);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeHdToDisk(android.content.Context ctx, String hdUrl, byte[] data) {
        if (data == null || data.length < 32) return;
        try {
            java.io.File f = hdCacheFile(ctx, hdUrl);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                fos.write(data);
            }
            // Limita cache HD em disco a ~48 arquivos (evita crescer demais no Fire TV)
            java.io.File dir = f.getParentFile();
            if (dir != null) {
                java.io.File[] all = dir.listFiles();
                if (all != null && all.length > 60) {
                    java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                    for (int i = 0; i < all.length - 48; i++) {
                        try { all[i].delete(); } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    public static void clearHdCache(android.content.Context ctx) {
        HD_CACHE.evictAll();
        if (ctx == null) return;
        try {
            java.io.File dir = new java.io.File(ctx.getCacheDir(), "hd_pro");
            if (dir.exists() && dir.isDirectory()) {
                java.io.File[] files = dir.listFiles();
                if (files != null) for (java.io.File f : files) try { f.delete(); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private static byte[] downloadBytesWithRetry(String urlStr, int connectMs, int readMs, int maxAttempts) {
        if (urlStr == null || urlStr.isEmpty()) return null;
        int tries = Math.max(1, maxAttempts);
        for (int attempt = 0; attempt < tries; attempt++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setConnectTimeout(connectMs);
                c.setReadTimeout(readMs);
                c.setInstanceFollowRedirects(true);
                int code = c.getResponseCode();
                if (code == 200) {
                    byte[] data = readBoundedBytes(c.getInputStream(), MAX_IMG_BYTES);
                    if (data != null && data.length > 0) return data;
                } else if (code != 429 && code < 500) {
                    return null;
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
            if (attempt + 1 < tries) {
                try { Thread.sleep(320L * (attempt + 1)); } catch (InterruptedException ie) { break; }
            }
        }
        return null;
    }

    public static void loadHdBackdropStatic(final Activity act, final String rawUrl, final ImageView target,
                                            final boolean animate, final Runnable onLoaded) {
        if (act == null || rawUrl == null || rawUrl.isEmpty()) {
            if (onLoaded != null) onLoaded.run();
            return;
        }
        final String hdUrl = rawUrl.replace("/t/p/w780", "/t/p/w1280").replace("/t/p/w500", "/t/p/w1280").replace("/t/p/w300", "/t/p/w1280");
        if (target != null) target.setTag(hdUrl);

        Bitmap cached = HD_CACHE.get(hdUrl);
        if (cached != null && !cached.isRecycled()) {
            if (target != null) {
                target.animate().cancel();
                target.setImageBitmap(cached);
                if (animate) {
                    target.setAlpha(0.24f);
                    target.animate().alpha(0.92f).setDuration(380L).setInterpolator(SHARED_INTERP).start();
                } else {
                    target.setAlpha(0.92f);
                }
            }
            if (onLoaded != null) onLoaded.run();
            return;
        }

        AppExecutors.io(() -> {
            Bitmap bmp = null;
            try {
                bmp = readHdFromDisk(act, hdUrl);
                if (bmp != null) {
                    HD_CACHE.put(hdUrl, bmp);
                } else {
                    boolean acquired = HD_IN_FLIGHT.add(hdUrl);
                    if (!acquired) {
                        for (int w = 0; w < 20; w++) {
                            try { Thread.sleep(100L); } catch (InterruptedException ignored) { break; }
                            bmp = HD_CACHE.get(hdUrl);
                            if (bmp != null && !bmp.isRecycled()) break;
                            if (!HD_IN_FLIGHT.contains(hdUrl)) break;
                        }
                        if (bmp == null) bmp = HD_CACHE.get(hdUrl);
                        if (bmp == null) bmp = readHdFromDisk(act, hdUrl);
                        if (bmp == null && HD_IN_FLIGHT.add(hdUrl)) acquired = true;
                    }
                    if (acquired) {
                        try {
                            byte[] data = downloadBytesWithRetry(hdUrl, 7500, 9500, 3);
                            if (data != null) {
                                bmp = decodeHdBytes(data);
                                if (bmp != null) {
                                    HD_CACHE.put(hdUrl, bmp);
                                    writeHdToDisk(act, hdUrl, data);
                                }
                            }
                        } finally {
                            HD_IN_FLIGHT.remove(hdUrl);
                        }
                    }
                }
            } finally {
                final Bitmap finalBmp = bmp;
                if (target == null) {
                    if (onLoaded != null) MAIN_H.post(onLoaded);
                } else {
                    MAIN_H.post(() -> {
                        try {
                            if (act.isFinishing() || act.isDestroyed()) return;
                            if (finalBmp != null && !finalBmp.isRecycled() && hdUrl.equals(target.getTag())) {
                                target.animate().cancel();
                                target.setImageBitmap(finalBmp);
                                if (animate) {
                                    target.setAlpha(0.24f);
                                    target.animate().alpha(0.92f).setDuration(380L).setInterpolator(SHARED_INTERP).start();
                                } else {
                                    target.setAlpha(0.92f);
                                }
                            }
                        } finally {
                            if (onLoaded != null) onLoaded.run();
                        }
                    });
                }
            }
        });
    }

    // ==================== LOADER HD NATIVO 1280x720 (RAM + DISCO) ====================
    private void loadHdBackdrop(final String rawUrl, final ImageView target, final boolean animate, final Runnable onLoaded) {
        loadHdBackdropStatic(act, rawUrl, target, animate, onLoaded);
    }

    private void applyHdBitmap(ImageView iv, Bitmap bmp, boolean animate) {
        iv.animate().cancel();
        iv.setImageBitmap(bmp);
        if (animate) {
            iv.setAlpha(0.24f);
            iv.animate().alpha(0.92f).setDuration(380L).setInterpolator(smoothInterp).start();
        } else {
            iv.setAlpha(0.92f);
        }
    }

    private static final java.util.Set<String> HD_IN_FLIGHT =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    // ==================== LOADER LEVE PARA CARDS 16:9 (w500/w780, RAM dedicada medida em KB, ZERO eviction do Hero 1280p) ====================
    private static final LruCache<String, Bitmap> CARD_CACHE = new LruCache<String, Bitmap>(
            AppExecutors.isLowMemoryDevice() ? (5 * 1024) : (14 * 1024)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return (value != null && !value.isRecycled()) ? Math.max(1, value.getByteCount() / 1024) : 1;
        }
    };
    private static final java.util.Set<String> CARD_IN_FLIGHT =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    private static java.io.File cardCacheFile(android.content.Context ctx, String cardUrl) {
        java.io.File dir = new java.io.File(ctx.getCacheDir(), "card_pro");
        if (!dir.exists()) dir.mkdirs();
        String key = Integer.toHexString(cardUrl.hashCode()) + "_" + Math.abs((long) cardUrl.length());
        return new java.io.File(dir, "c2_" + key + ".img");
    }

    private static Bitmap decodeCardBytes(byte[] data) {
        if (data == null || data.length < 32) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            // Teto 800x450 garante inSampleSize=1 para w780 (780x439): nitidez 1:1 integral sem reduzir resolucao!
            int maxW = 800;
            int maxH = 450;
            int inSample = 1;
            while ((o.outWidth / inSample) > maxW || (o.outHeight / inSample) > maxH) inSample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = inSample;
            o2.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        } catch (OutOfMemoryError oom) {
            CARD_CACHE.evictAll();
            try {
                BitmapFactory.Options o3 = new BitmapFactory.Options();
                o3.inSampleSize = 2;
                o3.inPreferredConfig = Bitmap.Config.RGB_565;
                return BitmapFactory.decodeByteArray(data, 0, data.length, o3);
            } catch (Throwable ignored) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap readCardFromDisk(android.content.Context ctx, String cardUrl) {
        try {
            java.io.File f = cardCacheFile(ctx, cardUrl);
            if (!f.exists() || f.length() < 32 || f.length() > MAX_IMG_BYTES) return null;
            f.setLastModified(System.currentTimeMillis());
            byte[] data = new byte[(int) f.length()];
            try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < data.length && (n = fis.read(data, off, data.length - off)) > 0) off += n;
            }
            return decodeCardBytes(data);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeCardToDisk(android.content.Context ctx, String cardUrl, byte[] data) {
        if (data == null || data.length < 32) return;
        try {
            java.io.File f = cardCacheFile(ctx, cardUrl);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                fos.write(data);
            }
            java.io.File dir = f.getParentFile();
            if (dir != null) {
                java.io.File[] all = dir.listFiles();
                if (all != null && all.length > 180) {
                    java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                    for (int i = 0; i < all.length - 140; i++) {
                        try { all[i].delete(); } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    public static void loadCardBackdropStatic(final Activity act, final String rawUrl, final ImageView target) {
        if (act == null || target == null || rawUrl == null || rawUrl.isEmpty()) return;
        final String targetSize = "/t/p/w780";
        final String cardUrl = rawUrl
                .replace("/t/p/w1280", targetSize)
                .replace("/t/p/original", targetSize)
                .replace("/t/p/w780", targetSize);
        target.setTag(cardUrl);

        Bitmap cached = CARD_CACHE.get(cardUrl);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            target.setAlpha(0.94f);
            return;
        }

        final java.lang.ref.WeakReference<ImageView> targetWeak = new java.lang.ref.WeakReference<>(target);
        final android.content.Context cardAppCtx = act.getApplicationContext();
        AppExecutors.io(() -> {
            if (targetWeak.get() == null) return;
            Bitmap bmp = readCardFromDisk(cardAppCtx, cardUrl);
            if (bmp != null) {
                CARD_CACHE.put(cardUrl, bmp);
            } else {
                boolean acquired = CARD_IN_FLIGHT.add(cardUrl);
                if (!acquired) {
                    // Aguarda o download em andamento concluir (até 1.8s) para nunca deixar o card vazio
                    for (int w = 0; w < 18; w++) {
                        try { Thread.sleep(100L); } catch (InterruptedException ignored) { break; }
                        bmp = CARD_CACHE.get(cardUrl);
                        if (bmp != null && !bmp.isRecycled()) break;
                        if (!CARD_IN_FLIGHT.contains(cardUrl)) break;
                    }
                    if (bmp == null) bmp = CARD_CACHE.get(cardUrl);
                    if (bmp == null) bmp = readCardFromDisk(cardAppCtx, cardUrl);
                    if (bmp == null && CARD_IN_FLIGHT.add(cardUrl)) acquired = true;
                }
                if (acquired) {
                    try {
                        byte[] data = downloadBytesWithRetry(cardUrl, 6800, 8500, 3);
                        if (data != null) {
                            bmp = decodeCardBytes(data);
                            if (bmp != null) {
                                CARD_CACHE.put(cardUrl, bmp);
                                writeCardToDisk(cardAppCtx, cardUrl, data);
                            }
                        }
                    } finally {
                        CARD_IN_FLIGHT.remove(cardUrl);
                    }
                }
            }
            final Bitmap finalBmp = bmp;
            MAIN_H.post(() -> {
                if (act.isFinishing() || act.isDestroyed()) return;
                if (finalBmp != null && !finalBmp.isRecycled() && cardUrl.equals(target.getTag())) {
                    target.setImageBitmap(finalBmp);
                    target.setAlpha(0.94f);
                }
            });
        });
    }

    public static void prefetchCardBackdropIntoCache(final Activity act, final String rawUrl) {
        if (act == null || rawUrl == null || rawUrl.isEmpty() || CatalogDb.isPlaybackActive()) return;
        final String targetSize = "/t/p/w780";
        final String cardUrl = rawUrl
                .replace("/t/p/w1280", targetSize)
                .replace("/t/p/original", targetSize)
                .replace("/t/p/w780", targetSize);
        if (CARD_CACHE.get(cardUrl) != null) return;
        if (!CARD_IN_FLIGHT.add(cardUrl)) return;
        AppExecutors.io(() -> {
            try {
                Bitmap fromDisk = readCardFromDisk(act, cardUrl);
                if (fromDisk != null) {
                    CARD_CACHE.put(cardUrl, fromDisk);
                    return;
                }
                byte[] data = downloadBytesWithRetry(cardUrl, 6800, 8500, 2);
                if (data != null) {
                    Bitmap bmp = decodeCardBytes(data);
                    if (bmp != null) {
                        CARD_CACHE.put(cardUrl, bmp);
                        writeCardToDisk(act, cardUrl, data);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                CARD_IN_FLIGHT.remove(cardUrl);
            }
        });
    }

    public static void trimMemoryCaches() {
        try { HD_CACHE.evictAll(); } catch (Throwable ignored) {}
        try { CARD_CACHE.evictAll(); } catch (Throwable ignored) {}
    }

    private volatile boolean top10NeedsTmdbRecovery = false;
    private volatile boolean heroNeedsRecovery = false;
    private int networkRecoveryAttempts = 0;
    private Runnable pendingNetworkRecovery = null;
    private List<CatalogDb.Item> lastTop10FallbackMovies = null;
    private List<CatalogDb.Item> lastTop10FallbackSeries = null;
    private final List<Runnable> activeTop10CardReloaders = new ArrayList<>();

    private void cancelNetworkRecovery() {
        if (pendingNetworkRecovery != null) {
            handler.removeCallbacks(pendingNetworkRecovery);
            pendingNetworkRecovery = null;
        }
    }

    private void scheduleNetworkRecoveryIfNeeded(final int modeSnap, final int myEpoch) {
        if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
        if (!top10NeedsTmdbRecovery && !heroNeedsRecovery && activeTop10CardReloaders.isEmpty()) return;
        if (networkRecoveryAttempts >= 3) return;
        cancelNetworkRecovery();
        final long[] delays = { 4500L, 12000L, 28000L };
        long delayMs = delays[Math.min(networkRecoveryAttempts, delays.length - 1)];
        networkRecoveryAttempts++;
        pendingNetworkRecovery = () -> {
            pendingNetworkRecovery = null;
            if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch || CatalogDb.isPlaybackActive()) return;
            TmdbClient.clearNegativeCaches();
            if (heroNeedsRecovery && !heroItems.isEmpty()) {
                CatalogDb.Item targetHero = (activeHeroItem != null) ? activeHeroItem : heroItems.get(Math.min(heroIdx, heroItems.size() - 1));
                if (targetHero != null) {
                    final String hTitle = CatalogDb.stripYear2000(
                            targetHero.type == 2 && targetHero.seriesName != null && !targetHero.seriesName.isEmpty() ? targetHero.seriesName : targetHero.name);
                    TmdbClient.fetchDetailsPriority(act, targetHero.type, hTitle, targetHero.grp, entry -> {
                        if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
                        if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
                            heroNeedsRecovery = false;
                            if (!stageCompact) {
                                bindHeroItem(targetHero, true, null);
                            }
                        } else {
                            scheduleNetworkRecoveryIfNeeded(modeSnap, myEpoch);
                        }
                    });
                }
            }
            if (top10NeedsTmdbRecovery && !ProfileManager.isKidsMode(act)) {
                TmdbClient.fetchTrendingItems(act, modeSnap, trendItems -> {
                    if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
                    if (trendItems == null || trendItems.isEmpty()) {
                        scheduleNetworkRecoveryIfNeeded(modeSnap, myEpoch);
                        return;
                    }
                    top10NeedsTmdbRecovery = false;
                    // Só re-renderiza a fileira Top 10 se o foco não estiver dentro dela no momento (evita roubar foco do controle!)
                    if (top10Row != null && !top10Row.hasFocus()) {
                        loadTop10TmdbAsync(modeSnap, myEpoch, lastTop10FallbackMovies, lastTop10FallbackSeries);
                    }
                });
            }
            if (!activeTop10CardReloaders.isEmpty()) {
                for (int i = 0; i < Math.min(6, activeTop10CardReloaders.size()); i++) {
                    final Runnable r = activeTop10CardReloaders.get(i);
                    if (r != null) handler.postDelayed(r, i * 90L);
                }
            }
        };
        handler.postDelayed(pendingNetworkRecovery, delayMs);
    }

    public void pauseBackgroundWork() {
        if (pendingStagePreview != null) {
            handler.removeCallbacks(pendingStagePreview);
            pendingStagePreview = null;
        }
        cancelNetworkRecovery();
        handler.removeCallbacks(autoCarouselTick);
        handler.removeCallbacks(lazyScrollFlush);
        handler.removeCallbacks(syncTipTick);
    }

    public void resumeBackgroundWork() {
        if (!stageCompact && heroItems.size() > 1) {
            handler.removeCallbacks(autoCarouselTick);
            handler.postDelayed(autoCarouselTick, 11000L);
        }
        if ((top10NeedsTmdbRecovery || heroNeedsRecovery) && !CatalogDb.isPlaybackActive()) {
            networkRecoveryAttempts = Math.min(networkRecoveryAttempts, 1);
            scheduleNetworkRecoveryIfNeeded(currentMode, loadEpoch);
        }
    }

    private void warmPreloadSectionsAsync(final List<CatalogDb.Item> featured,
                                          final List<CatalogDb.Item> cw,
                                          final List<CatalogDb.Item> movies,
                                          final List<CatalogDb.Item> series,
                                          final List<List<CatalogDb.Item>> extraRows,
                                          final int myEpoch) {
        // Pré-aquecimento completo: aquece Hero, Continuar, Filmes, Séries E os primeiros 4 cards de CADA fileira abaixo!
        final List<CatalogDb.Item> queue = new ArrayList<>();
        final LinkedHashSet<String> seen = new LinkedHashSet<>();
        addPreloadSlice(queue, seen, featured, 5);
        addPreloadSlice(queue, seen, cw, 4);
        addPreloadSlice(queue, seen, movies, 6);
        addPreloadSlice(queue, seen, series, 6);
        if (extraRows != null) {
            for (List<CatalogDb.Item> er : extraRows) {
                if (queue.size() >= 28) break;
                addPreloadSlice(queue, seen, er, 2);
            }
        }
        if (!queue.isEmpty()) {
            int maxWarm = Math.min(queue.size(), 28);
            for (int i = 0; i < maxWarm; i++) {
                final CatalogDb.Item it = queue.get(i);
                final long delayMs = (i < 6) ? (20L * i) : (45L * i);
                handler.postDelayed(() -> {
                    if (loadEpoch != myEpoch || act.isFinishing() || act.isDestroyed() || CatalogDb.isPlaybackActive()) return;
                    prefetchStageForItem(it);
                }, delayMs);
            }
        }
        // Pré-aquecimento silencioso das outras abas (Filmes, Séries e Início) para troca instantânea sem tela preta
        final int activeModeSnap = currentMode;
        handler.postDelayed(() -> {
            if (loadEpoch != myEpoch || act.isFinishing() || act.isDestroyed() || CatalogDb.isPlaybackActive()) return;
            AppExecutors.io(() -> {
                try {
                    CatalogDb db = CatalogDb.get(act);
                    boolean kids = ProfileManager.isKidsMode(act);
                    int[] otherModes = { MODE_HOME, MODE_MOVIES, MODE_SERIES };
                    List<CatalogDb.Item> crossTab = new ArrayList<>();
                    LinkedHashSet<String> cSeen = new LinkedHashSet<>(seen);
                    for (int m : otherModes) {
                        if (m == activeModeSnap) continue;
                        List<CatalogDb.Item> h = pickBlockbusterHeroItems(db, m, kids, null, null);
                        addPreloadSlice(crossTab, cSeen, h, 3);
                        if (!kids) TmdbClient.fetchTrendingItems(act, m, items -> {});
                    }
                    for (int i = 0; i < crossTab.size(); i++) {
                        final CatalogDb.Item cit = crossTab.get(i);
                        final long dMs = 120L * i;
                        handler.postDelayed(() -> {
                            if (loadEpoch != myEpoch || act.isFinishing() || act.isDestroyed() || CatalogDb.isPlaybackActive()) return;
                            prefetchStageForItem(cit);
                        }, dMs);
                    }
                } catch (Throwable ignored) {}
            });
        }, 1200L);
    }

    private void addPreloadSlice(List<CatalogDb.Item> dst, LinkedHashSet<String> seen, List<CatalogDb.Item> src, int max) {
        if (src == null) return;
        int added = 0;
        for (CatalogDb.Item it : src) {
            if (it == null || it.type == 0) continue;
            if (seen.add(itemUid(it))) {
                dst.add(it);
                if (++added >= max) break;
            }
        }
    }

    private void prefetchHdIntoCache(final String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return;
        final String hdUrl = rawUrl.replace("/t/p/w780", "/t/p/w1280").replace("/t/p/w500", "/t/p/w1280").replace("/t/p/w300", "/t/p/w1280");
        if (HD_CACHE.get(hdUrl) != null) return;
        if (!HD_IN_FLIGHT.add(hdUrl)) return;
        AppExecutors.io(() -> {
            try {
                Bitmap fromDisk = readHdFromDisk(act, hdUrl);
                if (fromDisk != null) {
                    HD_CACHE.put(hdUrl, fromDisk);
                    return;
                }
                byte[] data = downloadBytesWithRetry(hdUrl, 7500, 9500, 2);
                if (data != null) {
                    Bitmap bmp = decodeHdBytes(data);
                    if (bmp != null) {
                        HD_CACHE.put(hdUrl, bmp);
                        writeHdToDisk(act, hdUrl, data);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                HD_IN_FLIGHT.remove(hdUrl);
            }
        });
    }

    private void buildStreamingCards() {
        if (streamingRow == null) return;
        streamingRow.removeAllViews();
        final String[] labels = {
            "Netflix", "Prime Video", "Disney+", "HBO Max",
            "Apple TV+", "Paramount+", "Globoplay", "Crunchyroll"
        };
        final int[] drawables = {
            R.drawable.brand_netflix, R.drawable.brand_prime, R.drawable.brand_disney, R.drawable.brand_hbomax,
            R.drawable.brand_appletv, R.drawable.brand_paramount, R.drawable.brand_globoplay, R.drawable.brand_crunchyroll
        };
        final int[] heroDrawables = {
            R.drawable.hero_brand_netflix, R.drawable.hero_brand_prime, R.drawable.hero_brand_disney, R.drawable.hero_brand_hbomax,
            R.drawable.hero_brand_appletv, R.drawable.hero_brand_paramount, R.drawable.hero_brand_globoplay, R.drawable.hero_brand_crunchyroll
        };
        final int[] brandColors = {
            Color.parseColor("#E50914"), Color.parseColor("#00A8E1"), Color.parseColor("#0063E5"), Color.parseColor("#7B2CBF"),
            Color.parseColor("#CBD5E1"), Color.parseColor("#0064FF"), Color.parseColor("#FB0234"), Color.parseColor("#F47521")
        };
        final String[] keysArr = {
            "netflix", "prime|amazon", "disney", "max|hbo",
            "apple", "paramount", "globoplay|globo", "crunchyroll|anime"
        };
        final int cardW = dp(200);
        final int cardH = dp(92);
        final int radius = dp(12);
        for (int i = 0; i < labels.length; i++) {
            final String label = labels[i];
            final int heroResId = heroDrawables[i];
            final int brandColor = brandColors[i];
            final String[] keys = keysArr[i].split("\\|");
            final boolean isFirst = (i == 0);
            final boolean isLast = (i == labels.length - 1);

            final FrameLayout card = makeCleanCard(cardW, cardH, radius);
            ImageView iv = new ImageView(act);
            iv.setImageResource(drawables[i]);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, radius);
                if (has) {
                    smoothCenterInRow(v);
                    previewStreamingOnStage(heroResId, brandColor);
                }
            });
            card.setOnKeyListener(makeRowEdgeKeyListener(isFirst, isLast));
            card.setOnClickListener(v -> openStreamingService(label, keys));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, cardH);
            lp.rightMargin = dp(14);
            streamingRow.addView(card, lp);
        }
    }

    private void openStreamingService(final String label, final String[] keys) {
        final int modeSnap = currentMode;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
            final boolean kidsMode = ProfileManager.isKidsMode(act);
            final boolean hideAdult = !kidsMode && AdultContentFilter.isEnabled(act);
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
                        if (kidsMode && !KidsContentFilter.isKidsGroupAllowed(g)) continue;
                        if (hideAdult && AdultContentFilter.isAdultGroup(g)) continue;
                        String gl = g.toLowerCase(Locale.ROOT);
                        boolean match = false;
                        for (String k : keys) {
                            if (gl.contains(k)) { match = true; break; }
                        }
                        if (match) {
                            List<CatalogDb.Item> page = db.queryPage(t, g, 40, 0);
                            if (page != null) {
                                for (CatalogDb.Item it : page) {
                                    if (kidsMode && !KidsContentFilter.isAllowed(it)) continue;
                                    if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                                    String uid = itemUid(it);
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
                                if (kidsMode && !KidsContentFilter.isAllowed(it)) continue;
                                if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                                if (seen.add(itemUid(it))) found.add(it);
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

    private String itemUid(CatalogDb.Item it) {
        if (it == null) return "";
        String base = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
        return it.type + "|" + CatalogDb.stripYear2000(base != null ? base : "").toLowerCase(Locale.ROOT).trim();
    }

    private List<CatalogDb.Item> pickCuratedItems(CatalogDb db, int type, int limit, LinkedHashSet<String> globalExclude) {
        final boolean kidsMode = ProfileManager.isKidsMode(act);
        List<CatalogDb.Item> out = new ArrayList<>();
        LinkedHashSet<String> localSeen = new LinkedHashSet<>();
        List<String> allGroups = db.getGroups(type);
        List<String> priority = new ArrayList<>();
        List<String> others = new ArrayList<>();

        if (allGroups != null) {
            for (String g : allGroups) {
                if (g == null || g.trim().isEmpty()) continue;
                String gl = g.toLowerCase(Locale.ROOT);
                if (gl.equals("todos") || gl.equals("geral") || gl.equals("all") || gl.contains("sem categoria")) continue;
                if (!kidsMode && AdultContentFilter.isEnabled(act) && AdultContentFilter.isAdultGroup(g)) continue;
                if (kidsMode) {
                    if (!KidsContentFilter.isKidsGroupAllowed(g)) continue;
                    if (gl.contains("anima") || gl.contains("disney") || gl.contains("pixar") || gl.contains("dreamworks")) {
                        priority.add(g);
                    } else {
                        others.add(g);
                    }
                } else {
                    boolean isKids = gl.contains("kids") || gl.contains("infantil") || gl.contains("anima") || gl.contains("desenho");
                    if (!isKids && (gl.contains("lança") || gl.contains("lanca") || gl.contains("2026") || gl.contains("2025")
                            || gl.contains("2024") || gl.contains("destaque") || gl.contains("top")
                            || gl.contains("popular") || gl.contains("cinema") || gl.contains("ação") || gl.contains("acao")
                            || gl.contains("suspense") || gl.contains("drama"))) {
                        priority.add(g);
                    } else if (!isKids) {
                        others.add(g);
                    }
                }
            }
        }

        List<String> ordered = new ArrayList<>(priority);
        ordered.addAll(others);

        int perGroup = Math.max(3, limit / Math.max(1, Math.min(5, ordered.size())));
        for (String g : ordered) {
            List<CatalogDb.Item> page = db.queryPage(type, g, kidsMode ? (perGroup + 18) : (perGroup + 6), 0);
            if (page == null) continue;
            int addedHere = 0;
            final boolean hideAdult = !kidsMode && AdultContentFilter.isEnabled(act);
            for (CatalogDb.Item it : page) {
                if (kidsMode && !KidsContentFilter.isAllowed(it)) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                String uid = itemUid(it);
                if ((globalExclude == null || !globalExclude.contains(uid)) && localSeen.add(uid)) {
                    out.add(it);
                    if (globalExclude != null) globalExclude.add(uid);
                    addedHere++;
                }
                if (addedHere >= perGroup || out.size() >= limit) break;
            }
            if (out.size() >= limit) break;
        }

        if (out.size() < limit) {
            List<CatalogDb.Item> fallback = db.queryPage(type, null, kidsMode ? (limit * 12) : (limit * 3), 0);
            if (fallback != null) {
                final boolean hideAdultFb = !kidsMode && AdultContentFilter.isEnabled(act);
                for (CatalogDb.Item it : fallback) {
                    if (kidsMode && !KidsContentFilter.isAllowed(it)) continue;
                    if (hideAdultFb && AdultContentFilter.isAdultItem(it)) continue;
                    String uid = itemUid(it);
                    if ((globalExclude == null || !globalExclude.contains(uid)) && localSeen.add(uid)) {
                        out.add(it);
                        if (globalExclude != null) globalExclude.add(uid);
                    }
                    if (out.size() >= limit) break;
                }
            }
        }
        return out;
    }


    /**
     * Atualiza SOMENTE a fileira Continuar Assistindo ao voltar do Player/Detalhes
     * (sem reconstruir a Home inteira, sem piscar e sem perder o foco!).
     */
    public void refreshContinueOnlyAsync() {
        if (autoImportRunning) return;
        final int modeSnap = currentMode;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
            final List<CatalogDb.Item> cwRaw = (modeSnap == MODE_MOVIES) ? db.getContinueByType(1, 10)
                    : (modeSnap == MODE_SERIES) ? db.getContinueByType(2, 10)
                    : db.getContinueWatching(10);
            final List<CatalogDb.Item> cw = ProfileManager.isKidsMode(act)
                    ? KidsContentFilter.filterList(act, cwRaw)
                    : AdultContentFilter.filterList(act, cwRaw);
            final Map<String, CatalogDb.ProgressEntry> cwProgress = loadProgressEntryMap(db, cw);
            handler.post(() -> {
                if (act == null || act.isFinishing() || act.isDestroyed() || currentMode != modeSnap) return;
                renderContinueRow(cw, cwProgress);
            });
        });
    }

    // ==================== CURADORIA CINEMA HERO (ROTAÇÃO AUTOMÁTICA A CADA 3 DIAS) ====================
    private static final long HERO_ROTATION_MS = 3L * 24L * 3600L * 1000L; // 3 dias
    private static final String PREF_HERO_FIRST_CYCLE = "hero_first_cycle_v1";

    private static final String[] HERO_INITIAL_FEATURE = {
            "Homem-Aranha: Um Novo Dia", "Homem Aranha: Um Novo Dia", "Spider-Man: Brand New Day"
    };

    private static final String[][] HERO_MOVIE_BLOCKBUSTERS = {
            {"Homem-Aranha: Um Novo Dia", "Homem Aranha: Um Novo Dia", "Spider-Man: Brand New Day"},
            {"Avatar: O Caminho da Água", "Avatar: O Caminho da Agua", "Avatar 2", "Avatar: The Way of Water"},
            {"Duna: Parte Dois", "Dune: Part Two", "Duna 2"},
            {"Divertida Mente 2", "Inside Out 2"},
            {"Vingadores: Ultimato", "Vingadores: Guerra Infinita", "Avengers: Endgame"},
            {"Gladiador II", "Gladiador 2", "Gladiator II"},
            {"Top Gun: Maverick"},
            {"John Wick 4", "John Wick: Baba Yaga"},
            {"Oppenheimer"},
            {"Sonic 3"},
            {"Moana 2"},
            {"Mufasa"},
            {"Wicked"},
            {"Batman", "The Batman"},
            {"Godzilla e Kong", "Godzilla x Kong"},
            {"Planeta dos Macacos: O Reinado", "Kingdom of the Planet of the Apes"},
            {"Guardiões da Galáxia Vol. 3", "Guardioes da Galaxia 3"},
            {"Super Mario Bros"},
            {"Velozes e Furiosos 10", "Velozes & Furiosos 10", "Fast X"},
            {"Missão: Impossível", "Missao Impossivel"},
            {"Capitão América: Admirável Mundo Novo", "Capitao America: Admiravel Mundo Novo"},
            {"Quarteto Fantástico", "Quarteto Fantastico"},
            {"Superman"},
            {"Thunderbolts"},
            {"Interestelar", "Interstellar"},
            {"Pantera Negra: Wakanda", "Black Panther: Wakanda"},
            {"Homem-Aranha: Através do Aranhaverso", "Homem Aranha: Atraves do Aranhaverso", "Spider-Man: Across the Spider-Verse"},
            {"Homem-Aranha: Sem Volta Para Casa", "Spider-Man: No Way Home"},
            {"Blade Runner 2049"},
            {"Furiosa", "Mad Max: Furiosa"},
            {"Robô Selvagem", "Robo Selvagem", "The Wild Robot"},
            {"Como Treinar o Seu Dragão", "Como Treinar o Seu Dragao"},
            {"Lilo & Stitch", "Lilo e Stitch"},
            {"F1", "F1: O Filme"},
            {"Jurassic World"},
            {"Doutor Estranho no Multiverso", "Doutor Estranho"},
            {"Thor: Ragnarok"},
            {"A Origem", "Inception"},
            {"Matrix", "The Matrix"},
            {"O Senhor dos Anéis", "O Senhor dos Aneis", "Lord of the Rings"},
            {"Piratas do Caribe"},
            {"007: Sem Tempo Para Morrer", "No Time to Die"},
            {"Os Incríveis 2", "Os Incriveis 2"},
            {"Tron: Ares", "Tron: O Legado"},
            {"Zootopia 2", "Zootopia"}
    };

    private static final String[][] HERO_SERIES_BLOCKBUSTERS = {
            {"The Last of Us"},
            {"A Casa do Dragão", "A Casa do Dragao", "House of the Dragon"},
            {"Stranger Things"},
            {"Round 6", "Squid Game"},
            {"Wandinha", "Wednesday"},
            {"The Boys"},
            {"Fallout"},
            {"Pinguim", "The Penguin"},
            {"Ruptura", "Severance"},
            {"Reacher"},
            {"Arcane"},
            {"Game of Thrones"},
            {"Breaking Bad"},
            {"O Mandaloriano", "The Mandalorian"},
            {"Loki"},
            {"One Piece"},
            {"Xógum", "Xogum", "Shogun"},
            {"Silo"},
            {"Andor"},
            {"O Problema dos 3 Corpos", "3 Body Problem"},
            {"Vikings"},
            {"Peaky Blinders"},
            {"La Casa de Papel"},
            {"The Witcher"},
            {"Duna: A Profecia", "Dune: Prophecy"},
            {"Os Anéis de Poder", "Os Aneis de Poder", "Rings of Power"},
            {"Cobra Kai"}
    };

    private static final String[][] HERO_KIDS_BLOCKBUSTERS = {
            {"Divertida Mente 2", "Inside Out 2"},
            {"Moana 2", "Moana"},
            {"Super Mario Bros"},
            {"Robô Selvagem", "Robo Selvagem", "The Wild Robot"},
            {"Kung Fu Panda 4", "Kung Fu Panda"},
            {"Meu Malvado Favorito 4", "Minions"},
            {"Zootopia"},
            {"Encanto"},
            {"Frozen 2", "Frozen"},
            {"Toy Story 4", "Toy Story"},
            {"Elementos", "Elemental"},
            {"Carros", "Procurando Nemo"},
            {"Os Incríveis", "Os Incriveis"},
            {"Shrek", "Madagascar"},
            {"Garfield"},
            {"Patrulha Canina"},
            {"Viva: A Vida é uma Festa", "Viva a Vida e uma Festa"},
            {"Enrolados", "Tangled"},
            {"Ratatouille"},
            {"Up: Altas Aventuras", "Up Altas Aventuras"},
            {"O Rei Leão", "O Rei Leao"},
            {"Como Treinar o Seu Dragão", "Como Treinar o Seu Dragao"},
            {"Detona Ralph", "WiFi Ralph"},
            {"Luca"}
    };

    private static final String[][] HERO_KIDS_SERIES_BLOCKBUSTERS = {
            {"Bluey"},
            {"Patrulha Canina", "Paw Patrol"},
            {"Peppa Pig"},
            {"Bob Esponja", "SpongeBob"},
            {"Turma da Mônica", "Turma da Monica"},
            {"Masha e o Urso"},
            {"Galinha Pintadinha"},
            {"Mundo Bita"},
            {"Pica-Pau", "Pica Pau"},
            {"Tom e Jerry"},
            {"Scooby-Doo", "Scooby Doo"},
            {"Miraculous", "Ladybug"},
            {"PJ Masks"},
            {"Pocoyo"},
            {"O Incrível Mundo de Gumball", "Gumball"},
            {"Phineas e Ferb"},
            {"O Show da Luna", "Show da Luna"},
            {"A Casa Mágica da Gabby", "Gabby"}
    };

    private static List<String[]> shuffledHeroPool(String[][] src, long seed) {
        List<String[]> list = new ArrayList<>(src.length);
        for (String[] row : src) list.add(row);
        java.util.Collections.shuffle(list, new java.util.Random(seed));
        return list;
    }

    private static boolean isLowQualityHeroCandidate(CatalogDb.Item it) {
        if (it == null || it.name == null) return true;
        String low = it.name.toLowerCase(Locale.ROOT);
        if (low.contains("hdcam") || low.contains(" cam ") || low.endsWith(" cam") || low.contains("(cam)")
                || low.contains("[cam]") || low.contains("telesync") || low.contains("hdts")
                || low.contains(" ts ") || low.contains("(ts)") || low.contains("[ts]")
                || low.contains("screener") || low.contains("telecine") || low.contains("xxx")
                || low.contains("18+") || low.contains("trailer") || low.contains("making of")) {
            return true;
        }
        return false;
    }

    private static final java.util.regex.Pattern OLD_TITLE_YEAR_RE =
            java.util.regex.Pattern.compile("(?:^|[^0-9])(19[0-9]{2}|20[0-1][0-9])(?:[^0-9]|$)");

    private static boolean isOldTitleYear(String title) {
        if (title == null) return false;
        java.util.regex.Matcher m = OLD_TITLE_YEAR_RE.matcher(title);
        if (m.find()) {
            try {
                int y = Integer.parseInt(m.group(1));
                return y < 2020;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private static int scoreHeroCandidate(CatalogDb.Item it) {
        if (it == null || it.name == null) return -100;
        String low = it.name.toLowerCase(Locale.ROOT);
        String grp = it.grp != null ? it.grp.toLowerCase(Locale.ROOT) : "";
        int score = 0;
        if (low.contains("4k") || low.contains("uhd") || grp.contains("4k") || grp.contains("uhd")) score += 20;
        if (low.contains("fhd") || low.contains("1080") || grp.contains("fhd")) score += 10;
        if (low.contains("dub") || grp.contains("dub")) score += 8;
        if (low.contains("leg") && !low.contains("dub")) score -= 6;
        if (grp.contains("lança") || grp.contains("lanca") || grp.contains("2026") || grp.contains("2025") || grp.contains("2024")) score += 12;
        if (isOldTitleYear(it.name)) score -= 25;
        return score;
    }

    private CatalogDb.Item findBestCatalogMatch(CatalogDb db, int type, String[] aliases, boolean kidsMode,
                                                boolean hideAdult, LinkedHashSet<String> usedHero) {
        CatalogDb.Item best = null;
        int bestScore = Integer.MIN_VALUE;
        for (String q : aliases) {
            List<CatalogDb.Item> found = db.searchByType(type, q, 8);
            if (found == null || found.isEmpty()) continue;
            for (CatalogDb.Item cand : found) {
                if (cand == null || isLowQualityHeroCandidate(cand)) continue;
                if (kidsMode && !KidsContentFilter.isAllowed(cand)) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(cand)) continue;
                String uid = itemUid(cand);
                if (usedHero.contains(uid)) continue;
                int sc = scoreHeroCandidate(cand);
                if (sc > bestScore) {
                    bestScore = sc;
                    best = cand;
                }
            }
            if (best != null) break;
        }
        return best;
    }

    private void addRecentReleaseHeroCandidates(CatalogDb db, int type, int targetCount, boolean kidsMode,
                                                boolean hideAdult, LinkedHashSet<String> usedHero,
                                                List<CatalogDb.Item> out) {
        if (out.size() >= targetCount) return;
        List<String> groups = db.getGroups(type);
        if (groups == null) return;
        List<String> releaseGroups = new ArrayList<>();
        for (String g : groups) {
            if (g == null) continue;
            if (kidsMode && !KidsContentFilter.isKidsGroupAllowed(g)) continue;
            if (hideAdult && AdultContentFilter.isAdultGroup(g)) continue;
            String gl = g.toLowerCase(Locale.ROOT);
            if (gl.contains("lança") || gl.contains("lanca") || gl.contains("2026") || gl.contains("2025")
                    || gl.contains("2024") || gl.contains("cinema") || gl.contains("estréia")
                    || gl.contains("estreia") || gl.contains("4k") || gl.contains("destaque")) {
                releaseGroups.add(g);
            }
        }
        for (String rg : releaseGroups) {
            List<CatalogDb.Item> page = db.queryPage(type, rg, 20, 0);
            if (page == null) continue;
            for (CatalogDb.Item it : page) {
                if (it == null || isLowQualityHeroCandidate(it) || isOldTitleYear(it.name)) continue;
                if (kidsMode && !KidsContentFilter.isAllowed(it)) continue;
                if (hideAdult && AdultContentFilter.isAdultItem(it)) continue;
                String uid = itemUid(it);
                if (usedHero.add(uid)) {
                    out.add(it);
                    if (out.size() >= targetCount) return;
                }
            }
        }
    }

    private List<CatalogDb.Item> pickBlockbusterHeroItems(CatalogDb db, int modeSnap, boolean kidsMode,
                                                          List<CatalogDb.Item> fallbackMovies,
                                                          List<CatalogDb.Item> fallbackSeries) {
        final List<CatalogDb.Item> picked = new ArrayList<>();
        final LinkedHashSet<String> usedHero = new LinkedHashSet<>();
        final boolean hideAdult = !kidsMode && AdultContentFilter.isEnabled(act);

        final int movieQuota = (modeSnap == MODE_SERIES) ? 0 : (modeSnap == MODE_MOVIES ? 6 : 4);
        final int seriesQuota = (modeSnap == MODE_MOVIES) ? 0 : (modeSnap == MODE_SERIES ? 6 : 2);
        final int totalQuota = 6;

        // Ciclo automático de 3 dias: mantém os banners estáveis por 72h (cache quente) e renova sozinho na virada!
        final long cycle = System.currentTimeMillis() / HERO_ROTATION_MS;
        SharedPreferences sp = ApiClient.prefs(act);
        long firstCycle = sp.getLong(PREF_HERO_FIRST_CYCLE, -1L);
        if (firstCycle < 0L) {
            firstCycle = cycle;
            sp.edit().putLong(PREF_HERO_FIRST_CYCLE, firstCycle).apply();
        }
        final boolean isInitialCycle = (cycle == firstCycle);
        final long movieSeed = cycle * 1000003L + modeSnap * 97L + (kidsMode ? 7919L : 17L);
        final long seriesSeed = cycle * 1000033L + modeSnap * 131L + (kidsMode ? 8831L : 37L);

        // 1) Blockbusters famosos no catálogo real (Filmes) — embaralhados a cada 3 dias
        if (movieQuota > 0) {
            int addedM = 0;
            // Somente no 1º ciclo (primeiros 3 dias), abre com Homem-Aranha: Um Novo Dia se existir no catálogo
            if (!kidsMode && isInitialCycle) {
                CatalogDb.Item lead = findBestCatalogMatch(db, 1, HERO_INITIAL_FEATURE, false, hideAdult, usedHero);
                if (lead != null && usedHero.add(itemUid(lead))) {
                    picked.add(lead);
                    addedM++;
                }
            }
            List<String[]> pool = shuffledHeroPool(kidsMode ? HERO_KIDS_BLOCKBUSTERS : HERO_MOVIE_BLOCKBUSTERS, movieSeed);
            for (String[] aliases : pool) {
                if (addedM >= movieQuota) break;
                CatalogDb.Item match = findBestCatalogMatch(db, 1, aliases, kidsMode, hideAdult, usedHero);
                if (match != null && usedHero.add(itemUid(match))) {
                    picked.add(match);
                    addedM++;
                }
            }
            if (addedM < movieQuota) {
                addRecentReleaseHeroCandidates(db, 1, Math.min(totalQuota, picked.size() + (movieQuota - addedM)),
                        kidsMode, hideAdult, usedHero, picked);
            }
        }

        // 2) Séries famosas de prestígio (ou animações Kids) — embaralhadas a cada 3 dias
        if (seriesQuota > 0) {
            List<String[]> pool = shuffledHeroPool(kidsMode ? HERO_KIDS_SERIES_BLOCKBUSTERS : HERO_SERIES_BLOCKBUSTERS, seriesSeed);
            int addedS = 0;
            for (String[] aliases : pool) {
                if (addedS >= seriesQuota || picked.size() >= totalQuota) break;
                CatalogDb.Item match = findBestCatalogMatch(db, 2, aliases, kidsMode, hideAdult, usedHero);
                if (match != null && usedHero.add(itemUid(match))) {
                    picked.add(match);
                    addedS++;
                }
            }
            if (addedS < seriesQuota && picked.size() < totalQuota) {
                addRecentReleaseHeroCandidates(db, 2, Math.min(totalQuota, picked.size() + (seriesQuota - addedS)),
                        kidsMode, hideAdult, usedHero, picked);
            }
        }

        // 3) Se ainda faltarem slots, completa com lançamentos recentes modernos (sem filmes antigos)
        if (picked.size() < totalQuota && modeSnap != MODE_SERIES) {
            addRecentReleaseHeroCandidates(db, 1, totalQuota, kidsMode, hideAdult, usedHero, picked);
        }
        if (picked.size() < totalQuota && modeSnap != MODE_MOVIES) {
            addRecentReleaseHeroCandidates(db, 2, totalQuota, kidsMode, hideAdult, usedHero, picked);
        }

        // 4) Fallback final seguro (prefere títulos modernos antes de qualquer outro)
        List<CatalogDb.Item> fbAll = new ArrayList<>();
        if (modeSnap != MODE_SERIES && fallbackMovies != null) fbAll.addAll(fallbackMovies);
        if (modeSnap != MODE_MOVIES && fallbackSeries != null) fbAll.addAll(fallbackSeries);
        if (!fbAll.isEmpty()) {
            java.util.Collections.shuffle(fbAll, new java.util.Random(movieSeed ^ 0x5A5AL));
        }
        for (CatalogDb.Item it : fbAll) {
            if (picked.size() >= totalQuota) break;
            if (it == null || isLowQualityHeroCandidate(it) || isOldTitleYear(it.name)) continue;
            if (usedHero.add(itemUid(it))) picked.add(it);
        }
        for (CatalogDb.Item it : fbAll) {
            if (picked.size() >= totalQuota) break;
            if (it == null || isLowQualityHeroCandidate(it)) continue;
            if (usedHero.add(itemUid(it))) picked.add(it);
        }
        return picked;
    }

    public void loadRowsAsync() {
        if (autoImportRunning) return;
        final int modeSnap = currentMode;
        // Timeout de segurança para o loader paciente nunca ficar preso
        final int myEpoch = ++loadEpoch;
        cancelNetworkRecovery();
        top10NeedsTmdbRecovery = false;
        heroNeedsRecovery = false;
        networkRecoveryAttempts = 0;
        long maxWait = modeWarmLoaded[modeSnap] ? 2000L : 8000L;
        handler.postDelayed(() -> { if (loadEpoch == myEpoch) { modeWarmLoaded[modeSnap] = true; revealInitialStageSmooth(); } }, maxWait);

        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
            final int moviesCount = db.countByType(1);
            final int seriesCount = db.countByType(2);
            final int liveCount = db.countByType(0);

            final boolean needMovies = moviesCount == 0;
            final boolean needSeries = seriesCount == 0;
            final boolean needLive = liveCount == 0;

            if ((needMovies || needSeries || needLive) && !autoImportRunning) {
                boolean brandNew = (moviesCount == 0 && seriesCount == 0 && liveCount == 0);
                if (brandNew) handler.post(this::revealInitialStageSmooth);
                autoImportAllMissingAsync(needMovies, needSeries, needLive, brandNew);
            } else if (!autoImportRunning && modeSnap == MODE_HOME) {
                handler.post(() -> startSilentCatalogUpdate(act, false));
            }

            // Dedup global entre seções para ZERO títulos repetidos na Home!
            final LinkedHashSet<String> globalUsed = new LinkedHashSet<>();

            final boolean kidsMode = ProfileManager.isKidsMode(act);
            final List<CatalogDb.Item> cwRaw = (modeSnap == MODE_MOVIES) ? db.getContinueByType(1, 10)
                    : (modeSnap == MODE_SERIES) ? db.getContinueByType(2, 10)
                    : db.getContinueWatching(10);
            final List<CatalogDb.Item> cw = kidsMode ? KidsContentFilter.filterList(act, cwRaw) : AdultContentFilter.filterList(act, cwRaw);
            final Map<String, CatalogDb.ProgressEntry> cwProgress = loadProgressEntryMap(db, cw);

            final List<CatalogDb.Item> movies = (modeSnap == MODE_SERIES) ? new ArrayList<>() : pickCuratedItems(db, 1, 14, globalUsed);
            final List<CatalogDb.Item> series = (modeSnap == MODE_MOVIES) ? new ArrayList<>() : pickCuratedItems(db, 2, 14, globalUsed);

            // Categorias extras sem repetir itens já exibidos nas fileiras acima (blindado no Modo Kids)
            final List<String> extraTitles = new ArrayList<>();
            final List<List<CatalogDb.Item>> extraItems = new ArrayList<>();
            final List<Integer> extraTypes = new ArrayList<>();
            int grpType = (modeSnap == MODE_SERIES) ? 2 : 1;
            int maxExtra = (modeSnap == MODE_HOME) ? 2 : 5;
            List<String> groups = db.getGroups(grpType);
            if (groups != null) {
                for (String g : groups) {
                    if (g == null || g.trim().isEmpty()) continue;
                    String glCheck = g.trim().toLowerCase(Locale.ROOT);
                    if (glCheck.equals("todos") || glCheck.equals("geral") || glCheck.equals("all") || glCheck.contains("sem categoria")) continue;
                    final boolean hideAdultEx = !kidsMode && AdultContentFilter.isEnabled(act);
                    if (kidsMode && !KidsContentFilter.isKidsGroupAllowed(g)) continue;
                    if (hideAdultEx && AdultContentFilter.isAdultGroup(g)) continue;
                    List<CatalogDb.Item> raw = db.queryPage(grpType, g, 24, 0);
                    List<CatalogDb.Item> unique = new ArrayList<>();
                    if (raw != null) {
                        for (CatalogDb.Item it : raw) {
                            if (kidsMode && !KidsContentFilter.isAllowed(it)) continue;
                            if (hideAdultEx && AdultContentFilter.isAdultItem(it)) continue;
                            String uid = itemUid(it);
                            if (globalUsed.add(uid)) unique.add(it);
                            if (unique.size() >= 12) break;
                        }
                    }
                    if (unique.size() >= 4) {
                        extraTitles.add(g);
                        extraItems.add(unique);
                        extraTypes.add(grpType);
                        if (extraTitles.size() >= maxExtra) break;
                    }
                }
            }

            final List<CatalogDb.Item> featured = pickBlockbusterHeroItems(db, modeSnap, kidsMode, movies, series);

            handler.post(() -> {
                if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
                lastLoadedKidsMode = kidsMode;
                if (tvKidsBadge != null) tvKidsBadge.setVisibility(kidsMode ? View.VISIBLE : View.GONE);
                setSectionHeaderTitle(top10Section, kidsMode ? "Top 10 Desenhos Kids" : "Top 10 em Alta");
                setSectionHeaderTitle(moviesSection, kidsMode ? "Filmes de Desenho Kids" : "Filmes em Destaque");
                setSectionHeaderTitle(seriesSection, kidsMode ? "Desenhos e Séries Kids" : "Séries em Destaque");
                renderContinueRow(cw, cwProgress);
                if (streamingSection != null) {
                    streamingSection.setVisibility((kidsMode || (movies.isEmpty() && series.isEmpty())) ? View.GONE : View.VISIBLE);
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

                pendingLazyRows.clear();
                dynamicRowsBox.removeAllViews();
                for (int i = 0; i < extraTitles.size(); i++) {
                    LinearLayout row = new LinearLayout(act);
                    LinearLayout sec = buildRowSection(extraTitles.get(i), row);
                    renderPosterRow(sec, row, extraItems.get(i), extraTypes.get(i), false);
                    dynamicRowsBox.addView(sec);
                }
                handler.postDelayed(lazyScrollFlush, 220L);

                if (!movies.isEmpty() || !series.isEmpty()) {
                    loadTop10TmdbAsync(modeSnap, myEpoch, movies, series);
                } else {
                    top10Section.setVisibility(View.GONE);
                }

                if (modeSnap == MODE_HOME && !kidsMode) {
                    loadTodayGamesAsync();
                } else {
                    sportsSection.setVisibility(View.GONE);
                }

                boolean userInRowsNow = userNavigatedRows || (rowsScroll != null && rowsScroll.hasFocus());
                if (!userInRowsNow) {
                    lastFocusedContentView = btnHeroPlay;
                    setStageCompact(false);
                    if (rowsScroll != null) rowsScroll.scrollTo(0, 0);
                }

                if (!featured.isEmpty()) {
                    heroItems.clear();
                    heroItems.addAll(featured);
                    heroIdx = 0;
                    // Garante que o 1º slide exibido no Hero tenha backdrop HD real (pula automaticamente se algum título falhar)
                    bindFirstValidHeroAndReveal(0, modeSnap, myEpoch);
                    handler.removeCallbacks(autoCarouselTick);
                    handler.postDelayed(autoCarouselTick, 11000L);
                } else {
                    modeWarmLoaded[modeSnap] = true;
                    revealInitialStageSmooth();
                }
                // Pré-carregamento inteligente em background (Hero + Continuar + primeiros Filmes/Séries + Canais ao Vivo) já durante a entrada!
                warmPreloadSectionsAsync(featured, cw, movies, series, extraItems, myEpoch);
                MainActivity.warmLiveCacheAsync(act.getApplicationContext());
            });
        });
    }

    // ==================== JOGOS DE HOJE NA HOME (/api/esportes) ====================
    private void loadTodayGamesAsync() {
        AppExecutors.io(() -> {
            List<JSONObject> games = new ArrayList<>();
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ESPORTES_API).openConnection();
                c.setConnectTimeout(9500);
                c.setReadTimeout(11000);
                c.setRequestProperty("User-Agent", "SurubimTVPro");
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject j = new JSONObject(sb.toString());
                    JSONArray arr = j.optJSONArray("matches");
                    if (arr != null) {
                        for (int i = 0; i < arr.length() && games.size() < 14; i++) {
                            JSONObject m = arr.optJSONObject(i);
                            if (m != null) games.add(m);
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
            final List<JSONObject> finalGames = games;
            handler.post(() -> {
                if (act.isFinishing() || act.isDestroyed() || currentMode != MODE_HOME) return;
                renderTodayGamesRow(finalGames);
            });
        });
    }

    private void renderTodayGamesRow(List<JSONObject> games) {
        sportsRow.removeAllViews();
        if (games == null || games.isEmpty()) {
            sportsSection.setVisibility(View.GONE);
            return;
        }
        sportsSection.setVisibility(View.VISIBLE);
        for (int i = 0; i < games.size(); i++) {
            final JSONObject m = games.get(i);
            final boolean isFirst = (i == 0);
            final boolean isLast = (i == games.size() - 1);
            String league = m.optString("league", "Esportes");
            String home = m.optString("home", "");
            String away = m.optString("away", "");
            String status = m.optString("status", "pre");
            String timeBrt = m.optString("time_brt", m.optString("clock", "Hoje"));
            boolean isLive = "live".equalsIgnoreCase(status);

            StringBuilder chSb = new StringBuilder();
            JSONArray chs = m.optJSONArray("channels");
            if (chs != null) {
                for (int k = 0; k < Math.min(2, chs.length()); k++) {
                    if (k > 0) chSb.append(" · ");
                    chSb.append(chs.optString(k, ""));
                }
            }

            final FrameLayout card = makeCleanCard(dp(264), dp(124), dp(12));
            LinearLayout inner = new LinearLayout(act);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setPadding(dp(16), dp(12), dp(16), dp(12));
            inner.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{ Color.parseColor(isLive ? "#1C1414" : "#111724"), Color.parseColor("#0A0E17") }
            ));

            LinearLayout top = new LinearLayout(act);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            boolean isPost = "post".equalsIgnoreCase(status);
            TextView badge = new TextView(act);
            badge.setText(isLive ? "● AO VIVO" : (isPost ? "ENCERRADO" : timeBrt));
            badge.setTextColor(Color.parseColor(isLive ? "#FCA5A5" : (isPost ? "#94A3B8" : "#E8BC66")));
            badge.setTextSize(11f);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            top.addView(badge);

            TextView lg = new TextView(act);
            lg.setText("  ·  " + league);
            lg.setTextColor(Color.parseColor("#94A3B8"));
            lg.setTextSize(11f);
            lg.setMaxLines(1);
            lg.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(lg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            inner.addView(top);

            TextView matchup = new TextView(act);
            matchup.setText(home + "  ×  " + away);
            matchup.setTextColor(Color.parseColor("#F8FAFC"));
            matchup.setTextSize(14.5f);
            matchup.setMaxLines(2);
            matchup.setEllipsize(TextUtils.TruncateAt.END);
            matchup.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            matchup.setPadding(0, dp(8), 0, dp(6));
            inner.addView(matchup);

            TextView chTv = new TextView(act);
            chTv.setText(chSb.length() > 0 ? chSb.toString() : "Abrir Central de Esportes");
            chTv.setTextColor(Color.parseColor("#94A3B8"));
            chTv.setTextSize(11.5f);
            chTv.setMaxLines(1);
            chTv.setEllipsize(TextUtils.TruncateAt.END);
            inner.addView(chTv);

            card.addView(inner, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(12));
                if (has) smoothCenterInRow(card);
            });
            card.setOnKeyListener(makeRowEdgeKeyListener(isFirst, isLast));
            card.setOnClickListener(v -> { if (cb != null) cb.onOpenSports(); });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(264), dp(124));
            if (!isFirst) lp.leftMargin = dp(16);
            sportsRow.addView(card, lp);
        }
    }

    // ==================== MATCHING INTELIGENTE TOP 10 (RESPEITA TIPO SÉRIE/FILME + ANO) ====================
    private static String normalizeTop10Key(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = CatalogDb.stripYear2000(raw);
        s = s.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", " ");
        s = s.replaceAll("(?i)\\b(4k|uhd|fhd|hd|sd|dublado|dub|legendado|leg|dual|nacional|completo|h265|h264)\\b", " ");
        s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
        return s;
    }

    private static boolean hasSpecialKeyword(String normText) {
        if (normText == null || normText.isEmpty()) return false;
        return normText.contains("anniversary") || normText.contains("aniversario")
                || normText.contains("reunion") || normText.contains("reencontro")
                || normText.contains("making of") || normText.contains("behind the scenes")
                || normText.contains("bastidores") || normText.contains("especial")
                || normText.contains("special") || normText.contains("documentario")
                || normText.contains("documentary") || normText.contains("tributo")
                || normText.contains("tribute") || normText.contains("20th")
                || normText.contains("25th") || normText.contains("10th");
    }

    private static int extractCatalogYear(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(raw);
        int last = 0;
        while (m.find()) {
            try {
                int y = Integer.parseInt(m.group(1));
                if (y >= 1920 && y <= 2035) last = y;
            } catch (Exception ignored) {}
        }
        return last;
    }

    private CatalogDb.Item matchTrendingItemInCatalog(CatalogDb db, TmdbClient.TrendingItem tr, int modeSnap) {
        if (db == null || tr == null || tr.title == null || tr.title.trim().isEmpty()) return null;
        int targetType;
        if (modeSnap == MODE_MOVIES) targetType = 1;
        else if (modeSnap == MODE_SERIES) targetType = 2;
        else targetType = (tr.mediaType == 2) ? 2 : 1;

        List<CatalogDb.Item> pool = new ArrayList<>();
        List<CatalogDb.Item> h1 = db.searchByType(targetType, tr.title, 18);
        if (h1 != null) pool.addAll(h1);
        if (tr.originalTitle != null && !tr.originalTitle.isEmpty() && !tr.originalTitle.equalsIgnoreCase(tr.title)) {
            List<CatalogDb.Item> h2 = db.searchByType(targetType, tr.originalTitle, 12);
            if (h2 != null) pool.addAll(h2);
        }
        if (pool.isEmpty()) return null;

        String qNorm = normalizeTop10Key(tr.title);
        String qOrigNorm = normalizeTop10Key(tr.originalTitle);
        boolean queryWantsSpecial = hasSpecialKeyword(qNorm) || hasSpecialKeyword(qOrigNorm);
        int trYear = 0;
        if (tr.year != null && tr.year.length() >= 4) {
            try { trYear = Integer.parseInt(tr.year.substring(0, 4)); } catch (Exception ignored) {}
        }

        CatalogDb.Item best = null;
        int bestScore = Integer.MIN_VALUE;
        for (CatalogDb.Item cand : pool) {
            if (cand == null) continue;
            String rawTitle = (cand.type == 2 && cand.seriesName != null && !cand.seriesName.isEmpty())
                    ? cand.seriesName : cand.name;
            String cNorm = normalizeTop10Key(rawTitle);
            if (cNorm.isEmpty()) continue;

            int sc = 0;
            boolean exact = cNorm.equals(qNorm) || (!qOrigNorm.isEmpty() && cNorm.equals(qOrigNorm));
            if (exact) {
                sc += 1000;
            } else if ((!qNorm.isEmpty() && (cNorm.startsWith(qNorm + " ") || cNorm.equals(qNorm)))
                    || (!qOrigNorm.isEmpty() && cNorm.startsWith(qOrigNorm + " "))) {
                sc += 340;
                // Penaliza títulos muito mais longos (ex: especiais, spin-offs ou subtítulos diferentes)
                int extraChars = Math.max(0, cNorm.length() - qNorm.length());
                sc -= Math.min(280, extraChars * 8);
            } else {
                continue;
            }

            if (!queryWantsSpecial && hasSpecialKeyword(cNorm)) {
                sc -= 950;
            }

            int cYear = extractCatalogYear(rawTitle);
            if (trYear > 0 && cYear > 0) {
                int diff = Math.abs(trYear - cYear);
                if (diff == 0) sc += 520;
                else if (diff == 1) sc += 200;
                else if (trYear >= 2024 && cYear <= 2022) sc -= 720;
                else if (diff >= 3) sc -= 420;
            } else if (trYear >= 2025 && cYear == 0 && exact) {
                sc += 180;
            }

            if (sc > bestScore) {
                bestScore = sc;
                best = cand;
            }
        }
        return bestScore >= 250 ? best : null;
    }

    // ==================== TOP 10 ESTILO NETFLIX (EXPANSÃO RETANGULAR SUAVE) ====================
    private void loadTop10TmdbAsync(final int modeSnap, final int myEpoch, final List<CatalogDb.Item> fallbackMovies, final List<CatalogDb.Item> fallbackSeries) {
        if (ProfileManager.isKidsMode(act)) {
            // Perfil Kids (ate 10 anos): Top 10 100% DESENHOS (filmes e series), sem consultar trending adulto!
            AppExecutors.io(() -> {
                CatalogDb db = CatalogDb.get(act);
                List<CatalogDb.Item> top10 = new ArrayList<>();
                LinkedHashSet<String> seen = new LinkedHashSet<>();
                if (modeSnap != MODE_SERIES) {
                    for (String[] aliases : HERO_KIDS_BLOCKBUSTERS) {
                        if (top10.size() >= (modeSnap == MODE_HOME ? 5 : 10)) break;
                        for (String a : aliases) {
                            List<CatalogDb.Item> hits = db.searchByType(1, a, 4);
                            if (hits != null) {
                                boolean matched = false;
                                for (CatalogDb.Item cand : hits) {
                                    if (KidsContentFilter.isAllowed(cand) && seen.add(itemUid(cand))) {
                                        top10.add(cand);
                                        matched = true;
                                        break;
                                    }
                                }
                                if (matched) break;
                            }
                        }
                    }
                }
                if (modeSnap != MODE_MOVIES) {
                    for (String[] aliases : HERO_KIDS_SERIES_BLOCKBUSTERS) {
                        if (top10.size() >= 10) break;
                        for (String a : aliases) {
                            List<CatalogDb.Item> hits = db.searchByType(2, a, 4);
                            if (hits != null) {
                                boolean matched = false;
                                for (CatalogDb.Item cand : hits) {
                                    if (KidsContentFilter.isAllowed(cand) && seen.add(itemUid(cand))) {
                                        top10.add(cand);
                                        matched = true;
                                        break;
                                    }
                                }
                                if (matched) break;
                            }
                        }
                    }
                }
                if (top10.size() < 10 && fallbackMovies != null && modeSnap != MODE_SERIES) {
                    for (CatalogDb.Item it : fallbackMovies) {
                        if (KidsContentFilter.isAllowed(it) && seen.add(itemUid(it))) top10.add(it);
                        if (top10.size() >= 10) break;
                    }
                }
                if (top10.size() < 10 && fallbackSeries != null && modeSnap != MODE_MOVIES) {
                    for (CatalogDb.Item it : fallbackSeries) {
                        if (KidsContentFilter.isAllowed(it) && seen.add(itemUid(it))) top10.add(it);
                        if (top10.size() >= 10) break;
                    }
                }
                final List<CatalogDb.Item> finalKidsTop10 = top10;
                handler.post(() -> {
                    if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
                    renderTop10Row(finalKidsTop10);
                    long t10Wait = modeWarmLoaded[modeSnap] ? 320L : 1800L;
                    handler.postDelayed(() -> { if (loadEpoch == myEpoch) { modeWarmLoaded[modeSnap] = true; revealInitialStageSmooth(); } }, t10Wait);
                });
            });
            return;
        }
        lastTop10FallbackMovies = fallbackMovies;
        lastTop10FallbackSeries = fallbackSeries;
        TmdbClient.fetchTrendingItems(act, modeSnap, trendItems -> {
            if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
            final boolean tmdbTrendingEmpty = (trendItems == null || trendItems.isEmpty());
            AppExecutors.io(() -> {
                CatalogDb db = CatalogDb.get(act);
                List<CatalogDb.Item> top10 = new ArrayList<>();
                LinkedHashSet<String> seen = new LinkedHashSet<>();

                if (trendItems != null) {
                    for (TmdbClient.TrendingItem tr : trendItems) {
                        if (top10.size() >= 10) break;
                        CatalogDb.Item best = matchTrendingItemInCatalog(db, tr, modeSnap);
                        if (best != null) {
                            if (ProfileManager.isKidsMode(act) && !KidsContentFilter.isAllowed(best)) continue;
                            if (AdultContentFilter.isEnabled(act) && AdultContentFilter.isAdultItem(best)) continue;
                            if (seen.add(itemUid(best))) top10.add(best);
                        }
                    }
                }

                if (top10.size() < 10 && fallbackMovies != null && modeSnap != MODE_SERIES) {
                    for (CatalogDb.Item it : fallbackMovies) {
                        if (seen.add(itemUid(it))) top10.add(it);
                        if (top10.size() >= 10) break;
                    }
                }
                if (top10.size() < 10 && fallbackSeries != null && modeSnap != MODE_MOVIES) {
                    for (CatalogDb.Item it : fallbackSeries) {
                        if (seen.add(itemUid(it))) top10.add(it);
                        if (top10.size() >= 10) break;
                    }
                }

                final List<CatalogDb.Item> finalTop10 = top10;
                handler.post(() -> {
                    if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
                    top10NeedsTmdbRecovery = tmdbTrendingEmpty;
                    renderTop10Row(finalTop10);
                    // Pré-aquece os primeiros 6 itens do Top 10 em HD + logo assim que a lista chega
                    for (int ti = 0; ti < Math.min(6, finalTop10.size()); ti++) {
                        final CatalogDb.Item tItem = finalTop10.get(ti);
                        handler.postDelayed(() -> {
                            if (loadEpoch == myEpoch && !act.isFinishing() && !act.isDestroyed() && !CatalogDb.isPlaybackActive()) {
                                prefetchStageForItem(tItem);
                            }
                        }, 80L * ti);
                    }
                    if (top10NeedsTmdbRecovery) {
                        scheduleNetworkRecoveryIfNeeded(modeSnap, myEpoch);
                    }
                    long t10Wait = modeWarmLoaded[modeSnap] ? 350L : 3200L;
                    handler.postDelayed(() -> { if (loadEpoch == myEpoch) { modeWarmLoaded[modeSnap] = true; revealInitialStageSmooth(); } }, t10Wait);
                });
            });
        });
    }

    private void setSpotlightLogoState(ImageView ivLogo, TextView tvFallback, boolean open) {
        if (ivLogo != null && ivLogo.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) ivLogo.getLayoutParams();
            if (open) {
                lp.width = dp(174);
                lp.height = dp(56);
                lp.gravity = Gravity.BOTTOM | Gravity.START;
                lp.leftMargin = dp(16);
                lp.bottomMargin = dp(14);
                ivLogo.setScaleType(ImageView.ScaleType.FIT_START);
            } else {
                lp.width = dp(116);
                lp.height = dp(46);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.leftMargin = 0;
                lp.bottomMargin = dp(12);
                ivLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            }
            ivLogo.setLayoutParams(lp);
        }
        if (tvFallback != null && tvFallback.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tvFallback.getLayoutParams();
            if (open) {
                lp.width = dp(240);
                lp.gravity = Gravity.BOTTOM | Gravity.START;
                lp.leftMargin = dp(16);
                lp.bottomMargin = dp(14);
                tvFallback.setGravity(Gravity.START | Gravity.BOTTOM);
                tvFallback.setTextSize(16f);
            } else {
                lp.width = dp(124);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.leftMargin = 0;
                lp.bottomMargin = dp(12);
                tvFallback.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
                tvFallback.setTextSize(13.5f);
            }
            tvFallback.setLayoutParams(lp);
        }
    }

    private void renderTop10Row(final List<CatalogDb.Item> items) {
        top10Row.removeAllViews();
        activeTop10CardReloaders.clear();
        if (items == null || items.isEmpty()) {
            top10Section.setVisibility(View.GONE);
            return;
        }
        top10Section.setVisibility(View.VISIBLE);

        final int closedW = dp(146);
        final int openW = dp(378);
        final int cardH = dp(212);
        final int radius = dp(10);
        final int gap = dp(14);

        top10Row.setPadding(dp(6), dp(12), dp(460), dp(12));

        final int[] slotClosedX = new int[items.size()];
        int accX = 0;
        for (int i = 0; i < items.size(); i++) {
            slotClosedX[i] = accX;
            int numW = (i == 9) ? dp(58) : dp(46);
            accX += numW + dp(4) + closedW + gap;
        }

        final int rowEpoch = loadEpoch;
        final Runnable[] cardLoaders = new Runnable[items.size()];
        final FrameLayout[] allCards = new FrameLayout[items.size()];
        final ImageView[] allLogos = new ImageView[items.size()];
        final TextView[] allFallbacks = new TextView[items.size()];
        final int[] activeIdxRef = { 0 }; // Card #0 já nasce aberto em 16:9 estilo Netflix!

        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final boolean isLast = (i == items.size() - 1);
            final int rank = i + 1;
            final int myTargetX = slotClosedX[i];
            final String cleanName = CatalogDb.stripYear2000(
                    it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);

            final LinearLayout slot = new LinearLayout(act);
            slot.setOrientation(LinearLayout.HORIZONTAL);
            slot.setGravity(Gravity.BOTTOM);
            slot.setClipChildren(false);
            slot.setClipToPadding(false);

            final TextView num = new TextView(act);
            num.setText(String.valueOf(rank));
            num.setTextColor(Color.parseColor(rank <= 3 ? "#88E8BC66" : "#44CBD5E1"));
            num.setTextSize(rank == 10 ? 52f : 70f);
            num.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            num.setIncludeFontPadding(false);
            num.setGravity(Gravity.BOTTOM | Gravity.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    rank == 10 ? dp(58) : dp(46), ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.rightMargin = dp(4);
            nlp.bottomMargin = dp(2);
            slot.addView(num, nlp);

            final FrameLayout card = makeCleanCard(isFirst ? openW : closedW, cardH, radius);
            allCards[i] = card;

            final ImageView img = new ImageView(act);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(act);
            scrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{ Color.parseColor("#E805070C"), Color.parseColor("#6605070C"), Color.parseColor("#0005070C") }
            ));
            card.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(104), Gravity.BOTTOM));

            final ImageView ivLogo = new ImageView(act);
            ivLogo.setVisibility(View.GONE);
            card.addView(ivLogo, new FrameLayout.LayoutParams(dp(116), dp(46), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            allLogos[i] = ivLogo;

            final TextView tvFallback = new TextView(act);
            tvFallback.setText(cleanName);
            tvFallback.setTextColor(Color.parseColor("#F8FAFC"));
            tvFallback.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvFallback.setMaxLines(2);
            tvFallback.setEllipsize(TextUtils.TruncateAt.END);
            tvFallback.setShadowLayer(4f, 0f, 1.5f, Color.parseColor("#DD000000"));
            card.addView(tvFallback, new FrameLayout.LayoutParams(dp(124), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            allFallbacks[i] = tvFallback;

            setSpotlightLogoState(ivLogo, tvFallback, isFirst);

            final String uid = itemUid(it);
            final boolean[] mediaLoading = { false };
            final Runnable loadThisCard = () -> {
                if (act.isFinishing() || act.isDestroyed() || loadEpoch != rowEpoch) return;
                boolean hasImg = (img.getDrawable() != null);
                boolean hasLogo = (ivLogo.getVisibility() == View.VISIBLE);
                if (hasImg && hasLogo) return;
                if (mediaLoading[0]) return;
                mediaLoading[0] = true;
                handler.postDelayed(() -> mediaLoading[0] = false, 4500L);
                if (!hasImg) {
                    TmdbClient.fetchDetailsFast(act, it.type, cleanName, it.grp, entry -> {
                        if (act.isFinishing() || act.isDestroyed() || loadEpoch != rowEpoch) return;
                        if (entry != null) top10DetailsCache.put(uid, entry);
                        if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
                            loadCardBackdropStatic(act, entry.backdrop, img);
                            prefetchHdIntoCache(entry.backdrop);
                        } else {
                            TmdbClient.loadProPoster(act, it.type, cleanName, it.grp, it.logo, img);
                        }
                    });
                }
                if (!hasLogo) {
                    TmdbClient.fetchTitleLogoAsync(act, it.type, cleanName, it.grp, bmp -> {
                        if (act.isFinishing() || act.isDestroyed() || loadEpoch != rowEpoch) return;
                        if (bmp != null && !bmp.isRecycled()) {
                            ivLogo.setImageBitmap(bmp);
                            ivLogo.setVisibility(View.VISIBLE);
                            tvFallback.setVisibility(View.GONE);
                        }
                    });
                }
            };
            cardLoaders[i] = loadThisCard;
            activeTop10CardReloaders.add(loadThisCard);
            if (i < 6) {
                long dMs = (i < 3) ? 0L : ((i - 2) * 60L);
                if (dMs == 0L) loadThisCard.run();
                else handler.postDelayed(loadThisCard, dMs);
            }

            final int cardIdx = i;
            card.setOnFocusChangeListener((v, has) -> {
                styleCleanBorder(card, has, radius);
                num.setTextColor(Color.parseColor(has ? "#F6D98E" : (rank <= 3 ? "#88E8BC66" : "#44CBD5E1")));
                if (Build.VERSION.SDK_INT >= 21) {
                    card.setElevation(has ? dp(12) : dp(2));
                    card.setZ(has ? 10f : 1f);
                }
                if (!has) return;

                userNavigatedRows = true;
                lastFocusedContentView = card;
                int prevIdx = activeIdxRef[0];
                activeIdxRef[0] = cardIdx;

                if (prevIdx != cardIdx) {
                    if (prevIdx >= 0 && prevIdx < allLogos.length) {
                        setSpotlightLogoState(allLogos[prevIdx], allFallbacks[prevIdx], false);
                    }
                    setSpotlightLogoState(ivLogo, tvFallback, true);
                }

                HorizontalScrollView hsv = findParentHsv(slot);
                FrameLayout oldC = (prevIdx >= 0 && prevIdx < allCards.length) ? allCards[prevIdx] : null;
                animateRowLockstep(top10Row, hsv, allCards, oldC, card, closedW, openW, myTargetX, prevIdx == cardIdx);
                alignRowVertically(slot);

                for (int k = cardIdx; k <= Math.min(cardLoaders.length - 1, cardIdx + 3); k++) {
                    if (cardLoaders[k] != null) cardLoaders[k].run();
                }
                previewItemOnStage(it, items, cardIdx);
            });
            card.setOnKeyListener(makeRowEdgeKeyListener(isFirst, isLast));
            card.setOnClickListener(v -> { if (cb != null) cb.onOpenDetails(it); });

            slot.addView(card, new LinearLayout.LayoutParams(isFirst ? openW : closedW, cardH));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!isFirst) slp.leftMargin = gap;
            top10Row.addView(slot, slp);
        }
    }

    private int lastSyncPct = -1;

    private void autoImportAllMissingAsync(final boolean needMovies, final boolean needSeries, final boolean needLive, final boolean showFullOverlay) {
        autoImportRunning = true; anyAutoImportRunning = true;
        final boolean fullLock = showFullOverlay || (needMovies && needSeries);
        final android.content.Context syncAppCtx = act.getApplicationContext();

        handler.post(() -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (fullLock && syncOverlay != null) {
                lastSyncPct = -1;
                if (cb != null) cb.onSyncLockChanged(true);
                if (rootStage != null) rootStage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                syncOverlay.setAlpha(1f);
                syncOverlay.setVisibility(View.VISIBLE);
                syncOverlay.setFocusable(true);
                syncOverlay.setClickable(true);
                syncOverlay.requestFocus();

                if (restartToProfilesAfterSync) {
                    if (tvSyncProfileBadge != null) tvSyncProfileBadge.setVisibility(View.GONE);
                    tvSyncTitle.setText("Preparando sua conta");
                    tvSyncSub.setText("Baixando e organizando seu catálogo pela primeira vez. Nas próximas entradas, tudo abre na hora.");
                    if (tvSyncCountsLine != null) tvSyncCountsLine.setText("Baixando catálogo...");
                } else {
                    ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(act);
                    String pName = (ap != null && ap.name != null && !ap.name.isEmpty()) ? ap.name : "";
                    if (tvSyncProfileBadge != null) {
                        tvSyncProfileBadge.setVisibility(View.VISIBLE);
                        tvSyncProfileBadge.setText("Perfil: " + pName);
                    }
                    tvSyncTitle.setText("Preparando sua conta");
                    tvSyncSub.setText(pName.isEmpty()
                            ? "Configurando seu perfil pela primeira vez. Nas próximas entradas, tudo abre na hora."
                            : ("Olá, " + pName + ". Configurando seu perfil pela primeira vez — nas próximas entradas, tudo abre na hora."));
                    if (tvSyncCountsLine != null) tvSyncCountsLine.setText("Organizando seu perfil...");
                }
                updateSyncBar(5);
                pulseSyncLogoSmooth();
                if (ivSyncBackdrop != null) ivSyncBackdrop.setVisibility(View.GONE);
                handler.removeCallbacks(syncTipTick);
            } else if (tvBgSyncPill != null) {
                tvBgSyncPill.setText("Atualizando catálogo em segundo plano...");
                tvBgSyncPill.setVisibility(View.VISIBLE);
            }
        });

        new Thread(() -> {
            Exception lastErr = null;
            boolean ok = false;
            try {
                SharedPreferences sp = ApiClient.prefs(syncAppCtx);
                String tok = sp.getString("token", "");
                if (tok == null || tok.isEmpty()) { lastErr = new Exception("Sessão expirada. Faça login novamente."); return; }

                for (int attempt = 1; attempt <= 2 && !ok; attempt++) {
                    try {
                        if (attempt > 1 && fullLock) {
                            handler.post(() -> {
                                if (act != null && !act.isFinishing() && !act.isDestroyed() && tvSyncTitle != null) {
                                    tvSyncTitle.setText("Reconectando sua conta...");
                                }
                            });
                        }
                        ApiClient.ApiResult res = ApiClient.getSignedUrls(syncAppCtx, tok);
                        if (res.code != 200 || res.json == null) {
                            throw new Exception("Servidor indisponível (HTTP " + res.code + ")");
                        }
                        JSONObject cat = res.json.getJSONObject("catalog");
                        String url = cat.getString("url");
                        long sz = cat.optLong("size", 0L);
                        int ver = res.json.optInt("version", sp.getInt("version", 1));
                        CatalogDb db = CatalogDb.get(syncAppCtx);

                        if (fullLock) {
                            db.importAllInSinglePass(url, sz, (mCnt, sCnt, lCnt, pct, stage) -> handler.post(() -> {
                                if (act.isFinishing() || act.isDestroyed()) return;
                                tvSyncTitle.setText("Preparando sua conta");
                                int scaled = 5 + Math.round((Math.max(0, Math.min(100, pct)) / 100f) * 53f);
                                updateSyncBar(scaled);
                                if (tvSyncCountsLine != null) {
                                    tvSyncCountsLine.setText(scaled < 30 ? "Organizando seu perfil..." : "Otimizando sua conta...");
                                }
                            }));
                            sp.edit()
                                    .putBoolean("loaded_0", true)
                                    .putBoolean("loaded_1", true)
                                    .putBoolean("loaded_2", true)
                                    .putInt("version", ver)
                                    .apply();
                            syncAppCtx.getSharedPreferences("surubim_profile_picker_state", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("has_completed_first_load", true).apply();
                            MainActivity.invalidateLiveCache();

                            // Etapa 2 minimalista: Organizando capas, banners e logos TMDB com suavidade (sem pesar a API)
                            warmUpFirstHomeVisualsGentle(db);
                        } else {
                            int[] order = { 1, 2, 0 };
                            String[] names = { "Filmes", "Séries", "Canais" };
                            boolean[] flags = { needMovies, needSeries, needLive };
                            for (int i = 0; i < order.length; i++) {
                                if (!flags[i] || act.isFinishing() || act.isDestroyed()) continue;
                                final String nm = names[i];
                                final int t = order[i];
                                db.importOnlyType(url, t, sz, (n, pct) -> handler.post(() -> {
                                    if (act == null || act.isFinishing() || act.isDestroyed()) return;
                                    if (tvBgSyncPill != null) {
                                        tvBgSyncPill.setText("Organizando " + nm + "... " + Math.max(5, pct) + "%");
                                    }
                                }));
                                sp.edit().putBoolean("loaded_" + t, true).putInt("version", ver).apply();
                            }
                        }
                        ok = true;
                    } catch (Exception e) {
                        lastErr = e;
                        if (attempt < 2) {
                            try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                        }
                    }
                }
            } finally {
                autoImportRunning = false; anyAutoImportRunning = false;
                final boolean success = ok;
                final String errMsg = (lastErr != null && lastErr.getMessage() != null) ? lastErr.getMessage() : "Falha na conexão";
                handler.post(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (tvBgSyncPill != null) tvBgSyncPill.setVisibility(View.GONE);
                    if (success) {
                        if (fullLock && restartToProfilesAfterSync) {
                            pulseSyncLogoSmooth();
                            tvSyncTitle.setText("Tudo pronto");
                            tvSyncSub.setText("Reiniciando para abrir seus perfis...");
                            if (tvSyncCountsLine != null) tvSyncCountsLine.setText("Tudo pronto!");
                            updateSyncBar(100);
                            restartToProfilesAfterSync = false;
                            handler.postDelayed(() -> {
                                if (act.isFinishing() || act.isDestroyed()) return;
                                if (cb != null) cb.onFirstSetupComplete();
                                else finishOnboardingToHome();
                            }, 1200L);
                        } else {
                            if (fullLock) {
                                pulseSyncLogoSmooth();
                                tvSyncTitle.setText("Tudo pronto");
                                tvSyncSub.setText("Abrindo seu cinema em alta definição...");
                                if (tvSyncCountsLine != null) tvSyncCountsLine.setText("Tudo pronto!");
                                updateSyncBar(100);
                            }
                            loadRowsAsync();
                            handler.postDelayed(this::finishOnboardingToHome, fullLock ? 1800L : 600L);
                        }
                    } else if (fullLock && syncOverlay != null && syncOverlay.getVisibility() == View.VISIBLE) {
                        tvSyncTitle.setText("Conexão interrompida");
                        tvSyncSub.setText("Não foi possível concluir o download (" + errMsg + "). Verifique a internet e tente novamente.");
                        if (btnSyncRetry != null) {
                            btnSyncRetry.setVisibility(View.VISIBLE);
                            btnSyncRetry.requestFocus();
                        }
                    } else {
                        finishOnboardingToHome();
                    }
                });
            }
        }, "SurubimCatalogImport").start();
    }


    /**
     * Etapa 2 do primeiro acesso: mantem a tela minimalista exibindo "Organizando seu cinema"
     * enquanto pre-carrega suavemente (sem sobrecarregar a API TMDB) os banners HD, logos PNG
     * e capas iniciais para a Home abrir 100% montada e organizada.
     */
    private void warmUpFirstHomeVisualsGentle(final CatalogDb db) {
        if (db == null || act.isFinishing() || act.isDestroyed()) return;
        handler.post(() -> {
            if (act.isFinishing() || act.isDestroyed()) return;
            handler.removeCallbacks(syncTipTick);
            pulseSyncLogoSmooth();
            tvSyncTitle.setText(restartToProfilesAfterSync ? "Organizando seu catálogo" : "Organizando seu perfil");
            tvSyncSub.setText("Otimizando capas, destaques e perfis para abrir tudo na hora...");
            if (tvSyncCountsLine != null) tvSyncCountsLine.setText("Otimizando sua conta...");
            updateSyncBar(60);
        });
        try { ProfilePickerHelper.warmupTop10Banners(act); } catch (Throwable ignored) {}
        try {
            final boolean kidsMode = ProfileManager.isKidsMode(act);
            LinkedHashSet<String> used = new LinkedHashSet<>();
            List<CatalogDb.Item> movies = pickCuratedItems(db, 1, 8, used);
            List<CatalogDb.Item> series = pickCuratedItems(db, 2, 8, used);

            // 1. Resolve Hero real (Início + Filmes + Séries) e Top 10 Trending ANTES de liberar a tela inicial!
            List<CatalogDb.Item> heroHome = pickBlockbusterHeroItems(db, MODE_HOME, kidsMode, movies, series);
            List<CatalogDb.Item> heroMovies = pickBlockbusterHeroItems(db, MODE_MOVIES, kidsMode, movies, series);
            List<CatalogDb.Item> heroSeries = pickBlockbusterHeroItems(db, MODE_SERIES, kidsMode, movies, series);

            final List<CatalogDb.Item> top10Warm = new ArrayList<>();
            if (!kidsMode) {
                final CountDownLatch trendLatch = new CountDownLatch(1);
                final List<TmdbClient.TrendingItem> trendList = new ArrayList<>();
                TmdbClient.fetchTrendingItems(act, MODE_HOME, items -> {
                    if (items != null) trendList.addAll(items);
                    trendLatch.countDown();
                });
                TmdbClient.fetchTrendingItems(act, MODE_MOVIES, t -> {});
                TmdbClient.fetchTrendingItems(act, MODE_SERIES, t -> {});
                try { trendLatch.await(5500L, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
                LinkedHashSet<String> tSeen = new LinkedHashSet<>();
                for (TmdbClient.TrendingItem tr : trendList) {
                    if (top10Warm.size() >= 6) break;
                    CatalogDb.Item best = matchTrendingItemInCatalog(db, tr, MODE_HOME);
                    if (best != null) {
                        if (AdultContentFilter.isEnabled(act) && AdultContentFilter.isAdultItem(best)) continue;
                        if (tSeen.add(itemUid(best))) top10Warm.add(best);
                    }
                }
            }

            List<CatalogDb.Item> batch = new ArrayList<>();
            LinkedHashSet<String> bSeen = new LinkedHashSet<>();
            addPreloadSlice(batch, bSeen, heroHome, 5);
            addPreloadSlice(batch, bSeen, top10Warm, 6);
            addPreloadSlice(batch, bSeen, heroMovies, 2);
            addPreloadSlice(batch, bSeen, heroSeries, 2);
            addPreloadSlice(batch, bSeen, movies, 4);
            addPreloadSlice(batch, bSeen, series, 4);

            int total = Math.min(batch.size(), 22);
            long deadline = System.currentTimeMillis() + 24000L;
            // Processa em blocos de 3 paralelos sem OMDb: aquece Hero + Top 10 + Filmes + Séries antes de abrir!
            for (int i = 0; i < total; i += 3) {
                if (act.isFinishing() || act.isDestroyed() || System.currentTimeMillis() > deadline) break;
                final int end = Math.min(total, i + 3);
                int ops = 0;
                for (int j = i; j < end; j++) ops += (j < 11) ? 2 : 1;
                final CountDownLatch latch = new CountDownLatch(ops);
                for (int j = i; j < end; j++) {
                    final CatalogDb.Item it = batch.get(j);
                    final String cleanName = CatalogDb.stripYear2000(
                            (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name);
                    final boolean isPriorityVisual = (j < 11);
                    if (isPriorityVisual) {
                        TmdbClient.fetchTitleLogoAsync(act, it.type, cleanName, it.grp, bmp -> latch.countDown());
                    } else {
                        TmdbClient.prefetchTitleLogoAsync(act, it.type, cleanName, it.grp);
                    }
                    TmdbClient.fetchDetailsFast(act, it.type, cleanName, it.grp, d -> {
                        if (d != null && d.backdrop != null && !d.backdrop.isEmpty()) {
                            prefetchCardBackdropIntoCache(act, d.backdrop);
                            if (isPriorityVisual) {
                                loadHdBackdrop(d.backdrop, null, false, latch::countDown);
                                return;
                            } else {
                                prefetchHdIntoCache(d.backdrop);
                            }
                        }
                        latch.countDown();
                    });
                }
                try { latch.await(3600L, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
                final int doneNow = end;
                final int pctNow = 60 + Math.round((doneNow / (float) Math.max(1, total)) * 38f);
                final String stepMeta = (doneNow <= 6)
                        ? "Preparando destaques em HD..."
                        : (doneNow <= 12 ? "Aquecendo Top 10 e banners..." : "Quase tudo pronto...");
                handler.post(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (tvSyncCountsLine != null) tvSyncCountsLine.setText(stepMeta);
                    updateSyncBar(pctNow);
                });
                try { Thread.sleep(40L); } catch (InterruptedException ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private void updateSyncBar(int pct) {
        int clamped = Math.max(4, Math.min(100, pct));
        if (clamped == lastSyncPct) return;
        lastSyncPct = clamped;
        if (tvSyncPct != null) tvSyncPct.setText(clamped + "%");
        if (syncBarFill != null) {
            ViewGroup.LayoutParams lp = syncBarFill.getLayoutParams();
            if (lp != null) {
                lp.width = Math.round(dp(440) * (clamped / 100f));
                syncBarFill.setLayoutParams(lp);
            }
        }
    }

    // Curva cinematográfica suave e calma (estilo Netflix TV: 420ms horizontal, 400ms vertical)
    private final TimeInterpolator velvetInterp = t -> 1f - (float) Math.pow(1f - t, 3.0);
    private final java.util.WeakHashMap<HorizontalScrollView, ObjectAnimator> hScrollAnims = new java.util.WeakHashMap<>();
    private final java.util.WeakHashMap<ViewGroup, ValueAnimator> rowMorphAnims = new java.util.WeakHashMap<>();
    private ObjectAnimator vScrollAnim;

    private void velvetScrollH(HorizontalScrollView hsv, int targetX) {
        if (hsv == null) return;
        int clamped = Math.max(0, targetX);
        ObjectAnimator prev = hScrollAnims.get(hsv);
        if (prev != null) prev.cancel();
        int curX = hsv.getScrollX();
        if (Math.abs(curX - clamped) <= 2) return;
        ObjectAnimator anim = ObjectAnimator.ofInt(hsv, "scrollX", curX, clamped);
        anim.setDuration(420L);
        anim.setInterpolator(velvetInterp);
        hScrollAnims.put(hsv, anim);
        anim.start();
    }

    private void velvetScrollV(int targetY) {
        if (rowsScroll == null) return;
        int clamped = Math.max(0, targetY);
        if (vScrollAnim != null) vScrollAnim.cancel();
        int curY = rowsScroll.getScrollY();
        if (Math.abs(curY - clamped) <= 2) return;
        vScrollAnim = ObjectAnimator.ofInt(rowsScroll, "scrollY", curY, clamped);
        vScrollAnim.setDuration(400L);
        vScrollAnim.setInterpolator(velvetInterp);
        vScrollAnim.start();
    }

    private void alignRowVertically(View focusedView) {
        if (focusedView == null || rowsScroll == null) return;
        View cur = focusedView;
        while (cur != null && cur.getParent() instanceof View) {
            View parent = (View) cur.getParent();
            if (parent instanceof HorizontalScrollView && parent.getParent() instanceof View) {
                View sec = (View) parent.getParent();
                int[] scrollLoc = new int[2];
                int[] secLoc = new int[2];
                rowsScroll.getLocationOnScreen(scrollLoc);
                sec.getLocationOnScreen(secLoc);
                int relTop = secLoc[1] - scrollLoc[1];
                int desiredY = Math.max(0, rowsScroll.getScrollY() + relTop - dp(8));
                velvetScrollV(desiredY);
                return;
            }
            cur = parent;
        }
    }

    private HorizontalScrollView findParentHsv(View v) {
        View cur = v;
        while (cur != null && cur.getParent() instanceof View) {
            View p = (View) cur.getParent();
            if (p instanceof HorizontalScrollView) return (HorizontalScrollView) p;
            cur = p;
        }
        return null;
    }

    /**
     * Motor sincronizado em lockstep (estilo Netflix TV):
     * Um ÚNICO ValueAnimator de 420ms anima simultaneamente:
     *  - oldCard: openW -> closedW
     *  - newCard: closedW -> openW  (invariante: oldW + newW = constante => ZERO salto nos vizinhos!)
     *  - hsv.scrollX: curX -> targetX (ancoragem contínua tanto indo para a direita quanto voltando para a esquerda!)
     */
    private void animateRowLockstep(final ViewGroup rowKey, final HorizontalScrollView hsv,
                                    final FrameLayout[] allCards, final FrameLayout oldCard,
                                    final FrameLayout newCard, final int closedW, final int openW,
                                    final int targetX, final boolean instantOpen) {
        ValueAnimator prevAnim = rowMorphAnims.get(rowKey);
        if (prevAnim != null) {
            prevAnim.cancel();
            rowMorphAnims.remove(rowKey);
        }
        if (hsv != null) {
            ObjectAnimator prevH = hScrollAnims.get(hsv);
            if (prevH != null) prevH.cancel();
        }
        // Garante que qualquer terceiro card residual fique exatamente fechado
        for (FrameLayout c : allCards) {
            if (c != null && c != oldCard && c != newCard) {
                ViewGroup.LayoutParams lp = c.getLayoutParams();
                if (lp != null && lp.width != closedW) {
                    lp.width = closedW;
                    c.requestLayout();
                }
            }
        }
        final int clampedTargetX = Math.max(0, targetX);
        if (instantOpen || oldCard == null || oldCard == newCard) {
            if (oldCard != null && oldCard != newCard && oldCard.getLayoutParams() != null) {
                oldCard.getLayoutParams().width = closedW;
                oldCard.requestLayout();
            }
            if (newCard != null && newCard.getLayoutParams() != null && newCard.getLayoutParams().width != openW) {
                newCard.getLayoutParams().width = openW;
                newCard.requestLayout();
            }
            if (hsv != null) {
                if (instantOpen) hsv.scrollTo(clampedTargetX, 0);
                else velvetScrollH(hsv, clampedTargetX);
            }
            return;
        }

        final ViewGroup.LayoutParams oldLp = oldCard.getLayoutParams();
        final ViewGroup.LayoutParams newLp = newCard != null ? newCard.getLayoutParams() : null;
        final int startOldW = (oldLp != null) ? oldLp.width : openW;
        final int startNewW = (newLp != null) ? newLp.width : closedW;
        final int startX = (hsv != null) ? hsv.getScrollX() : clampedTargetX;

        final boolean[] wasCancelled = { false };
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(250L);
        va.setInterpolator(velvetInterp);
        va.addUpdateListener(a -> {
            if (act == null || act.isFinishing() || act.isDestroyed()) {
                a.cancel();
                return;
            }
            float f = (float) a.getAnimatedValue();
            if (oldLp != null) {
                int wOld = Math.round(startOldW + (closedW - startOldW) * f);
                if (oldLp.width != wOld) {
                    oldLp.width = wOld;
                    // Chama requestLayout no card (propaga card -> slot -> top10Row -> hsv sem pular filhos!)
                    oldCard.requestLayout();
                }
            }
            if (newLp != null && newCard != null) {
                int wNew = Math.round(startNewW + (openW - startNewW) * f);
                if (newLp.width != wNew) {
                    newLp.width = wNew;
                    newCard.requestLayout();
                }
            }
            if (hsv != null) {
                int sx = Math.round(startX + (clampedTargetX - startX) * f);
                if (hsv.getScrollX() != sx) {
                    hsv.scrollTo(sx, 0);
                }
            }
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator animation) {
                wasCancelled[0] = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (rowMorphAnims.get(rowKey) == va) rowMorphAnims.remove(rowKey);
                if (wasCancelled[0] || act == null || act.isFinishing() || act.isDestroyed()) return;
                if (oldLp != null && oldLp.width != closedW) {
                    oldLp.width = closedW;
                    oldCard.requestLayout();
                }
                if (newLp != null && newCard != null && newLp.width != openW) {
                    newLp.width = openW;
                    newCard.requestLayout();
                }
                if (hsv != null && hsv.getScrollX() != clampedTargetX) {
                    hsv.scrollTo(clampedTargetX, 0);
                }
            }
        });
        rowMorphAnims.put(rowKey, va);
        va.start();
    }

    public void destroy() {
        handler.removeCallbacksAndMessages(null);
        if (rowsScroll != null && lazyScrollListener != null) {
            android.view.ViewTreeObserver vto = rowsScroll.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.removeOnScrollChangedListener(lazyScrollListener);
            }
            lazyScrollListener = null;
        }
        if (heroBgFadeA != null) { heroBgFadeA.cancel(); heroBgFadeA = null; }
        if (heroBgFadeB != null) { heroBgFadeB.cancel(); heroBgFadeB = null; }
        if (stageHeightAnim != null) { stageHeightAnim.cancel(); stageHeightAnim = null; }
        if (glowColorAnim != null) { glowColorAnim.cancel(); glowColorAnim = null; }
        if (vScrollAnim != null) { vScrollAnim.cancel(); vScrollAnim = null; }
        for (ObjectAnimator a : hScrollAnims.values()) { if (a != null) a.cancel(); }
        hScrollAnims.clear();
        for (ValueAnimator a : rowMorphAnims.values()) { if (a != null) a.cancel(); }
        rowMorphAnims.clear();
        pendingLazyRows.clear();
        activeTop10CardReloaders.clear();
        pendingStagePreview = null;
        pendingNetworkRecovery = null;
    }

    private void setSectionHeaderTitle(LinearLayout sec, String title) {
        if (sec != null && sec.getChildCount() > 0 && sec.getChildAt(0) instanceof TextView) {
            ((TextView) sec.getChildAt(0)).setText(title);
        }
    }

    private LinearLayout buildRowSection(String title, LinearLayout rowContainer) {
        LinearLayout sec = new LinearLayout(act);
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setClipChildren(false);
        sec.setClipToPadding(false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(20);
        sec.setLayoutParams(slp);

        TextView tv = new TextView(act);
        tv.setText(title);
        tv.setTextColor(Color.parseColor("#F1F5F9"));
        tv.setTextSize(16.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(6), 0, 0, dp(8));
        sec.addView(tv);

        HorizontalScrollView hsv = new CinemaHorizontalScrollView(act);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setFocusable(false);
        hsv.setFocusableInTouchMode(false);
        hsv.setSmoothScrollingEnabled(true);
        hsv.setClipChildren(true);
        hsv.setClipToPadding(true);

        rowContainer.setOrientation(LinearLayout.HORIZONTAL);
        rowContainer.setClipChildren(false);
        rowContainer.setClipToPadding(false);
        rowContainer.setPadding(dp(6), dp(12), dp(460), dp(12));
        hsv.addView(rowContainer);
        sec.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sec;
    }

    // Scroll aveludado cinematográfico (curva ease-out 260ms, zero parada seca)
    private void smoothAnchorExactXInRow(View focusedView, int exactTargetX) {
        if (focusedView == null) return;
        userNavigatedRows = true;
        lastFocusedContentView = focusedView;
        View cur = focusedView;
        while (cur != null && cur.getParent() instanceof View) {
            View parent = (View) cur.getParent();
            if (parent instanceof HorizontalScrollView) {
                final HorizontalScrollView hsv = (HorizontalScrollView) parent;
                velvetScrollH(hsv, Math.max(0, exactTargetX));
                if (rowsScroll != null && hsv.getParent() instanceof View) {
                    View sec = (View) hsv.getParent();
                    int[] scrollLoc = new int[2];
                    int[] secLoc = new int[2];
                    rowsScroll.getLocationOnScreen(scrollLoc);
                    sec.getLocationOnScreen(secLoc);
                    int relTop = secLoc[1] - scrollLoc[1];
                    int desiredY = Math.max(0, rowsScroll.getScrollY() + relTop - dp(8));
                    velvetScrollV(desiredY);
                }
                return;
            }
            cur = parent;
        }
    }

    private void smoothCenterInRow(View focusedView) {
        if (focusedView == null) return;
        userNavigatedRows = true;
        lastFocusedContentView = focusedView;
        View cur = focusedView;
        while (cur != null && cur.getParent() instanceof View) {
            View parent = (View) cur.getParent();
            if (parent instanceof HorizontalScrollView) {
                HorizontalScrollView hsv = (HorizontalScrollView) parent;
                int hsvW = hsv.getWidth();
                int curX = hsv.getScrollX();
                int margin = dp(32);
                int leftEdge = focusedView.getLeft();
                int rightEdge = leftEdge + focusedView.getWidth();
                if (hsvW > 0) {
                    if (leftEdge < curX + margin) {
                        velvetScrollH(hsv, Math.max(0, leftEdge - margin));
                    } else if (rightEdge > curX + hsvW - margin) {
                        velvetScrollH(hsv, Math.max(0, rightEdge - hsvW + margin));
                    }
                }
                if (rowsScroll != null && hsv.getParent() instanceof View) {
                    View sec = (View) hsv.getParent();
                    int[] scrollLoc = new int[2];
                    int[] secLoc = new int[2];
                    rowsScroll.getLocationOnScreen(scrollLoc);
                    sec.getLocationOnScreen(secLoc);
                    int relTop = secLoc[1] - scrollLoc[1];
                    int desiredY = Math.max(0, rowsScroll.getScrollY() + relTop - dp(8));
                    velvetScrollV(desiredY);
                }
                return;
            }
            cur = parent;
        }
    }

    private static Map<String, CatalogDb.ProgressEntry> loadProgressEntryMap(CatalogDb db, List<CatalogDb.Item> items) {
        Map<String, CatalogDb.ProgressEntry> map = new java.util.HashMap<>();
        if (db == null || items == null || items.isEmpty()) return map;
        for (CatalogDb.Item it : items) {
            if (it != null && it.url != null && !it.url.isEmpty() && !map.containsKey(it.url)) {
                CatalogDb.ProgressEntry pe = db.getProgressEntryForItem(it);
                if (pe != null) map.put(it.url, pe);
            }
        }
        return map;
    }

    private void renderContinueRow(List<CatalogDb.Item> items, Map<String, CatalogDb.ProgressEntry> progressMap) {
        boolean cwHadFocus = (cwRow != null && cwRow.hasFocus());
        cwRow.removeAllViews();
        if (items == null || items.isEmpty()) {
            cwSection.setVisibility(View.GONE);
            return;
        }
        cwSection.setVisibility(View.VISIBLE);
        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final boolean isLast = (i == items.size() - 1);
            final FrameLayout card = makeCleanCard(dp(248), dp(140), dp(10));

            ImageView img = new ImageView(act);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final String cwTitle = CatalogDb.stripYear2000(
                    it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            if (it.type == 0) {
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (it.logo != null && !it.logo.isEmpty()) ImageLoader.get(act).load(it.logo, img);
            } else {
                // Carrega o BACKDROP horizontal 16:9 oficial da TMDB (nunca corta pôster vertical 2:3!)
                TmdbClient.fetchDetailsFast(act, it.type, cwTitle, it.grp, entry -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
                        loadCardBackdropStatic(act, entry.backdrop, img);
                    } else {
                        TmdbClient.loadProPoster(act, it.type, cwTitle, it.grp, it.logo, img);
                    }
                });
            }

            View scrim = new View(act);
            scrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{ Color.parseColor("#F005070C"), Color.parseColor("#7A05070C"), Color.parseColor("#0005070C") }
            ));
            card.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(76), Gravity.BOTTOM));

            CatalogDb.ProgressEntry peCw = (progressMap != null && it.url != null) ? progressMap.get(it.url) : null;
            long savedMs = (peCw != null && !peCw.completed) ? peCw.posMs : 0L;
            long durMs = (peCw != null && peCw.durMs > 0L) ? peCw.durMs : (it.type == 2 ? 2700000L : 5400000L);

            // Bloco tipográfico limpo na base do card (zero caixinha/botão flutuante no topo!)
            LinearLayout metaBox = new LinearLayout(act);
            metaBox.setOrientation(LinearLayout.VERTICAL);

            TextView lbl = new TextView(act);
            lbl.setText(CatalogDb.stripYear2000(it.type == 2 && it.seriesName != null ? it.seriesName : it.name));
            lbl.setTextColor(Color.WHITE);
            lbl.setTextSize(13f);
            lbl.setMaxLines(1);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            metaBox.addView(lbl, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (it.type == 2 && it.season > 0 && it.episode > 0) {
                TextView epSub = new TextView(act);
                boolean isNext = (savedMs < 5000L);
                String subTxt = isNext
                        ? String.format(Locale.US, "Próximo  ·  T%d Ep. %02d", it.season, it.episode)
                        : String.format(Locale.US, "T%d  ·  Ep. %02d", it.season, it.episode);
                epSub.setText(subTxt);
                epSub.setTextColor(Color.parseColor(isNext ? "#E8BC66" : "#CBD5E1"));
                epSub.setTextSize(10.5f);
                epSub.setLetterSpacing(0.03f);
                epSub.setMaxLines(1);
                epSub.setEllipsize(TextUtils.TruncateAt.END);
                epSub.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = dp(2);
                metaBox.addView(epSub, slp);
            }

            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            mlp.leftMargin = dp(12);
            mlp.rightMargin = dp(12);
            mlp.bottomMargin = savedMs >= 5000L ? dp(10) : dp(9);
            card.addView(metaBox, mlp);

            if (savedMs >= 5000L) {
                View barBg = new View(act);
                barBg.setBackgroundColor(Color.parseColor("#38FFFFFF"));
                card.addView(barBg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM));

                View barFill = new View(act);
                barFill.setBackgroundColor(Color.WHITE);
                int barW = Math.max(dp(22), Math.min(dp(238), (int) (dp(248) * Math.min(0.95f, Math.max(0.08f, ((float) savedMs / (float) durMs))))));
                card.addView(barFill, new FrameLayout.LayoutParams(barW, dp(3), Gravity.BOTTOM | Gravity.START));
            }

            final int cwIdx = i;
            
            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(10));
                if (has) {
                    smoothCenterInRow(card);
                    previewItemOnStage(it, items, cwIdx);
                }
            });
            card.setOnKeyListener(makeRowEdgeKeyListener(isFirst, isLast));
            card.setOnClickListener(v -> {
                if (cb == null) return;
                if (it.type == 1 || it.type == 2) cb.onOpenDetails(it);
                else cb.onOpenContinueItem(it);
            });
            card.setOnLongClickListener(v -> { if (cb != null) cb.onShowContinueOptions(it); return true; });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(248), dp(140));
            if (!isFirst) lp.leftMargin = dp(16);
            cwRow.addView(card, lp);
        }
        if (cwHadFocus && cwRow.getChildCount() > 0) {
            cwRow.getChildAt(0).requestFocus();
        }
    }

    private void flushVisibleLazyRows() {
        if (pendingLazyRows.isEmpty() || rowsScroll == null || act.isFinishing() || act.isDestroyed()) return;
        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int preloadBottom = Math.round(screenH * 1.65f);
        int[] loc = new int[2];
        java.util.Iterator<LazyRowEntry> it = pendingLazyRows.iterator();
        while (it.hasNext()) {
            LazyRowEntry e = it.next();
            if (e.loaded) { it.remove(); continue; }
            e.section.getLocationOnScreen(loc);
            if (loc[1] <= preloadBottom) {
                e.loaded = true;
                e.loader.run();
                it.remove();
            }
        }
    }

    private void renderPosterRow(LinearLayout section, LinearLayout row, List<CatalogDb.Item> items, int type) {
        renderPosterRow(section, row, items, type, true);
    }

    private void renderPosterRow(final LinearLayout section, final LinearLayout row, final List<CatalogDb.Item> items, final int type, final boolean eagerLoad) {
        row.removeAllViews();
        if (items == null || items.isEmpty()) {
            section.setVisibility(View.GONE);
            return;
        }
        section.setVisibility(View.VISIBLE);

        // Assinatura SURUBIM Spotlight em lockstep 420ms (estilo Netflix TV): card #0 já nasce aberto e o deslize para os 2 lados é 100% contínuo!
        final int cardH = dp(212);
        final int closedW = dp(146);
        final int openW = dp(378);
        final int radius = dp(10);
        final int gap = dp(14);
        final int stepPx = closedW + gap;
        final int rowEpoch = loadEpoch;
        final Runnable[] cardLoaders = new Runnable[items.size()];
        final FrameLayout[] allCards = new FrameLayout[items.size()];
        final ImageView[] allLogos = new ImageView[items.size()];
        final TextView[] allFallbacks = new TextView[items.size()];
        final int[] activeIdxRef = { 0 }; // Card #0 já nasce aberto em 16:9!

        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            final boolean isFirst = (i == 0);
            final FrameLayout card = makeCleanCard(isFirst ? openW : closedW, cardH, radius);
            allCards[i] = card;

            final ImageView img = new ImageView(act);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(act);
            scrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{ Color.parseColor("#E805070C"), Color.parseColor("#6605070C"), Color.parseColor("#0005070C") }
            ));
            card.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(104), Gravity.BOTTOM));

            final String cleanTitle = CatalogDb.stripYear2000(
                    type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);

            final ImageView ivLogo = new ImageView(act);
            ivLogo.setVisibility(View.GONE);
            card.addView(ivLogo, new FrameLayout.LayoutParams(dp(116), dp(46), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            allLogos[i] = ivLogo;

            final TextView tvFallback = new TextView(act);
            tvFallback.setText(cleanTitle);
            tvFallback.setTextColor(Color.parseColor("#F8FAFC"));
            tvFallback.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvFallback.setMaxLines(2);
            tvFallback.setEllipsize(TextUtils.TruncateAt.END);
            tvFallback.setShadowLayer(4f, 0f, 1.5f, Color.parseColor("#DD000000"));
            card.addView(tvFallback, new FrameLayout.LayoutParams(dp(124), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            allFallbacks[i] = tvFallback;

            setSpotlightLogoState(ivLogo, tvFallback, isFirst);

            final boolean[] mediaLoading = { false };
            final Runnable loadCardMedia = () -> {
                if (act.isFinishing() || act.isDestroyed() || loadEpoch != rowEpoch) return;
                boolean hasImg = (img.getDrawable() != null);
                boolean hasLogo = (ivLogo.getVisibility() == View.VISIBLE);
                if (hasImg && hasLogo) return;
                if (mediaLoading[0]) return;
                mediaLoading[0] = true;
                handler.postDelayed(() -> mediaLoading[0] = false, 4500L);
                if (!hasImg) {
                    TmdbClient.fetchDetailsFast(act, type, cleanTitle, it.grp, entry -> {
                        if (act.isFinishing() || act.isDestroyed() || loadEpoch != rowEpoch) return;
                        if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
                            loadCardBackdropStatic(act, entry.backdrop, img);
                        } else {
                            TmdbClient.loadProPoster(act, type, cleanTitle, it.grp, it.logo, img);
                        }
                    });
                }
                if (!hasLogo) {
                    TmdbClient.fetchTitleLogoAsync(act, type, cleanTitle, it.grp, bmp -> {
                        if (act.isFinishing() || act.isDestroyed() || loadEpoch != rowEpoch) return;
                        if (bmp != null && !bmp.isRecycled()) {
                            ivLogo.setImageBitmap(bmp);
                            ivLogo.setVisibility(View.VISIBLE);
                            tvFallback.setVisibility(View.GONE);
                        }
                    });
                }
            };
            cardLoaders[i] = loadCardMedia;

            final int cardIdx = i;
            card.setOnFocusChangeListener((v, has) -> {
                styleCleanBorder(card, has, radius);
                if (Build.VERSION.SDK_INT >= 21) {
                    card.setElevation(has ? dp(12) : dp(2));
                    card.setZ(has ? 10f : 1f);
                }
                if (!has) return;

                userNavigatedRows = true;
                lastFocusedContentView = card;
                int prevIdx = activeIdxRef[0];
                activeIdxRef[0] = cardIdx;

                if (prevIdx != cardIdx) {
                    if (prevIdx >= 0 && prevIdx < allLogos.length) {
                        setSpotlightLogoState(allLogos[prevIdx], allFallbacks[prevIdx], false);
                    }
                    setSpotlightLogoState(ivLogo, tvFallback, true);
                }

                HorizontalScrollView hsv = findParentHsv(card);
                FrameLayout oldC = (prevIdx >= 0 && prevIdx < allCards.length) ? allCards[prevIdx] : null;
                animateRowLockstep(row, hsv, allCards, oldC, card, closedW, openW, cardIdx * stepPx, prevIdx == cardIdx);
                alignRowVertically(card);

                for (int k = cardIdx; k <= Math.min(cardLoaders.length - 1, cardIdx + 3); k++) {
                    if (cardLoaders[k] != null) cardLoaders[k].run();
                }
                previewItemOnStage(it, items, cardIdx);
                if (!pendingLazyRows.isEmpty()) flushVisibleLazyRows();
            });

            card.setOnKeyListener(makeRowEdgeKeyListener(isFirst, false));
            card.setOnClickListener(v -> { if (cb != null) cb.onOpenDetails(it); });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(isFirst ? openW : closedW, cardH);
            if (!isFirst) lp.leftMargin = gap;
            row.addView(card, lp);
        }

        // Disparo organizado (max 5 cards visiveis cadenciados a cada 180ms); restante carrega sob demanda ao navegar para a direita
        final Runnable startRowInitialWave = () -> {
            int initCount = Math.min(6, cardLoaders.length);
            for (int k = 0; k < initCount; k++) {
                final Runnable loader = cardLoaders[k];
                if (loader != null) {
                    if (k < 2) loader.run();
                    else handler.postDelayed(loader, (k - 1) * 65L);
                }
            }
        };
        if (eagerLoad) {
            handler.postDelayed(startRowInitialWave, (type == 2) ? 140L : 40L);
        } else {
            pendingLazyRows.add(new LazyRowEntry(section, startRowInitialWave));
        }

        final String secTitle = (section.getChildCount() > 0 && section.getChildAt(0) instanceof TextView)
                ? ((TextView) section.getChildAt(0)).getText().toString()
                : (type == 2 ? "Séries" : "Filmes");
        final String grpFilter = (!items.isEmpty() && !secTitle.contains("Destaque")) ? items.get(0).grp : null;

        final int moreIdx = items.size();
        final FrameLayout moreCard = makeCleanCard(closedW, cardH, radius);
        LinearLayout moreBox = new LinearLayout(act);
        moreBox.setOrientation(LinearLayout.VERTICAL);
        moreBox.setGravity(Gravity.CENTER);
        moreBox.setBackgroundColor(Color.parseColor("#101624"));

        TextView plus = new TextView(act);
        plus.setText("+");
        plus.setTextColor(Color.parseColor("#E8BC66"));
        plus.setTextSize(32f);
        plus.setGravity(Gravity.CENTER);
        moreBox.addView(plus);

        TextView moreLbl = new TextView(act);
        moreLbl.setText("Ver todos");
        moreLbl.setTextColor(Color.parseColor("#CBD5E1"));
        moreLbl.setTextSize(13f);
        moreLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        moreLbl.setGravity(Gravity.CENTER);
        moreLbl.setPadding(0, dp(6), 0, 0);
        moreBox.addView(moreLbl);

        moreCard.addView(moreBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        moreCard.setOnFocusChangeListener((v, has) -> {
            styleCleanBorder(moreCard, has, radius);
            if (Build.VERSION.SDK_INT >= 21) {
                moreCard.setElevation(has ? dp(12) : dp(2));
                moreCard.setZ(has ? 10f : 1f);
            }
            if (!has) return;
            userNavigatedRows = true;
            lastFocusedContentView = moreCard;
            int prevIdx = activeIdxRef[0];
            activeIdxRef[0] = -1;
            if (prevIdx >= 0 && prevIdx < allLogos.length) {
                setSpotlightLogoState(allLogos[prevIdx], allFallbacks[prevIdx], false);
            }
            HorizontalScrollView hsv = findParentHsv(moreCard);
            FrameLayout oldC = (prevIdx >= 0 && prevIdx < allCards.length) ? allCards[prevIdx] : null;
            animateRowLockstep(row, hsv, allCards, oldC, null, closedW, closedW, moreIdx * stepPx, false);
            alignRowVertically(moreCard);
        });
        moreCard.setOnKeyListener(makeRowEdgeKeyListener(false, true));
        moreCard.setOnClickListener(v -> ProCategoryGridDialog.show(act, secTitle, type, grpFilter, it -> { if (cb != null) cb.onOpenDetails(it); }));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(closedW, cardH);
        mlp.leftMargin = gap;
        row.addView(moreCard, mlp);
    }

    private void bindFirstValidHeroAndReveal(final int attemptIdx, final int modeSnap, final int myEpoch) {
        if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
        if (attemptIdx >= heroItems.size()) {
            // Rede oscilou e nenhum slide carregou backdrop ainda: exibe o 1º item e agenda recuperação automática!
            heroNeedsRecovery = true;
            if (!heroItems.isEmpty()) {
                heroIdx = 0;
                renderDots();
                bindHeroItem(heroItems.get(0), false, () -> {
                    if (loadEpoch == myEpoch) {
                        modeWarmLoaded[modeSnap] = true;
                        revealInitialStageSmooth();
                    }
                });
            } else {
                modeWarmLoaded[modeSnap] = true;
                revealInitialStageSmooth();
            }
            scheduleNetworkRecoveryIfNeeded(modeSnap, myEpoch);
            return;
        }
        final CatalogDb.Item cand = heroItems.get(attemptIdx);
        final String cTitle = CatalogDb.stripYear2000(
                cand.type == 2 && cand.seriesName != null && !cand.seriesName.isEmpty() ? cand.seriesName : cand.name);
        TmdbClient.fetchDetailsPriority(act, cand.type, cTitle, cand.grp, entry -> {
            if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
            if (entry != null && entry.backdrop != null && !entry.backdrop.isEmpty()) {
                heroIdx = attemptIdx;
                renderDots();
                TmdbClient.fetchTitleLogoPriority(act, cand.type, cTitle, cand.grp, logoBmp -> {
                    if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap || loadEpoch != myEpoch) return;
                    bindHeroItem(cand, false, () -> {
                        if (loadEpoch == myEpoch) {
                            String hdCheck = entry.backdrop.replace("/t/p/w780", "/t/p/w1280").replace("/t/p/w500", "/t/p/w1280").replace("/t/p/w300", "/t/p/w1280");
                            if (HD_CACHE.get(hdCheck) == null) {
                                heroNeedsRecovery = true;
                                scheduleNetworkRecoveryIfNeeded(modeSnap, myEpoch);
                            }
                            modeWarmLoaded[modeSnap] = true;
                            revealInitialStageSmooth();
                        }
                        // Pré-aquece todos os demais slides do Hero em HD sem apagá-los caso a rede oscile!
                        final List<CatalogDb.Item> snapshot = new ArrayList<>(heroItems);
                        for (int hi = 0; hi < snapshot.size(); hi++) {
                            if (hi == attemptIdx) continue;
                            final CatalogDb.Item hItem = snapshot.get(hi);
                            final String hTitle = CatalogDb.stripYear2000(
                                    hItem.type == 2 && hItem.seriesName != null && !hItem.seriesName.isEmpty() ? hItem.seriesName : hItem.name);
                            TmdbClient.prefetchTitleLogoAsync(act, hItem.type, hTitle, hItem.grp);
                            TmdbClient.fetchDetailsFast(act, hItem.type, hTitle, hItem.grp, ent -> {
                                if (ent != null && ent.backdrop != null && !ent.backdrop.isEmpty()) {
                                    prefetchHdIntoCache(ent.backdrop);
                                }
                            });
                        }
                    });
                });
            } else {
                bindFirstValidHeroAndReveal(attemptIdx + 1, modeSnap, myEpoch);
            }
        });
    }

    private void bindHeroItem(final CatalogDb.Item it, boolean animate, final Runnable onReady) {
        activeHeroItem = it;
        if (btnHeroDetails != null && it != null) {
            btnHeroDetails.setText(it.type == 2 ? "ⓘ  Ir para a série" : "ⓘ  Ir para o filme");
        }
        bindStageVisual(it, animate, onReady);
    }

    private void bindStageVisual(final CatalogDb.Item it, boolean animate, final Runnable onReady) {
        if (it == null || act.isFinishing() || act.isDestroyed()) {
            if (onReady != null) onReady.run();
            return;
        }
        final CatalogDb.Item prevItem = activeStagePreviewItem;
        final boolean wasBrand = stageShowingStreamingBrand;
        activeStreamingBrandKey = null;
        if (stageShowingStreamingBrand) {
            stageShowingStreamingBrand = false;
            setHeroImgClipFullBleed(false);
        }
        activeStagePreviewItem = it;
        // Só limpa o fundo imediatamente quando vem de uma arte de marca de Streaming; entre filmes/séries faz crossfade contínuo sem tela preta!
        if (wasBrand) {
            fadeOutStaleStageBackdrop();
        }
        final String cleanTitle = CatalogDb.stripYear2000(
                it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
        final String typeLabel = it.type == 2 ? "Série" : (it.type == 1 ? "Filme" : "Ao Vivo");

        android.graphics.Bitmap cachedLogo = TmdbClient.getCachedTitleLogo(it.type, cleanTitle, it.grp);
        if (cachedLogo != null && !cachedLogo.isRecycled()) {
            ivHeroLogo.setImageBitmap(cachedLogo);
            ivHeroLogo.setVisibility(View.VISIBLE);
            tvHeroTitle.setVisibility(View.GONE);
        } else {
            tvHeroTitle.setText(cleanTitle);
            tvHeroTitle.setVisibility(View.VISIBLE);
            ivHeroLogo.setVisibility(View.GONE);
        }
        CatalogDb.TmdbEntry cachedEntry = TmdbClient.getCachedDetails(it.type, cleanTitle, it.grp);
        if (cachedEntry != null) {
            // Hit síncrono em memória (0 ms): sinopse, nota, ano e banner aparecem no mesmo frame!
            StringBuilder meta = new StringBuilder(typeLabel);
            if (it.grp != null && !it.grp.isEmpty()) meta.append("  ·  ").append(it.grp);
            if (cachedEntry.year != null && !cachedEntry.year.isEmpty()) meta.append("  ·  ").append(cachedEntry.year);
            if (cachedEntry.rating != null && !cachedEntry.rating.isEmpty()) meta.append("  ·  ★ ").append(cachedEntry.rating);
            tvHeroMeta.setText(meta.toString());
            tvHeroOverview.setText(cachedEntry.overview != null ? cachedEntry.overview : "");
            if (cachedEntry.backdrop != null && !cachedEntry.backdrop.isEmpty()) {
                crossfadeHeroBackdrop(cachedEntry.backdrop, animate, onReady);
            } else if (onReady != null) {
                onReady.run();
            }
        } else {
            tvHeroMeta.setText(typeLabel + (it.grp != null && !it.grp.isEmpty() ? ("  ·  " + it.grp) : ""));
            tvHeroOverview.setText("");
            TmdbClient.fetchDetailsPriority(act, it.type, cleanTitle, it.grp, entry -> {
                if (activeStagePreviewItem != it || act.isFinishing() || act.isDestroyed()) return;
                if (entry != null) {
                    StringBuilder meta = new StringBuilder(typeLabel);
                    if (it.grp != null && !it.grp.isEmpty()) meta.append("  ·  ").append(it.grp);
                    if (entry.year != null && !entry.year.isEmpty()) meta.append("  ·  ").append(entry.year);
                    if (entry.rating != null && !entry.rating.isEmpty()) meta.append("  ·  ★ ").append(entry.rating);
                    tvHeroMeta.setText(meta.toString());
                    if (entry.overview != null && !entry.overview.isEmpty()) {
                        tvHeroOverview.setText(entry.overview);
                    }
                    if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                        crossfadeHeroBackdrop(entry.backdrop, animate, onReady);
                        return;
                    }
                }
                if (onReady != null) onReady.run();
            });
        }

        if (cachedLogo == null) {
            TmdbClient.fetchTitleLogoPriority(act, it.type, cleanTitle, it.grp, bmp -> {
                if (activeStagePreviewItem != it || act.isFinishing() || act.isDestroyed()) return;
                if (bmp != null && !bmp.isRecycled()) {
                    ivHeroLogo.setImageBitmap(bmp);
                    ivHeroLogo.setAlpha(0f);
                    ivHeroLogo.setVisibility(View.VISIBLE);
                    tvHeroTitle.setVisibility(View.GONE);
                    ivHeroLogo.animate().alpha(1f).setDuration(220L).start();
                }
            });
        }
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
            g.setColor(Color.parseColor(active ? "#F8FAFC" : "#44FFFFFF"));
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(active ? dp(24) : dp(6), dp(5));
            if (i > 0) lp.leftMargin = dp(6);
            dotsRow.addView(dot, lp);
        }
    }

    // Botões limpos de cinema (sem bordas amarelas genéricas nem cortes!)
    private TextView makeHeroActionBtn(String label, final boolean primary) {
        final TextView btn = new TextView(act);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(26), 0, dp(26), 0);
        btn.setTextSize(14f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setFocusable(true);
        btn.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);

        final Runnable paint = () -> {
            boolean f = btn.hasFocus();
            boolean kids = ProfileManager.isKidsMode(act);
            GradientDrawable gd;
            if (primary && f) {
                gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        kids ? new int[]{ Color.parseColor("#7DD3FC"), Color.parseColor("#2DD4BF") }
                             : new int[]{ Color.parseColor("#F6D98E"), Color.parseColor("#D9A441") });
                gd.setCornerRadius(dp(24));
                btn.setTextColor(Color.parseColor("#05070C"));
            } else {
                gd = new GradientDrawable();
                gd.setCornerRadius(dp(24));
                if (primary) {
                    gd.setColor(Color.parseColor(kids ? "#2238BDF8" : "#1FE5B85C"));
                    gd.setStroke(dp(1), Color.parseColor(kids ? "#887DD3FC" : "#80E5B85C"));
                    btn.setTextColor(Color.parseColor(kids ? "#E0F2FE" : "#FDF8EC"));
                } else {
                    gd.setColor(Color.parseColor(f ? "#24FFFFFF" : "#12FFFFFF"));
                    gd.setStroke(dp(1), Color.parseColor(f ? (kids ? "#7DD3FC" : "#E5B85C") : "#24FFFFFF"));
                    btn.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#CBD5E1"));
                }
            }
            btn.setBackground(gd);
        };
        paint.run();
        btn.setOnFocusChangeListener((v, has) -> {
            paint.run();
            btn.animate().cancel();
            btn.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(200L).setInterpolator(smoothInterp).start();
            if (has && rowsScroll != null) rowsScroll.smoothScrollTo(0, 0);
        });
        return btn;
    }

    private FrameLayout makeCleanCard(int w, int h, final int radius) {
        FrameLayout card = new FrameLayout(act);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackgroundColor(Color.parseColor("#111726"));
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        if (Build.VERSION.SDK_INT >= 21) {
            card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                }
            });
            card.setClipToOutline(true);
        }
        styleCleanBorder(card, false, radius);
        return card;
    }

    /**
     * Moldura cinema refinada em camada superior (foreground):
     * - Focado: aro externo branco luminoso (2.5dp) + filete interno escuro (1.5dp) para separação nítida nível Apple TV/Netflix!
     * - Desfocado: contorno hairline translúcido sutil (1dp) sem cortar cantos.
     */
    private void styleCleanBorder(FrameLayout card, boolean focused, int radius) {
        if (focused) {
            int thinPx = Math.max(2, Math.round(act.getResources().getDisplayMetrics().density * 1.5f));
            GradientDrawable outerWhite = new GradientDrawable();
            outerWhite.setColor(Color.TRANSPARENT);
            outerWhite.setCornerRadius(radius);
            outerWhite.setStroke(thinPx, Color.parseColor("#EBF8FAFC"));
            if (Build.VERSION.SDK_INT >= 23) {
                card.setForeground(outerWhite);
            } else {
                card.setBackground(outerWhite);
            }
        } else {
            GradientDrawable idle = new GradientDrawable();
            idle.setColor(Color.TRANSPARENT);
            idle.setCornerRadius(radius);
            idle.setStroke(dp(1), Color.parseColor("#1EFFFFFF"));
            if (Build.VERSION.SDK_INT >= 23) {
                card.setForeground(idle);
            } else {
                card.setBackground(idle);
            }
        }
    }

    private void applyCardFocus(FrameLayout card, boolean focused, int radius) {
        styleCleanBorder(card, focused, radius);
        card.animate().cancel();
        card.animate().scaleX(focused ? 1.045f : 1f).scaleY(focused ? 1.045f : 1f)
                .setDuration(240L).setInterpolator(smoothInterp).start();
        if (Build.VERSION.SDK_INT >= 21) {
            card.setElevation(focused ? dp(14) : dp(2));
            card.setZ(focused ? 10f : 1f);
        }
    }

    private boolean handleLeftToSidebar(View v, int keyCode, KeyEvent ev) {
        if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (cb != null) cb.onFocusSidebar();
            return true;
        }
        return false;
    }

    private List<View> getOrderedVisibleShelves() {
        List<View> list = new ArrayList<>();
        LinearLayout[] fixed = { cwSection, top10Section, streamingSection, moviesSection, seriesSection };
        for (LinearLayout s : fixed) {
            if (s != null && s.getVisibility() == View.VISIBLE && findFirstCardInShelf(s) != null) {
                list.add(s);
            }
        }
        if (dynamicRowsBox != null) {
            for (int k = 0; k < dynamicRowsBox.getChildCount(); k++) {
                View ch = dynamicRowsBox.getChildAt(k);
                if (ch != null && ch.getVisibility() == View.VISIBLE && findFirstCardInShelf(ch) != null) {
                    list.add(ch);
                }
            }
        }
        if (sportsSection != null && sportsSection.getVisibility() == View.VISIBLE && findFirstCardInShelf(sportsSection) != null) {
            list.add(sportsSection);
        }
        return list;
    }

    private HorizontalScrollView findShelfScroll(View shelf) {
        if (!(shelf instanceof ViewGroup)) return null;
        ViewGroup vg = (ViewGroup) shelf;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View ch = vg.getChildAt(i);
            if (ch instanceof HorizontalScrollView) return (HorizontalScrollView) ch;
        }
        return null;
    }

    private View findFirstFocusable(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        if (v.isFocusable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View found = findFirstFocusable(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private View findFirstCardInShelf(View shelf) {
        HorizontalScrollView hsv = findShelfScroll(shelf);
        if (hsv == null || hsv.getChildCount() == 0) return null;
        View inner = hsv.getChildAt(0);
        if (!(inner instanceof ViewGroup)) return null;
        ViewGroup row = (ViewGroup) inner;
        for (int i = 0; i < row.getChildCount(); i++) {
            View found = findFirstFocusable(row.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private int findShelfIndexOf(List<View> shelves, View card) {
        if (card == null) return -1;
        android.view.ViewParent p = card.getParent();
        while (p != null) {
            if (p instanceof View) {
                int idx = shelves.indexOf(p);
                if (idx >= 0) return idx;
            }
            p = p.getParent();
        }
        return -1;
    }

    private boolean focusFirstCardOfShelf(View shelf) {
        if (shelf == null) return false;
        HorizontalScrollView hsv = findShelfScroll(shelf);
        View first = findFirstCardInShelf(shelf);
        if (first == null) return false;
        if (hsv != null) {
            ObjectAnimator prev = hScrollAnims.get(hsv);
            if (prev != null) prev.cancel();
            hsv.scrollTo(0, 0);
        }
        first.requestFocus();
        return true;
    }

    private View.OnKeyListener makeRowEdgeKeyListener(final boolean isFirst, final boolean isLast) {
        return (v, keyCode, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (isCardInTopVisibleShelf(v)) {
                        expandHeroAndFocusPlay();
                        return true;
                    }
                    List<View> shelves = getOrderedVisibleShelves();
                    int idx = findShelfIndexOf(shelves, v);
                    if (idx > 0 && focusFirstCardOfShelf(shelves.get(idx - 1))) {
                        return true;
                    }
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (isCardInBottomVisibleShelf(v)) {
                        return true; // Trava na última fileira — nunca escapa para o menu lateral!
                    }
                    List<View> shelves = getOrderedVisibleShelves();
                    int idx = findShelfIndexOf(shelves, v);
                    if (idx >= 0 && idx + 1 < shelves.size() && focusFirstCardOfShelf(shelves.get(idx + 1))) {
                        return true;
                    }
                }
                if (isFirst && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (cb != null) cb.onFocusSidebar();
                    return true;
                }
                if (isLast && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    return true;
                }
            }
            return false;
        };
    }


    // ==================== AMBIENT GLOW CINEMATOGRÁFICO (0ms na UI thread, 0 custo de API) ====================
    private void applyAmbientGlowColor(int accentColor) {
        if (ambientGlowDrawable == null) return;
        int cCenter = Color.argb(26, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
        int cMid = Color.argb(10, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
        ambientGlowDrawable.setColors(new int[]{ cCenter, cMid, Color.TRANSPARENT });
    }

    private void animateAmbientGlowTo(int targetColor) {
        if (ambientGlowDrawable == null || act.isFinishing() || act.isDestroyed()) return;
        if (targetColor == currentGlowColor) return;
        if (glowColorAnim != null) glowColorAnim.cancel();
        final int startCol = currentGlowColor;
        glowColorAnim = ValueAnimator.ofFloat(0f, 1f);
        glowColorAnim.setDuration(650L);
        glowColorAnim.setInterpolator(velvetInterp);
        glowColorAnim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            int c = (Integer) argbEval.evaluate(f, startCol, targetColor);
            currentGlowColor = c;
            applyAmbientGlowColor(c);
        });
        glowColorAnim.start();
    }

    private void updateAmbientGlowFromBitmap(final String key, final Bitmap bmp) {
        if (bmp == null || bmp.isRecycled() || ambientGlowDrawable == null) return;
        final int fallback = ProfileManager.isKidsMode(act) ? Color.parseColor("#38BDF8") : Color.parseColor("#D9A441");
        if (key != null) {
            Integer cached = GLOW_COLOR_CACHE.get(key);
            if (cached != null) {
                animateAmbientGlowTo(cached);
                return;
            }
        }
        AppExecutors.io(() -> {
            int accent = extractCinematicAccent(bmp, fallback);
            if (key != null) GLOW_COLOR_CACHE.put(key, accent);
            handler.post(() -> {
                if (!act.isFinishing() && !act.isDestroyed()) animateAmbientGlowTo(accent);
            });
        });
    }

    private static int extractCinematicAccent(Bitmap bmp, int fallbackColor) {
        try {
            if (bmp == null || bmp.isRecycled()) return fallbackColor;
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w < 16 || h < 9) return fallbackColor;
            float[] hsv = new float[3];
            float bestScore = -1f;
            int bestColor = fallbackColor;
            int cols = 16, rows = 9;
            for (int ry = 1; ry < rows - 1; ry++) {
                int y = (h * ry) / rows;
                for (int rx = 1; rx < cols - 1; rx++) {
                    int x = (w * rx) / cols;
                    int px = bmp.getPixel(x, y);
                    Color.colorToHSV(px, hsv);
                    float s = hsv[1], v = hsv[2];
                    if (v < 0.22f || v > 0.96f || s < 0.18f) continue;
                    // Prefere cores ricas e cinematográficas sem estourar em neon
                    float score = (s * 1.4f) + (v * 0.6f) - Math.abs(v - 0.62f);
                    if (score > bestScore) {
                        bestScore = score;
                        hsv[1] = Math.max(0.42f, Math.min(0.76f, s));
                        hsv[2] = Math.max(0.54f, Math.min(0.82f, v));
                        bestColor = Color.HSVToColor(hsv);
                    }
                }
            }
            return bestColor;
        } catch (Throwable ignored) {
            return fallbackColor;
        }
    }

    /**
     * HorizontalScrollView sem auto-scroll brusco nativo:
     * impede que o Android brigue com o motor lockstep 420ms ao navegar para a direita ou voltar para a esquerda!
     */
    private static final class CinemaHorizontalScrollView extends HorizontalScrollView {
        CinemaHorizontalScrollView(android.content.Context ctx) { super(ctx); }

        @Override
        public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rectangle, boolean immediate) {
            return false;
        }

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
            return 0;
        }
    }

    /**
     * ScrollView vertical sem saltos nativos:
     * deixa o velvetScrollV (400ms ease-out) controlar 100% da rolagem vertical entre fileiras.
     */
    private static final class CinemaScrollView extends ScrollView {
        CinemaScrollView(android.content.Context ctx) { super(ctx); }

        @Override
        public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rectangle, boolean immediate) {
            return false;
        }

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
            return 0;
        }
    }

    /**
     * ImageView de enquadramento cinematográfico (horizontal centralizado, foco vertical elevado em ~24%):
     * evita cortar cabeças/rostos no topo do banner quando o palco Hero está compacto.
     */
    private static final class FocalCropImageView extends ImageView {
        private final float verticalBias;
        private final android.graphics.Matrix m = new android.graphics.Matrix();

        FocalCropImageView(android.content.Context ctx, float verticalBias) {
            super(ctx);
            this.verticalBias = verticalBias;
            setScaleType(ScaleType.MATRIX);
        }

        @Override
        protected boolean setFrame(int l, int t, int r, int b) {
            boolean changed = super.setFrame(l, t, r, b);
            applyFocalMatrix();
            return changed;
        }

        @Override
        public void setImageDrawable(android.graphics.drawable.Drawable drawable) {
            super.setImageDrawable(drawable);
            applyFocalMatrix();
        }

        @Override
        public void setImageBitmap(android.graphics.Bitmap bm) {
            super.setImageBitmap(bm);
            applyFocalMatrix();
        }

        private void applyFocalMatrix() {
            android.graphics.drawable.Drawable d = getDrawable();
            if (d == null) return;
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            int vw = getWidth() - getPaddingLeft() - getPaddingRight();
            int vh = getHeight() - getPaddingTop() - getPaddingBottom();
            if (dw <= 0 || dh <= 0 || vw <= 0 || vh <= 0) return;

            float scale = Math.max((float) vw / (float) dw, (float) vh / (float) dh);
            float dx = (vw - dw * scale) * 0.5f;
            float dy = (vh - dh * scale) * verticalBias;
            m.reset();
            m.setScale(scale, scale);
            m.postTranslate(dx, dy);
            setImageMatrix(m);
        }
    }

    private int dp(int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
