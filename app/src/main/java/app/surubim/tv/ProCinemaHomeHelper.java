package app.surubim.tv;

import android.app.Activity;
import android.content.Intent;
import org.json.JSONObject;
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
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Dashboard Cinematográfico SURUBIM TV Pro (Etapa 2 — estilo Lumera em Obsidian + Champagne Gold):
 * - Hero full-bleed no topo com backdrop HD, logo transparente PNG, metadados, sinopse e dots dourados
 * - Atualização dinâmica do Hero ao focar qualquer poster das fileiras (debounce 350ms = 60 FPS)
 * - Fileiras horizontais limpas: Continuar Assistindo (16:9), Explorar Hubs (16:9), Filmes (2:3), Séries (2:3), Ao Vivo (16:9)
 * - Zero chamadas extras à Vercel/Supabase (100% SQLite WAL local + TMDB client-side)
 */
public class ProCinemaHomeHelper {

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

    private FrameLayout rootStage;
    private ImageView ivHeroBg;
    private ImageView ivHeroLogo;
    private TextView tvHeroTitle;
    private TextView tvHeroMeta;
    private TextView tvHeroOverview;
    private TextView btnHeroPlay;
    private TextView btnHeroDetails;
    private LinearLayout dotsRow;
    private ScrollView rowsScroll;
    private LinearLayout rowsContainer;

    public static final int MODE_HOME = 0;
    public static final int MODE_MOVIES = 1;
    public static final int MODE_SERIES = 2;

    private int currentMode = MODE_HOME;
    private LinearLayout streamingSection;
    private LinearLayout streamingRow;

    private LinearLayout cwSection;
    private LinearLayout cwRow;
    private LinearLayout moviesSection;
    private LinearLayout moviesRow;
    private LinearLayout seriesSection;
    private LinearLayout seriesRow;
    private LinearLayout liveSection;
    private LinearLayout liveRow;
    private LinearLayout dynamicRowsBox;
    private TextView tvSyncPill;
    private volatile boolean autoImportRunning = false;

    private final List<CatalogDb.Item> heroItems = new ArrayList<>();
    private CatalogDb.Item activeHeroItem = null;
    private int heroIdx = 0;
    private Runnable pendingFocusHero = null;
    private final Runnable autoCarouselTick = new Runnable() {
        @Override
        public void run() {
            if (act.isFinishing() || act.isDestroyed()) return;
            if (heroItems.size() > 1 && (btnHeroPlay == null || !btnHeroPlay.hasFocus())) {
                heroIdx = (heroIdx + 1) % heroItems.size();
                bindHeroItem(heroItems.get(heroIdx), true);
                renderDots();
            }
            handler.postDelayed(this, 9500L);
        }
    };

    public ProCinemaHomeHelper(Activity act, HostCallbacks cb) {
        this.act = act;
        this.cb = cb;
    }

    public FrameLayout buildStage() {
        rootStage = new FrameLayout(act);
        rootStage.setBackgroundColor(Color.parseColor("#05070C"));
        rootStage.setClipChildren(false);
        rootStage.setClipToPadding(false);

        int screenH = act.getResources().getDisplayMetrics().heightPixels;
        int heroH = Math.max(dp(300), Math.round(screenH * 0.62f));

        // ==================== CAMADA 1: BACKDROP FULL-BLEED DO HERO ====================
        FrameLayout heroBgWrap = new FrameLayout(act);
        ivHeroBg = new ImageView(act);
        ivHeroBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivHeroBg.setAlpha(0.88f);
        heroBgWrap.addView(ivHeroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View leftGrad = new View(act);
        leftGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#E605070C"),
                        Color.parseColor("#8805070C"),
                        Color.parseColor("#1805070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroBgWrap.addView(leftGrad, new FrameLayout.LayoutParams(
                Math.round(act.getResources().getDisplayMetrics().widthPixels * 0.68f),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        View botGrad = new View(act);
        botGrad.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{
                        Color.parseColor("#FF05070C"),
                        Color.parseColor("#D805070C"),
                        Color.parseColor("#5505070C"),
                        Color.parseColor("#0005070C")
                }
        ));
        heroBgWrap.addView(botGrad, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(heroH * 0.56f), Gravity.BOTTOM));

