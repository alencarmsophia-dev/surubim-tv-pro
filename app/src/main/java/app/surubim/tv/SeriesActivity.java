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
 * Tela de Detalhes de Série — SURUBIM TV Pro (v1.11.19-beta):
 * - Tela única integrada Cinema OLED (Opção 3 + transição suave guiada):
 *   Hero full-bleed sem bolhas redondas, botões horizontais 8dp (Assistir/Continuar + Minha Lista),
 *   abas integradas "Episódios" | "Você também pode gostar" na base que sobem suavemente ao descer,
 *   faixa compacta de temporadas (T1, T2, T3...) e carrossel horizontal 16:9 de episódios 60 fps.
 */
public class SeriesActivity extends AppCompatActivity {

    private static final int C_BG = 0xFF05070C;
    private static final int C_WHITE = 0xFFFFFFFF;
    private static final int C_TEXT_SUB = 0xFFB8C4D6;
    private static final int C_TEXT_MUTED = 0xFF8A97AB;
    private static final int C_GOLD = 0xFFE8BC66;
    private static final int C_GREEN = 0xFF4ADE80;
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

    private FrameLayout loaderOverlay;
    private boolean revealed = false;
    private boolean inLowerZone = false;
    private int activeTab = 0; // 0 = Episódios, 1 = Você também pode gostar
    private int selectedSeason = 1;
    private boolean hasSimilar = false;
    private int lowerRestingOffsetPx = 0;

    private ImageView ivBackdrop;
    private View dimOverlay;
    private FrameLayout logoContainer;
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

        TmdbClient.prefetchTitleLogoAsync(this, 2, seriesName, "");
        buildUi();
        loadTmdbDetails();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadEpisodesAsync();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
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
        lowerRestingOffsetPx = Math.max(dp(230), Math.round(sh * 0.48f));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        root.setClipChildren(true);
        root.setClipToPadding(true);

