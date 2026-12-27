package app.surubim.tv;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tela de Detalhes de Série — SURUBIM TV Pro (v1.11.21-beta):
 * - Layout Cinema OLED fiel à Opção 3 + transição vertical guiada 60 fps:
 *   Eyebrow "SÉRIE", logo/título alinhado no topo esquerdo, metadados limpos sem bolhas,
 *   sinopse contida na área escura do scrim, botões horizontais 8dp (Assistir/Continuar + Minha Lista),
 *   barra de abas com indicador exato na largura do texto, temporadas T1..Tn com debounce 60 fps
 *   e carrossel horizontal 16:9 de episódios sem corte de anel de foco.
 * - Pré-carregamento coordenado (episódios + backdrop + logo) antes da revelação suave.
 */
public class SeriesActivity extends AppCompatActivity {

    private static final int C_BG = 0xFF05070C;
    private static final int C_WHITE = 0xFFFFFFFF;
    private static final int C_TEXT_SUB = 0xFFCBD5E1;
    private static final int C_TEXT_MUTED = 0xFF8A97AB;
    private static final int C_GOLD = 0xFFE8BC66;
    private static final int C_GREEN = 0xFF4ADE80;
    private static final Object PAYLOAD_BACKDROP = new Object();
    private static final Pattern EP_CODE_RE = Pattern.compile("(?i)\\bS\\d{1,2}\\s*E\\d{1,3}\\b|\\b\\d{1,2}x\\d{1,3}\\b|\\bT\\d{1,2}\\s*E\\d{1,3}\\b");

    private String seriesName = "";
    private String seriesLogo = "";
    private String seriesBackdropUrl = "";
    private final List<CatalogDb.Item> allEpisodes = new ArrayList<>();
    private final List<Integer> seasonsList = new ArrayList<>();
    private Map<String, Long> progressMap;
    private CatalogDb.Item resumeEpisode = null;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator smoothInterp = new DecelerateInterpolator(1.8f);

    // Coordenação de pré-carregamento paciente
    private FrameLayout loaderOverlay;
    private boolean revealed = false;
    private boolean episodesReady = false;
    private boolean backdropReady = false;
    private boolean logoReady = false;
    private boolean initialLoadStarted = false;
    private final Runnable revealSafetyRunnable = this::revealSeriesSmooth;
    private final Runnable logoGraceRunnable = this::tryRevealIfCoreReady;
    private Runnable pendingSeasonBindRunnable = null;

    // Estado de navegação 2 estados (Hero <-> Zona Inferior)
    private boolean inLowerZone = false;
    private boolean suppressTabFocusSwitch = false;
    private int activeTab = 0; // 0 = Episódios, 1 = Você também pode gostar
    private int selectedSeason = 1;
    private boolean hasSimilar = false;
    private int lowerRestingOffsetPx = 0;
    private int logoDockDeltaPx = 0;

    private ImageView ivBackdrop;
    private View dimOverlay;
    private LinearLayout logoContainer;
    private ImageView ivTitleLogo;
    private TextView tvTitle;

    private LinearLayout heroDetailsBox;
    private TextView tvMetaLine;
    private String lastYear = "";
    private String lastRating = "";
    private int totalSeasons = 0;
    private TextView tvOverview;
    private TextView btnResume;
    private TextView btnFav;
    private TextView btnClear;

    private LinearLayout lowerZone;
    private TextView tabEpisodes;
    private View tabEpisodesLine;
    private TextView tabSimilar;
    private View tabSimilarLine;
    private View tabSimilarWrap;

    private FrameLayout tabContentHost;
    private LinearLayout episodesPane;
    private HorizontalScrollView seasonsScroll;
    private LinearLayout seasonsRow;
    private final List<TextView> seasonChips = new ArrayList<>();
    private RecyclerView rvEpisodes;
    private EpisodeCarouselAdapter episodeAdapter;

    private RecyclerView rvSimilar;
    private SimilarSeriesAdapter similarAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String sn = getIntent().getStringExtra("series_name");
        seriesName = sn != null ? sn : "Série";
        String lg = getIntent().getStringExtra("logo");
        seriesLogo = lg != null ? lg : "";

