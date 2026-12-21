package app.surubim.tv;

import java.lang.ref.WeakReference;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Central de Esportes 100% Nativa ("Night Stadium Minimal") para SURUBIM TV Pro:
 * - Zero HTML/WebView: Views nativas + RecyclerView 60fps otimizado para TVs de 1 GB RAM
 * - Agenda real de Hoje + proximos 6 dias (7 dias completos, zero jogos encerrados)
 * - Foco DPAD cirurgico: contorno branco 1.5dp SOMENTE no botao do canal
 * - Sem minutagem de jogo (apenas pilula vermelha ● AO VIVO ou horario HH:MM)
 * - Sem rodape no canto inferior esquerdo
 * - Blindagem total de Perfil Kids e fallback offline/timeout
 */
public class TvSportsHubHelper {

    // ===== PALETA NIGHT STADIUM MINIMAL (OLED) =====
    private static final int C_BG_OLED       = 0xFF05070C;
    private static final int C_CARD_BG       = 0xFF0D1016;
    private static final int C_CARD_STROKE   = 0x18FFFFFF;
    private static final int C_DAY_IDLE      = 0xFF10151F;
    private static final int C_DAY_SEL       = 0xFF161D2A;
    private static final int C_DAY_STROKE    = 0x14FFFFFF;
    private static final int C_LEAGUE_SEL    = 0xFF141B27;
    private static final int C_LEAGUE_FOCUS  = 0xFF1A2232;
    private static final int C_BTN_IDLE      = 0xFF131823;
    private static final int C_BTN_FOCUS     = 0xFF1C2536;
    private static final int C_BTN_STROKE    = 0x26FFFFFF;
    private static final int C_CREST_BG      = 0xFF141A26;
    private static final int C_MODAL_BG      = 0xFF0A0E16;
    private static final int C_SEARCH_BG     = 0xFF111621;

    private static final int C_WHITE         = 0xFFFFFFFF;
    private static final int C_TEXT_PRIMARY  = 0xFFF4F7FB;
    private static final int C_TEXT_SUB      = 0xFF8B97A8;
    private static final int C_TEXT_MUTED    = 0xFF6B778A;
    private static final int C_GOLD_TV       = 0xFFE5B85C;
    private static final int C_LIVE_BG       = 0x26EF4444;
    private static final int C_LIVE_STROKE   = 0x55EF4444;
    private static final int C_LIVE_TEXT     = 0xFFF87171;
    private static final int C_LIVE_DOT      = 0xFFEF4444;
    private static final int C_DIVIDER       = 0x22FFFFFF;
    private static final int C_SKY           = 0xFF38BDF8;
    private static final int C_GREEN         = 0xFF34D399;

    private static final Typeface TF_BOLD = Typeface.create("sans-serif-medium", Typeface.BOLD);
    private static final Typeface TF_MED  = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private static final Pattern RE_DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern RE_NON_ALNUM  = Pattern.compile("[^a-z0-9]");
    private static final Pattern RE_24H_PREFIX = Pattern.compile("^(24h|24\\s*h|24\\s*horas)\\b.*");
    private static final Pattern RE_QUAL_WORDS = Pattern.compile("\\b(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p|alt|backup|bkp)\\b");
    private static final Pattern RE_CLEAN_TAG  = Pattern.compile("(?i)(\\[[^\\]]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^\\]]*\\]|\\([^)]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^)]*\\)|\\b(4k|uhd|fhd|full\\s*hd|hd|sd|h265|hevc|1080p|720p)\\b)");
    private static final Pattern RE_SPACES     = Pattern.compile("\\s+");
    private static final Pattern RE_HAS_DIGIT  = Pattern.compile(".*\\d.*");
    private static final Pattern RE_HD_WORD    = Pattern.compile("\\bHD\\b");
    private static final Pattern RE_SD_WORD    = Pattern.compile("\\bSD\\b");
    private static final Pattern RE_TEAM_NOISE = Pattern.compile("\\b(fc|sc|ac|ec|cd|cf|ca|se|cr|sp|ud|rc|rcd|real|sporting|club|clube|atletico|borussia|sv|tsv|vfb|vfl|1\\.|04|05|96)\\b");

    private static final String[] GIANT_CLUBS = {
            "real madrid", "barcelona", "atletico madrid", "atlético de madrid", "atlético madrid",
            "flamengo", "palmeiras", "corinthians", "são paulo", "sao paulo", "botafogo", "fluminense",
            "vasco", "grêmio", "gremio", "internacional", "atlético-mg", "atletico-mg", "atletico mineiro",
            "cruzeiro", "santos", "manchester city", "arsenal", "liverpool", "chelsea", "manchester united",
            "tottenham", "bayern", "dortmund", "paris saint", "psg", "inter de mil", "internazionale",
            "ac milan", "milan", "juventus", "napoli", "benfica", "porto", "sporting",
            "boca juniors", "river plate", "brasil", "argentina", "espanha", "frança", "inglaterra", "portugal"
    };

    private static volatile boolean openingChannels = false;
    private static volatile long lastLaunchPlayerMs = 0L;
    private static final long LIVE_INDEX_TTL_MS = 5L * 60L * 1000L;
    private static volatile WeakReference<List<IndexedLiveChannel>> sLiveIndexCacheRef = null;
    private static volatile long sLiveIndexCacheAt = 0L;

    private static final class IndexedLiveChannel {
        final CatalogDb.Item item;
        final String lowName;
        final String compName;
        final String baseKey;
        final String grpLow;

        IndexedLiveChannel(CatalogDb.Item item, String lowName, String compName, String baseKey, String grpLow) {
            this.item = item;
            this.lowName = lowName;
            this.compName = compName;
            this.baseKey = baseKey;
            this.grpLow = grpLow;
        }
    }

    private static final class ChannelOption {
        final CatalogDb.Item item;
        final String cleanName;
        final String qualityBadge;
        final String subtitle;

        ChannelOption(CatalogDb.Item item, String cleanName, String qualityBadge, String subtitle) {
            this.item = item;
            this.cleanName = cleanName;
            this.qualityBadge = qualityBadge;
            this.subtitle = subtitle;
        }
    }

    private static final class LeagueBucket {
        final String key;      // "__ALL__" ou nome normalizado
        final String label;
        final String logo;
        final int count;
        final int liveCount;

        LeagueBucket(String key, String label, String logo, int count, int liveCount) {
            this.key = key;
            this.label = label;
            this.logo = logo;
            this.count = count;
            this.liveCount = liveCount;
        }
    }

    /**
     * Fundo atmosferico noturno desenhado nativamente em Canvas com zero bitmap em RAM
     * e zero alocacao em onDraw() (60fps garantido em TVs de 1 GB RAM).
     */
    private static final class NightStadiumBgView extends View {
        private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Rect dstRect = new Rect();
        private Bitmap bakedBg;

        NightStadiumBgView(Context ctx) {
            super(ctx);
            setFocusable(false);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            dstRect.set(0, 0, w, h);
            recycleBaked();
            // Pre-renderiza os 3 gradientes UMA vez em textura leve 240x135 RGB_565 (~64 KB):
            // visual 100% identico via filtro bilinear de GPU, eliminando 4x overdraw de shader por frame!
            int bw = 240;
            int bh = Math.max(120, Math.round(bw * (h / (float) w)));
            try {
                Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565);
                Canvas c = new Canvas(b);
                c.drawColor(C_BG_OLED);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
                p.setShader(new RadialGradient(
                        bw * 0.78f, bh * 0.14f, Math.max(bw, bh) * 0.56f,
                        new int[]{0x22263A54, 0x12162336, 0x0005070C},
                        new float[]{0f, 0.48f, 1f},
                        Shader.TileMode.CLAMP
                ));
                c.drawRect(0f, 0f, bw, bh, p);
                p.setShader(new RadialGradient(
                        bw * 0.80f, bh * 0.34f, Math.max(bw, bh) * 0.38f,
                        new int[]{0x141F4A2E, 0x06102619, 0x0005070C},
                        new float[]{0f, 0.52f, 1f},
                        Shader.TileMode.CLAMP
                ));
                c.drawRect(0f, 0f, bw, bh, p);
                p.setShader(new LinearGradient(
                        0f, 0f, 0f, bh,
                        new int[]{0x0005070C, 0x5505070C, 0xF205070C, 0xFF05070C},
                        new float[]{0f, 0.36f, 0.72f, 1f},
                        Shader.TileMode.CLAMP
                ));
                c.drawRect(0f, 0f, bw, bh, p);
                bakedBg = b;
            } catch (Throwable ignored) {
                bakedBg = null;
            }
        }

        private void recycleBaked() {
            if (bakedBg != null) {
                if (!bakedBg.isRecycled()) bakedBg.recycle();
                bakedBg = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            recycleBaked();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (bakedBg != null && !bakedBg.isRecycled()) {
                canvas.drawBitmap(bakedBg, null, dstRect, bmpPaint);
            } else {
                canvas.drawColor(C_BG_OLED);
            }
        }
    }

    private static List<IndexedLiveChannel> buildLiveIndex(Context appCtx) {
        long now = System.currentTimeMillis();
        WeakReference<List<IndexedLiveChannel>> ref = sLiveIndexCacheRef;
        List<IndexedLiveChannel> cached = ref != null ? ref.get() : null;
        if (cached != null && !cached.isEmpty() && (now - sLiveIndexCacheAt) < LIVE_INDEX_TTL_MS) {
            return cached;
        }
        List<IndexedLiveChannel> idx = new ArrayList<>(1024);
        try {
            List<CatalogDb.Item> raw = CatalogDb.get(appCtx).queryPage(0, null, 6000, 0);
            if (raw != null) {
                for (CatalogDb.Item it : raw) {
                    if (it == null || it.url == null || it.name == null) continue;
                    String lowName = normalizeText(it.name);
                    if (lowName.isEmpty() || RE_24H_PREFIX.matcher(lowName).matches()) continue;
                    String grpLow = normalizeText(it.grp);
                    if (grpLow.contains("24h") || grpLow.contains("24 horas") || grpLow.contains("infantil") || grpLow.contains("religios")) continue;
                    String compName = RE_NON_ALNUM.matcher(lowName).replaceAll("");
                    String baseKey = RE_SPACES.matcher(RE_QUAL_WORDS.matcher(lowName).replaceAll("")).replaceAll(" ").trim();
                    idx.add(new IndexedLiveChannel(it, lowName, compName, baseKey, grpLow));
                }
            }
        } catch (Exception ignored) {}
        if (!idx.isEmpty()) {
            sLiveIndexCacheRef = new WeakReference<>(idx);
            sLiveIndexCacheAt = now;
        }
        return idx;
    }