        // 1. Backdrop HD full-bleed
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
                        0xF005070C,
                        0xB405070C,
                        0x3A05070C,
                        0x0005070C
                }
        ));
        root.addView(leftScrim, new FrameLayout.LayoutParams(
                Math.round(sw * 0.72f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        View botScrim = new View(this);
        botScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{ 0xF205070C, 0x8A05070C, 0x0005070C }
        ));
        root.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230), Gravity.BOTTOM));

        // Escurecimento suave ao descer para Episódios / Similares
        dimOverlay = new View(this);
        dimOverlay.setBackgroundColor(C_BG);
        dimOverlay.setAlpha(0f);
        root.addView(dimOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Logo fixo no topo esquerdo (encolhe suavemente ao descer)
        logoContainer = new FrameLayout(this);
        logoContainer.setPivotX(0f);
        logoContainer.setPivotY(0f);
        logoContainer.setClipChildren(false);

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        logoContainer.addView(ivTitleLogo, new FrameLayout.LayoutParams(dp(370), dp(86), Gravity.START | Gravity.CENTER_VERTICAL));

        tvTitle = new TextView(this);
        tvTitle.setText(CatalogDb.stripYear2000(seriesName));
        tvTitle.setTextColor(0xFFF8FAFC);
        tvTitle.setTextSize(32f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(12f, 0f, 3f, 0xCC000000);
        logoContainer.addView(tvTitle, new FrameLayout.LayoutParams(dp(490), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL));

        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(
                dp(500), dp(92), Gravity.TOP | Gravity.START);
        logoLp.leftMargin = dp(58);
        logoLp.topMargin = dp(38);
        root.addView(logoContainer, logoLp);

        // 3. Bloco Hero (metadados tipográficos sem bolhas + sinopse + botões 8dp lado a lado)
        heroDetailsBox = new LinearLayout(this);
        heroDetailsBox.setOrientation(LinearLayout.VERTICAL);
        heroDetailsBox.setClipChildren(false);
        heroDetailsBox.setClipToPadding(false);

        tvMetaLine = new TextView(this);
        tvMetaLine.setText("Série");
        tvMetaLine.setTextColor(C_TEXT_SUB);
        tvMetaLine.setTextSize(13.5f);
        tvMetaLine.setLetterSpacing(0.02f);
        tvMetaLine.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvMetaLine.setMaxLines(1);
        tvMetaLine.setEllipsize(TextUtils.TruncateAt.END);
        heroDetailsBox.addView(tvMetaLine, new LinearLayout.LayoutParams(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT));
        renderSeriesMetaLine();

        tvOverview = new TextView(this);
        tvOverview.setText("");
        tvOverview.setTextColor(0xFFDCE3F0);
        tvOverview.setTextSize(14f);
        tvOverview.setMaxLines(3);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setFocusable(true);
        tvOverview.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tvOverview.setDefaultFocusHighlightEnabled(false);
        tvOverview.setOnFocusChangeListener((v, has) -> tvOverview.setTextColor(has ? C_WHITE : 0xFFDCE3F0));
        tvOverview.setOnClickListener(v -> {
            String full = tvOverview.getText() != null ? tvOverview.getText().toString() : "";
            if (!full.isEmpty()) ProCinemaDialog.showInfo(this, "SINOPSE COMPLETA", CatalogDb.stripYear2000(seriesName), full);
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
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(dp(520), ViewGroup.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = dp(12);
        heroDetailsBox.addView(tvOverview, ovLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);

        btnResume = makeActionBtn("▶  Assistir", true);
        btnResume.setOnClickListener(v -> {
            if (resumeEpisode != null) playEpisode(resumeEpisode);
            else if (!allEpisodes.isEmpty()) playEpisode(allEpisodes.get(0));
            else Toast.makeText(this, "Carregando episódios...", Toast.LENGTH_SHORT).show();
        });
        btnRow.addView(btnResume, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));

        btnFav = makeActionBtn("+  Minha Lista", false);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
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
                    loadEpisodesAsync();
                    btnResume.requestFocus();
                });
            });
        });
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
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
        rowLp.topMargin = dp(22);
        heroDetailsBox.addView(btnRow, rowLp);

        FrameLayout.LayoutParams heroLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        heroLp.leftMargin = dp(58);
        heroLp.topMargin = dp(142);
        root.addView(heroDetailsBox, heroLp);

        // 4. Zona Inferior Unificada (Abas Episódios | Você também pode gostar + Temporadas T1..Tn + Carrossel 16:9)
        lowerZone = new LinearLayout(this);
        lowerZone.setOrientation(LinearLayout.VERTICAL);
        lowerZone.setPadding(dp(58), 0, dp(42), dp(16));
        lowerZone.setClipChildren(false);
        lowerZone.setClipToPadding(false);
        lowerZone.setTranslationY(lowerRestingOffsetPx);

        // Barra de abas limpa (sem bolhas redondas!)
        LinearLayout tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setGravity(Gravity.CENTER_VERTICAL);
        tabsBar.setClipChildren(false);

        LinearLayout epTabWrap = new LinearLayout(this);
        epTabWrap.setOrientation(LinearLayout.VERTICAL);
        tabEpisodes = new TextView(this);
        tabEpisodes.setText("Episódios");
        tabEpisodes.setTextColor(C_WHITE);
        tabEpisodes.setTextSize(15f);
        tabEpisodes.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tabEpisodes.setPadding(dp(2), dp(6), dp(2), dp(8));
        tabEpisodes.setFocusable(true);
        tabEpisodes.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tabEpisodes.setDefaultFocusHighlightEnabled(false);

        tabEpisodesLine = new View(this);
        tabEpisodesLine.setBackground(makeRoundBg(C_WHITE, dp(2), 0, Color.TRANSPARENT));
        epTabWrap.addView(tabEpisodes);
        epTabWrap.addView(tabEpisodesLine, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));
        tabsBar.addView(epTabWrap);

        LinearLayout simTabWrap = new LinearLayout(this);
        simTabWrap.setOrientation(LinearLayout.VERTICAL);
        tabSimilar = new TextView(this);
        tabSimilar.setText("Você também pode gostar");
        tabSimilar.setTextColor(C_TEXT_MUTED);
        tabSimilar.setTextSize(15f);
        tabSimilar.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tabSimilar.setPadding(dp(2), dp(6), dp(2), dp(8));
        tabSimilar.setFocusable(true);
        tabSimilar.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tabSimilar.setDefaultFocusHighlightEnabled(false);

        tabSimilarLine = new View(this);
        tabSimilarLine.setBackground(makeRoundBg(C_WHITE, dp(2), 0, Color.TRANSPARENT));
        tabSimilarLine.setVisibility(View.INVISIBLE);
        simTabWrap.addView(tabSimilar);
        simTabWrap.addView(tabSimilarLine, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));
        simTabWrap.setVisibility(View.GONE);
        tabSimilarWrap = simTabWrap;

        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.leftMargin = dp(28);
        tabsBar.addView(simTabWrap, stLp);

        lowerZone.addView(tabsBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View tabDivider = new View(this);
        tabDivider.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.bottomMargin = dp(14);
        lowerZone.addView(tabDivider, divLp);

        tabEpisodes.setOnFocusChangeListener((v, has) -> {
            if (has) {
                if (!inLowerZone) enterLowerZone(0);
                else switchTab(0, true);
            }
            refreshTabVisuals();
        });
        tabSimilar.setOnFocusChangeListener((v, has) -> {
            if (has) {
                if (!inLowerZone) enterLowerZone(1);
                else switchTab(1, true);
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
                focusFirstSimilar();
                return true;
            }
            return false;
        });
        tabEpisodes.setOnClickListener(v -> {
            switchTab(0, true);
            focusActiveSeasonOrFirstEpisode();
        });
        tabSimilar.setOnClickListener(v -> {
            switchTab(1, true);
            focusFirstSimilar();
        });

        // Host das duas abas (escondido em alpha=0 enquanto no Hero para nunca cortar na tela!)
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
        lblSeason.setTextSize(13f);
        lblSeason.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lsLp.rightMargin = dp(14);
        seasonBar.addView(lblSeason, lsLp);

        seasonsScroll = new HorizontalScrollView(this);
        seasonsScroll.setHorizontalScrollBarEnabled(false);
        seasonsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        seasonsScroll.setClipChildren(false);
        seasonsScroll.setClipToPadding(false);

        seasonsRow = new LinearLayout(this);
        seasonsRow.setOrientation(LinearLayout.HORIZONTAL);
        seasonsRow.setGravity(Gravity.CENTER_VERTICAL);
        seasonsRow.setPadding(dp(2), dp(2), dp(24), dp(2));
        seasonsRow.setClipChildren(false);
        seasonsScroll.addView(seasonsRow);
        seasonBar.addView(seasonsScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = dp(14);
        episodesPane.addView(seasonBar, sbLp);

        rvEpisodes = new RecyclerView(this);
        LinearLayoutManager epLm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false) {
            @Override
            public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child,
                    @NonNull Rect rect, boolean immediate, boolean focusedChildVisible) {
                int left = child.getLeft();
                int right = child.getRight();
                int pad = dp(52);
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
        rvEpisodes.setPadding(dp(2), dp(6), dp(52), dp(10));

        episodeAdapter = new EpisodeCarouselAdapter();
        rvEpisodes.setAdapter(episodeAdapter);
        episodesPane.addView(rvEpisodes, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(238)));

        tabContentHost.addView(episodesPane, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        rvSimilar.setPadding(dp(2), dp(8), dp(48), dp(12));
        rvSimilar.setVisibility(View.GONE);

        similarAdapter = new SimilarSeriesAdapter();
        rvSimilar.setAdapter(similarAdapter);
        tabContentHost.addView(rvSimilar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(248)));

        lowerZone.addView(tabContentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lowerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lowerLp.topMargin = dp(114);
        root.addView(lowerZone, lowerLp);

        // 5. Overlay de carregamento suave
        loaderOverlay = buildPatientOverlay();
        root.addView(loaderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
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
                    .translationY(-dp(36))
                    .setDuration(210L)
                    .setInterpolator(smoothInterp)
                    .start();

            dimOverlay.animate().cancel();
            dimOverlay.animate()
                    .alpha(0.78f)
                    .setDuration(240L)
                    .setInterpolator(smoothInterp)
                    .start();

            logoContainer.animate().cancel();
            logoContainer.animate()
                    .scaleX(0.68f)
                    .scaleY(0.68f)
                    .translationY(-dp(10))
                    .setDuration(240L)
                    .setInterpolator(smoothInterp)
                    .start();

            lowerZone.animate().cancel();
            lowerZone.animate()
                    .translationY(0f)
                    .setDuration(250L)
                    .setInterpolator(smoothInterp)
                    .start();

            tabContentHost.animate().cancel();
            tabContentHost.setTranslationY(dp(18));
            tabContentHost.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(240L)
                    .setInterpolator(smoothInterp)
                    .start();
        }
        switchTab(activeTab, false);
        if (activeTab == 0) {
            tabEpisodes.requestFocus();
        } else {
            tabSimilar.requestFocus();
        }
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
            tabEpisodesLine.setAlpha(epFoc ? 1f : 0.65f);
        }
        if (tabSimilar != null) {
            tabSimilar.setTextColor((!epActive || simFoc) ? C_WHITE : C_TEXT_MUTED);
            tabSimilarLine.setVisibility(!epActive ? View.VISIBLE : View.INVISIBLE);
            tabSimilarLine.setAlpha(simFoc ? 1f : 0.65f);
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
        } else {
            focusFirstEpisode();
        }
    }

    private void focusFirstEpisode() {
        if (rvEpisodes == null || episodeAdapter == null || episodeAdapter.getItemCount() == 0) return;
        rvEpisodes.post(() -> {
            if (isFinishing() || isDestroyed() || !inLowerZone || activeTab != 0) return;
            RecyclerView.ViewHolder vh = rvEpisodes.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
            else {
                rvEpisodes.scrollToPosition(0);
                rvEpisodes.post(() -> {
                    RecyclerView.ViewHolder vh2 = rvEpisodes.findViewHolderForAdapterPosition(0);
                    if (vh2 != null) vh2.itemView.requestFocus();
                });
            }
        });
    }

    private void focusFirstSimilar() {
        if (rvSimilar == null || similarAdapter == null || similarAdapter.getItemCount() == 0) return;
        rvSimilar.post(() -> {
            if (isFinishing() || isDestroyed() || !inLowerZone || activeTab != 1) return;
            RecyclerView.ViewHolder vh = rvSimilar.findViewHolderForAdapterPosition(0);
            if (vh != null) vh.itemView.requestFocus();
            else {
                rvSimilar.scrollToPosition(0);
                rvSimilar.post(() -> {
                    RecyclerView.ViewHolder vh2 = rvSimilar.findViewHolderForAdapterPosition(0);
                    if (vh2 != null) vh2.itemView.requestFocus();
                });
            }
        });
    }

    private FrameLayout buildPatientOverlay() {
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(C_BG);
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

    private void revealSeriesSmooth() {
        if (revealed || isFinishing() || isDestroyed()) return;
        revealed = true;
        if (loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            loaderOverlay.animate().alpha(0f).setDuration(320L).setInterpolator(smoothInterp).withEndAction(() -> {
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
                renderSeriesMetaLine();
                if (entry.overview != null && !entry.overview.isEmpty()) tvOverview.setText(entry.overview);
                if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                    seriesBackdropUrl = entry.backdrop;
                    if (episodeAdapter != null && episodeAdapter.getItemCount() > 0) {
                        episodeAdapter.notifyDataSetChanged();
                    }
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

                if (chosen != null) {
                    String tag = (chosen.season > 0 && chosen.episode > 0)
                            ? String.format(Locale.US, "T%d E%02d", chosen.season, chosen.episode)
                            : "E01";
                    btnResume.setText((fHasProg ? "▶  Continuar " : "▶  Assistir ") + tag);
                    if (!seasonsList.contains(selectedSeason)) {
                        selectedSeason = chosen.season > 0 ? chosen.season : (seasonsList.isEmpty() ? 1 : seasonsList.get(0));
                    } else if (!inLowerZone && chosen.season > 0) {
                        selectedSeason = chosen.season;
                    }
                } else if (!seasonsList.isEmpty() && !seasonsList.contains(selectedSeason)) {
                    selectedSeason = seasonsList.get(0);
                }

                btnClear.setVisibility(fHasProg ? View.VISIBLE : View.GONE);
                btnFav.setText(isFav ? "✓  Na Minha Lista" : "+  Minha Lista");

                rebuildSeasonChips();
                bindSeasonEpisodes(selectedSeason, false);
            });
        });
    }

    private void rebuildSeasonChips() {
        seasonsRow.removeAllViews();
        seasonChips.clear();
        final int strokeW = dp(2);

        for (int i = 0; i < seasonsList.size(); i++) {
            final int sNum = seasonsList.get(i);
            final int chipIdx = i;
            final TextView chip = new TextView(this);
            chip.setText("T" + sNum);
            chip.setTextSize(13f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setGravity(Gravity.CENTER);
            chip.setMinWidth(dp(42));
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setFocusable(true);
            chip.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) chip.setDefaultFocusHighlightEnabled(false);

            final GradientDrawable bgIdle = makeRoundBg(0x00000000, dp(6), strokeW, Color.TRANSPARENT);
            final GradientDrawable bgSel = makeRoundBg(0x28FFFFFF, dp(6), strokeW, 0x44FFFFFF);
            final GradientDrawable bgFocus = makeRoundBg(C_WHITE, dp(6), strokeW, C_WHITE);
            chip.setTag(new GradientDrawable[]{ bgIdle, bgSel, bgFocus });

            applySeasonChipVisual(chip, sNum == selectedSeason, false);

            chip.setOnFocusChangeListener((v, has) -> {
                if (has && selectedSeason != sNum) {
                    selectedSeason = sNum;
                    refreshAllSeasonChips();
                    bindSeasonEpisodes(sNum, true);
                } else {
                    applySeasonChipVisual(chip, sNum == selectedSeason, has);
                }
            });
            chip.setOnClickListener(v -> {
                if (selectedSeason != sNum) {
                    selectedSeason = sNum;
                    refreshAllSeasonChips();
                    bindSeasonEpisodes(sNum, true);
                }
                focusFirstEpisode();
            });
            chip.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    tabEpisodes.requestFocus();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                    focusFirstEpisode();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && chipIdx == 0) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && chipIdx == seasonsList.size() - 1) return true;
                return false;
            });

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = dp(8);
            seasonsRow.addView(chip, clp);
            seasonChips.add(chip);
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

            final int thumbW = dp(256);
            final int thumbH = dp(144);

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
                    new int[]{ 0x0005070C, 0x2205070C, 0xB805070C }));
            thumbBox.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // Selo discreto E01 no canto inferior esquerdo (zero bolha de play tampando a cena!)
            TextView tvBadge = new TextView(SeriesActivity.this);
            tvBadge.setTextColor(0xFFF8FAFC);
            tvBadge.setTextSize(10.5f);
            tvBadge.setLetterSpacing(0.05f);
            tvBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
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

            final GradientDrawable fgIdle = makeRoundBg(Color.TRANSPARENT, dp(8), dp(2), 0x1EFFFFFF);
            final GradientDrawable fgFocus = makeRoundBg(Color.TRANSPARENT, dp(8), dp(3), C_WHITE);
            if (Build.VERSION.SDK_INT >= 23) thumbBox.setForeground(fgIdle);

            root.addView(thumbBox, new LinearLayout.LayoutParams(thumbW, thumbH));

            TextView tvName = new TextView(SeriesActivity.this);
            tvName.setTextColor(0xFFE2E8F0);
            tvName.setTextSize(13.5f);
            tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvName.setMaxLines(2);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(thumbW, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(9);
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
                    focusActiveSeasonOrFirstEpisode();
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
        public void onBindViewHolder(@NonNull VH h, int position) {
            CatalogDb.Item ep = items.get(position);
            h.bound = ep;
            int epNum = ep.episode > 0 ? ep.episode : (position + 1);
            h.tvBadge.setText(String.format(Locale.US, "E%02d", epNum));

            String cleanTitle = cleanEpisodeTitle(ep, epNum);
            h.tvName.setText(String.format(Locale.US, "%d. %s", epNum, cleanTitle));

            Long saved = progressMap != null ? progressMap.get(ep.url) : null;
            boolean watched = saved != null && saved >= 24L * 60L * 1000L;
            boolean inProg = saved != null && saved > 15000L && !watched;

            if (watched) {
                h.tvSub.setText("✓ Assistido  ·  Temporada " + currentSeasonNum);
                h.tvSub.setTextColor(C_GREEN);
            } else if (inProg) {
                h.tvSub.setText("Continuar em " + fmtEpTime(saved) + "  ·  Temporada " + currentSeasonNum);
                h.tvSub.setTextColor(C_GOLD);
            } else {
                h.tvSub.setText("Temporada " + currentSeasonNum + "  ·  Episódio " + String.format(Locale.US, "%02d", epNum));
                h.tvSub.setTextColor(C_TEXT_MUTED);
            }

            if (saved != null && saved > 15000L) {
                h.progBg.setVisibility(View.VISIBLE);
                h.progFill.setVisibility(View.VISIBLE);
                h.progFill.setBackgroundColor(watched ? C_GREEN : C_GOLD);
                float frac = watched ? 1f : Math.min(0.92f, Math.max(0.14f, saved / 2700000f));
                ViewGroup.LayoutParams flp = h.progFill.getLayoutParams();
                flp.width = Math.round(h.thumbW * frac);
                h.progFill.setLayoutParams(flp);
            } else {
                h.progBg.setVisibility(View.GONE);
                h.progFill.setVisibility(View.GONE);
            }

            h.ivThumb.setImageDrawable(null);
            String thumbUrl = (ep.logo != null && ep.logo.startsWith("http")) ? ep.logo
                    : ((seriesBackdropUrl != null && !seriesBackdropUrl.isEmpty()) ? seriesBackdropUrl : seriesLogo);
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

            final GradientDrawable fgIdle = makeRoundBg(Color.TRANSPARENT, dp(8), dp(2), 0x1AFFFFFF);
            final GradientDrawable fgFocus = makeRoundBg(Color.TRANSPARENT, dp(8), dp(3), C_WHITE);
            if (Build.VERSION.SDK_INT >= 23) card.setForeground(fgIdle);

            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(146), dp(216));
            lp.rightMargin = dp(14);
            card.setLayoutParams(lp);

            VH vh = new VH(card, iv, fgIdle, fgFocus);
            card.setOnFocusChangeListener((v, has) -> {
                if (Build.VERSION.SDK_INT >= 23) card.setForeground(has ? fgFocus : fgIdle);
                v.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f)
                        .setDuration(160L).setInterpolator(smoothInterp).start();
            });
            card.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                int pos = vh.getBindingAdapterPosition();
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    if (tabSimilar != null) tabSimilar.requestFocus();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT && pos <= 0) return true;
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT && pos >= items.size() - 1) return true;
                return false;
            });
            card.setOnClickListener(v -> {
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

    /**
     * Limpa nomes duplicados do servidor (ex: "Tulsa King S01E01 - Tulsa King S01E01")
     * para exibir apenas o título real do episódio ou "Episódio 01" de forma elegante.
     */
    private String cleanEpisodeTitle(CatalogDb.Item ep, int epNum) {
        if (ep == null || ep.name == null) return String.format(Locale.US, "Episódio %02d", epNum);
        String raw = CatalogDb.stripYear2000(ep.name).trim();
        if (raw.isEmpty()) return String.format(Locale.US, "Episódio %02d", epNum);

        // Se vier duplicado com " - ", pega a segunda parte se ela for diferente e mais informativa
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
        parts.add("Série");
        tvMetaLine.setText(TextUtils.join("   ·   ", parts));
    }

    private TextView makeActionBtn(String text, final boolean primary) {
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(22), 0, dp(22), 0);
        tv.setTextSize(primary ? 14f : 13.5f);
        tv.setLetterSpacing(0.02f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        final int strokeW = dp(2);
        final GradientDrawable bgIdle = primary
                ? makeRoundBg(0x2EFFFFFF, dp(8), strokeW, 0x55FFFFFF)
                : makeRoundBg(0x1EFFFFFF, dp(8), strokeW, 0x24FFFFFF);
        final GradientDrawable bgFocus = primary
                ? makeRoundBg(C_WHITE, dp(8), strokeW, C_WHITE)
                : makeRoundBg(0x34FFFFFF, dp(8), strokeW, C_WHITE);

        tv.setBackground(bgIdle);
        tv.setTextColor(primary ? C_WHITE : 0xFFD8E1EE);
        tv.setOnFocusChangeListener((v, has) -> {
            tv.setBackground(has ? bgFocus : bgIdle);
            tv.setTextColor((primary && has) ? C_BG : (has ? C_WHITE : (primary ? C_WHITE : 0xFFD8E1EE)));
            tv.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(160L).setInterpolator(smoothInterp).start();
        });
        return tv;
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