        buildUi();
        initialLoadStarted = true;
        loadTmdbDetails();
        loadEpisodesAsync(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (initialLoadStarted && revealed) {
            // Ao voltar do PlayerActivity, atualiza progresso/favorito sem destruir os chips nem resetar scroll
            refreshProgressAndFavOnly();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!revealed && loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                return super.dispatchKeyEvent(event);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (inLowerZone) {
            exitLowerZone(true);
            return;
        }
        super.onBackPressed();
    }

    private void buildUi() {
        int sh = getResources().getDisplayMetrics().heightPixels;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int safeX = dp(52);
        int logoTopPx = Math.round(sh * 0.135f);
        int heroDetailsTopPx = logoTopPx + dp(126);
        logoDockDeltaPx = -(logoTopPx - Math.round(sh * 0.055f));
        int lowerExpandedTopPx = Math.round(sh * 0.215f);
        int lowerRestingTopPx = Math.round(sh * 0.80f);
        lowerRestingOffsetPx = Math.max(dp(180), lowerRestingTopPx - lowerExpandedTopPx);
        int lowerHeightPx = Math.max(dp(380), sh - lowerExpandedTopPx);
        int contentHeightPx = Math.max(dp(300), lowerHeightPx - dp(60));
        int overviewMaxW = Math.min(dp(420), Math.round(sw * 0.44f));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        root.setClipChildren(true);
        root.setClipToPadding(true);

        // 1. Backdrop HD full-bleed + Scrims cinematográficos
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0f);
        root.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View leftScrim = new View(this);
        leftScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        0xFF05070C,
                        0xF605070C,
                        0xB805070C,
                        0x3A05070C,
                        0x0005070C
                }
        ));
        root.addView(leftScrim, new FrameLayout.LayoutParams(
                Math.round(sw * 0.68f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        View botScrim = new View(this);
        botScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{ 0xF505070C, 0x8C05070C, 0x0005070C }
        ));
        root.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(sh * 0.42f), Gravity.BOTTOM));

        dimOverlay = new View(this);
        dimOverlay.setBackgroundColor(C_BG);
        dimOverlay.setAlpha(0f);
        root.addView(dimOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Eyebrow "SÉRIE" + Logo/Título fixo no topo esquerdo (encolhe suavemente ao descer)
        logoContainer = new LinearLayout(this);
        logoContainer.setOrientation(LinearLayout.VERTICAL);
        logoContainer.setPivotX(0f);
        logoContainer.setPivotY(0f);
        logoContainer.setClipChildren(false);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText("SÉRIE");
        tvEyebrow.setTextColor(0xFFB8C4D6);
        tvEyebrow.setTextSize(10.5f);
        tvEyebrow.setLetterSpacing(0.18f);
        tvEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eyeLp.bottomMargin = dp(5);
        logoContainer.addView(tvEyebrow, eyeLp);

        FrameLayout logoSlot = new FrameLayout(this);
        logoSlot.setClipChildren(false);

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        logoSlot.addView(ivTitleLogo, new FrameLayout.LayoutParams(
                dp(340), dp(76), Gravity.START | Gravity.TOP));

        tvTitle = new TextView(this);
        tvTitle.setText(CatalogDb.stripYear2000(seriesName));
        tvTitle.setTextColor(0xFFF8FAFC);
        tvTitle.setTextSize(30f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(12f, 0f, 3f, 0xCC000000);
        logoSlot.addView(tvTitle, new FrameLayout.LayoutParams(
                overviewMaxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.TOP));

        logoContainer.addView(logoSlot, new LinearLayout.LayoutParams(
                Math.max(dp(360), overviewMaxW), dp(80)));

        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        logoLp.leftMargin = safeX;
        logoLp.topMargin = logoTopPx;
        root.addView(logoContainer, logoLp);

        // 3. Bloco Hero (metadados limpos + sinopse na área escura + botões 8dp sem corte)
        heroDetailsBox = new LinearLayout(this);
        heroDetailsBox.setOrientation(LinearLayout.VERTICAL);
        heroDetailsBox.setPadding(dp(10), 0, dp(10), dp(10));
        heroDetailsBox.setClipChildren(false);
        heroDetailsBox.setClipToPadding(false);

        tvMetaLine = new TextView(this);
        tvMetaLine.setText("Série");
        tvMetaLine.setTextColor(C_TEXT_SUB);
        tvMetaLine.setTextSize(13f);
        tvMetaLine.setLetterSpacing(0.015f);
        tvMetaLine.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvMetaLine.setMaxLines(1);
        tvMetaLine.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                Math.min(dp(480), Math.round(sw * 0.50f)), ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.leftMargin = dp(8);
        heroDetailsBox.addView(tvMetaLine, metaLp);
        renderSeriesMetaLine();

        tvOverview = new TextView(this);
        tvOverview.setText("");
        tvOverview.setTextColor(0xFFDCE3F0);
        tvOverview.setTextSize(13.5f);
        tvOverview.setMaxLines(3);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setFocusable(true);
        tvOverview.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tvOverview.setDefaultFocusHighlightEnabled(false);
        tvOverview.setBackground(null);
        tvOverview.setOnFocusChangeListener((v, has) -> tvOverview.setTextColor(has ? C_WHITE : 0xFFDCE3F0));
        tvOverview.setOnClickListener(v -> {
            String full = tvOverview.getText() != null ? tvOverview.getText().toString() : "";
            String meta = tvMetaLine != null && tvMetaLine.getText() != null ? tvMetaLine.getText().toString() : "";
            if (!full.isEmpty()) showSynopsisModal(CatalogDb.stripYear2000(seriesName), meta, full);
        });
        tvOverview.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN && btnResume != null) {
                    btnResume.requestFocus();
                    return true;
                }
            }
            return false;
        });
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(overviewMaxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = dp(12);
        ovLp.leftMargin = dp(8);
        heroDetailsBox.addView(tvOverview, ovLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);
        btnRow.setPadding(dp(8), dp(8), dp(12), dp(8));

        btnResume = makeActionBtn("▶  Assistir", true);
        btnResume.setOnClickListener(v -> {
            if (resumeEpisode != null) playEpisode(resumeEpisode);
            else if (!allEpisodes.isEmpty()) playEpisode(allEpisodes.get(0));
            else Toast.makeText(this, "Carregando episódios...", Toast.LENGTH_SHORT).show();
        });
        btnRow.addView(btnResume, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnFav = makeActionBtn("+  Minha Lista", false);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2Lp.leftMargin = dp(12);
        btnRow.addView(btnFav, b2Lp);

        btnClear = makeActionBtn("✕  Reiniciar", false);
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
                    refreshProgressAndFavOnly();
                    btnResume.requestFocus();
                });
            });
        });
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3Lp.leftMargin = dp(12);
        btnRow.addView(btnClear, b3Lp);

        View.OnKeyListener heroBtnKeys = (v, kc, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                enterLowerZone(activeTab);
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                String ov = tvOverview.getText() != null ? tvOverview.getText().toString().trim() : "";
                if (!ov.isEmpty()) tvOverview.requestFocus();
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (v == btnResume) return true;
                if (v == btnFav) { btnResume.requestFocus(); return true; }
                if (v == btnClear) { btnFav.requestFocus(); return true; }
            }
            if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (v == btnResume) { btnFav.requestFocus(); return true; }
                if (v == btnFav) {
                    if (btnClear.getVisibility() == View.VISIBLE) btnClear.requestFocus();
                    return true;
                }
                if (v == btnClear) return true;
            }
            return false;
        };
        btnResume.setOnKeyListener(heroBtnKeys);
        btnFav.setOnKeyListener(heroBtnKeys);
        btnClear.setOnKeyListener(heroBtnKeys);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(18);
        rowLp.leftMargin = 0;
        heroDetailsBox.addView(btnRow, rowLp);

        FrameLayout.LayoutParams heroLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        heroLp.leftMargin = Math.max(0, safeX - dp(18));
        heroLp.topMargin = heroDetailsTopPx;
        root.addView(heroDetailsBox, heroLp);

        // 4. Zona Inferior Unificada com altura EXPLÍCITA (garante RecyclerView sempre medido e visível!)
        lowerZone = new LinearLayout(this);
        lowerZone.setOrientation(LinearLayout.VERTICAL);
        lowerZone.setPadding(safeX, 0, safeX, dp(12));
        lowerZone.setClipChildren(false);
        lowerZone.setClipToPadding(false);
        lowerZone.setTranslationY(lowerRestingOffsetPx);

        // Barra de abas limpa com sublinhado medido exatamente pela largura do texto
        LinearLayout tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setGravity(Gravity.CENTER_VERTICAL);
        tabsBar.setClipChildren(false);

        LinearLayout epTabWrap = new LinearLayout(this);
        epTabWrap.setOrientation(LinearLayout.VERTICAL);
        epTabWrap.setClipChildren(false);

        tabEpisodes = new TextView(this);
        tabEpisodes.setText("Episódios");
        tabEpisodes.setTextColor(C_WHITE);
        tabEpisodes.setTextSize(14.5f);
        tabEpisodes.setSingleLine(true);
        tabEpisodes.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tabEpisodes.setPadding(dp(2), dp(6), dp(2), dp(8));
        tabEpisodes.setFocusable(true);
        tabEpisodes.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tabEpisodes.setDefaultFocusHighlightEnabled(false);

        int epLineW = Math.max(dp(56), Math.round(tabEpisodes.getPaint().measureText("Episódios")) + dp(4));
        tabEpisodesLine = new View(this);
        tabEpisodesLine.setBackground(makeRoundBg(C_WHITE, dp(2), 0, Color.TRANSPARENT));

        epTabWrap.addView(tabEpisodes, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        epTabWrap.addView(tabEpisodesLine, new LinearLayout.LayoutParams(epLineW, dp(2)));
        tabsBar.addView(epTabWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout simTabWrap = new LinearLayout(this);
        simTabWrap.setOrientation(LinearLayout.VERTICAL);
        simTabWrap.setClipChildren(false);

        tabSimilar = new TextView(this);
        tabSimilar.setText("Você também pode gostar");
        tabSimilar.setTextColor(C_TEXT_MUTED);
        tabSimilar.setTextSize(14.5f);
        tabSimilar.setSingleLine(true);
        tabSimilar.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tabSimilar.setPadding(dp(2), dp(6), dp(2), dp(8));
        tabSimilar.setFocusable(true);
        tabSimilar.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tabSimilar.setDefaultFocusHighlightEnabled(false);

        int simLineW = Math.max(dp(120), Math.round(tabSimilar.getPaint().measureText("Você também pode gostar")) + dp(4));
        tabSimilarLine = new View(this);
        tabSimilarLine.setBackground(makeRoundBg(C_WHITE, dp(2), 0, Color.TRANSPARENT));
        tabSimilarLine.setVisibility(View.INVISIBLE);

        simTabWrap.addView(tabSimilar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        simTabWrap.addView(tabSimilarLine, new LinearLayout.LayoutParams(simLineW, dp(2)));
        simTabWrap.setVisibility(View.GONE);
        tabSimilarWrap = simTabWrap;

        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.leftMargin = dp(26);
        tabsBar.addView(simTabWrap, stLp);

        lowerZone.addView(tabsBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View tabDivider = new View(this);
        tabDivider.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.bottomMargin = dp(14);
        lowerZone.addView(tabDivider, divLp);

        tabEpisodes.setOnFocusChangeListener((v, has) -> {
            if (has && !suppressTabFocusSwitch) {
                if (!inLowerZone) enterLowerZone(0);
                else if (activeTab != 0) switchTab(0, true);
            }
            refreshTabVisuals();
        });
        tabSimilar.setOnFocusChangeListener((v, has) -> {
            if (has && !suppressTabFocusSwitch) {
                if (!inLowerZone) enterLowerZone(1);
                else if (activeTab != 1) switchTab(1, true);
            }
            refreshTabVisuals();
        });

        tabEpisodes.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (kc == KeyEvent.KEYCODE_DPAD_UP) { exitLowerZone(true); return true; }
            if (kc == KeyEvent.KEYCODE_DPAD_LEFT) return true;
            if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (hasSimilar && tabSimilarWrap.getVisibility() == View.VISIBLE) tabSimilar.requestFocus();
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusActiveSeasonOrFirstEpisode();
                return true;
            }
            return false;
        });
        tabSimilar.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (kc == KeyEvent.KEYCODE_DPAD_UP) { exitLowerZone(true); return true; }
            if (kc == KeyEvent.KEYCODE_DPAD_LEFT) { tabEpisodes.requestFocus(); return true; }
            if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusRvItem(rvSimilar, 0, 3);
                return true;
            }
            return false;
        });
        tabEpisodes.setOnClickListener(v -> {
            if (activeTab != 0) switchTab(0, true);
            focusActiveSeasonOrFirstEpisode();
        });
        tabSimilar.setOnClickListener(v -> {
            if (activeTab != 1) switchTab(1, true);
            focusRvItem(rvSimilar, 0, 3);
        });

        // Host das duas abas com altura fixa explícita (nunca colapsa em WRAP_CONTENT)
        tabContentHost = new FrameLayout(this);
        tabContentHost.setClipChildren(false);
        tabContentHost.setClipToPadding(false);
        tabContentHost.setAlpha(0f);

        // --- ABA 0: TEMPORADAS (T1, T2, T3...) + CARROSSEL HORIZONTAL 16:9 DE EPISÓDIOS ---
        episodesPane = new LinearLayout(this);
        episodesPane.setOrientation(LinearLayout.VERTICAL);
        episodesPane.setClipChildren(false);
        episodesPane.setClipToPadding(false);

        LinearLayout seasonBar = new LinearLayout(this);
        seasonBar.setOrientation(LinearLayout.HORIZONTAL);
        seasonBar.setGravity(Gravity.CENTER_VERTICAL);
        seasonBar.setClipChildren(false);

        TextView lblSeason = new TextView(this);
        lblSeason.setText("Temporada");
        lblSeason.setTextColor(C_TEXT_MUTED);
        lblSeason.setTextSize(12.5f);
        lblSeason.setSingleLine(true);
        lblSeason.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lsLp.rightMargin = dp(12);
        seasonBar.addView(lblSeason, lsLp);

        seasonsScroll = new HorizontalScrollView(this);
        seasonsScroll.setHorizontalScrollBarEnabled(false);
        seasonsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        seasonsScroll.setClipChildren(false);
        seasonsScroll.setClipToPadding(false);

        seasonsRow = new LinearLayout(this);
        seasonsRow.setOrientation(LinearLayout.HORIZONTAL);
        seasonsRow.setGravity(Gravity.CENTER_VERTICAL);
        seasonsRow.setPadding(dp(4), dp(5), dp(28), dp(5));
        seasonsRow.setClipChildren(false);
        seasonsScroll.addView(seasonsRow);
        seasonBar.addView(seasonsScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        sbLp.bottomMargin = dp(10);
        episodesPane.addView(seasonBar, sbLp);

        rvEpisodes = new RecyclerView(this);
        LinearLayoutManager epLm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false) {
            @Override
            public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child,
                    @NonNull Rect rect, boolean immediate, boolean focusedChildVisible) {
                int left = child.getLeft();
                int right = child.getRight();
                int pad = dp(48);
                int dx = 0;
                if (left < pad) dx = left - pad;
                else if (right > parent.getWidth() - pad) dx = right - (parent.getWidth() - pad);
                if (dx != 0) {
                    if (immediate) parent.scrollBy(dx, 0);
                    else parent.smoothScrollBy(dx, 0);
                    return true;
                }
                return false;
            }

            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                View item = findContainingItemView(focused);
                int pos = (item != null) ? getPosition(item) : RecyclerView.NO_POSITION;
                int count = getItemCount();
                if (direction == View.FOCUS_RIGHT) {
                    if (pos == RecyclerView.NO_POSITION || pos >= count - 1) return focused;
                    View next = findViewByPosition(pos + 1);
                    if (next != null) return next;
                    scrollToPosition(pos + 1);
                    return focused;
                }
                if (direction == View.FOCUS_LEFT) {
                    if (pos <= 0) return focused;
                    View prev = findViewByPosition(pos - 1);
                    if (prev != null) return prev;
                    scrollToPosition(pos - 1);
                    return focused;
                }
                if (direction == View.FOCUS_DOWN) return focused;
                return super.onInterceptFocusSearch(focused, direction);
            }

            @Override
            public View onFocusSearchFailed(@NonNull View focused, int focusDirection,
                    @NonNull RecyclerView.Recycler recycler, @NonNull RecyclerView.State state) {
                if (focusDirection == View.FOCUS_RIGHT || focusDirection == View.FOCUS_LEFT
                        || focusDirection == View.FOCUS_DOWN) {
                    return focused;
                }
                return super.onFocusSearchFailed(focused, focusDirection, recycler, state);
            }
        };
        epLm.setInitialPrefetchItemCount(6);
        rvEpisodes.setLayoutManager(epLm);
        rvEpisodes.setItemAnimator(null);
        rvEpisodes.setHasFixedSize(true);
        rvEpisodes.setItemViewCacheSize(12);
        rvEpisodes.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvEpisodes.setHorizontalScrollBarEnabled(false);
        rvEpisodes.setClipChildren(false);
        rvEpisodes.setClipToPadding(false);
        // Padding esquerdo generoso compensado por leftMargin negativo: zero corte no anel de foco do card 0!
        rvEpisodes.setPadding(dp(12), dp(8), dp(52), dp(12));

        episodeAdapter = new EpisodeCarouselAdapter();
        rvEpisodes.setAdapter(episodeAdapter);
        LinearLayout.LayoutParams rvEpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(256));
        rvEpLp.leftMargin = -dp(12);
        episodesPane.addView(rvEpisodes, rvEpLp);

        tabContentHost.addView(episodesPane, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // --- ABA 1: VOCÊ TAMBÉM PODE GOSTAR ---
        rvSimilar = new RecyclerView(this);
        LinearLayoutManager simLm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false) {
            @Override
            public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child,
                    @NonNull Rect rect, boolean immediate, boolean focusedChildVisible) {
                int left = child.getLeft();
                int right = child.getRight();
                int pad = dp(48);
                int dx = 0;
                if (left < pad) dx = left - pad;
                else if (right > parent.getWidth() - pad) dx = right - (parent.getWidth() - pad);
                if (dx != 0) {
                    if (immediate) parent.scrollBy(dx, 0);
                    else parent.smoothScrollBy(dx, 0);
                    return true;
                }
                return false;
            }

            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                View item = findContainingItemView(focused);
                int pos = (item != null) ? getPosition(item) : RecyclerView.NO_POSITION;
                int count = getItemCount();
                if (direction == View.FOCUS_RIGHT) {
                    if (pos == RecyclerView.NO_POSITION || pos >= count - 1) return focused;
                    View next = findViewByPosition(pos + 1);
                    if (next != null) return next;
                    scrollToPosition(pos + 1);
                    return focused;
                }
                if (direction == View.FOCUS_LEFT) {
                    if (pos <= 0) return focused;
                    View prev = findViewByPosition(pos - 1);
                    if (prev != null) return prev;
                    scrollToPosition(pos - 1);
                    return focused;
                }
                if (direction == View.FOCUS_DOWN) return focused;
                if (direction == View.FOCUS_UP && tabSimilar != null) return tabSimilar;
                return super.onInterceptFocusSearch(focused, direction);
            }

            @Override
            public View onFocusSearchFailed(@NonNull View focused, int focusDirection,
                    @NonNull RecyclerView.Recycler recycler, @NonNull RecyclerView.State state) {
                if (focusDirection == View.FOCUS_RIGHT || focusDirection == View.FOCUS_LEFT
                        || focusDirection == View.FOCUS_DOWN) {
                    return focused;
                }
                return super.onFocusSearchFailed(focused, focusDirection, recycler, state);
            }
        };
        simLm.setInitialPrefetchItemCount(6);
        rvSimilar.setLayoutManager(simLm);
        rvSimilar.setItemAnimator(null);
        rvSimilar.setHasFixedSize(true);
        rvSimilar.setItemViewCacheSize(12);
        rvSimilar.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvSimilar.setHorizontalScrollBarEnabled(false);
        rvSimilar.setClipChildren(false);
        rvSimilar.setClipToPadding(false);
        rvSimilar.setPadding(dp(12), dp(10), dp(48), dp(14));
        rvSimilar.setVisibility(View.GONE);

        similarAdapter = new SimilarSeriesAdapter();
        rvSimilar.setAdapter(similarAdapter);
        FrameLayout.LayoutParams rvSimLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(252));
        rvSimLp.leftMargin = -dp(12);
        tabContentHost.addView(rvSimilar, rvSimLp);

        lowerZone.addView(tabContentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, contentHeightPx));

        FrameLayout.LayoutParams lowerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, lowerHeightPx, Gravity.TOP | Gravity.START);
        lowerLp.topMargin = lowerExpandedTopPx;
        root.addView(lowerZone, lowerLp);

        // 5. Overlay de carregamento paciente (intercepta foco enquanto visível)
        loaderOverlay = buildPatientOverlay();
        root.addView(loaderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        loaderOverlay.requestFocus();
    }

    private void enterLowerZone(int targetTab) {
        if (!hasSimilar && targetTab == 1) targetTab = 0;
        activeTab = targetTab;

        if (!inLowerZone) {
            inLowerZone = true;

            heroDetailsBox.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            heroDetailsBox.animate().cancel();
            heroDetailsBox.animate()
                    .alpha(0f)
                    .translationY(-dp(28))
                    .setDuration(210L)
                    .setInterpolator(smoothInterp)
                    .start();

            dimOverlay.animate().cancel();
            dimOverlay.animate()
                    .alpha(0.82f)
                    .setDuration(240L)
                    .setInterpolator(smoothInterp)
                    .start();

            logoContainer.animate().cancel();
            logoContainer.animate()
                    .scaleX(0.62f)
                    .scaleY(0.62f)
                    .translationY(logoDockDeltaPx)
                    .setDuration(240L)
                    .setInterpolator(smoothInterp)
                    .start();

            lowerZone.animate().cancel();
            lowerZone.animate()
                    .translationY(0f)
                    .setDuration(250L)
                    .setInterpolator(smoothInterp)
                    .start();

            // Garante visibilidade explícita da aba ativa ANTES do fade-in
            switchTab(activeTab, false);

            tabContentHost.animate().cancel();
            tabContentHost.setVisibility(View.VISIBLE);
            tabContentHost.setTranslationY(dp(16));
            tabContentHost.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(240L)
                    .setInterpolator(smoothInterp)
                    .start();
        } else {
            switchTab(activeTab, false);
        }

        // Evita re-entrância no OnFocusChangeListener da aba
        suppressTabFocusSwitch = true;
        if (activeTab == 0) {
            tabEpisodes.requestFocus();
        } else {
            tabSimilar.requestFocus();
        }
        suppressTabFocusSwitch = false;
        refreshTabVisuals();
    }

    private void exitLowerZone(boolean focusResume) {
        if (!inLowerZone) return;
        inLowerZone = false;

        heroDetailsBox.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        heroDetailsBox.animate().cancel();
        heroDetailsBox.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(230L)
                .setInterpolator(smoothInterp)
                .start();

        dimOverlay.animate().cancel();
        dimOverlay.animate()
                .alpha(0f)
                .setDuration(220L)
                .setInterpolator(smoothInterp)
                .start();

        logoContainer.animate().cancel();
        logoContainer.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(smoothInterp)
                .start();

        lowerZone.animate().cancel();
        lowerZone.animate()
                .translationY(lowerRestingOffsetPx)
                .setDuration(250L)
                .setInterpolator(smoothInterp)
                .start();

        tabContentHost.animate().cancel();
        tabContentHost.animate()
                .alpha(0f)
                .setDuration(170L)
                .setInterpolator(smoothInterp)
                .start();

        refreshTabVisuals();
        if (focusResume && btnResume != null) {
            btnResume.requestFocus();
        }
    }

    private void switchTab(int tabIdx, boolean animate) {
        if (tabIdx == 1 && !hasSimilar) tabIdx = 0;
        boolean changed = (activeTab != tabIdx);
        activeTab = tabIdx;
        refreshTabVisuals();

        View showView = (activeTab == 0) ? episodesPane : rvSimilar;
        View hideView = (activeTab == 0) ? rvSimilar : episodesPane;

        hideView.animate().cancel();
        hideView.setVisibility(View.GONE);
        showView.setVisibility(View.VISIBLE);

        if (animate && changed) {
            showView.animate().cancel();
            showView.setAlpha(0f);
            showView.setTranslationY(dp(10));
            showView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(180L)
                    .setInterpolator(smoothInterp)
                    .start();
        } else {
            showView.animate().cancel();
            showView.setAlpha(1f);
            showView.setTranslationY(0f);
        }
    }

    private void refreshTabVisuals() {
        boolean epActive = (activeTab == 0);
        boolean epFoc = tabEpisodes != null && tabEpisodes.hasFocus();
        boolean simFoc = tabSimilar != null && tabSimilar.hasFocus();
        if (tabEpisodes != null) {
            tabEpisodes.setTextColor((epActive || epFoc) ? C_WHITE : C_TEXT_MUTED);
            tabEpisodesLine.setVisibility(epActive ? View.VISIBLE : View.INVISIBLE);
            tabEpisodesLine.setAlpha(epFoc ? 1f : 0.72f);
        }
        if (tabSimilar != null) {
            tabSimilar.setTextColor((!epActive || simFoc) ? C_WHITE : C_TEXT_MUTED);
            tabSimilarLine.setVisibility(!epActive ? View.VISIBLE : View.INVISIBLE);
            tabSimilarLine.setAlpha(simFoc ? 1f : 0.72f);
        }
    }

    private void focusActiveSeasonOrFirstEpisode() {
        for (int i = 0; i < seasonsList.size(); i++) {
            if (seasonsList.get(i) == selectedSeason && i < seasonChips.size()) {
                seasonChips.get(i).requestFocus();
                return;
            }
        }
        if (!seasonChips.isEmpty()) {
            seasonChips.get(0).requestFocus();
        } else if (episodeAdapter != null && episodeAdapter.getItemCount() > 0) {
            focusRvItem(rvEpisodes, 0, 3);
        } else if (tabEpisodes != null) {
            tabEpisodes.requestFocus();
        }
    }

    private void focusRvItem(final RecyclerView rv, final int pos, final int retriesLeft) {
        if (rv == null || rv.getAdapter() == null || rv.getAdapter().getItemCount() <= pos) return;
        rv.post(() -> {
            if (isFinishing() || isDestroyed() || !inLowerZone) return;
            RecyclerView.ViewHolder vh = rv.findViewHolderForAdapterPosition(pos);
            if (vh != null) {
                vh.itemView.requestFocus();
            } else if (retriesLeft > 0) {
                rv.scrollToPosition(pos);
                focusRvItem(rv, pos, retriesLeft - 1);
            }
        });
    }

    private FrameLayout buildPatientOverlay() {
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(C_BG);
        ov.setFocusable(true);
        ov.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) ov.setDefaultFocusHighlightEnabled(false);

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
            lPb.setIndeterminateTintList(ColorStateList.valueOf(0xFFF1F5F9));
        }
        lBox.addView(lPb, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView lTxt = new TextView(this);
        lTxt.setText("Aguarde...");
        lTxt.setGravity(Gravity.CENTER);
        lTxt.setSingleLine(true);
        lTxt.setTextColor(0xFF94A3B8);
        lTxt.setTextSize(13.5f);
        lTxt.setLetterSpacing(0.08f);
        lTxt.setPadding(0, dp(14), 0, 0);
        lBox.addView(lTxt, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));

        ov.addView(lBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return ov;
    }

    private void checkReadyToReveal() {
        if (revealed || isFinishing() || isDestroyed()) return;
        if (episodesReady && backdropReady && logoReady) {
            handler.postDelayed(this::revealSeriesSmooth, 50L);
        } else if (episodesReady && backdropReady) {
            // Aguarda no máximo 450ms extras pelo logo para evitar troca brusca de texto -> logo
            handler.removeCallbacks(logoGraceRunnable);
            handler.postDelayed(logoGraceRunnable, 450L);
        }
    }

    private void tryRevealIfCoreReady() {
        if (revealed || isFinishing() || isDestroyed()) return;
        if (episodesReady && backdropReady) {
            revealSeriesSmooth();
        }
    }

    private void revealSeriesSmooth() {
        if (revealed || isFinishing() || isDestroyed()) return;
        revealed = true;
        handler.removeCallbacks(revealSafetyRunnable);
        handler.removeCallbacks(logoGraceRunnable);
        if (loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            loaderOverlay.animate()
                    .alpha(0f)
                    .setDuration(300L)
                    .setInterpolator(smoothInterp)
                    .withEndAction(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        loaderOverlay.setVisibility(View.GONE);
                        if (btnResume != null) btnResume.requestFocus();
                    })
                    .start();
        } else if (btnResume != null) {
            btnResume.requestFocus();
        }
    }

    private void loadTmdbDetails() {
        // Teto de segurança paciente: nunca trava indefinidamente mesmo em rede lenta
        handler.postDelayed(revealSafetyRunnable, 2400L);
        ivBackdrop.setAlpha(0f);

        TmdbClient.fetchDetailsPriority(this, 2, seriesName, "", entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                if (entry.year != null) lastYear = entry.year;
                if (entry.rating != null) lastRating = entry.rating;
                renderSeriesMetaLine();
                if (entry.overview != null && !entry.overview.isEmpty()) tvOverview.setText(entry.overview);
                if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                    seriesBackdropUrl = entry.backdrop;
                    if (episodeAdapter != null && episodeAdapter.getItemCount() > 0) {
                        // Atualiza apenas thumbnails faltantes sem destruir ViewHolders
                        episodeAdapter.notifyItemRangeChanged(0, episodeAdapter.getItemCount(), PAYLOAD_BACKDROP);
                    }
                    ProCinemaHomeHelper.loadHdBackdropStatic(this, entry.backdrop, ivBackdrop, false, () -> {
                        backdropReady = true;
                        checkReadyToReveal();
                    });
                    return;
                }
            }
            backdropReady = true;
            checkReadyToReveal();
        });

        // Chamada única de logo (sem prefetchTitleLogoAsync duplicado na mesma abertura!)
        TmdbClient.fetchTitleLogoPriority(this, 2, seriesName, "", bmp -> {
            if (isFinishing() || isDestroyed()) return;
            if (bmp != null && !bmp.isRecycled()) {
                ivTitleLogo.setImageBitmap(bmp);
                ivTitleLogo.setVisibility(View.VISIBLE);
                tvTitle.setVisibility(View.GONE);
            }
            logoReady = true;
            checkReadyToReveal();
        });
    }

    private void loadEpisodesAsync(final boolean isInitial) {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            final List<CatalogDb.Item> eps = db.getEpisodes(seriesName);
            final Map<String, Long> prog = db.getProgressMapForSeries(seriesName);
            final boolean isFav = db.isFavorite(buildFavItem(eps));

            CatalogDb.Item target = (eps != null && !eps.isEmpty()) ? eps.get(0) : null;
            boolean hasAnyProg = false;
            if (eps != null && prog != null) {
                for (CatalogDb.Item ep : eps) {
                    Long p = prog.get(ep.url);
                    if (p != null && p > 15000L) {
                        target = ep;
                        hasAnyProg = true;
                    }
                }
            }
            final CatalogDb.Item chosen = target;
            final boolean fHasProg = hasAnyProg;

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                allEpisodes.clear();
                if (eps != null) allEpisodes.addAll(eps);

                Set<Integer> sCnt = new LinkedHashSet<>();
                for (CatalogDb.Item ep : allEpisodes) sCnt.add(ep.season > 0 ? ep.season : 1);
                seasonsList.clear();
                seasonsList.addAll(sCnt);
                totalSeasons = seasonsList.size();
                renderSeriesMetaLine();

                String gHint = !allEpisodes.isEmpty() ? allEpisodes.get(0).grp : "";
                if (!hasSimilar) loadSimilarSeriesAsync(gHint);

                progressMap = prog;
                resumeEpisode = chosen;
                updateHeroActionLabels(chosen, fHasProg, isFav);

                if (chosen != null) {
                    if (!seasonsList.contains(selectedSeason)) {
                        selectedSeason = chosen.season > 0 ? chosen.season : (seasonsList.isEmpty() ? 1 : seasonsList.get(0));
                    } else if (isInitial && chosen.season > 0) {
                        selectedSeason = chosen.season;
                    }
                } else if (!seasonsList.isEmpty() && !seasonsList.contains(selectedSeason)) {
                    selectedSeason = seasonsList.get(0);
                }

                rebuildSeasonChips();
                bindSeasonEpisodes(selectedSeason, false);

                episodesReady = true;
                checkReadyToReveal();
            });
        });
    }

    private void refreshProgressAndFavOnly() {
        final List<CatalogDb.Item> epsSnap = new ArrayList<>(allEpisodes);
        final android.content.Context appCtx = getApplicationContext();
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(appCtx);
            final Map<String, Long> prog = db.getProgressMapForSeries(seriesName);
            final boolean isFav = db.isFavorite(buildFavItem(epsSnap));

            CatalogDb.Item target = !epsSnap.isEmpty() ? epsSnap.get(0) : null;
            boolean hasAnyProg = false;
            if (prog != null) {
                for (CatalogDb.Item ep : epsSnap) {
                    Long p = prog.get(ep.url);
                    if (p != null && p > 15000L) {
                        target = ep;
                        hasAnyProg = true;
                    }
                }
            }
            final CatalogDb.Item chosen = target;
            final boolean fHasProg = hasAnyProg;

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                progressMap = prog;
                resumeEpisode = chosen;
                updateHeroActionLabels(chosen, fHasProg, isFav);
                if (episodeAdapter != null && episodeAdapter.getItemCount() > 0) {
                    episodeAdapter.notifyItemRangeChanged(0, episodeAdapter.getItemCount());
                }
            });
        });
    }

    private void updateHeroActionLabels(CatalogDb.Item chosen, boolean hasProg, boolean isFav) {
        if (chosen != null) {
            String tag = (chosen.season > 0 && chosen.episode > 0)
                    ? String.format(Locale.US, "T%d E%02d", chosen.season, chosen.episode)
                    : "E01";
            btnResume.setText((hasProg ? "▶  Continuar " : "▶  Assistir ") + tag);
        } else {
            btnResume.setText("▶  Assistir");
        }
        btnClear.setVisibility(hasProg ? View.VISIBLE : View.GONE);
        btnFav.setText(isFav ? "✓  Na Minha Lista" : "+  Minha Lista");
    }

    private void rebuildSeasonChips() {
        seasonsRow.removeAllViews();
        seasonChips.clear();
        final int strokeIdle = dp(1);
        final int strokeFocus = dp(2);

        for (int i = 0; i < seasonsList.size(); i++) {
            final int sNum = seasonsList.get(i);
            final int chipIdx = i;
            final TextView chip = new TextView(this);
            chip.setText("T" + sNum);
            chip.setSingleLine(true);
            chip.setTextSize(12.5f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setGravity(Gravity.CENTER);
            chip.setMinWidth(dp(38));
            chip.setPadding(dp(11), dp(5), dp(11), dp(5));
            chip.setFocusable(true);
            chip.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) chip.setDefaultFocusHighlightEnabled(false);

            final GradientDrawable bgIdle = makeRoundBg(0x00000000, dp(6), 0, Color.TRANSPARENT);
            final GradientDrawable bgSel = makeRoundBg(0x26FFFFFF, dp(6), 0, Color.TRANSPARENT);
            final GradientDrawable bgFocus = makeRoundBg(C_WHITE, dp(6), 0, Color.TRANSPARENT);
            chip.setTag(new GradientDrawable[]{ bgIdle, bgSel, bgFocus });

            applySeasonChipVisual(chip, sNum == selectedSeason, false);

            chip.setOnFocusChangeListener((v, has) -> {
                if (has) {
                    scrollSeasonChipIntoView(chip);
                    if (selectedSeason != sNum) {
                        selectedSeason = sNum;
                        refreshAllSeasonChips();
                        // Debounce 85ms para não disparar múltiplos reloads de imagens ao segurar o D-Pad
                        if (pendingSeasonBindRunnable != null) handler.removeCallbacks(pendingSeasonBindRunnable);
                        pendingSeasonBindRunnable = () -> bindSeasonEpisodes(sNum, true);
                        handler.postDelayed(pendingSeasonBindRunnable, 85L);
                    } else {
                        applySeasonChipVisual(chip, true, true);
                    }
                } else {
                    applySeasonChipVisual(chip, sNum == selectedSeason, false);
                }
            });
            chip.setOnClickListener(v -> {
                if (pendingSeasonBindRunnable != null) {
                    handler.removeCallbacks(pendingSeasonBindRunnable);
                    pendingSeasonBindRunnable = null;
                }
                if (selectedSeason != sNum) {
                    selectedSeason = sNum;
                    refreshAllSeasonChips();
                    bindSeasonEpisodes(sNum, true);
                }
                focusRvItem(rvEpisodes, 0, 3);
            });
            chip.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    tabEpisodes.requestFocus();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (pendingSeasonBindRunnable != null) {
                        handler.removeCallbacks(pendingSeasonBindRunnable);
                        pendingSeasonBindRunnable = null;
                        bindSeasonEpisodes(selectedSeason, false);
                    }
                    focusRvItem(rvEpisodes, 0, 3);
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && chipIdx == 0) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && chipIdx == seasonsList.size() - 1) return true;
                return false;
            });

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = dp(6);
            seasonsRow.addView(chip, clp);
            seasonChips.add(chip);
        }
    }

    private void scrollSeasonChipIntoView(View chip) {
        if (seasonsScroll == null || chip == null) return;
        int scrollX = seasonsScroll.getScrollX();
        int width = seasonsScroll.getWidth();
        if (width <= 0) return;
        int margin = dp(40);
        if (chip.getLeft() - margin < scrollX) {
            seasonsScroll.smoothScrollTo(Math.max(0, chip.getLeft() - margin), 0);
        } else if (chip.getRight() + margin > scrollX + width) {
            seasonsScroll.smoothScrollTo(chip.getRight() + margin - width, 0);
        }
    }

    private void refreshAllSeasonChips() {
        for (int i = 0; i < seasonChips.size() && i < seasonsList.size(); i++) {
            TextView chip = seasonChips.get(i);
            applySeasonChipVisual(chip, seasonsList.get(i) == selectedSeason, chip.hasFocus());
        }
    }

    private void applySeasonChipVisual(TextView chip, boolean selected, boolean focused) {
        Object tag = chip.getTag();
        if (tag instanceof GradientDrawable[]) {
            GradientDrawable[] arr = (GradientDrawable[]) tag;
            chip.setBackground(focused ? arr[2] : (selected ? arr[1] : arr[0]));
        }
        chip.setTextColor(focused ? C_BG : (selected ? C_WHITE : C_TEXT_MUTED));
    }

    private void bindSeasonEpisodes(int seasonNum, boolean animate) {
        List<CatalogDb.Item> filtered = new ArrayList<>();
        for (CatalogDb.Item ep : allEpisodes) {
            int s = ep.season > 0 ? ep.season : 1;
            if (s == seasonNum) filtered.add(ep);
        }
        episodeAdapter.setItems(filtered, seasonNum);
        rvEpisodes.scrollToPosition(0);
        if (animate) {
            rvEpisodes.animate().cancel();
            rvEpisodes.setAlpha(0f);
            rvEpisodes.setTranslationY(dp(8));
            rvEpisodes.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(170L)
                    .setInterpolator(smoothInterp)
                    .start();
        } else {
            rvEpisodes.setAlpha(1f);
            rvEpisodes.setTranslationY(0f);
        }
    }

    private void loadSimilarSeriesAsync(final String groupHint) {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> raw = (groupHint != null && !groupHint.isEmpty())
                    ? db.queryPage(2, groupHint, 18, 0) : db.queryPage(2, null, 18, 0);
            final List<CatalogDb.Item> sim = new ArrayList<>();
            if (raw != null) {
                for (CatalogDb.Item it : raw) {
                    if (it == null) continue;
                    String sn = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    if (sn == null || sn.equalsIgnoreCase(seriesName)) continue;
                    if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isAllowed(it)) continue;
                    sim.add(it);
                    if (sim.size() >= 12) break;
                }
            }
            handler.post(() -> {
                if (isFinishing() || isDestroyed() || sim.isEmpty()) return;
                hasSimilar = true;
                similarAdapter.setItems(sim);
                if (tabSimilarWrap != null) tabSimilarWrap.setVisibility(View.VISIBLE);
            });
        });
    }

    private final class EpisodeCarouselAdapter extends RecyclerView.Adapter<EpisodeCarouselAdapter.VH> {
        private final List<CatalogDb.Item> items = new ArrayList<>();
        private int currentSeasonNum = 1;

        void setItems(List<CatalogDb.Item> list, int seasonNum) {
            items.clear();
            if (list != null) items.addAll(list);
            currentSeasonNum = seasonNum;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout root = new LinearLayout(SeriesActivity.this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setFocusable(true);
            root.setClickable(true);
            root.setClipChildren(false);
            root.setClipToPadding(false);
            if (Build.VERSION.SDK_INT >= 26) root.setDefaultFocusHighlightEnabled(false);

            final int thumbW = dp(264);
            final int thumbH = dp(148);

            final FrameLayout thumbBox = new FrameLayout(SeriesActivity.this);
            thumbBox.setBackgroundColor(0xFF0E1422);
            if (Build.VERSION.SDK_INT >= 21) {
                thumbBox.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View v, Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(8));
                    }
                });
                thumbBox.setClipToOutline(true);
            }

            ImageView ivThumb = new ImageView(SeriesActivity.this);
            ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(SeriesActivity.this);
            scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{ 0x0005070C, 0x1805070C, 0xB805070C }));
            thumbBox.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Selo discreto E01 no canto inferior esquerdo
            TextView tvBadge = new TextView(SeriesActivity.this);
            tvBadge.setTextColor(0xFFF8FAFC);
            tvBadge.setTextSize(10f);
            tvBadge.setLetterSpacing(0.05f);
            tvBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
            tvBadge.setBackground(makeRoundBg(0xCC05070C, dp(4), 0, Color.TRANSPARENT));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            blp.leftMargin = dp(8);
            blp.bottomMargin = dp(9);
            thumbBox.addView(tvBadge, blp);

            View progBg = new View(SeriesActivity.this);
            progBg.setBackgroundColor(0x40FFFFFF);
            progBg.setVisibility(View.GONE);
            thumbBox.addView(progBg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM));

            View progFill = new View(SeriesActivity.this);
            progFill.setBackgroundColor(C_WHITE);
            progFill.setVisibility(View.GONE);
            thumbBox.addView(progFill, new FrameLayout.LayoutParams(0, dp(3), Gravity.BOTTOM | Gravity.START));

            final GradientDrawable fgIdle = makeRoundBg(Color.TRANSPARENT, dp(8), dp(1), 0x22FFFFFF);
            final GradientDrawable fgFocus = makeRoundBg(Color.TRANSPARENT, dp(8), dp(3), C_WHITE);
            if (Build.VERSION.SDK_INT >= 23) thumbBox.setForeground(fgIdle);

            root.addView(thumbBox, new LinearLayout.LayoutParams(thumbW, thumbH));

            TextView tvName = new TextView(SeriesActivity.this);
            tvName.setTextColor(0xFFE2E8F0);
            tvName.setTextSize(13f);
            tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvName.setMaxLines(2);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(thumbW, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(8);
            root.addView(tvName, nlp);

            TextView tvSub = new TextView(SeriesActivity.this);
            tvSub.setTextColor(C_TEXT_MUTED);
            tvSub.setTextSize(11.5f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(thumbW, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(3);
            root.addView(tvSub, slp);

            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(thumbW, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.rightMargin = dp(16);
            root.setLayoutParams(rlp);

            VH vh = new VH(root, thumbBox, ivThumb, tvBadge, progBg, progFill, tvName, tvSub, fgIdle, fgFocus, thumbW);

            root.setOnFocusChangeListener((v, has) -> {
                if (Build.VERSION.SDK_INT >= 23) thumbBox.setForeground(has ? fgFocus : fgIdle);
                tvName.setTextColor(has ? C_WHITE : 0xFFE2E8F0);
                thumbBox.animate().scaleX(has ? 1.035f : 1f).scaleY(has ? 1.035f : 1f)
                        .setDuration(150L).setInterpolator(smoothInterp).start();
            });
            root.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                int pos = vh.getBindingAdapterPosition();
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    if (!seasonChips.isEmpty()) {
                        focusActiveSeasonOrFirstEpisode();
                    } else if (tabEpisodes != null) {
                        tabEpisodes.requestFocus();
                    }
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && pos <= 0) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && pos >= items.size() - 1) return true;
                return false;
            });
            root.setOnClickListener(v -> {
                if (vh.bound != null) playEpisode(vh.bound);
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position, @NonNull List<Object> payloads) {
            if (payloads.contains(PAYLOAD_BACKDROP)) {
                if (seriesBackdropUrl != null && seriesBackdropUrl.startsWith("http")) {
                    ImageLoader.get(SeriesActivity.this).load(seriesBackdropUrl, h.ivThumb);
                }
                return;
            }
            onBindViewHolder(h, position);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            CatalogDb.Item ep = items.get(position);
            h.bound = ep;
            int epNum = ep.episode > 0 ? ep.episode : (position + 1);
            String epCode = String.format(Locale.US, "E%02d", epNum);
            h.tvBadge.setText(epCode);

            String cleanTitle = cleanEpisodeTitle(ep, epNum);
            if (cleanTitle.toLowerCase(Locale.ROOT).startsWith("episódio")) {
                h.tvName.setText(cleanTitle);
            } else {
                h.tvName.setText(epCode + " · " + cleanTitle);
            }

            Long saved = progressMap != null ? progressMap.get(ep.url) : null;
            boolean watched = saved != null && saved >= 24L * 60L * 1000L;
            boolean inProg = saved != null && saved > 15000L && !watched;

            if (watched) {
                h.tvSub.setText("✓ Assistido  ·  T" + currentSeasonNum);
                h.tvSub.setTextColor(C_GREEN);
            } else if (inProg) {
                h.tvSub.setText("Continuar " + fmtEpTime(saved) + "  ·  T" + currentSeasonNum);
                h.tvSub.setTextColor(C_GOLD);
            } else {
                h.tvSub.setText("Temporada " + currentSeasonNum + "  ·  Ep. " + String.format(Locale.US, "%02d", epNum));
                h.tvSub.setTextColor(C_TEXT_MUTED);
            }

            if (saved != null && saved > 15000L) {
                h.progBg.setVisibility(View.VISIBLE);
                h.progFill.setVisibility(View.VISIBLE);
                h.progFill.setBackgroundColor(watched ? C_GREEN : C_WHITE);
                float frac = watched ? 1f : Math.min(0.92f, Math.max(0.14f, saved / 2700000f));
                ViewGroup.LayoutParams flp = h.progFill.getLayoutParams();
                flp.width = Math.round(h.thumbW * frac);
                h.progFill.setLayoutParams(flp);
            } else {
                h.progBg.setVisibility(View.GONE);
                h.progFill.setVisibility(View.GONE);
            }

            h.ivThumb.setImageDrawable(null);
            // Padrão horizontal 16:9 proporcional em todos os episódios (nunca corta pôster vertical)
            String thumbUrl = (seriesBackdropUrl != null && seriesBackdropUrl.startsWith("http")) ? seriesBackdropUrl
                    : ((ep.logo != null && ep.logo.startsWith("http")) ? ep.logo : seriesLogo);
            if (thumbUrl != null && thumbUrl.startsWith("http")) {
                ImageLoader.get(SeriesActivity.this).load(thumbUrl, h.ivThumb);
            }

            boolean foc = h.itemView.hasFocus();
            if (Build.VERSION.SDK_INT >= 23) h.thumbBox.setForeground(foc ? h.fgFocus : h.fgIdle);
            h.tvName.setTextColor(foc ? C_WHITE : 0xFFE2E8F0);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final FrameLayout thumbBox;
            final ImageView ivThumb;
            final TextView tvBadge;
            final View progBg;
            final View progFill;
            final TextView tvName;
            final TextView tvSub;
            final GradientDrawable fgIdle;
            final GradientDrawable fgFocus;
            final int thumbW;
            CatalogDb.Item bound;

            VH(View itemView, FrameLayout thumbBox, ImageView ivThumb, TextView tvBadge,
               View progBg, View progFill, TextView tvName, TextView tvSub,
               GradientDrawable fgIdle, GradientDrawable fgFocus, int thumbW) {
                super(itemView);
                this.thumbBox = thumbBox;
                this.ivThumb = ivThumb;
                this.tvBadge = tvBadge;
                this.progBg = progBg;
                this.progFill = progFill;
                this.tvName = tvName;
                this.tvSub = tvSub;
                this.fgIdle = fgIdle;
                this.fgFocus = fgFocus;
                this.thumbW = thumbW;
            }
        }
    }

    private final class SimilarSeriesAdapter extends RecyclerView.Adapter<SimilarSeriesAdapter.VH> {
        private final List<CatalogDb.Item> items = new ArrayList<>();

        void setItems(List<CatalogDb.Item> list) {
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final FrameLayout card = new FrameLayout(SeriesActivity.this);
            card.setFocusable(true);
            card.setClickable(true);
            card.setBackgroundColor(0xFF111726);
            if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
            if (Build.VERSION.SDK_INT >= 21) {
                card.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View v, Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(8));
                    }
                });
                card.setClipToOutline(true);
            }

            ImageView iv = new ImageView(SeriesActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final GradientDrawable fgIdle = makeRoundBg(Color.TRANSPARENT, dp(8), dp(1), 0x1EFFFFFF);
            final GradientDrawable fgFocus = makeRoundBg(Color.TRANSPARENT, dp(8), dp(3), C_WHITE);
            if (Build.VERSION.SDK_INT >= 23) card.setForeground(fgIdle);

            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(144), dp(214));
            lp.rightMargin = dp(14);
            card.setLayoutParams(lp);

            VH vh = new VH(card, iv, fgIdle, fgFocus);
            card.setOnFocusChangeListener((v, has) -> {
                if (Build.VERSION.SDK_INT >= 23) card.setForeground(has ? fgFocus : fgIdle);
                v.animate().scaleX(has ? 1.045f : 1f).scaleY(has ? 1.045f : 1f)
                        .setDuration(155L).setInterpolator(smoothInterp).start();
            });
            card.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                int pos = vh.getBindingAdapterPosition();
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    if (tabSimilar != null) tabSimilar.requestFocus();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                if (pos == RecyclerView.NO_POSITION) {
                    return kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (pos <= 0) return true;
                    RecyclerView.ViewHolder prevVh = rvSimilar.findViewHolderForAdapterPosition(pos - 1);
                    if (prevVh != null && prevVh.itemView != null) {
                        prevVh.itemView.requestFocus();
                        return true;
                    }
                    rvSimilar.scrollToPosition(pos - 1);
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (pos >= items.size() - 1) return true;
                    RecyclerView.ViewHolder nextVh = rvSimilar.findViewHolderForAdapterPosition(pos + 1);
                    if (nextVh != null && nextVh.itemView != null) {
                        nextVh.itemView.requestFocus();
                        return true;
                    }
                    rvSimilar.scrollToPosition(pos + 1);
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && pos <= 0) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && pos >= items.size() - 1) return true;
                return false;
            });
            card.setOnClickListener(v -> {
                long nowMs = android.os.SystemClock.elapsedRealtime();
                if (nowMs - lastNavLaunchMs < 550L) return;
                lastNavLaunchMs = nowMs;
                CatalogDb.Item it = vh.bound;
                if (it == null) return;
                String sn = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                Intent ni = new Intent(SeriesActivity.this, SeriesActivity.class);
                ni.putExtra("series_name", sn);
                ni.putExtra("logo", it.logo);
                startActivity(ni);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            CatalogDb.Item it = items.get(position);
            h.bound = it;
            String sn = (it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            h.iv.setImageDrawable(null);
            TmdbClient.loadProPoster(SeriesActivity.this, 2, sn, it.grp, it.logo, h.iv);
            if (Build.VERSION.SDK_INT >= 23) {
                h.itemView.setForeground(h.itemView.hasFocus() ? h.fgFocus : h.fgIdle);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final ImageView iv;
            final GradientDrawable fgIdle;
            final GradientDrawable fgFocus;
            CatalogDb.Item bound;
            VH(View itemView, ImageView iv, GradientDrawable fgIdle, GradientDrawable fgFocus) {
                super(itemView);
                this.iv = iv;
                this.fgIdle = fgIdle;
                this.fgFocus = fgFocus;
            }
        }
    }

    private String cleanEpisodeTitle(CatalogDb.Item ep, int epNum) {
        if (ep == null || ep.name == null) return String.format(Locale.US, "Episódio %02d", epNum);
        String raw = CatalogDb.stripYear2000(ep.name).trim();
        if (raw.isEmpty()) return String.format(Locale.US, "Episódio %02d", epNum);

        if (raw.contains(" - ")) {
            String[] parts = raw.split("\\s+-\\s+", 2);
            if (parts.length == 2) {
                if (parts[0].trim().equalsIgnoreCase(parts[1].trim())) {
                    raw = parts[0].trim();
                } else {
                    raw = parts[1].trim();
                }
            }
        }

        String baseSeries = CatalogDb.stripYear2000(seriesName).trim();
        if (!baseSeries.isEmpty() && raw.toLowerCase(Locale.ROOT).startsWith(baseSeries.toLowerCase(Locale.ROOT))) {
            raw = raw.substring(baseSeries.length()).trim();
        }
        raw = EP_CODE_RE.matcher(raw).replaceAll("").trim();
        raw = raw.replaceAll("^[\\-–—:|·\\s]+", "").replaceAll("[\\-–—:|·\\s]+$", "").trim();
        if (raw.isEmpty() || raw.length() < 2) {
            return String.format(Locale.US, "Episódio %02d", epNum);
        }
        return raw;
    }

    private void renderSeriesMetaLine() {
        if (tvMetaLine == null) return;
        List<String> parts = new ArrayList<>();
        if (lastYear != null && !lastYear.isEmpty()) parts.add(lastYear);
        if (totalSeasons > 0) parts.add(totalSeasons + (totalSeasons == 1 ? " Temporada" : " Temporadas"));
        if (lastRating != null && !lastRating.isEmpty()) parts.add("★ " + lastRating);
        if (parts.isEmpty()) parts.add("Série");
        tvMetaLine.setText(TextUtils.join("  ·  ", parts));
    }


    private void showSynopsisModal(String title, String meta, String synopsis) {
        if (isFinishing() || isDestroyed() || synopsis == null || synopsis.trim().isEmpty()) return;
        final android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setDimAmount(0.76f);
        }

        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int cardW = Math.min(dp(520), Math.round(sw * 0.56f));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(28), dp(24), dp(28), dp(22));
        card.setBackground(makeRoundBg(0xF50C101A, dp(16), dp(1), 0x22FFFFFF));
        card.setClipChildren(false);
        card.setClipToPadding(false);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText("SINOPSE");
        tvEyebrow.setTextColor(0xFF94A3B8);
        tvEyebrow.setTextSize(10f);
        tvEyebrow.setLetterSpacing(0.18f);
        tvEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(tvEyebrow);

        TextView tvHead = new TextView(this);
        tvHead.setText(title != null ? title : "");
        tvHead.setTextColor(C_WHITE);
        tvHead.setTextSize(18.5f);
        tvHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHead.setMaxLines(2);
        tvHead.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(4);
        card.addView(tvHead, hLp);

        if (meta != null && !meta.trim().isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(meta.trim());
            tvSub.setTextColor(C_TEXT_SUB);
            tvSub.setTextSize(12f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(4);
            card.addView(tvSub, sLp);
        }

        View div = new View(this);
        div.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dLp.topMargin = dp(14);
        dLp.bottomMargin = dp(14);
        card.addView(div, dLp);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setFocusable(false);

        TextView tvBody = new TextView(this);
        tvBody.setText(synopsis.trim());
        tvBody.setTextColor(0xFFE2E8F0);
        tvBody.setTextSize(14f);
        tvBody.setLineSpacing(dp(5), 1f);
        sv.addView(tvBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxBodyH = Math.round(sh * 0.40f);
        sv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            if (b - t > maxBodyH) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp.height != maxBodyH) {
                    lp.height = maxBodyH;
                    v.setLayoutParams(lp);
                }
            }
        });
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.setClipChildren(false);
        footer.setClipToPadding(false);
        footer.setPadding(dp(4), dp(18), dp(4), dp(4));

        final TextView btnClose = makeActionBtn("Fechar", true);
        btnClose.setMinHeight(dp(38));
        btnClose.setPadding(dp(24), dp(8), dp(24), dp(8));
        btnClose.setOnClickListener(v -> {
            try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
        });
        btnClose.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (kc == KeyEvent.KEYCODE_DPAD_UP) { sv.smoothScrollBy(0, -dp(72)); return true; }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) { sv.smoothScrollBy(0, dp(72)); return true; }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            }
            return false;
        });
        footer.addView(btnClose);
        card.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dlg.setContentView(card, new ViewGroup.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        try {
            dlg.show();
            btnClose.requestFocus();
        } catch (Throwable ignored) {}
    }

    private TextView makeActionBtn(String text, final boolean primary) {
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(42));
        tv.setPadding(dp(22), dp(9), dp(22), dp(9));
        tv.setTextSize(primary ? 13.5f : 13f);
        tv.setLetterSpacing(0.015f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        tv.setPaintFlags(tv.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        if (Build.VERSION.SDK_INT >= 21) {
            tv.setElevation(0f);
            tv.setStateListAnimator(null);
        }

        final GradientDrawable bgIdle = primary
                ? makeRoundBg(0xD9272D3B, dp(8), 0, Color.TRANSPARENT)
                : makeRoundBg(0xCC1F2430, dp(8), 0, Color.TRANSPARENT);
        final GradientDrawable bgFocus = makeRoundBg(C_WHITE, dp(8), 0, Color.TRANSPARENT);

        tv.setBackground(bgIdle);
        tv.setTextColor(primary ? C_WHITE : 0xFFE6EDF7);
        tv.setOnFocusChangeListener((v, has) -> {
            tv.setBackground(has ? bgFocus : bgIdle);
            tv.setTextColor(has ? C_BG : (primary ? C_WHITE : 0xFFE6EDF7));
            tv.animate().scaleX(has ? 1.035f : 1f).scaleY(has ? 1.035f : 1f)
                    .setDuration(150L).setInterpolator(smoothInterp).start();
        });
        return tv;
    }

    private long lastNavLaunchMs = 0L;

    private void playEpisode(CatalogDb.Item ep) {
        long nowMs = android.os.SystemClock.elapsedRealtime();
        if (nowMs - lastNavLaunchMs < 550L) return;
        lastNavLaunchMs = nowMs;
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
        if (progressMap != null && progressMap.containsKey(ep.url)) {
            Long pos = progressMap.get(ep.url);
            if (pos != null && pos > 5000L) i.putExtra("start_ms", pos.longValue());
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
                btnFav.setText(nowFav ? "✓  Na Minha Lista" : "+  Minha Lista");
                Toast.makeText(this, nowFav ? "Adicionada à Minha Lista" : "Removida da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private String fmtEpTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long m = sec / 60L;
        long s = sec % 60L;
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private GradientDrawable makeRoundBg(int color, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            ImageLoader.trimMemoryIfInitialized();
            ProCinemaHomeHelper.trimMemoryCaches();
            TmdbClient.trimMemoryCaches();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.trimMemoryIfInitialized();
        ProCinemaHomeHelper.trimMemoryCaches();
        TmdbClient.trimMemoryCaches();
    }
}