    public static void open(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (ProfileManager.isKidsMode(act)) return;

        final float d = act.getResources().getDisplayMetrics().density;
        final Handler h = new Handler(Looper.getMainLooper());
        final Context appCtx = act.getApplicationContext();

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final List<IndexedLiveChannel>[] liveIndexHolder = new List[]{null};
        AppExecutors.io(() -> {
            if (dlg.isShowing()) {
                liveIndexHolder[0] = buildLiveIndex(appCtx);
            }
        });

        final List<TvSportsGuideHelper.DaySlot> daySlots = TvSportsGuideHelper.build7DaySlots();
        final String todayKey = daySlots.get(0).dateKey;

        // Estado reativo da Central
        final TvSportsGuideHelper.GuideData[] todayDataHolder = {TvSportsGuideHelper.getFreshCacheOrNull()};
        final List<TvSportsGuideHelper.Match>[] weekDataHolder = new List[]{TvSportsGuideHelper.getFreshWeekCacheOrNull()};
        final boolean[] todayLoaded = {todayDataHolder[0] != null};
        final boolean[] weekLoaded = {weekDataHolder[0] != null};
        final int[] selectedDayIdx = {0};
        final String[] selectedLeagueKey = {"__ALL__"};
        final String[] searchQuery = {""};
        final boolean[] destroyed = {false};
        final View[] activeLeagueRowRef = {null};
        final View[] firstLeagueRowRef = {null};

        dlg.setOnDismissListener(d0 -> {
            destroyed[0] = true;
            openingChannels = false;
            h.removeCallbacksAndMessages(null);
            liveIndexHolder[0] = null;
        });

        // ===== ROOT =====
        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(C_BG_OLED);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        root.addView(new NightStadiumBgView(act), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout main = new LinearLayout(act);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(d, 38), dp(d, 22), dp(d, 38), dp(d, 16));
        main.setClipChildren(true);
        main.setClipToPadding(true);
        root.addView(main, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== 1. TOP BAR (Logo S Original + SURUBIM TV | Bola + Esportes | Buscar jogos) =====
        LinearLayout topBar = new LinearLayout(act);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setClipChildren(false);

        ImageView ivLogoS = new ImageView(act);
        ivLogoS.setImageResource(R.drawable.logo_mark);
        ivLogoS.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(d, 38), dp(d, 38));
        sLp.rightMargin = dp(d, 12);
        topBar.addView(ivLogoS, sLp);

        View sep1 = new View(act);
        sep1.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams sep1Lp = new LinearLayout.LayoutParams(dp(d, 1), dp(d, 24));
        sep1Lp.rightMargin = dp(d, 12);
        topBar.addView(sep1, sep1Lp);

        LinearLayout brandWord = new LinearLayout(act);
        brandWord.setOrientation(LinearLayout.HORIZONTAL);
        brandWord.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvSurubim = new TextView(act);
        tvSurubim.setText("SURUBIM ");
        tvSurubim.setTextColor(C_WHITE);
        tvSurubim.setTextSize(16.5f);
        tvSurubim.setTypeface(TF_BOLD);
        tvSurubim.setLetterSpacing(0.04f);
        brandWord.addView(tvSurubim);

        TextView tvTv = new TextView(act);
        tvTv.setText("TV");
        tvTv.setTextColor(C_GOLD_TV);
        tvTv.setTextSize(16.5f);
        tvTv.setTypeface(TF_BOLD);
        tvTv.setLetterSpacing(0.04f);
        brandWord.addView(tvTv);
        LinearLayout.LayoutParams bwLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bwLp.rightMargin = dp(d, 14);
        topBar.addView(brandWord, bwLp);

        View sep2 = new View(act);
        sep2.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams sep2Lp = new LinearLayout.LayoutParams(dp(d, 1), dp(d, 24));
        sep2Lp.rightMargin = dp(d, 14);
        topBar.addView(sep2, sep2Lp);

        ImageView ivBall = new ImageView(act);
        ivBall.setImageResource(R.drawable.ic_tv_sports_ball);
        ivBall.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ballLp = new LinearLayout.LayoutParams(dp(d, 26), dp(d, 26));
        ballLp.rightMargin = dp(d, 11);
        topBar.addView(ivBall, ballLp);

        LinearLayout titleStack = new LinearLayout(act);
        titleStack.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(act);
        tvTitle.setText("Esportes");
        tvTitle.setTextColor(C_WHITE);
        tvTitle.setTextSize(21f);
        tvTitle.setTypeface(TF_BOLD);
        tvTitle.setIncludeFontPadding(false);
        titleStack.addView(tvTitle);

        TextView tvSubTitle = new TextView(act);
        tvSubTitle.setText("Jogos de hoje e próximos 7 dias");
        tvSubTitle.setTextColor(C_TEXT_SUB);
        tvSubTitle.setTextSize(11.5f);
        tvSubTitle.setPadding(0, dp(d, 2), 0, 0);
        titleStack.addView(tvSubTitle);

        topBar.addView(titleStack, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Botao Buscar jogos (topo direito)
        final int searchBtnId = View.generateViewId();
        final LinearLayout btnSearch = new LinearLayout(act);
        btnSearch.setId(searchBtnId);
        btnSearch.setNextFocusUpId(searchBtnId);
        btnSearch.setNextFocusRightId(searchBtnId);
        btnSearch.setOrientation(LinearLayout.HORIZONTAL);
        btnSearch.setGravity(Gravity.CENTER_VERTICAL);
        btnSearch.setPadding(dp(d, 16), dp(d, 9), dp(d, 18), dp(d, 9));
        btnSearch.setFocusable(true);
        btnSearch.setClickable(true);
        disableDefaultHighlight(btnSearch);

        final GradientDrawable searchBgIdle = makeRoundBg(C_SEARCH_BG, dp(d, 10), dp(d, 2), C_BTN_STROKE);
        final GradientDrawable searchBgFocus = makeRoundBg(C_BTN_FOCUS, dp(d, 10), dp(d, 2), C_WHITE);
        btnSearch.setBackground(searchBgIdle);

        ImageView ivSearch = new ImageView(act);
        ivSearch.setImageResource(R.drawable.ic_tv_search_minimal);
        ivSearch.setAlpha(0.85f);
        LinearLayout.LayoutParams isLp = new LinearLayout.LayoutParams(dp(d, 16), dp(d, 16));
        isLp.rightMargin = dp(d, 9);
        btnSearch.addView(ivSearch, isLp);

        final TextView tvSearchLabel = new TextView(act);
        tvSearchLabel.setText("Buscar jogos");
        tvSearchLabel.setTextColor(C_TEXT_SUB);
        tvSearchLabel.setTextSize(13f);
        tvSearchLabel.setTypeface(TF_MED);
        tvSearchLabel.setMaxLines(1);
        tvSearchLabel.setEllipsize(TextUtils.TruncateAt.END);
        btnSearch.addView(tvSearchLabel);

        btnSearch.setOnFocusChangeListener((v, has) -> {
            btnSearch.setBackground(has ? searchBgFocus : searchBgIdle);
            tvSearchLabel.setTextColor(has ? C_WHITE : (searchQuery[0].isEmpty() ? C_TEXT_SUB : C_WHITE));
            ivSearch.setAlpha(has ? 1f : 0.85f);
        });

        topBar.addView(btnSearch, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(d, 16);
        main.addView(topBar, topLp);

        // ===== 2. FAIXA HORIZONTAL DE 7 DIAS (Hoje + 6 dias, sem dias passados) =====
        final LinearLayout daysRow = new LinearLayout(act);
        daysRow.setOrientation(LinearLayout.HORIZONTAL);
        daysRow.setGravity(Gravity.CENTER_VERTICAL);
        daysRow.setPadding(dp(d, 2), dp(d, 2), dp(d, 2), dp(d, 2));
        daysRow.setClipChildren(true);
        daysRow.setClipToPadding(true);

        final View[] dayViews = new View[7];
        final View[] dayUnderlines = new View[7];
        final TextView[] dayTopTexts = new TextView[7];
        final TextView[] dayNumTexts = new TextView[7];
        final GradientDrawable[] dayBgsIdle = new GradientDrawable[7];
        final GradientDrawable[] dayBgsSel = new GradientDrawable[7];
        final GradientDrawable[] dayBgsFocus = new GradientDrawable[7];

        LinearLayout.LayoutParams daysRowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        daysRowLp.bottomMargin = dp(d, 18);
        main.addView(daysRow, daysRowLp);

        // ===== 3. CORPO EM 2 COLUNAS (CAMPEONATOS 24% | JOGOS 76%) =====
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setClipChildren(true);
        body.setClipToPadding(true);
        main.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Coluna esquerda: CAMPEONATOS
        LinearLayout leftPanel = new LinearLayout(act);
        leftPanel.setOrientation(LinearLayout.VERTICAL);
        leftPanel.setClipChildren(true);
        leftPanel.setClipToPadding(true);

        TextView tvCampHdr = new TextView(act);
        tvCampHdr.setText("CAMPEONATOS");
        tvCampHdr.setTextColor(C_TEXT_MUTED);
        tvCampHdr.setTextSize(10.5f);
        tvCampHdr.setLetterSpacing(0.14f);
        tvCampHdr.setTypeface(TF_BOLD);
        tvCampHdr.setPadding(dp(d, 6), 0, 0, dp(d, 10));
        leftPanel.addView(tvCampHdr);

        final ScrollView leagueScroll = new ScrollView(act);
        leagueScroll.setVerticalScrollBarEnabled(false);
        leagueScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        leagueScroll.setFocusable(false);
        leagueScroll.setClipChildren(true);
        leagueScroll.setClipToPadding(true);
        leagueScroll.setVerticalFadingEdgeEnabled(false);

        final LinearLayout leagueListCol = new LinearLayout(act);
        leagueListCol.setOrientation(LinearLayout.VERTICAL);
        leagueListCol.setPadding(dp(d, 2), dp(d, 2), dp(d, 14), dp(d, 24));
        leagueListCol.setClipChildren(true);
        leagueListCol.setClipToPadding(true);
        leagueScroll.addView(leagueListCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        leftPanel.addView(leagueScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(leftPanel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.24f));

        // Coluna direita: Cabecalho de status + RecyclerView 60fps de jogos
        LinearLayout rightPanel = new LinearLayout(act);
        rightPanel.setOrientation(LinearLayout.VERTICAL);
        rightPanel.setPadding(dp(d, 14), 0, 0, 0);
        rightPanel.setClipChildren(true);
        rightPanel.setClipToPadding(true);

        // Status line: HOJE • 11 JOGOS • ● 5 AO VIVO
        LinearLayout statusLine = new LinearLayout(act);
        statusLine.setOrientation(LinearLayout.HORIZONTAL);
        statusLine.setGravity(Gravity.CENTER_VERTICAL);
        statusLine.setPadding(dp(d, 2), 0, 0, dp(d, 10));

        final TextView tvStatusDay = new TextView(act);
        tvStatusDay.setText("HOJE");
        tvStatusDay.setTextColor(C_WHITE);
        tvStatusDay.setTextSize(11.5f);
        tvStatusDay.setLetterSpacing(0.08f);
        tvStatusDay.setTypeface(TF_BOLD);
        statusLine.addView(tvStatusDay);

        final TextView tvStatusCount = new TextView(act);
        tvStatusCount.setText("  ·  CARREGANDO...");
        tvStatusCount.setTextColor(C_TEXT_SUB);
        tvStatusCount.setTextSize(11.5f);
        tvStatusCount.setLetterSpacing(0.06f);
        tvStatusCount.setTypeface(TF_MED);
        statusLine.addView(tvStatusCount);

        final TextView tvStatusLive = new TextView(act);
        tvStatusLive.setText("");
        tvStatusLive.setTextColor(C_LIVE_TEXT);
        tvStatusLive.setTextSize(11.5f);
        tvStatusLive.setLetterSpacing(0.06f);
        tvStatusLive.setTypeface(TF_BOLD);
        tvStatusLive.setVisibility(View.GONE);
        statusLine.addView(tvStatusLive);

        rightPanel.addView(statusLine);

        // Container da lista + estados (loading / vazio / erro offline)
        final FrameLayout listFrame = new FrameLayout(act);
        listFrame.setClipChildren(true);
        listFrame.setClipToPadding(true);
        rightPanel.addView(listFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final RecyclerView rvMatches = new RecyclerView(act);
        final LinearLayoutManager rvLm = new LinearLayoutManager(act, LinearLayoutManager.VERTICAL, false) {
            @Override
            public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child, @NonNull android.graphics.Rect rect, boolean immediate, boolean focusedChildVisible) {
                int parentTop = parent.getPaddingTop();
                int parentBottom = parent.getHeight() - parent.getPaddingBottom();
                int childTop = child.getTop();
                int childBottom = child.getBottom();
                int margin = Math.max(dp(d, 22), (parentBottom - parentTop) / 5);
                int dy = 0;
                if (childTop < parentTop + margin) {
                    dy = childTop - (parentTop + margin);
                } else if (childBottom > parentBottom - margin) {
                    dy = childBottom - (parentBottom - margin);
                }
                if (dy != 0) {
                    if (immediate) parent.scrollBy(0, dy);
                    else parent.smoothScrollBy(0, dy);
                    return true;
                }
                return false;
            }

            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                View itemRoot = findContainingItemView(focused);
                int pos = itemRoot != null ? getPosition(itemRoot) : RecyclerView.NO_POSITION;
                int cnt = getItemCount();
                if (pos == RecyclerView.NO_POSITION || cnt <= 0) {
                    return super.onInterceptFocusSearch(focused, direction);
                }
                if (direction == View.FOCUS_RIGHT) {
                    return focused; // Trava borda direita
                }
                if (direction == View.FOCUS_LEFT) {
                    if (activeLeagueRowRef[0] != null) return activeLeagueRowRef[0];
                    if (firstLeagueRowRef[0] != null) return firstLeagueRowRef[0];
                    return focused;
                }
                if (direction == View.FOCUS_DOWN) {
                    if (pos >= cnt - 1) return focused; // Trava ultimo jogo
                    final int nextPos = pos + 1;
                    View nextItem = findViewByPosition(nextPos);
                    if (nextItem != null) {
                        View btn = nextItem.findViewWithTag("channel_btn");
                        if (btn != null) return btn;
                    }
                    scrollToPosition(nextPos);
                    rvMatches.post(() -> {
                        if (destroyed[0] || !dlg.isShowing()) return;
                        RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(nextPos);
                        if (vh instanceof MatchRowAdapter.VH) {
                            ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                        }
                    });
                    return focused;
                }
                if (direction == View.FOCUS_UP) {
                    if (pos == 0) {
                        return dayViews[selectedDayIdx[0]];
                    }
                    final int prevPos = pos - 1;
                    View prevItem = findViewByPosition(prevPos);
                    if (prevItem != null) {
                        View btn = prevItem.findViewWithTag("channel_btn");
                        if (btn != null) return btn;
                    }
                    scrollToPosition(prevPos);
                    rvMatches.post(() -> {
                        if (destroyed[0] || !dlg.isShowing()) return;
                        RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(prevPos);
                        if (vh instanceof MatchRowAdapter.VH) {
                            ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                        }
                    });
                    return focused;
                }
                return super.onInterceptFocusSearch(focused, direction);
            }
        };
        rvLm.setInitialPrefetchItemCount(8);
        rvMatches.setLayoutManager(rvLm);
        rvMatches.setFocusable(true);
        rvMatches.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        disableDefaultHighlight(rvMatches);
        rvMatches.setItemAnimator(null); // Zero flicker/ghosting em TVs 1 GB RAM
        rvMatches.setHasFixedSize(true);
        rvMatches.setItemViewCacheSize(20);
        rvMatches.getRecycledViewPool().setMaxRecycledViews(0, 20);
        rvMatches.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvMatches.setVerticalScrollBarEnabled(false);
        rvMatches.setClipChildren(true);
        rvMatches.setClipToPadding(true);
        rvMatches.setVerticalFadingEdgeEnabled(false);
        rvMatches.setPadding(dp(d, 2), dp(d, 2), dp(d, 2), dp(d, 24));
        listFrame.addView(rvMatches, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Estado vazio / carregando / offline
        final LinearLayout stateBox = new LinearLayout(act);
        stateBox.setOrientation(LinearLayout.VERTICAL);
        stateBox.setGravity(Gravity.CENTER);
        stateBox.setPadding(dp(d, 32), dp(d, 40), dp(d, 32), dp(d, 40));
        stateBox.setVisibility(View.GONE);

        final ProgressBar stateProgress = new ProgressBar(act);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(d, 30), dp(d, 30));
        spLp.bottomMargin = dp(d, 14);
        stateBox.addView(stateProgress, spLp);

        final TextView stateTitle = new TextView(act);
        stateTitle.setTextColor(C_WHITE);
        stateTitle.setTextSize(16f);
        stateTitle.setTypeface(TF_BOLD);
        stateTitle.setGravity(Gravity.CENTER);
        stateBox.addView(stateTitle);

        final TextView stateSub = new TextView(act);
        stateSub.setTextColor(C_TEXT_SUB);
        stateSub.setTextSize(13f);
        stateSub.setGravity(Gravity.CENTER);
        stateSub.setPadding(0, dp(d, 6), 0, dp(d, 18));
        stateBox.addView(stateSub);

        final LinearLayout stateActions = new LinearLayout(act);
        stateActions.setOrientation(LinearLayout.HORIZONTAL);
        stateActions.setGravity(Gravity.CENTER);
        stateBox.addView(stateActions);

        listFrame.addView(stateBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        body.addView(rightPanel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.76f));

        // ===== ADAPTER 60FPS DOS JOGOS =====
        final MatchRowAdapter adapter = new MatchRowAdapter(act, d, m -> openChannelsForMatch(act, dlg, m, liveIndexHolder));
        adapter.setHasStableIds(true);
        rvMatches.setAdapter(adapter);

        // ===== FUNCOES DE RENDERIZACAO =====
        final Runnable[] renderAllRef = {null};
        final Runnable[] refreshDataRef = {null};

        final int dpStrokeUniform = dp(d, 2);
        final Runnable updateDayStripVisuals = () -> {
            int sel = selectedDayIdx[0];
            boolean searching = !searchQuery[0].isEmpty();
            for (int i = 0; i < 7; i++) {
                boolean isSel = (!searching && i == sel);
                boolean isFoc = dayViews[i].hasFocus();
                dayViews[i].setBackground(isFoc ? dayBgsFocus[i] : (isSel ? dayBgsSel[i] : dayBgsIdle[i]));
                dayUnderlines[i].setVisibility(isSel ? View.VISIBLE : View.INVISIBLE);
                dayTopTexts[i].setTextColor(isSel || isFoc ? C_WHITE : C_TEXT_SUB);
                dayNumTexts[i].setTextColor(isSel || isFoc ? C_WHITE : 0xFFB5C0D0);
            }
        };

        final int[] dayIds = new int[7];
        for (int i = 0; i < 7; i++) dayIds[i] = View.generateViewId();
        btnSearch.setNextFocusLeftId(dayIds[6]);
        btnSearch.setNextFocusDownId(dayIds[0]);

        // Monta os 7 botoes de data (selecao SOMENTE ao clicar OK!)
        for (int i = 0; i < 7; i++) {
            final int dayIdx = i;
            final TvSportsGuideHelper.DaySlot slot = daySlots.get(i);

            LinearLayout dayCard = new LinearLayout(act);
            dayCard.setId(dayIds[i]);
            dayCard.setOrientation(LinearLayout.VERTICAL);
            dayCard.setGravity(Gravity.CENTER_HORIZONTAL);
            dayCard.setFocusable(true);
            dayCard.setClickable(true);
            disableDefaultHighlight(dayCard);
            dayCard.setNextFocusUpId(searchBtnId);
            dayCard.setNextFocusLeftId(i == 0 ? dayIds[0] : dayIds[i - 1]);
            dayCard.setNextFocusRightId(i == 6 ? searchBtnId : dayIds[i + 1]);

            GradientDrawable dIdle = makeRoundBg(C_DAY_IDLE, dp(d, 10), dpStrokeUniform, C_DAY_STROKE);
            GradientDrawable dSel = makeRoundBg(C_DAY_SEL, dp(d, 10), dpStrokeUniform, C_DAY_STROKE);
            GradientDrawable dFocus = makeRoundBg(C_BTN_FOCUS, dp(d, 10), dpStrokeUniform, C_WHITE);
            dayCard.setBackground(i == 0 ? dSel : dIdle);

            LinearLayout innerDay = new LinearLayout(act);
            innerDay.setOrientation(LinearLayout.VERTICAL);
            innerDay.setGravity(Gravity.CENTER);
            innerDay.setPadding(dp(d, 14), dp(d, 7), dp(d, 14), dp(d, 4));

            TextView tvWd = new TextView(act);
            tvWd.setText(slot.weekdayShort);
            tvWd.setTextColor(i == 0 ? C_WHITE : C_TEXT_SUB);
            tvWd.setTextSize(11f);
            tvWd.setTypeface(TF_MED);
            tvWd.setGravity(Gravity.CENTER);
            innerDay.addView(tvWd);

            TextView tvNum = new TextView(act);
            tvNum.setText(slot.dayNumber);
            tvNum.setTextColor(i == 0 ? C_WHITE : 0xFFB5C0D0);
            tvNum.setTextSize(18f);
            tvNum.setTypeface(TF_BOLD);
            tvNum.setGravity(Gravity.CENTER);
            tvNum.setIncludeFontPadding(false);
            innerDay.addView(tvNum);

            dayCard.addView(innerDay, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            View underline = new View(act);
            underline.setBackground(makeRoundBg(C_WHITE, dp(d, 2), 0, Color.TRANSPARENT));
            underline.setVisibility(i == 0 ? View.VISIBLE : View.INVISIBLE);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(d, 28), dp(d, 2));
            ulp.gravity = Gravity.CENTER_HORIZONTAL;
            ulp.bottomMargin = dp(d, 4);
            dayCard.addView(underline, ulp);

            dayViews[i] = dayCard;
            dayUnderlines[i] = underline;
            dayTopTexts[i] = tvWd;
            dayNumTexts[i] = tvNum;
            dayBgsIdle[i] = dIdle;
            dayBgsSel[i] = dSel;
            dayBgsFocus[i] = dFocus;

            dayCard.setOnFocusChangeListener((v, has) -> {
                boolean isSel = (searchQuery[0].isEmpty() && dayIdx == selectedDayIdx[0]);
                v.setBackground(has ? dayBgsFocus[dayIdx] : (isSel ? dayBgsSel[dayIdx] : dayBgsIdle[dayIdx]));
                dayTopTexts[dayIdx].setTextColor(isSel || has ? C_WHITE : C_TEXT_SUB);
                dayNumTexts[dayIdx].setTextColor(isSel || has ? C_WHITE : 0xFFB5C0D0);
            });

            dayCard.setOnClickListener(v -> {
                if (!searchQuery[0].isEmpty()) {
                    searchQuery[0] = "";
                    tvSearchLabel.setText("Buscar jogos");
                }
                selectedDayIdx[0] = dayIdx;
                selectedLeagueKey[0] = "__ALL__";
                btnSearch.setNextFocusDownId(dayIds[dayIdx]);
                leagueScroll.scrollTo(0, 0);
                updateDayStripVisuals.run();
                if (renderAllRef[0] != null) renderAllRef[0].run();
            });

            dayCard.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (dayIdx >= 2 && rvMatches.getVisibility() == View.VISIBLE && adapter.getItemCount() > 0) {
                        int firstVis = Math.max(0, rvLm.findFirstVisibleItemPosition());
                        RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(firstVis);
                        if (vh instanceof MatchRowAdapter.VH) {
                            ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                            return true;
                        }
                    }
                    if (activeLeagueRowRef[0] != null) {
                        activeLeagueRowRef[0].requestFocus();
                        return true;
                    }
                }
                return false;
            });

            LinearLayout.LayoutParams dcLp = new LinearLayout.LayoutParams(dp(d, 74), ViewGroup.LayoutParams.WRAP_CONTENT);
            dcLp.rightMargin = dp(d, 10);
            daysRow.addView(dayCard, dcLp);
        }