        rootStage.addView(heroBgWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heroH, Gravity.TOP));

        // ==================== CAMADA 2: SCROLL VERTICAL DE CONTEÚDO (HERO + FILEIRAS) ====================
        rowsScroll = new ScrollView(act);
        rowsScroll.setVerticalScrollBarEnabled(false);
        rowsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rowsScroll.setClipChildren(false);
        rowsScroll.setClipToPadding(false);

        rowsContainer = new LinearLayout(act);
        rowsContainer.setOrientation(LinearLayout.VERTICAL);
        rowsContainer.setClipChildren(false);
        rowsContainer.setClipToPadding(false);
        rowsContainer.setPadding(dp(78), dp(42), dp(36), dp(48));

        // --- HERO FOREGROUND INFO ---
        LinearLayout heroInfo = new LinearLayout(act);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setClipChildren(false);
        heroInfo.setClipToPadding(false);

        ivHeroLogo = new ImageView(act);
        ivHeroLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivHeroLogo.setAdjustViewBounds(true);
        ivHeroLogo.setVisibility(View.GONE);
        heroInfo.addView(ivHeroLogo, new LinearLayout.LayoutParams(dp(340), dp(78)));

        tvHeroTitle = new TextView(act);
        tvHeroTitle.setText("SURUBIM TV PRO");
        tvHeroTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvHeroTitle.setTextSize(32f);
        tvHeroTitle.setMaxLines(2);
        tvHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroTitle.setShadowLayer(12f, 0f, 3f, Color.parseColor("#CC000000"));
        heroInfo.addView(tvHeroTitle, new LinearLayout.LayoutParams(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT));

        tvHeroMeta = new TextView(act);
        tvHeroMeta.setText("Cinema  ·  Catálogo Completo");
        tvHeroMeta.setTextColor(Color.parseColor("#E8BC66"));
        tvHeroMeta.setTextSize(13f);
        tvHeroMeta.setLetterSpacing(0.04f);
        tvHeroMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeroMeta.setPadding(0, dp(8), 0, dp(6));
        heroInfo.addView(tvHeroMeta);

        tvHeroOverview = new TextView(act);
        tvHeroOverview.setText("Explore canais ao vivo, filmes e séries com carregamento instantâneo.");
        tvHeroOverview.setTextColor(Color.parseColor("#CBD5E1"));
        tvHeroOverview.setTextSize(13f);
        tvHeroOverview.setMaxLines(2);
        tvHeroOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroOverview.setLineSpacing(dp(2), 1f);
        heroInfo.addView(tvHeroOverview, new LinearLayout.LayoutParams(dp(470), ViewGroup.LayoutParams.WRAP_CONTENT));

        // Botões do Hero (Assistir + Detalhes)
        LinearLayout heroBtns = new LinearLayout(act);
        heroBtns.setOrientation(LinearLayout.HORIZONTAL);
        heroBtns.setPadding(0, dp(16), 0, dp(10));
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
        dotsRow.setPadding(0, dp(4), 0, dp(18));
        heroInfo.addView(dotsRow);

        rowsContainer.addView(heroInfo);

        // --- FILEIRA 1: CONTINUAR ASSISTINDO (16:9) ---
        cwRow = new LinearLayout(act);
        cwSection = buildRowSection("Continuar Assistindo", cwRow);
        cwSection.setVisibility(View.GONE);
        rowsContainer.addView(cwSection);

        // --- FILEIRA 2: SERVIÇOS DE STREAMING (cards panorâmicos estilo Lumera) ---
        streamingRow = new LinearLayout(act);
        streamingSection = buildRowSection("Serviços de Streaming", streamingRow);
        buildStreamingCards();
        rowsContainer.addView(streamingSection);


        // Pill discreta de sincronização inicial (some automaticamente quando o catálogo termina de montar)
        tvSyncPill = new TextView(act);
        tvSyncPill.setTextColor(Color.parseColor("#E8BC66"));
        tvSyncPill.setTextSize(12.5f);
        tvSyncPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvSyncPill.setPadding(dp(16), dp(8), dp(16), dp(8));
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(Color.parseColor("#24D9A441"));
        spBg.setCornerRadius(dp(99));
        spBg.setStroke(dp(1), Color.parseColor("#55E8BC66"));
        tvSyncPill.setBackground(spBg);
        tvSyncPill.setVisibility(View.GONE);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        splp.bottomMargin = dp(16);
        rowsContainer.addView(tvSyncPill, splp);

        // Container para fileiras dinâmicas por categoria real do catálogo (Ação, Lançamentos, etc.)
        dynamicRowsBox = new LinearLayout(act);
        dynamicRowsBox.setOrientation(LinearLayout.VERTICAL);
        dynamicRowsBox.setClipChildren(false);
        dynamicRowsBox.setClipToPadding(false);

        // --- FILEIRA 3: FILMES EM DESTAQUE (2:3 posters limpos) ---
        moviesRow = new LinearLayout(act);
        moviesSection = buildRowSection("Filmes em Destaque", moviesRow);
        moviesSection.setVisibility(View.GONE);
        rowsContainer.addView(moviesSection);

        // --- FILEIRA 4: SÉRIES EM DESTAQUE (2:3 posters limpos) ---
        seriesRow = new LinearLayout(act);
        seriesSection = buildRowSection("Séries em Destaque", seriesRow);
        seriesSection.setVisibility(View.GONE);
        rowsContainer.addView(seriesSection);
        rowsContainer.addView(dynamicRowsBox);

        // --- FILEIRA 5: CANAIS AO VIVO (16:9) ---
        liveRow = new LinearLayout(act);
        liveSection = buildRowSection("Canais ao Vivo", liveRow);
        liveSection.setVisibility(View.GONE);
        rowsContainer.addView(liveSection);

        rowsScroll.addView(rowsContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootStage.addView(rowsScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return rootStage;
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
            card.setBackground(makeStreamingCardBg(cStart, cEnd, false));

            TextView tv = new TextView(act);
            tv.setText(label);
            tv.setTextColor(Color.parseColor("#F8FAFC"));
            tv.setTextSize(label.length() > 9 ? 16.5f : 19f);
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
                v.animate().scaleX(has ? 1.07f : 1f).scaleY(has ? 1.07f : 1f).setDuration(130).start();
                if (Build.VERSION.SDK_INT >= 21) v.setZ(has ? 12f : 0f);
            });
            card.setOnKeyListener((v, keyCode, ev) -> {
                if (isFirst && ev.getAction() == android.view.KeyEvent.ACTION_DOWN
                        && keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (cb != null) cb.onFocusSidebar();
                    return true;
                }
                return false;
            });
            card.setOnClickListener(v -> openStreamingService(label, keys));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(178), dp(82));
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
                    Toast.makeText(act, "Nenhum título de " + label + " encontrado na sua lista atual.", Toast.LENGTH_SHORT).show();
                    return;
                }
                String suffix = (modeSnap == MODE_MOVIES) ? " · Filmes" : (modeSnap == MODE_SERIES) ? " · Séries" : "";
                ProCategoryGridDialog.showList(act, label + suffix, result, it -> {
                    if (cb != null) cb.onOpenDetails(it);
                });
            });
        });
    }


    public void loadRowsAsync() {
        final int modeSnap = currentMode;
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
            final boolean needMovies = db.countByType(1) == 0;
            final boolean needSeries = db.countByType(2) == 0;
            final boolean needLive = db.countByType(0) == 0;

            if ((needMovies || needSeries || needLive) && !autoImportRunning) {
                autoImportAllMissingAsync(needMovies, needSeries, needLive);
            }

            final List<CatalogDb.Item> cw = (modeSnap == MODE_MOVIES) ? db.getContinueByType(1, 12)
                    : (modeSnap == MODE_SERIES) ? db.getContinueByType(2, 12)
                    : db.getContinueWatching(12);

            final List<CatalogDb.Item> movies = (modeSnap == MODE_SERIES) ? new ArrayList<>() : db.queryPage(1, null, 18, 0);
            final List<CatalogDb.Item> series = (modeSnap == MODE_MOVIES) ? new ArrayList<>() : db.queryPage(2, null, 18, 0);
            final List<CatalogDb.Item> live = (modeSnap == MODE_HOME) ? db.queryPage(0, null, 16, 0) : new ArrayList<>();

            // Monta fileiras reais de categorias conforme a aba ativa (Home=2, Filmes/Séries=6)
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

            final List<CatalogDb.Item> featured = new ArrayList<>();
            if (modeSnap != MODE_SERIES && movies != null && !movies.isEmpty()) {
                List<CatalogDb.Item> mCopy = new ArrayList<>(movies);
                Collections.shuffle(mCopy);
                int lim = (modeSnap == MODE_MOVIES) ? 7 : 4;
                for (int i = 0; i < Math.min(lim, mCopy.size()); i++) featured.add(mCopy.get(i));
            }
            if (modeSnap != MODE_MOVIES && series != null && !series.isEmpty()) {
                List<CatalogDb.Item> sCopy = new ArrayList<>(series);
                Collections.shuffle(sCopy);
                int lim = (modeSnap == MODE_SERIES) ? 7 : 3;
                for (int i = 0; i < Math.min(lim, sCopy.size()); i++) featured.add(sCopy.get(i));
            }

            handler.post(() -> {
                if (act.isFinishing() || act.isDestroyed() || currentMode != modeSnap) return;
                renderContinueRow(cw, db);
                if (streamingSection != null) {
                    streamingSection.setVisibility(View.VISIBLE);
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

                heroItems.clear();
                heroItems.addAll(featured);
                if (!heroItems.isEmpty()) {
                    heroIdx = 0;
                    bindHeroItem(heroItems.get(0), false);
                    renderDots();
                    handler.removeCallbacks(autoCarouselTick);
                    handler.postDelayed(autoCarouselTick, 9500L);
                }
            });
        });
    }

    private void autoImportAllMissingAsync(final boolean needMovies, final boolean needSeries, final boolean needLive) {
        autoImportRunning = true;
        AppExecutors.io(() -> {
            try {
                SharedPreferences sp = ApiClient.prefs(act);
                String tok = sp.getString("token", "");
                if (tok == null || tok.isEmpty()) return;

                handler.post(() -> {
                    if (tvSyncPill != null) {
                        tvSyncPill.setText("Organizando seu catálogo pela primeira vez...");
                        tvSyncPill.setVisibility(View.VISIBLE);
                    }
                });

                ApiClient.ApiResult res = ApiClient.getSignedUrls(act, tok);
                if (res.code != 200 || res.json == null) return;
                JSONObject cat = res.json.getJSONObject("catalog");
                String url = cat.getString("url");
                long sz = cat.optLong("size", 0L);
                int ver = res.json.optInt("version", sp.getInt("version", 1));
                CatalogDb db = CatalogDb.get(act);

                int[] order = { 1, 2, 0 };
                String[] names = { "Filmes", "Séries", "Canais ao Vivo" };
                boolean[] flags = { needMovies, needSeries, needLive };

                for (int i = 0; i < order.length; i++) {
                    if (!flags[i] || act.isFinishing() || act.isDestroyed()) continue;
                    final String nm = names[i];
                    final int t = order[i];
                    db.importOnlyType(url, t, sz, (n, pct) -> handler.post(() -> {
                        if (tvSyncPill != null) {
                            tvSyncPill.setText("Organizando " + nm + "... " + Math.max(5, pct) + "%");
                        }
                    }));
                    sp.edit().putBoolean("loaded_" + t, true).putInt("version", ver).apply();
                    // Atualiza a Home ao vivo assim que cada seção termina!
                    loadRowsAsync();
                }
            } catch (Exception ignored) {
            } finally {
                autoImportRunning = false;
                handler.post(() -> {
                    if (tvSyncPill != null) tvSyncPill.setVisibility(View.GONE);
                });
            }
        });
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
        slp.bottomMargin = dp(20);
        sec.setLayoutParams(slp);

        TextView tv = new TextView(act);
        tv.setText(title);
        tv.setTextColor(Color.parseColor("#E2E8F0"));
        tv.setTextSize(15f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(2), 0, 0, dp(10));
        sec.addView(tv);

        HorizontalScrollView hsv = new HorizontalScrollView(act);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);

        rowContainer.setOrientation(LinearLayout.HORIZONTAL);
        rowContainer.setClipChildren(false);
        rowContainer.setClipToPadding(false);
        rowContainer.setPadding(dp(2), dp(6), dp(24), dp(8));
        hsv.addView(rowContainer);
        sec.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sec;
    }

    private void addHubCard(LinearLayout row, String title, String sub, String c1, String c2, boolean isFirst, Runnable onClick) {
        final FrameLayout card = new FrameLayout(act);
        card.setFocusable(true);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable idleBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor(c1), Color.parseColor(c2) }
        );
        idleBg.setCornerRadius(dp(12));
        idleBg.setStroke(dp(1), Color.parseColor("#22FFFFFF"));

        final GradientDrawable focusBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor(c1), Color.parseColor(c2) }
        );
        focusBg.setCornerRadius(dp(12));
        focusBg.setStroke(dp(2), Color.parseColor("#E8BC66"));
        card.setBackground(idleBg);

        LinearLayout inner = new LinearLayout(act);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(18), dp(14), dp(18), dp(14));

        TextView t = new TextView(act);
        t.setText(title);
        t.setTextColor(Color.parseColor("#F8FAFC"));
        t.setTextSize(15.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        inner.addView(t);

        TextView s = new TextView(act);
        s.setText(sub);
        s.setTextColor(Color.parseColor("#94A3B8"));
        s.setTextSize(11.5f);
        s.setPadding(0, dp(3), 0, 0);
        inner.addView(s);

        card.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        card.setOnFocusChangeListener((v, has) -> {
            card.setBackground(has ? focusBg : idleBg);
            card.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(140L).start();
        });
        if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
        card.setOnClickListener(v -> onClick.run());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(194), dp(92));
        if (!isFirst) lp.leftMargin = dp(14);
        row.addView(card, lp);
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
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TmdbClient.loadCardPoster(act, it.type, it.type == 2 && it.seriesName != null ? it.seriesName : it.name,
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

            // Barra dourada fina de progresso no rodapé do card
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
                if (has) scheduleHeroPreview(it);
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
            final FrameLayout card = makeGoldBorderCard(dp(126), dp(188), dp(7));

            ImageView poster = new ImageView(act);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(poster, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            String cleanName = (type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
            TmdbClient.loadCardPoster(act, type, cleanName, it.grp, it.logo, poster, null);

            card.setOnFocusChangeListener((v, has) -> {
                applyCardFocus(card, has, dp(7));
                if (has) scheduleHeroPreview(it);
            });
            if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
            card.setOnClickListener(v -> cb.onOpenDetails(it));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(126), dp(188));
            if (!isFirst) lp.leftMargin = dp(14);
            row.addView(card, lp);
        }
        // Card "Ver tudo »" no fim da fileira abrindo a Grade 6 colunas estilo Lumera!
        final String rowTitle = (section.getChildCount() > 0 && section.getChildAt(0) instanceof TextView)
                ? ((TextView) section.getChildAt(0)).getText().toString() : (type == 2 ? "Séries" : "Filmes");
        final String grpFilter = ("Filmes em Destaque".equals(rowTitle) || "Séries em Destaque".equals(rowTitle)) ? null : rowTitle;
        final FrameLayout moreCard = makeGoldBorderCard(dp(126), dp(188), dp(7));
        TextView moreTxt = new TextView(act);
        moreTxt.setText("Ver tudo »");
        moreTxt.setGravity(Gravity.CENTER);
        moreTxt.setTextColor(Color.parseColor("#E8BC66"));
        moreTxt.setTextSize(14f);
        moreTxt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        moreCard.addView(moreTxt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        moreCard.setOnFocusChangeListener((v, has) -> applyCardFocus(moreCard, has, dp(7)));
        moreCard.setOnClickListener(v -> ProCategoryGridDialog.show(act, rowTitle, type, grpFilter, it -> cb.onOpenDetails(it)));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(126), dp(188));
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
            card.setOnFocusChangeListener((v, has) -> applyCardFocus(card, has, dp(10)));
            if (isFirst) card.setOnKeyListener(this::handleLeftToSidebar);
            card.setOnClickListener(v -> cb.onOpenContinueItem(it));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(174), dp(96));
            if (!isFirst) lp.leftMargin = dp(14);
            liveRow.addView(card, lp);
        }
    }

    private void scheduleHeroPreview(final CatalogDb.Item it) {
        if (it == null || it == activeHeroItem) return;
        if (pendingFocusHero != null) handler.removeCallbacks(pendingFocusHero);
        pendingFocusHero = () -> bindHeroItem(it, true);
        handler.postDelayed(pendingFocusHero, 350L);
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

        if (it.logo != null && !it.logo.isEmpty()) {
            ImageLoader.get(act).load(it.logo, ivHeroBg);
        }

        TmdbClient.fetchDetails(act, it.type, cleanTitle, it.grp, entry -> {
            if (activeHeroItem != it || entry == null || act.isFinishing() || act.isDestroyed()) return;
            if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                ivHeroBg.setAlpha(0.55f);
                ImageLoader.get(act).load(entry.backdrop, ivHeroBg);
                ivHeroBg.animate().alpha(0.88f).setDuration(320L).start();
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
        dotsRow.removeAllViews();
        if (heroItems.size() <= 1) return;
        for (int i = 0; i < heroItems.size(); i++) {
            boolean actDot = (i == heroIdx);
            View d = new View(act);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(Color.parseColor(actDot ? "#E8BC66" : "#44FFFFFF"));
            gd.setCornerRadius(dp(4));
            d.setBackground(gd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(actDot ? 22 : 6), dp(5));
            if (i > 0) lp.leftMargin = dp(6);
            dotsRow.addView(d, lp);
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
            btn.animate().scaleX(has ? 1.05f : 1f).scaleY(has ? 1.05f : 1f).setDuration(130L).start();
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
        card.animate().scaleX(focused ? 1.06f : 1f).scaleY(focused ? 1.06f : 1f).setDuration(140L).start();
        if (Build.VERSION.SDK_INT >= 21) card.setZ(focused ? 8f : 1f);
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