        // Cache do pool ja filtrado/deduplicado para o dia/busca atual (evita reprocessar em dobro)
        final List<TvSportsGuideHelper.Match>[] currentDayPoolHolder = new List[]{new ArrayList<>()};
        final AtomicInteger renderGen = new AtomicInteger(0);

        final Runnable renderMatchesOnly = () -> {
            if (destroyed[0]) return;
            final TvSportsGuideHelper.DaySlot activeSlot = daySlots.get(selectedDayIdx[0]);
            final String qRaw = searchQuery[0];
            final boolean searching = !qRaw.trim().isEmpty();
            final String leagueFilter = selectedLeagueKey[0];
            final List<TvSportsGuideHelper.Match> dayPool = currentDayPoolHolder[0];

            // Aplica filtro de campeonato sobre o pool ja deduplicado e pre-ordenado
            List<TvSportsGuideHelper.Match> visible = new ArrayList<>(dayPool.size());
            int liveCount = 0;
            for (TvSportsGuideHelper.Match m : dayPool) {
                if (TvSportsGuideHelper.isEnded(m)) continue;
                if ("__ALL__".equals(leagueFilter) || leagueFilter.equals(normalizeLeagueKey(m.league))) {
                    visible.add(m);
                    if (TvSportsGuideHelper.isLive(m)) liveCount++;
                }
            }

            // Atualiza cabecalho de status
            if (searching) {
                tvStatusDay.setText("BUSCA: \"" + searchQuery[0].toUpperCase(Locale.ROOT) + "\"");
            } else {
                tvStatusDay.setText(activeSlot.headerLabel);
            }
            tvStatusCount.setText("  ·  " + visible.size() + (visible.size() == 1 ? " JOGO" : " JOGOS"));
            if (liveCount > 0) {
                tvStatusLive.setText("  ·  ● " + liveCount + " AO VIVO");
                tvStatusLive.setVisibility(View.VISIBLE);
            } else {
                tvStatusLive.setVisibility(View.GONE);
            }

            // Estados especiais (loading / vazio / offline)
            boolean waitingToday = (selectedDayIdx[0] == 0 && !todayLoaded[0]);
            boolean waitingWeek = ((selectedDayIdx[0] > 0 || searching) && !weekLoaded[0]);

            if (visible.isEmpty() && (waitingToday || waitingWeek)) {
                rvMatches.setVisibility(View.GONE);
                stateBox.setVisibility(View.VISIBLE);
                stateProgress.setVisibility(View.VISIBLE);
                stateTitle.setText(searching ? "Buscando nos próximos 7 dias..." : ("Carregando jogos de " + activeSlot.weekdayShort + " " + activeSlot.dayNumber + "..."));
                stateSub.setText("Sincronizando grade esportiva em tempo real");
                stateActions.removeAllViews();
                return;
            }

            if (visible.isEmpty()) {
                rvMatches.setVisibility(View.GONE);
                stateBox.setVisibility(View.VISIBLE);
                stateProgress.setVisibility(View.GONE);
                stateActions.removeAllViews();

                if (searching) {
                    stateTitle.setText("Nenhum jogo encontrado para \"" + searchQuery[0] + "\"");
                    stateSub.setText("Tente outro time, campeonato ou emissora nos próximos 7 dias.");
                    TextView btnClr = makeActionPill(act, d, "Limpar busca");
                    btnClr.setOnClickListener(v -> {
                        searchQuery[0] = "";
                        tvSearchLabel.setText("Buscar jogos");
                        selectedLeagueKey[0] = "__ALL__";
                        updateDayStripVisuals.run();
                        if (renderAllRef[0] != null) renderAllRef[0].run();
                        dayViews[selectedDayIdx[0]].requestFocus();
                    });
                    stateActions.addView(btnClr);
                } else {
                    boolean offlineEmpty = (todayDataHolder[0] == null || todayDataHolder[0].matches.isEmpty())
                            && (weekDataHolder[0] == null || weekDataHolder[0].isEmpty());
                    stateTitle.setText(offlineEmpty
                            ? "Não foi possível carregar a agenda agora"
                            : ("Sem jogos programados para " + activeSlot.weekdayShort + " " + activeSlot.dayNumber));
                    stateSub.setText(offlineEmpty
                            ? "Verifique a conexão da TV ou abra diretamente os canais ao vivo."
                            : "Navegue pelos outros dias da semana ou abra os canais esportivos.");

                    if (offlineEmpty) {
                        TextView btnRetry = makeActionPill(act, d, "Tentar novamente");
                        btnRetry.setOnClickListener(v -> {
                            if (refreshDataRef[0] != null) refreshDataRef[0].run();
                        });
                        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rlp.rightMargin = dp(d, 10);
                        stateActions.addView(btnRetry, rlp);
                    }

                    TextView btnLive = makeActionPill(act, d, "Abrir Canais Ao Vivo");
                    btnLive.setOnClickListener(v -> {
                        try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
                        Intent i = new Intent(act, MainActivity.class);
                        i.putExtra("category_type", 0);
                        act.startActivity(i);
                    });
                    stateActions.addView(btnLive);
                }
                return;
            }

            stateBox.setVisibility(View.GONE);
            rvMatches.setVisibility(View.VISIBLE);
            adapter.submit(visible, searching);
            rvMatches.scrollToPosition(0);
        };

        renderAllRef[0] = () -> {
            if (destroyed[0]) return;
            final int myGen = renderGen.incrementAndGet();
            final TvSportsGuideHelper.DaySlot activeSlot = daySlots.get(selectedDayIdx[0]);
            final String qNorm = normalizeText(searchQuery[0]);
            final boolean searching = !qNorm.isEmpty();
            final TvSportsGuideHelper.GuideData snapToday = todayDataHolder[0];
            final List<TvSportsGuideHelper.Match> snapWeek = weekDataHolder[0];

            AppExecutors.io(() -> {
                if (destroyed[0] || renderGen.get() != myGen) return;

                final List<TvSportsGuideHelper.Match> dayPool = collectMatchesForView(
                        snapToday, snapWeek, activeSlot.dateKey, todayKey, searching, qNorm);

                // Ordena UMA unica vez em background: Futebol primeiro -> ao vivo -> principais ligas -> gigantes -> horario
                Collections.sort(dayPool, (a, b) -> {
                    boolean nfa = isNonFootballSport(a.sport, a.league);
                    boolean nfb = isNonFootballSport(b.sport, b.league);
                    if (nfa != nfb) return nfa ? 1 : -1;
                    boolean la = TvSportsGuideHelper.isLive(a);
                    boolean lb = TvSportsGuideHelper.isLive(b);
                    if (la != lb) return la ? -1 : 1;
                    int ra = leaguePriorityRank(a.sport, a.league);
                    int rb = leaguePriorityRank(b.sport, b.league);
                    if (ra != rb) return Integer.compare(ra, rb);
                    int ca = bigClubBoost(a.home, a.away);
                    int cb = bigClubBoost(b.home, b.away);
                    if (ca != cb) return Integer.compare(ca, cb);
                    String da = a.dateKey != null ? a.dateKey : "99999999";
                    String db = b.dateKey != null ? b.dateKey : "99999999";
                    int dc = da.compareTo(db);
                    if (dc != 0) return dc;
                    String ta = a.timeBrt != null ? a.timeBrt : "99:99";
                    String tb = b.timeBrt != null ? b.timeBrt : "99:99";
                    return ta.compareTo(tb);
                });

                // Monta coluna esquerda CAMPEONATOS em background
                Map<String, Integer> counts = new LinkedHashMap<>();
                Map<String, Integer> liveCounts = new LinkedHashMap<>();
                Map<String, String> labels = new LinkedHashMap<>();
                Map<String, String> logos = new LinkedHashMap<>();

                for (TvSportsGuideHelper.Match m : dayPool) {
                    if (TvSportsGuideHelper.isEnded(m)) continue;
                    String rawLg = (m.league != null && !m.league.trim().isEmpty()) ? m.league.trim() : "Esportes";
                    String lgName = canonicalLeagueLabel(rawLg);
                    String k = normalizeLeagueKey(lgName);
                    Integer prev = counts.get(k);
                    counts.put(k, prev == null ? 1 : prev + 1);
                    if (TvSportsGuideHelper.isLive(m)) {
                        Integer lp = liveCounts.get(k);
                        liveCounts.put(k, lp == null ? 1 : lp + 1);
                    }
                    if (!labels.containsKey(k)) labels.put(k, lgName);
                    if ((!logos.containsKey(k) || logos.get(k).isEmpty()) && m.leagueLogo != null && m.leagueLogo.startsWith("http")) {
                        logos.put(k, m.leagueLogo);
                    }
                }

                final List<LeagueBucket> buckets = new ArrayList<>();
                int totalLive = 0;
                for (Integer lv : liveCounts.values()) totalLive += lv;
                buckets.add(new LeagueBucket("__ALL__", "Todos", "", dayPool.size(), totalLive));

                List<LeagueBucket> leagueOnly = new ArrayList<>();
                for (String k : counts.keySet()) {
                    int lv = liveCounts.containsKey(k) ? liveCounts.get(k) : 0;
                    leagueOnly.add(new LeagueBucket(k, labels.get(k), logos.containsKey(k) ? logos.get(k) : "", counts.get(k), lv));
                }
                Collections.sort(leagueOnly, (a, b) -> {
                    int ra = leaguePriorityRank("", a.label);
                    int rb = leaguePriorityRank("", b.label);
                    if (ra != rb) return Integer.compare(ra, rb);
                    if (a.liveCount != b.liveCount) return Integer.compare(b.liveCount, a.liveCount);
                    if (a.count != b.count) return Integer.compare(b.count, a.count);
                    return a.label.compareToIgnoreCase(b.label);
                });
                buckets.addAll(leagueOnly);

                if (destroyed[0] || renderGen.get() != myGen) return;
                h.post(() -> {
                    if (destroyed[0] || renderGen.get() != myGen) return;
                    currentDayPoolHolder[0] = dayPool;

                    // Valida se a liga selecionada ainda existe neste dia
                    boolean keyStillExists = "__ALL__".equals(selectedLeagueKey[0]);
                    if (!keyStillExists) {
                        for (LeagueBucket lb : buckets) {
                            if (lb.key.equals(selectedLeagueKey[0])) {
                                keyStillExists = true;
                                break;
                            }
                        }
                    }
                    if (!keyStillExists) selectedLeagueKey[0] = "__ALL__";

                    leagueListCol.removeAllViews();
                    activeLeagueRowRef[0] = null;
                    firstLeagueRowRef[0] = null;
                    final List<LinearLayout> leagueRows = new ArrayList<>(buckets.size());
                    final List<GradientDrawable> leagueBgsIdle = new ArrayList<>(buckets.size());
                    final List<GradientDrawable> leagueBgsSel = new ArrayList<>(buckets.size());
                    final List<GradientDrawable> leagueBgsFocus = new ArrayList<>(buckets.size());
                    final List<String> leagueKeys = new ArrayList<>(buckets.size());
                    final List<TextView> leagueNameTvs = new ArrayList<>(buckets.size());
                    final List<TextView> leagueCntTvs = new ArrayList<>(buckets.size());

                    final Runnable updateLeagueVisuals = () -> {
                        for (int i = 0; i < leagueRows.size(); i++) {
                            boolean isSel = leagueKeys.get(i).equals(selectedLeagueKey[0]);
                            boolean isFoc = leagueRows.get(i).hasFocus();
                            leagueRows.get(i).setBackground(isFoc ? leagueBgsFocus.get(i) : (isSel ? leagueBgsSel.get(i) : leagueBgsIdle.get(i)));
                            leagueNameTvs.get(i).setTextColor(isSel || isFoc ? C_WHITE : 0xFFD0D9E6);
                            leagueNameTvs.get(i).setTypeface(isSel ? TF_BOLD : TF_MED);
                            leagueCntTvs.get(i).setTextColor(isSel || isFoc ? C_WHITE : C_TEXT_MUTED);
                        }
                    };

            for (int i = 0; i < buckets.size(); i++) {
                final LeagueBucket lb = buckets.get(i);
                final LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(d, 10), dp(d, 10), dp(d, 12), dp(d, 10));
                row.setFocusable(true);
                row.setClickable(true);
                disableDefaultHighlight(row);

                boolean isSel = lb.key.equals(selectedLeagueKey[0]);
                final GradientDrawable rbgIdle = makeRoundBg(Color.TRANSPARENT, dp(d, 10), dpStrokeUniform, Color.TRANSPARENT);
                final GradientDrawable rbgSel = makeRoundBg(C_LEAGUE_SEL, dp(d, 10), dpStrokeUniform, Color.TRANSPARENT);
                final GradientDrawable rbgFocus = makeRoundBg(C_LEAGUE_FOCUS, dp(d, 10), dpStrokeUniform, C_WHITE);
                row.setBackground(isSel ? rbgSel : rbgIdle);

                if ("__ALL__".equals(lb.key)) {
                    ImageView ivAll = new ImageView(act);
                    ivAll.setImageResource(R.drawable.ic_tv_sports_ball);
                    ivAll.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    LinearLayout.LayoutParams ialp = new LinearLayout.LayoutParams(dp(d, 20), dp(d, 20));
                    ialp.rightMargin = dp(d, 11);
                    row.addView(ivAll, ialp);
                } else {
                    View icon = makeCrestBadge(act, d, lb.logo, lb.label, 24);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(d, 24), dp(d, 24));
                    ilp.rightMargin = dp(d, 10);
                    row.addView(icon, ilp);
                }

                TextView tvName = new TextView(act);
                tvName.setText(lb.label);
                tvName.setTextColor(isSel ? C_WHITE : 0xFFD0D9E6);
                tvName.setTextSize(13.5f);
                tvName.setTypeface(isSel ? TF_BOLD : TF_MED);
                tvName.setMaxLines(1);
                tvName.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(tvName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tvCnt = new TextView(act);
                tvCnt.setText(String.valueOf(lb.count));
                tvCnt.setTextColor(isSel ? C_WHITE : C_TEXT_MUTED);
                tvCnt.setTextSize(12.5f);
                tvCnt.setTypeface(TF_BOLD);
                row.addView(tvCnt);

                leagueRows.add(row);
                leagueBgsIdle.add(rbgIdle);
                leagueBgsSel.add(rbgSel);
                leagueBgsFocus.add(rbgFocus);
                leagueKeys.add(lb.key);
                leagueNameTvs.add(tvName);
                leagueCntTvs.add(tvCnt);

                final int rowId = View.generateViewId();
                row.setId(rowId);
                row.setNextFocusLeftId(rowId);
                if (i == 0) {
                    firstLeagueRowRef[0] = row;
                    row.setNextFocusUpId(dayIds[selectedDayIdx[0]]);
                    for (int di = 0; di < 7; di++) dayViews[di].setNextFocusDownId(rowId);
                }
                if (isSel) activeLeagueRowRef[0] = row;

                final int rowIdx = i;
                row.setOnFocusChangeListener((v, has) -> {
                    boolean selNow = leagueKeys.get(rowIdx).equals(selectedLeagueKey[0]);
                    v.setBackground(has ? rbgFocus : (selNow ? rbgSel : rbgIdle));
                    tvName.setTextColor(selNow || has ? C_WHITE : 0xFFD0D9E6);
                    tvCnt.setTextColor(selNow || has ? C_WHITE : C_TEXT_MUTED);
                });

                row.setOnKeyListener((v, keyCode, event) -> {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                            if (rvMatches.getVisibility() == View.VISIBLE && adapter.getItemCount() > 0) {
                                int targetPos = Math.max(0, rvLm.findFirstCompletelyVisibleItemPosition());
                                if (targetPos >= adapter.getItemCount()) targetPos = Math.max(0, rvLm.findFirstVisibleItemPosition());
                                RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(targetPos);
                                if (vh == null) vh = rvMatches.findViewHolderForAdapterPosition(0);
                                if (vh instanceof MatchRowAdapter.VH) {
                                    ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                                    return true;
                                }
                            }
                        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && v == leagueRows.get(leagueRows.size() - 1)) {
                            return true; // Trava ultimo campeonato
                        }
                    }
                    return false;
                });

                row.setOnClickListener(v -> {
                    selectedLeagueKey[0] = lb.key;
                    activeLeagueRowRef[0] = row;
                    updateLeagueVisuals.run();
                    renderMatchesOnly.run();
                    rvMatches.post(() -> {
                        if (destroyed[0] || !dlg.isShowing()) return;
                        RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(0);
                        if (vh instanceof MatchRowAdapter.VH) {
                            ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                        }
                    });
                });

                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(d, 4);
                leagueListCol.addView(row, rlp);
            }

            renderMatchesOnly.run();
                });
            });
        };

        // Busca nativa por controle remoto
        btnSearch.setOnClickListener(v -> showSearchModal(act, d, searchQuery[0], newQuery -> {
            searchQuery[0] = newQuery != null ? newQuery.trim() : "";
            tvSearchLabel.setText(searchQuery[0].isEmpty() ? "Buscar jogos" : searchQuery[0]);
            tvSearchLabel.setTextColor(searchQuery[0].isEmpty() ? C_TEXT_SUB : C_WHITE);
            selectedLeagueKey[0] = "__ALL__";
            updateDayStripVisuals.run();
            if (renderAllRef[0] != null) renderAllRef[0].run();
        }));

        // BACK limpa busca ativa antes de sair da Central
        dlg.setOnKeyListener((dialogInterface, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                if (!searchQuery[0].isEmpty()) {
                    searchQuery[0] = "";
                    tvSearchLabel.setText("Buscar jogos");
                    tvSearchLabel.setTextColor(C_TEXT_SUB);
                    selectedLeagueKey[0] = "__ALL__";
                    updateDayStripVisuals.run();
                    if (renderAllRef[0] != null) renderAllRef[0].run();
                    dayViews[selectedDayIdx[0]].requestFocus();
                    return true;
                }
            }
            return false;
        });

        // Carregamento de dados (Hoje + 7 dias em paralelo)
        refreshDataRef[0] = () -> {
            todayLoaded[0] = false;
            weekLoaded[0] = false;
            if (renderAllRef[0] != null) renderAllRef[0].run();
            TvSportsGuideHelper.fetchAsync(appCtx, true, data -> {
                if (destroyed[0]) return;
                todayDataHolder[0] = data;
                todayLoaded[0] = true;
                if (renderAllRef[0] != null) renderAllRef[0].run();
            });
            TvSportsGuideHelper.fetchUpcoming7DaysAsync(appCtx, true, week -> {
                if (destroyed[0]) return;
                weekDataHolder[0] = week;
                weekLoaded[0] = true;
                if (renderAllRef[0] != null) renderAllRef[0].run();
            });
        };

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(C_BG_OLED));
            dlg.getWindow().setFormat(PixelFormat.OPAQUE);
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        if (act.isFinishing() || act.isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) { return; }

        // Render inicial imediato (cache em RAM ou estado de carregamento)
        renderAllRef[0].run();
        dayViews[0].requestFocus();

        // Busca rede em background
        if (!todayLoaded[0]) {
            TvSportsGuideHelper.fetchAsync(appCtx, false, data -> {
                if (destroyed[0]) return;
                todayDataHolder[0] = data;
                todayLoaded[0] = true;
                if (renderAllRef[0] != null) renderAllRef[0].run();
                // Move foco suavemente para o 1o canal de jogo se o usuario ainda nao saiu de Hoje
                if (selectedDayIdx[0] == 0 && searchQuery[0].isEmpty()) {
                    rvMatches.post(() -> {
                        if (!destroyed[0] && dayViews[0].hasFocus()) {
                            RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(0);
                            if (vh instanceof MatchRowAdapter.VH) {
                                ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                            }
                        }
                    });
                }
            });
        } else {
            rvMatches.post(() -> {
                if (!destroyed[0]) {
                    RecyclerView.ViewHolder vh = rvMatches.findViewHolderForAdapterPosition(0);
                    if (vh instanceof MatchRowAdapter.VH) {
                        ((MatchRowAdapter.VH) vh).btnChannel.requestFocus();
                    }
                }
            });
        }

        if (!weekLoaded[0]) {
            TvSportsGuideHelper.fetchUpcoming7DaysAsync(appCtx, false, week -> {
                if (destroyed[0]) return;
                weekDataHolder[0] = week;
                weekLoaded[0] = true;
                if (selectedDayIdx[0] > 0 || !searchQuery[0].isEmpty()) {
                    if (renderAllRef[0] != null) renderAllRef[0].run();
                }
            });
        }
    }

    private static List<TvSportsGuideHelper.Match> collectMatchesForView(
            TvSportsGuideHelper.GuideData todayData,
            List<TvSportsGuideHelper.Match> weekData,
            String selectedDateKey,
            String todayKey,
            boolean searching,
            String queryNorm) {

        List<TvSportsGuideHelper.Match> result = new ArrayList<>();
        List<String> resultDateKeys = new ArrayList<>();

        if (todayData != null) {
            for (TvSportsGuideHelper.Match m : todayData.matches) {
                if (m == null || TvSportsGuideHelper.isEnded(m)) continue;
                String dk = (m.dateKey != null && !m.dateKey.isEmpty()) ? m.dateKey : todayKey;
                if (!searching && !selectedDateKey.equals(dk)) continue;
                if (searching && !matchesQuery(m, queryNorm)) continue;
                addOrMergeMatch(result, resultDateKeys, m, dk);
            }
            for (TvSportsGuideHelper.League lg : todayData.leagues) {
                if (lg == null || lg.upcoming == null) continue;
                for (TvSportsGuideHelper.Match m : lg.upcoming) {
                    if (m == null || TvSportsGuideHelper.isEnded(m)) continue;
                    String dk = (m.dateKey != null && !m.dateKey.isEmpty()) ? m.dateKey : todayKey;
                    if (!searching && !selectedDateKey.equals(dk)) continue;
                    if (searching && !matchesQuery(m, queryNorm)) continue;
                    addOrMergeMatch(result, resultDateKeys, m, dk);
                }
            }
        }

        if (weekData != null) {
            for (TvSportsGuideHelper.Match m : weekData) {
                if (m == null || TvSportsGuideHelper.isEnded(m)) continue;
                String dk = (m.dateKey != null && !m.dateKey.isEmpty()) ? m.dateKey : "";
                if (!searching && !selectedDateKey.equals(dk)) continue;
                if (searching && !matchesQuery(m, queryNorm)) continue;
                addOrMergeMatch(result, resultDateKeys, m, dk);
            }
        }

        return result;
    }

    private static void addOrMergeMatch(
            List<TvSportsGuideHelper.Match> list,
            List<String> dateKeys,
            TvSportsGuideHelper.Match cand,
            String candDk) {
        for (int i = 0; i < list.size(); i++) {
            if (!candDk.equals(dateKeys.get(i))) continue;
            TvSportsGuideHelper.Match ex = list.get(i);
            if (isSameMatch(ex, cand)) {
                // Enriquece o registro mantido com canais/escudos faltantes sem duplicar linha
                if ((ex.channels == null || ex.channels.isEmpty()) && cand.channels != null && !cand.channels.isEmpty()) {
                    if (ex.channels == null) ex.channels = new ArrayList<>();
                    ex.channels.addAll(cand.channels);
                    ex.invalidateChannelsCache();
                }
                if ((ex.homeLogo == null || !ex.homeLogo.startsWith("http")) && cand.homeLogo != null && cand.homeLogo.startsWith("http")) {
                    ex.homeLogo = cand.homeLogo;
                }
                if ((ex.awayLogo == null || !ex.awayLogo.startsWith("http")) && cand.awayLogo != null && cand.awayLogo.startsWith("http")) {
                    ex.awayLogo = cand.awayLogo;
                }
                if ((ex.leagueLogo == null || !ex.leagueLogo.startsWith("http")) && cand.leagueLogo != null && cand.leagueLogo.startsWith("http")) {
                    ex.leagueLogo = cand.leagueLogo;
                }
                return;
            }
        }
        list.add(cand.copy());
        dateKeys.add(candDk);
    }

    private static boolean isSameMatch(TvSportsGuideHelper.Match a, TvSportsGuideHelper.Match b) {
        if (a == null || b == null) return false;
        String ah = normalizeTeamCore(a.home);
        String aa = normalizeTeamCore(a.away);
        String bh = normalizeTeamCore(b.home);
        String ba = normalizeTeamCore(b.away);
        return teamsLikelySame(ah, bh) && teamsLikelySame(aa, ba);
    }

    private static String normalizeTeamCore(String s) {
        String n = normalizeText(s);
        n = RE_TEAM_NOISE.matcher(n).replaceAll(" ");
        return RE_SPACES.matcher(n).replaceAll(" ").trim();
    }

    private static boolean teamsLikelySame(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        String ca = RE_NON_ALNUM.matcher(a).replaceAll("");
        String cb = RE_NON_ALNUM.matcher(b).replaceAll("");
        if (ca.equals(cb)) return true;
        if (ca.length() >= 4 && cb.length() >= 4 && (ca.contains(cb) || cb.contains(ca))) return true;
        String[] ta = a.split("\\s+");
        String[] tb = b.split("\\s+");
        for (String wa : ta) {
            if (wa.length() < 5) continue;
            for (String wb : tb) {
                if (wb.length() < 5) continue;
                if (wa.equals(wb) || wa.contains(wb) || wb.contains(wa)) return true;
            }
        }
        return false;
    }

    private static String matchDedupKey(TvSportsGuideHelper.Match m, String dateKey) {
        return dateKey + "|" + normalizeText(m.home) + "|" + normalizeText(m.away);
    }

    private static boolean matchesQuery(TvSportsGuideHelper.Match m, String qNorm) {
        if (qNorm == null || qNorm.isEmpty()) return true;
        if (normalizeText(m.home).contains(qNorm)) return true;
        if (normalizeText(m.away).contains(qNorm)) return true;
        if (normalizeText(m.league).contains(qNorm)) return true;
        if (normalizeText(m.leagueFull).contains(qNorm)) return true;
        if (m.channels != null) {
            for (String ch : m.channels) {
                if (normalizeText(ch).contains(qNorm)) return true;
            }
        }
        return false;
    }

    private interface MatchPick {
        void onPick(TvSportsGuideHelper.Match m);
    }

    private interface SearchCallback {
        void onSubmit(String query);
    }

    /**
     * Adapter 60fps para as linhas de jogo:
     * - Card externo matte OLED NAO focavel
     * - Coluna esquerda: SOMENTE pilula vermelha ● AO VIVO (sem minutagem) ou horario HH:MM
     * - Centro: Escudo Mandante + Confronto/Placar + Escudo Visitante + Liga abaixo
     * - Direita: Botao de canal focavel com contorno branco 1.5dp EXCLUSIVO nele + chevron >
     */
    private static final class MatchRowAdapter extends RecyclerView.Adapter<MatchRowAdapter.VH> {
        private final Activity act;
        private final float d;
        private final MatchPick onPick;
        private final List<TvSportsGuideHelper.Match> items = new ArrayList<>();
        private boolean showDateInSubtitle = false;

        MatchRowAdapter(Activity act, float d, MatchPick onPick) {
            this.act = act;
            this.d = d;
            this.onPick = onPick;
        }

        void submit(List<TvSportsGuideHelper.Match> list, boolean showDate) {
            items.clear();
            if (list != null) items.addAll(list);
            showDateInSubtitle = showDate;
            notifyDataSetChanged();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final LinearLayout card;
            final TextView tvLivePill;
            final TextView tvTime;
            final FrameLayout homeCrestBox;
            final ImageView ivHomeCrest;
            final TextView tvHomeMono;
            final TextView tvMatchTitle;
            final FrameLayout awayCrestBox;
            final ImageView ivAwayCrest;
            final TextView tvAwayMono;
            final TextView tvLeagueSub;
            final LinearLayout btnChannel;
            final TextView tvChannelLabel;
            final ImageView ivChevron;
            final GradientDrawable btnBgIdle;
            final GradientDrawable btnBgFocus;
            TvSportsGuideHelper.Match boundMatch;

            VH(LinearLayout root,
               TextView tvLivePill, TextView tvTime,
               FrameLayout homeCrestBox, ImageView ivHomeCrest, TextView tvHomeMono,
               TextView tvMatchTitle,
               FrameLayout awayCrestBox, ImageView ivAwayCrest, TextView tvAwayMono,
               TextView tvLeagueSub,
               LinearLayout btnChannel, TextView tvChannelLabel, ImageView ivChevron,
               GradientDrawable btnBgIdle, GradientDrawable btnBgFocus) {
                super(root);
                this.card = root;
                this.tvLivePill = tvLivePill;
                this.tvTime = tvTime;
                this.homeCrestBox = homeCrestBox;
                this.ivHomeCrest = ivHomeCrest;
                this.tvHomeMono = tvHomeMono;
                this.tvMatchTitle = tvMatchTitle;
                this.awayCrestBox = awayCrestBox;
                this.ivAwayCrest = ivAwayCrest;
                this.tvAwayMono = tvAwayMono;
                this.tvLeagueSub = tvLeagueSub;
                this.btnChannel = btnChannel;
                this.tvChannelLabel = tvChannelLabel;
                this.ivChevron = ivChevron;
                this.btnBgIdle = btnBgIdle;
                this.btnBgFocus = btnBgFocus;
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setFocusable(false);
            card.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            card.setPadding(dp(d, 16), dp(d, 11), dp(d, 14), dp(d, 11));
            card.setBackground(makeRoundBg(C_CARD_BG, dp(d, 12), dp(d, 1), C_CARD_STROKE));
            RecyclerView.LayoutParams clp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(d, 9);
            card.setLayoutParams(clp);

            // Coluna esquerda fixa (92dp): SOMENTE pilula AO VIVO ou horario HH:MM
            FrameLayout statusBox = new FrameLayout(act);
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(dp(d, 92), ViewGroup.LayoutParams.WRAP_CONTENT);
            sblp.rightMargin = dp(d, 10);

            TextView tvLive = new TextView(act);
            tvLive.setText("● AO VIVO");
            tvLive.setTextColor(C_LIVE_TEXT);
            tvLive.setTextSize(10f);
            tvLive.setTypeface(TF_BOLD);
            tvLive.setGravity(Gravity.CENTER);
            tvLive.setPadding(dp(d, 8), dp(d, 4), dp(d, 8), dp(d, 4));
            tvLive.setBackground(makeRoundBg(C_LIVE_BG, dp(d, 12), dp(d, 1), C_LIVE_STROKE));
            statusBox.addView(tvLive, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.START));

            TextView tvTime = new TextView(act);
            tvTime.setTextColor(C_WHITE);
            tvTime.setTextSize(16f);
            tvTime.setTypeface(TF_BOLD);
            if (Build.VERSION.SDK_INT >= 21) tvTime.setFontFeatureSettings("tnum");
            statusBox.addView(tvTime, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.START));

            card.addView(statusBox, sblp);

            // Coluna central: Confronto + Escudos + Liga
            LinearLayout midCol = new LinearLayout(act);
            midCol.setOrientation(LinearLayout.VERTICAL);

            LinearLayout matchupRow = new LinearLayout(act);
            matchupRow.setOrientation(LinearLayout.HORIZONTAL);
            matchupRow.setGravity(Gravity.CENTER_VERTICAL);

            FrameLayout homeBox = new FrameLayout(act);
            homeBox.setBackground(null);
            ImageView ivHome = new ImageView(act);
            ivHome.setScaleType(ImageView.ScaleType.FIT_CENTER);
            homeBox.addView(ivHome, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TextView tvHomeMono = new TextView(act);
            tvHomeMono.setTextColor(0xFFD0D9E6);
            tvHomeMono.setTextSize(10f);
            tvHomeMono.setTypeface(TF_BOLD);
            tvHomeMono.setGravity(Gravity.CENTER);
            tvHomeMono.setBackground(makeRoundBg(C_CREST_BG, dp(d, 6), dp(d, 1), 0x1EFFFFFF));
            homeBox.addView(tvHomeMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(d, 34), dp(d, 34));
            hlp.rightMargin = dp(d, 10);
            matchupRow.addView(homeBox, hlp);

            TextView tvTitle = new TextView(act);
            tvTitle.setTextColor(C_TEXT_PRIMARY);
            tvTitle.setTextSize(15.5f);
            tvTitle.setTypeface(TF_BOLD);
            tvTitle.setMaxLines(1);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            if (Build.VERSION.SDK_INT >= 21) tvTitle.setFontFeatureSettings("tnum");
            matchupRow.addView(tvTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout awayBox = new FrameLayout(act);
            awayBox.setBackground(null);
            ImageView ivAway = new ImageView(act);
            ivAway.setScaleType(ImageView.ScaleType.FIT_CENTER);
            awayBox.addView(ivAway, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TextView tvAwayMono = new TextView(act);
            tvAwayMono.setTextColor(0xFFD0D9E6);
            tvAwayMono.setTextSize(10f);
            tvAwayMono.setTypeface(TF_BOLD);
            tvAwayMono.setGravity(Gravity.CENTER);
            tvAwayMono.setBackground(makeRoundBg(C_CREST_BG, dp(d, 6), dp(d, 1), 0x1EFFFFFF));
            awayBox.addView(tvAwayMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(d, 34), dp(d, 34));
            alp.leftMargin = dp(d, 10);
            matchupRow.addView(awayBox, alp);

            midCol.addView(matchupRow);

            TextView tvSub = new TextView(act);
            tvSub.setTextColor(C_TEXT_SUB);
            tvSub.setTextSize(11.5f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            tvSub.setPadding(dp(d, 44), dp(d, 2), 0, 0);
            midCol.addView(tvSub);

            LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            midLp.rightMargin = dp(d, 12);
            card.addView(midCol, midLp);

            // Direita: Botao de canal (UNICO elemento focavel da linha!) + chevron >
            LinearLayout rightWrap = new LinearLayout(act);
            rightWrap.setOrientation(LinearLayout.HORIZONTAL);
            rightWrap.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout btnChannel = new LinearLayout(act);
            btnChannel.setTag("channel_btn");
            btnChannel.setOrientation(LinearLayout.HORIZONTAL);
            btnChannel.setGravity(Gravity.CENTER);
            btnChannel.setFocusable(true);
            btnChannel.setClickable(true);
            btnChannel.setMinimumWidth(dp(d, 108));
            btnChannel.setPadding(dp(d, 14), dp(d, 7), dp(d, 14), dp(d, 7));
            disableDefaultHighlight(btnChannel);

            GradientDrawable btnBgIdle = makeRoundBg(C_BTN_IDLE, dp(d, 8), dp(d, 2), C_BTN_STROKE);
            GradientDrawable btnBgFocus = makeRoundBg(C_BTN_FOCUS, dp(d, 8), dp(d, 2), C_WHITE);
            btnChannel.setBackground(btnBgIdle);

            TextView tvCh = new TextView(act);
            tvCh.setTextColor(0xFFE4ECF7);
            tvCh.setTextSize(12.5f);
            tvCh.setTypeface(TF_BOLD);
            tvCh.setMaxLines(1);
            tvCh.setMaxWidth(dp(d, 175));
            tvCh.setEllipsize(TextUtils.TruncateAt.END);
            btnChannel.addView(tvCh);

            rightWrap.addView(btnChannel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 36)));

            ImageView ivChev = new ImageView(act);
            ivChev.setImageResource(R.drawable.ic_tv_chevron_right);
            ivChev.setAlpha(0.55f);
            LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(dp(d, 16), dp(d, 16));
            chevLp.leftMargin = dp(d, 10);
            rightWrap.addView(ivChev, chevLp);

            card.addView(rightWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            VH vh = new VH(card, tvLive, tvTime, homeBox, ivHome, tvHomeMono, tvTitle,
                    awayBox, ivAway, tvAwayMono, tvSub, btnChannel, tvCh, ivChev, btnBgIdle, btnBgFocus);

            btnChannel.setOnFocusChangeListener((v, has) -> {
                btnChannel.setBackground(has ? btnBgFocus : btnBgIdle);
                tvCh.setTextColor(has ? C_WHITE : 0xFFE4ECF7);
                ivChev.setAlpha(has ? 1f : 0.55f);
            });
            btnChannel.setOnClickListener(v -> {
                if (onPick != null && vh.boundMatch != null) onPick.onPick(vh.boundMatch);
            });

            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            final TvSportsGuideHelper.Match m = items.get(position);
            boolean isLive = TvSportsGuideHelper.isLive(m);

            if (isLive) {
                h.tvLivePill.setVisibility(View.VISIBLE);
                h.tvTime.setVisibility(View.GONE);
            } else {
                h.tvLivePill.setVisibility(View.GONE);
                h.tvTime.setVisibility(View.VISIBLE);
                h.tvTime.setText(m.timeBrt != null && !m.timeBrt.isEmpty() ? m.timeBrt : "--:--");
            }

            // Placar somente quando ao vivo; agendado usa "x"
            if (TvSportsGuideHelper.shouldShowScore(m)) {
                h.tvMatchTitle.setText(m.home + "  " + m.homeScore + " - " + m.awayScore + "  " + m.away);
            } else {
                h.tvMatchTitle.setText(m.home + " x " + m.away);
            }

            String sub = canonicalLeagueLabel(m.league != null ? m.league : "Esportes");
            if (showDateInSubtitle && m.dateBrt != null && !m.dateBrt.isEmpty()) {
                sub = sub + "  ·  " + m.dateBrt;
            }
            h.tvLeagueSub.setText(sub);

            bindCrest(act, m.homeLogo, m.home, h.ivHomeCrest, h.tvHomeMono);
            bindCrest(act, m.awayLogo, m.away, h.ivAwayCrest, h.tvAwayMono);

            h.tvChannelLabel.setText(m.channelsText());
            h.btnChannel.setBackground(h.btnChannel.hasFocus() ? h.btnBgFocus : h.btnBgIdle);
            h.ivChevron.setAlpha(h.btnChannel.hasFocus() ? 1f : 0.55f);
            h.boundMatch = m;
        }

        @Override
        public long getItemId(int position) {
            if (position < 0 || position >= items.size()) return RecyclerView.NO_ID;
            TvSportsGuideHelper.Match m = items.get(position);
            String k = (m.dateKey != null ? m.dateKey : "") + "|" + (m.home != null ? m.home : "") + "|" + (m.away != null ? m.away : "");
            long h64 = 0xcbf29ce484222325L;
            for (int i = 0; i < k.length(); i++) {
                h64 ^= k.charAt(i);
                h64 *= 0x100000001b3L;
            }
            return h64;
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static void bindCrest(Activity act, String url, String name, ImageView iv, TextView mono) {
        if (url != null && url.startsWith("http")) {
            iv.setVisibility(View.VISIBLE);
            mono.setVisibility(View.GONE);
            if (!url.equals(iv.getTag())) {
                iv.setImageDrawable(null);
                iv.setTag(url);
                ImageLoader.get(act).load(url, iv);
            }
        } else {
            iv.setTag(null);
            iv.setImageDrawable(null);
            iv.setVisibility(View.GONE);
            mono.setVisibility(View.VISIBLE);
            mono.setText(makeMonogram(name));
        }
    }

    private static void showSearchModal(final Activity act, final float d, final String initialQuery, final SearchCallback cb) {
        final Dialog dlg = new Dialog(act);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(d, 26), dp(d, 22), dp(d, 26), dp(d, 22));
        box.setBackground(makeRoundBg(C_MODAL_BG, dp(d, 16), dp(d, 1), C_BTN_STROKE));

        TextView ttl = new TextView(act);
        ttl.setText("Buscar jogos nos próximos 7 dias");
        ttl.setTextColor(C_WHITE);
        ttl.setTextSize(17f);
        ttl.setTypeface(TF_BOLD);
        box.addView(ttl);

        TextView sub = new TextView(act);
        sub.setText("Digite o nome de um time, campeonato ou canal (ex.: Flamengo, Premier, ESPN)");
        sub.setTextColor(C_TEXT_SUB);
        sub.setTextSize(12f);
        sub.setPadding(0, dp(d, 4), 0, dp(d, 14));
        box.addView(sub);

        final EditText et = new EditText(act);
        et.setText(initialQuery != null ? initialQuery : "");
        et.setHint("Buscar time, liga ou canal...");
        et.setHintTextColor(C_TEXT_MUTED);
        et.setTextColor(C_WHITE);
        et.setTextSize(15f);
        et.setSingleLine(true);
        et.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        et.setPadding(dp(d, 14), dp(d, 11), dp(d, 14), dp(d, 11));
        et.setBackground(makeRoundBg(C_SEARCH_BG, dp(d, 10), dpF(d, 1.5f), C_WHITE));
        et.setSelection(et.getText().length());
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.bottomMargin = dp(d, 16);
        box.addView(et, etLp);

        LinearLayout btns = new LinearLayout(act);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);

        TextView btnClear = makeActionPill(act, d, "Limpar");
        btnClear.setOnClickListener(v -> {
            try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
            if (cb != null) cb.onSubmit("");
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = dp(d, 10);
        btns.addView(btnClear, clp);

        TextView btnOk = makeActionPill(act, d, "Buscar");
        btnOk.setOnClickListener(v -> {
            try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
            if (cb != null) cb.onSubmit(et.getText().toString());
        });
        btns.addView(btnOk);
        box.addView(btns);

        et.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
                if (cb != null) cb.onSubmit(et.getText().toString());
                return true;
            }
            return false;
        });



        dlg.setContentView(box);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dlg.getWindow().setLayout(dp(d, 520), ViewGroup.LayoutParams.WRAP_CONTENT);
            dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        if (act.isFinishing() || act.isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) { return; }
        et.requestFocus();
    }

    /**
     * Busca canais esportivos no indice em RAM (< 5ms), priorizando SEMPRE m.channels
     * antes do fallback por nome dos times.
     */
    private static void openChannelsForMatch(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m, final List<IndexedLiveChannel>[] liveIndexHolder) {
        if (openingChannels) return;
        openingChannels = true;
        final Context appCtx = act.getApplicationContext();
        AppExecutors.io(() -> {
            try {
                List<IndexedLiveChannel> liveIdx = liveIndexHolder != null ? liveIndexHolder[0] : null;
                if (liveIdx == null) {
                    liveIdx = buildLiveIndex(appCtx);
                    if (liveIndexHolder != null && parentDlg.isShowing()) {
                        liveIndexHolder[0] = liveIdx;
                    }
                }

                List<CatalogDb.Item> found = new ArrayList<>();
                Set<String> seen = new LinkedHashSet<>();

                List<String> queries = new ArrayList<>();
                if (m.channels != null && !m.channels.isEmpty()) {
                    queries.addAll(m.channels);
                }
                List<String> fallbackTeamQueries = new ArrayList<>();
                if (m.home != null && m.home.length() >= 4) fallbackTeamQueries.add(m.home);
                if (m.away != null && m.away.length() >= 4) fallbackTeamQueries.add(m.away);
                if (queries.isEmpty()) {
                    queries.addAll(fallbackTeamQueries);
                    fallbackTeamQueries.clear();
                }

                Set<String> seenNames = new LinkedHashSet<>();
                for (String q : queries) {
                    if (q == null || q.trim().isEmpty()) continue;
                    String qNorm = normalizeText(q);
                    if (qNorm.length() < 3) continue;
                    String qComp = RE_NON_ALNUM.matcher(qNorm).replaceAll("");
                    LinkedHashSet<String> terms = new LinkedHashSet<>();
                    terms.add(qNorm);
                    if (qComp.length() >= 3) terms.add(qComp);
                    if (qNorm.contains("caze")) { terms.add("cazetv"); terms.add("caze tv"); terms.add("caze"); terms.add("casimiro"); }
                    else if (qNorm.contains("sportv") || qNorm.equals("stv")) { terms.add("sportv"); terms.add("sport tv"); terms.add("stv"); }
                    else if (qNorm.contains("premiere") || qNorm.equals("pfc")) { terms.add("premiere"); terms.add("pfc"); terms.add("premiere clubes"); }
                    else if (qNorm.contains("disney") || qNorm.contains("star+")) { terms.add("disney+"); terms.add("disney plus"); terms.add("disney"); terms.add("star+"); }
                    else if (qNorm.contains("paramount")) { terms.add("paramount+"); terms.add("paramount plus"); terms.add("paramount"); }
                    else if (qNorm.contains("prime") || qNorm.contains("amazon")) { terms.add("prime video"); terms.add("amazon prime"); terms.add("amazon"); terms.add("prime"); }
                    else if (qNorm.contains("ge tv") || qNorm.contains("getv") || qNorm.contains("globo esporte")) { terms.add("ge tv"); terms.add("getv"); terms.add("globoplay"); terms.add("globo"); }
                    else if (qNorm.contains("globo")) { terms.add("globo"); terms.add("tv globo"); terms.add("globo sp"); terms.add("globo rj"); }
                    else if (qNorm.contains("goat")) { terms.add("canal goat"); terms.add("goat"); }
                    else if (qNorm.contains("bandsports") || qNorm.contains("band sports")) { terms.add("bandsports"); terms.add("band sports"); }
                    else if (qNorm.equals("band")) { terms.add("band"); terms.add("bandeirantes"); }
                    else if (qNorm.contains("sbt")) { terms.add("sbt"); terms.add("sbt sports"); }
                    else if (qNorm.contains("redetv") || qNorm.contains("rede tv")) { terms.add("redetv"); terms.add("rede tv"); }
                    else if (qNorm.contains("record")) { terms.add("record"); terms.add("record tv"); }
                    else if (qNorm.contains("sportynet") || qNorm.contains("nosso futebol")) { terms.add("sportynet"); terms.add("nosso futebol"); }
                    else if (qNorm.contains("xsports") || qNorm.contains("x sports")) { terms.add("xsports"); terms.add("x sports"); }
                    else if (qNorm.contains("apple tv") || qNorm.equals("mls")) { terms.add("apple tv"); terms.add("mls"); }
                    else if (qNorm.contains("espn brasil")) { terms.add("espn"); terms.add("espn brasil"); }
                    else if (qNorm.contains("espn extra")) { terms.add("espn extra"); terms.add("espn 6"); }
                    else if (qNorm.contains("espn 4") || qNorm.equals("espn4")) { terms.add("espn 4"); terms.add("espn4"); terms.add("fox sports"); }
                    else if (qNorm.contains("espn 5") || qNorm.equals("espn5")) { terms.add("espn 5"); terms.add("espn5"); terms.add("fox sports 2"); }
                    else if (qNorm.equals("tnt") || qNorm.equals("max") || qNorm.equals("space")) { terms.add("tnt"); terms.add("tnt sports"); terms.add("max"); terms.add("hbo max"); terms.add("space"); }
                    else if (qNorm.contains("combate") || qNorm.contains("ufc")) { terms.add("combate"); terms.add("ufc"); }
                    else if (qNorm.contains("nba")) { terms.add("nba"); terms.add("nba league pass"); }
                    else if (qNorm.contains("dazn")) { terms.add("dazn"); }
                    else if (qNorm.contains("nsports") || qNorm.contains("n sports")) { terms.add("nsports"); }
                    else if (qNorm.contains("desimpedidos")) { terms.add("desimpedidos"); }
                    else if (qNorm.contains("tv brasil")) { terms.add("tv brasil"); }

                    int perNetwork = 0;
                    boolean qHasNum = RE_HAS_DIGIT.matcher(qNorm).matches();
                    for (String term : terms) {
                        if (term == null || term.length() < 3) continue;
                        String termComp = RE_NON_ALNUM.matcher(term).replaceAll("");
                        for (IndexedLiveChannel ch : liveIdx) {
                            if (!ch.lowName.contains(term) && (termComp.length() < 3 || !ch.compName.contains(termComp))) continue;
                            if (qHasNum && !ch.lowName.contains(qNorm) && !ch.compName.contains(qComp)) {
                                if (!(qNorm.contains("espn 4") && ch.lowName.contains("fox sports"))) continue;
                            }
                            if (!seenNames.add(ch.baseKey) || !seen.add(ch.item.url)) continue;
                            found.add(ch.item);
                            perNetwork++;
                            if (perNetwork >= 6 || found.size() >= 18) break;
                        }
                        if (perNetwork >= 6 || found.size() >= 18) break;
                    }
                    if (found.size() >= 18) break;
                }

                // Fallback 1: busca por nome dos times (inclusive em CANAIS | JOGOS DO DIA)
                if (found.isEmpty() && !fallbackTeamQueries.isEmpty()) {
                    for (String fq : fallbackTeamQueries) {
                        String fqNorm = normalizeText(fq);
                        if (fqNorm.length() < 4) continue;
                        for (IndexedLiveChannel ch : liveIdx) {
                            if (!ch.lowName.contains(fqNorm)) continue;
                            if (seen.add(ch.item.url)) found.add(ch.item);
                            if (found.size() >= 12) break;
                        }
                        if (found.size() >= 12) break;
                    }
                }

                // Fallback 2: canais esportivos principais do catalogo (mantem o usuario no seletor moderno!)
                if (found.isEmpty()) {
                    String[] sportSeeds = {"jogos do dia", "sportv", "premiere", "espn", "disney", "cazetv", "dazn", "tnt", "bandsports", "combate"};
                    for (String seed : sportSeeds) {
                        for (IndexedLiveChannel ch : liveIdx) {
                            if (!ch.lowName.contains(seed) && !ch.grpLow.contains(seed)) continue;
                            if (!seenNames.add(ch.baseKey) || !seen.add(ch.item.url)) continue;
                            found.add(ch.item);
                            if (found.size() >= 16) break;
                        }
                        if (found.size() >= 16) break;
                    }
                }

                final List<ChannelOption> options = new ArrayList<>(found.size());
                for (CatalogDb.Item ch : found) {
                    String nowProg = TvEpgHelper.getNow(ch.name);
                    String cleanName = cleanChannelTitle(ch.name);
                    String qual = extractQualityBadge(ch.name);
                    String sub = (nowProg != null && !nowProg.isEmpty())
                            ? ("Agora: " + nowProg)
                            : ((ch.grp != null && !ch.grp.trim().isEmpty()) ? ch.grp.trim() : "Transmissão ao vivo");
                    options.add(new ChannelOption(ch, cleanName, qual, sub));
                }
                Collections.sort(options, (a, b) -> Integer.compare(qualitySortRank(a.qualityBadge), qualitySortRank(b.qualityBadge)));

                act.runOnUiThread(() -> {
                    openingChannels = false;
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (parentDlg != null && !parentDlg.isShowing()) return;
                    if (options.isEmpty()) {
                        if (parentDlg != null && parentDlg.isShowing()) {
                            try { parentDlg.dismiss(); } catch (Throwable ignored) {}
                        }
                        Toast.makeText(act, "Abrindo canais Ao Vivo...", Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(act, MainActivity.class);
                        i.putExtra("category_type", 0);
                        act.startActivity(i);
                        return;
                    }
                    showChannelPickerModal(act, parentDlg, m, options);
                });
            } catch (Throwable ignored) {
                act.runOnUiThread(() -> openingChannels = false);
            }
        });
    }

    private static void showChannelPickerModal(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m, final List<ChannelOption> options) {
        final float d = act.getResources().getDisplayMetrics().density;
        final int dp1 = dp(d, 1);
        final int dpFocus = dpF(d, 1.5f);
        final Dialog pick = new Dialog(act);
        pick.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(d, 26), dp(d, 22), dp(d, 26), dp(d, 22));
        box.setBackground(makeRoundBg(C_MODAL_BG, dp(d, 18), dp1, C_BTN_STROKE));

        TextView ey = new TextView(act);
        String lgLabel = (m.leagueFull != null && !m.leagueFull.isEmpty()) ? m.leagueFull : m.league;
        boolean isLive = TvSportsGuideHelper.isLive(m);
        String schedHint = isLive
                ? "AO VIVO AGORA"
                : ("PREVISTO: " + (m.dateBrt != null && !m.dateBrt.isEmpty() ? m.dateBrt + " " : "") + (m.timeBrt != null ? m.timeBrt : ""));
        ey.setText((lgLabel + "  ·  " + schedHint).toUpperCase(Locale.ROOT));
        ey.setTextColor(isLive ? C_LIVE_TEXT : C_TEXT_SUB);
        ey.setTextSize(10f);
        ey.setLetterSpacing(0.12f);
        ey.setTypeface(TF_BOLD);
        box.addView(ey);

        LinearLayout matchHdr = new LinearLayout(act);
        matchHdr.setOrientation(LinearLayout.HORIZONTAL);
        matchHdr.setGravity(Gravity.CENTER_VERTICAL);
        matchHdr.setPadding(0, dp(d, 8), 0, dp(d, 14));

        View hc = makeCrestBadge(act, d, m.homeLogo, m.home, 28);
        LinearLayout.LayoutParams hclp = new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28));
        hclp.rightMargin = dp(d, 8);
        matchHdr.addView(hc, hclp);

        TextView ttl = new TextView(act);
        ttl.setText(m.home + "  x  " + m.away);
        ttl.setTextColor(C_WHITE);
        ttl.setTextSize(17f);
        ttl.setTypeface(TF_BOLD);
        ttl.setMaxLines(1);
        ttl.setEllipsize(TextUtils.TruncateAt.END);
        matchHdr.addView(ttl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View ac = makeCrestBadge(act, d, m.awayLogo, m.away, 28);
        LinearLayout.LayoutParams aclp = new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28));
        aclp.leftMargin = dp(d, 8);
        matchHdr.addView(ac, aclp);
        box.addView(matchHdr);

        View mDiv = new View(act);
        mDiv.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams mdlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp1);
        mdlp.bottomMargin = dp(d, 12);
        box.addView(mDiv, mdlp);

        ScrollView sv = new ScrollView(act);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout listCol = new LinearLayout(act);
        listCol.setOrientation(LinearLayout.VERTICAL);
        View firstBtn = null;

        for (int ci = 0; ci < options.size(); ci++) {
            final ChannelOption opt = options.get(ci);
            final CatalogDb.Item ch = opt.item;

            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(d, 12), dp(d, 10), dp(d, 14), dp(d, 10));
            row.setFocusable(true);
            row.setClickable(true);
            disableDefaultHighlight(row);

            final GradientDrawable rbgIdle = makeRoundBg(C_CARD_BG, dp(d, 11), dp(d, 2), C_CARD_STROKE);
            final GradientDrawable rbgFocus = makeRoundBg(C_BTN_FOCUS, dp(d, 11), dp(d, 2), C_WHITE);
            row.setBackground(rbgIdle);

            FrameLayout logoFrame = new FrameLayout(act);
            logoFrame.setBackground(makeRoundBg(C_CREST_BG, dp(d, 8), dp1, C_CARD_STROKE));
            if (ch.logo != null && ch.logo.startsWith("http")) {
                ImageView iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setPadding(dp(d, 4), dp(d, 4), dp(d, 4), dp(d, 4));
                ImageLoader.get(act).load(ch.logo, iv);
                logoFrame.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                TextView tvMono = new TextView(act);
                tvMono.setText("TV");
                tvMono.setTextColor(C_TEXT_SUB);
                tvMono.setTextSize(11f);
                tvMono.setTypeface(TF_BOLD);
                tvMono.setGravity(Gravity.CENTER);
                logoFrame.addView(tvMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            LinearLayout.LayoutParams lflp = new LinearLayout.LayoutParams(dp(d, 48), dp(d, 34));
            lflp.rightMargin = dp(d, 12);
            row.addView(logoFrame, lflp);

            LinearLayout infoCol = new LinearLayout(act);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView tvNm = new TextView(act);
            tvNm.setText(opt.cleanName);
            tvNm.setTextColor(C_WHITE);
            tvNm.setTextSize(14f);
            tvNm.setTypeface(TF_BOLD);
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(tvNm);

            TextView tvSub = new TextView(act);
            tvSub.setText(opt.subtitle);
            tvSub.setTextColor(C_TEXT_SUB);
            tvSub.setTextSize(11f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(tvSub);

            row.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (opt.qualityBadge != null && !opt.qualityBadge.isEmpty()) {
                TextView qBadge = new TextView(act);
                qBadge.setText(opt.qualityBadge);
                int qCol = "4K".equals(opt.qualityBadge) ? C_GOLD_TV
                        : ("FHD".equals(opt.qualityBadge) || "H265".equals(opt.qualityBadge)) ? C_SKY
                        : ("HD".equals(opt.qualityBadge) ? C_GREEN : C_TEXT_SUB);
                qBadge.setTextColor(qCol);
                qBadge.setTextSize(10f);
                qBadge.setTypeface(TF_BOLD);
                qBadge.setPadding(dp(d, 7), dp(d, 3), dp(d, 7), dp(d, 3));
                qBadge.setBackground(makeRoundBg(C_BTN_IDLE, dp(d, 6), dp1, C_CARD_STROKE));
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                qlp.leftMargin = dp(d, 10);
                qlp.rightMargin = dp(d, 10);
                row.addView(qBadge, qlp);
            }

            final ImageView ivPlay = new ImageView(act);
            ivPlay.setImageResource(R.drawable.ic_tv_chevron_right);
            ivPlay.setAlpha(0.55f);
            row.addView(ivPlay, new LinearLayout.LayoutParams(dp(d, 16), dp(d, 16)));

            row.setOnFocusChangeListener((v, has) -> {
                v.setBackground(has ? rbgFocus : rbgIdle);
                ivPlay.setAlpha(has ? 1f : 0.55f);
            });

            row.setOnClickListener(v -> {
                long nowMs = android.os.SystemClock.elapsedRealtime();
                if (nowMs - lastLaunchPlayerMs < 550L) return;
                lastLaunchPlayerMs = nowMs;
                try { if (pick.isShowing()) pick.dismiss(); } catch (Throwable ignored) {}
                Intent i = new Intent(act, PlayerActivity.class);
                i.putExtra("title", ch.name);
                i.putExtra("url", ch.url);
                i.putExtra("type", 0);
                i.putExtra("group", ch.grp != null ? ch.grp : "");
                i.putExtra("logo", ch.logo != null ? ch.logo : "");
                act.startActivity(i);
                try { act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out); } catch (Throwable ignored) {}
            });

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(d, 8);
            listCol.addView(row, rlp);
            if (firstBtn == null) firstBtn = row;
        }

        sv.addView(listCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, Math.min(340, options.size() * 64 + 12)));
        box.addView(sv, svlp);

        pick.setContentView(box);
        if (pick.getWindow() != null) {
            pick.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            pick.getWindow().setLayout(dp(d, 560), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        if (act.isFinishing() || act.isDestroyed()) return;
        try { pick.show(); } catch (Throwable ignored) { return; }
        if (firstBtn != null) firstBtn.requestFocus();
    }

    private static TextView makeActionPill(Activity act, float d, String label) {
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextColor(0xFFE4ECF7);
        tv.setTextSize(13f);
        tv.setTypeface(TF_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(d, 18), dp(d, 9), dp(d, 18), dp(d, 9));
        tv.setFocusable(true);
        tv.setClickable(true);
        disableDefaultHighlight(tv);
        final GradientDrawable idle = makeRoundBg(C_BTN_IDLE, dp(d, 10), dp(d, 1), C_BTN_STROKE);
        final GradientDrawable focus = makeRoundBg(C_BTN_FOCUS, dp(d, 10), dpF(d, 1.5f), C_WHITE);
        tv.setBackground(idle);
        tv.setOnFocusChangeListener((v, has) -> {
            tv.setBackground(has ? focus : idle);
            tv.setTextColor(has ? C_WHITE : 0xFFE4ECF7);
        });
        return tv;
    }

    private static View makeCrestBadge(Activity act, float d, String logoUrl, String fallbackName, int sizeDp) {
        FrameLayout box = new FrameLayout(act);
        if (logoUrl != null && logoUrl.startsWith("http")) {
            box.setBackground(null);
            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ImageLoader.get(act).load(logoUrl, iv);
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            box.setBackground(makeRoundBg(C_CREST_BG, dp(d, 6), dp(d, 1), 0x1EFFFFFF));
            TextView mono = new TextView(act);
            mono.setText(makeMonogram(fallbackName));
            mono.setTextColor(0xFFD0D9E6);
            mono.setTextSize(sizeDp >= 28 ? 10f : 8.5f);
            mono.setTypeface(TF_BOLD);
            mono.setGravity(Gravity.CENTER);
            box.addView(mono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return box;
    }

    private static GradientDrawable makeRoundBg(int color, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private static GradientDrawable makeCircleBg(int color, int strokePx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private static String makeMonogram(String name) {
        if (name == null) return "SP";
        String clean = name.trim();
        if (clean.isEmpty()) return "SP";
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(Locale.ROOT);
    }

    private static void disableDefaultHighlight(View v) {
        if (Build.VERSION.SDK_INT >= 26) {
            v.setDefaultFocusHighlightEnabled(false);
        }
    }

    private static String normalizeText(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        return RE_DIACRITICS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT).trim();
    }

    private static String canonicalLeagueLabel(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "Esportes";
        String n = normalizeText(raw);
        if (n.equals("alemao") || n.equals("alemao 2") || n.contains("bundesliga")) return "Bundesliga";
        if (n.equals("italiano") || n.equals("serie a tim") || n.equals("campeonato italiano")) return "Serie A";
        if (n.equals("espanhol") || n.equals("la liga") || n.equals("laliga") || n.equals("campeonato espanhol")) return "La Liga";
        if (n.equals("ingles") || n.equals("premier league") || n.equals("campeonato ingles")) return "Premier League";
        if (n.equals("frances") || n.equals("ligue 1") || n.equals("campeonato frances")) return "Ligue 1";
        if (n.equals("portugues") || n.equals("primeira liga") || n.equals("liga portugal") || n.equals("campeonato portugues")) return "Liga Portugal";
        if (n.equals("holandes") || n.equals("eredivisie")) return "Eredivisie";
        if (n.equals("saudita") || n.contains("saudi pro")) return "Saudita";
        return raw.trim();
    }

    private static String normalizeLeagueKey(String s) {
        String n = normalizeText(canonicalLeagueLabel(s));
        return RE_NON_ALNUM.matcher(n).replaceAll("");
    }

    private static String extractQualityBadge(String rawName) {
        if (rawName == null) return "";
        String up = rawName.toUpperCase(Locale.ROOT);
        if (up.contains("4K") || up.contains("UHD")) return "4K";
        if (up.contains("FHD") || up.contains("1080P") || up.contains("FULL HD")) return "FHD";
        if (up.contains("H265") || up.contains("HEVC")) return "H265";
        if (RE_HD_WORD.matcher(up).find() || up.contains("720P")) return "HD";
        if (RE_SD_WORD.matcher(up).find()) return "SD";
        return "";
    }

    private static String cleanChannelTitle(String rawName) {
        if (rawName == null) return "";
        String cleaned = RE_CLEAN_TAG.matcher(rawName).replaceAll(" ");
        cleaned = RE_SPACES.matcher(cleaned).replaceAll(" ").trim();
        while (cleaned.endsWith("-") || cleaned.endsWith("|") || cleaned.endsWith(":")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        return cleaned.isEmpty() ? rawName.trim() : cleaned;
    }

    private static int dp(float d, int v) {
        return Math.round(v * d);
    }

    private static int dpF(float d, float v) {
        return Math.max(1, Math.round(v * d));
    }

    private static boolean isNonFootballSport(String sport, String league) {
        String s = ((sport != null ? sport : "") + " " + (league != null ? league : "")).toLowerCase(Locale.ROOT);
        return s.contains("nba") || s.contains("basquet") || s.contains("basket") || s.contains("nbb")
                || s.contains("ufc") || s.contains("mma") || s.contains("luta") || s.contains("boxe")
                || s.contains("formula 1") || s.contains("f1") || s.contains("motogp") || s.contains("stock car")
                || s.contains("nfl") || s.contains("tenis") || s.contains("tênis") || s.contains("atp") || s.contains("wta")
                || s.contains("volei") || s.contains("vôlei") || s.contains("mlb") || s.contains("nhl");
    }

    private static int leaguePriorityRank(String sport, String league) {
        if (isNonFootballSport(sport, league)) {
            String s = ((sport != null ? sport : "") + " " + (league != null ? league : "")).toLowerCase(Locale.ROOT);
            if (s.contains("nba") || s.contains("basquet")) return 20;
            if (s.contains("ufc") || s.contains("mma") || s.contains("luta")) return 21;
            if (s.contains("formula 1") || s.contains("f1")) return 22;
            if (s.contains("nfl")) return 23;
            return 24;
        }
        String l = (league != null ? league : "").toLowerCase(Locale.ROOT);
        if (l.contains("champions") || l.contains("libertadores") || l.contains("copa do mundo")
                || l.contains("world cup") || l.contains("eurocopa") || l.contains("copa america")
                || l.contains("copa américa") || l.contains("eliminat")) return 0;
        if (l.contains("la liga") || l.contains("laliga") || l.contains("espanhol")
                || l.contains("premier league") || l.contains("ingles") || l.contains("inglês")
                || l.contains("brasileir") || l.contains("série a") || l.contains("serie a betano")
                || l.contains("copa do brasil")) {
            if (!l.contains("série b") && !l.contains("serie b") && !l.contains("série c") && !l.contains("serie c")) {
                return 1;
            }
        }
        if (l.contains("serie a") || l.contains("italiano") || l.contains("bundesliga") || l.contains("alem")
                || l.contains("ligue 1") || l.contains("franc") || l.contains("europa league")
                || l.contains("sul-americana") || l.contains("sul americana") || l.contains("sudamericana")
                || l.contains("conference")) return 2;
        if (l.contains("portugal") || l.contains("portugu") || l.contains("eredivisie") || l.contains("holand")
                || l.contains("copa do rei") || l.contains("copa del rey") || l.contains("fa cup")
                || l.contains("supercopa") || l.contains("série b") || l.contains("serie b")
                || l.contains("paulist") || l.contains("carioca") || l.contains("mineiro") || l.contains("gauch")
                || l.contains("saudi") || l.contains("mls")) return 3;
        return 4;
    }

    private static int qualitySortRank(String badge) {
        if ("FHD".equals(badge)) return 0;
        if ("4K".equals(badge)) return 1;
        if ("H265".equals(badge)) return 2;
        if ("HD".equals(badge)) return 3;
        if ("SD".equals(badge)) return 4;
        return 5;
    }

    private static int bigClubBoost(String home, String away) {
        String h = ((home != null ? home : "") + " " + (away != null ? away : "")).toLowerCase(Locale.ROOT);
        int hits = 0;
        for (String g : GIANT_CLUBS) {
            if (h.contains(g)) hits++;
        }
        if (hits >= 2) return 0; // clássico entre gigantes
        if (hits == 1) return 1; // jogo com 1 gigante
        return 2;
    }

}
