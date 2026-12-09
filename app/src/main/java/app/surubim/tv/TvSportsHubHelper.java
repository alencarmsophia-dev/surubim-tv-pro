package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Central de Jogos 60 FPS para TV (v4.0):
 * - Abertura instantanea com cache em RAM (sem trava artificial de 1.5s)
 * - Abas "Jogos de Hoje" e "Campeonatos" mantidas montadas (troca em 0ms sem recriar Views)
 * - Debounce de 120ms na troca de campeonato (navegacao D-Pad lisa sem frame drops)
 * - Zero alocacao de GradientDrawable/Color.parseColor/Pattern durante o foco D-Pad
 * - Busca de canais ultra-rapida com parada antecipada e trava anti-duplo-clique
 */
public class TvSportsHubHelper {

    private static final int C_BG_ROOT       = 0xFF07090E;
    private static final int C_BG_CARD       = 0xFF0D1322;
    private static final int C_BG_CARD_LIVE  = 0xFF0D1E19;
    private static final int C_BG_CARD_FOCUS = 0xFF18233B;
    private static final int C_BG_ITEM_LIVE  = 0xFF0E1E19;
    private static final int C_BG_ITEM_FOCUS = 0xFF1A2540;
    private static final int C_BG_BADGE      = 0xFF111726;
    private static final int C_BG_MODAL      = 0xFF0B101B;

    private static final int C_GOLD          = 0xFFD9A441;
    private static final int C_GOLD_LIGHT    = 0xFFE8BE68;
    private static final int C_GOLD_FOCUS    = 0xFFF3C767;
    private static final int C_GOLD_STROKE   = 0x44D9A441;
    private static final int C_GREEN         = 0xFF34D399;
    private static final int C_GREEN_STROKE  = 0x6634D399;
    private static final int C_GREEN_BADGE   = 0x8834D399;
    private static final int C_GREEN_ITEM    = 0x5534D399;

    private static final int C_STROKE_IDLE   = 0x22FFFFFF;
    private static final int C_DIVIDER       = 0x1AFFFFFF;
    private static final int C_TEXT_MUTED    = 0xFF8A94A6;
    private static final int C_TEXT_SUB      = 0xFF9BA5B8;
    private static final int C_TEXT_DIM      = 0xFF7D879C;
    private static final int C_TEXT_POST     = 0xFF94A3B8;
    private static final int C_TEXT_GO       = 0xFFE6ECF6;
    private static final int C_TEXT_DARK     = 0xFF120E08;

    private static final int C_PILL1_BG      = 0xFF131B2C;
    private static final int C_PILL1_FOCUS   = 0xFF1E2B46;
    private static final int C_PILL1_STROKE  = 0xFF2A354B;
    private static final int C_PILL1_TEXT    = 0xFFF1F5FA;
    private static final int C_PILL0_FOCUS   = 0xFF1A2336;
    private static final int C_PILL0_TEXT    = 0xFFB8C4D8;

    private static final Typeface TF_BOLD = Typeface.create("sans-serif-medium", Typeface.BOLD);
    private static final Typeface TF_MED  = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private static final Pattern RE_DIACRITICS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern RE_NON_ALNUM  = Pattern.compile("[^a-z0-9]");
    private static final Pattern RE_24H_PREFIX = Pattern.compile("^(24h|24\\s*h|24\\s*horas)\\b.*");
    private static final Pattern RE_QUAL_WORDS = Pattern.compile("\\b(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p|alt|backup|bkp)\\b");
    private static final Pattern RE_SPACES     = Pattern.compile("\\s+");
    private static final Pattern RE_HAS_DIGIT  = Pattern.compile(".*\\d.*");

    private static volatile boolean openingChannels = false;

    private static final class IndexedLiveChannel {
        final CatalogDb.Item item;
        final String lowName;
        final String compName;
        final String baseKey;

        IndexedLiveChannel(CatalogDb.Item item, String lowName, String compName, String baseKey) {
            this.item = item;
            this.lowName = lowName;
            this.compName = compName;
            this.baseKey = baseKey;
        }
    }

    private static List<IndexedLiveChannel> buildLiveIndex(android.content.Context appCtx) {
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
                    idx.add(new IndexedLiveChannel(it, lowName, compName, baseKey));
                }
            }
        } catch (Exception ignored) {}
        return idx;
    }

    public static void open(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (ProfileManager.isKidsMode(act)) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Handler h = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final List<IndexedLiveChannel>[] liveIndexHolder = new List[]{null};
        final android.content.Context appCtx = act.getApplicationContext();
        AppExecutors.io(() -> {
            if (dlg.isShowing()) {
                liveIndexHolder[0] = buildLiveIndex(appCtx);
            }
        });
        dlg.setOnDismissListener(d0 -> {
            h.removeCallbacksAndMessages(null);
            liveIndexHolder[0] = null;
        });

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(C_BG_ROOT);

        final TvSportsGuideHelper.GuideData freshCache = TvSportsGuideHelper.getFreshCacheOrNull();
        final boolean instantOpen = (freshCache != null);

        // ===== CONTEUDO PRINCIPAL WIDESCREEN =====
        final LinearLayout main = new LinearLayout(act);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(d, 34), dp(d, 22), dp(d, 34), dp(d, 20));
        main.setAlpha(instantOpen ? 1f : 0f);

        // Barra superior Cinema
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView btnBack = makeTvPill(act, d, "‹ Voltar", 0);
        btnBack.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 40));
        bblp.rightMargin = dp(d, 18);
        top.addView(btnBack, bblp);

        LinearLayout titleCol = new LinearLayout(act);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTtl = new TextView(act);
        tvTtl.setText("Central de Jogos");
        tvTtl.setTextColor(Color.WHITE);
        tvTtl.setTextSize(22f);
        tvTtl.setTypeface(TF_BOLD);
        titleCol.addView(tvTtl);

        final TextView tvSub = new TextView(act);
        tvSub.setText("Jogos de hoje, campeonatos e acesso rápido aos canais");
        tvSub.setTextColor(C_TEXT_MUTED);
        tvSub.setTextSize(12f);
        titleCol.addView(tvSub);
        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView liveBadge = new TextView(act);
        liveBadge.setText("AGENDA ESPORTIVA");
        liveBadge.setTextColor(C_GOLD_LIGHT);
        liveBadge.setTextSize(11f);
        liveBadge.setTypeface(Typeface.DEFAULT_BOLD);
        liveBadge.setPadding(dp(d, 12), dp(d, 6), dp(d, 12), dp(d, 6));
        final GradientDrawable lbBg = new GradientDrawable();
        lbBg.setColor(C_BG_BADGE);
        lbBg.setCornerRadius(dp(d, 16));
        lbBg.setStroke(dp(d, 1), C_GOLD_STROKE);
        liveBadge.setBackground(lbBg);
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblp.rightMargin = dp(d, 14);
        top.addView(liveBadge, lblp);

        final TextView tabToday = makeTvPill(act, d, "Jogos de Hoje", 2);
        final TextView tabLeagues = makeTvPill(act, d, "Campeonatos", 1);
        LinearLayout.LayoutParams t1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 40));
        t1lp.rightMargin = dp(d, 10);
        top.addView(tabToday, t1lp);
        top.addView(tabLeagues, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 40)));

        LinearLayout.LayoutParams toplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toplp.bottomMargin = dp(d, 16);
        main.addView(top, toplp);

        View div = new View(act);
        div.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 1));
        dlp.bottomMargin = dp(d, 16);
        main.addView(div, dlp);

        // Container do corpo (mantem as 2 abas montadas em cache de View — troca em 0ms!)
        final FrameLayout bodyWrap = new FrameLayout(act);
        main.addView(bodyWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(main, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== CORTINA DE ABERTURA (so exibida quando precisa buscar na rede) =====
        final FrameLayout curtain = new FrameLayout(act);
        curtain.setBackgroundColor(C_BG_ROOT);
        if (!instantOpen) {
            LinearLayout cBox = new LinearLayout(act);
            cBox.setOrientation(LinearLayout.VERTICAL);
            cBox.setGravity(Gravity.CENTER_HORIZONTAL);

            ImageView ivS = new ImageView(act);
            ivS.setImageResource(R.drawable.logo_mark);
            ivS.setScaleType(ImageView.ScaleType.FIT_CENTER);
            cBox.addView(ivS, new LinearLayout.LayoutParams(dp(d, 86), dp(d, 86)));

            ProgressBar pb = new ProgressBar(act);
            LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(d, 28), dp(d, 28));
            pblp.topMargin = dp(d, 18);
            cBox.addView(pb, pblp);

            curtain.addView(cBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            root.addView(curtain, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        final TvSportsGuideHelper.GuideData[] holder = {instantOpen ? freshCache : new TvSportsGuideHelper.GuideData()};
        final int[] curTab = {0};
        final View[] cachedTabs = {null, null};

        final Runnable switchTab = () -> {
            setPillTier(tabToday, d, curTab[0] == 0 ? 2 : 1);
            setPillTier(tabLeagues, d, curTab[0] == 1 ? 2 : 1);

            if (curTab[0] == 0) {
                if (cachedTabs[0] == null) {
                    cachedTabs[0] = buildTodayGrid(act, d, holder[0], m -> openChannelsForMatch(act, dlg, m, liveIndexHolder));
                    bodyWrap.addView(cachedTabs[0], new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                }
                cachedTabs[0].setVisibility(View.VISIBLE);
                if (cachedTabs[1] != null) cachedTabs[1].setVisibility(View.GONE);
            } else {
                if (cachedTabs[1] == null) {
                    cachedTabs[1] = buildLeaguesSplitView(act, d, h, holder[0].leagues, m -> openChannelsForMatch(act, dlg, m, liveIndexHolder));
                    bodyWrap.addView(cachedTabs[1], new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                }
                cachedTabs[1].setVisibility(View.VISIBLE);
                if (cachedTabs[0] != null) cachedTabs[0].setVisibility(View.GONE);
            }
        };

        tabToday.setOnClickListener(v -> {
            if (curTab[0] != 0) {
                curTab[0] = 0;
                switchTab.run();
            }
        });
        tabLeagues.setOnClickListener(v -> {
            if (curTab[0] != 1) {
                curTab[0] = 1;
                switchTab.run();
            }
        });

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        dlg.show();

        final boolean[] revealed = {false};

        Runnable revealNow = () -> {
            if (revealed[0] || !dlg.isShowing()) return;
            revealed[0] = true;
            int liveCnt = 0;
            for (TvSportsGuideHelper.Match m : holder[0].matches) if ("live".equals(m.status)) liveCnt++;
            if (liveCnt > 0) {
                liveBadge.setText("●  " + liveCnt + " AO VIVO");
                liveBadge.setTextColor(C_GREEN);
                lbBg.setStroke(dp(d, 1), C_GREEN_BADGE);
            } else {
                liveBadge.setText(holder[0].matches.size() > 0 ? (holder[0].matches.size() + " JOGOS HOJE") : "PRÓXIMAS RODADAS");
            }
            switchTab.run();
            if (instantOpen) {
                tabToday.requestFocus();
            } else {
                main.animate().alpha(1f).setDuration(180).start();
                curtain.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                    curtain.setVisibility(View.GONE);
                    tabToday.requestFocus();
                }).start();
            }
        };

        if (instantOpen) {
            revealNow.run();
            return;
        }

        h.postDelayed(revealNow, 5500L);

        TvSportsGuideHelper.fetchAsync(data -> {
            if (data != null) holder[0] = data;
            revealNow.run();
        });
    }

    private interface MatchPick { void onPick(TvSportsGuideHelper.Match m); }

    private static View buildTodayGrid(Activity act, float d, TvSportsGuideHelper.GuideData data, MatchPick onPick) {
        ScrollView sv = new ScrollView(act);
        sv.setFocusable(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(d, 2), dp(d, 2), dp(d, 2), dp(d, 16));

        List<TvSportsGuideHelper.Match> list = new ArrayList<>(data.matches);
        boolean fallbackWeek = false;
        if (list.isEmpty()) {
            fallbackWeek = true;
            for (TvSportsGuideHelper.League lg : data.leagues) {
                for (int i = 0; i < Math.min(3, lg.upcoming.size()); i++) list.add(lg.upcoming.get(i));
            }
        }

        if (list.isEmpty()) {
            TextView emp = new TextView(act);
            emp.setText("Nenhum jogo listado no momento. Verifique a aba Campeonatos ou abra Ao Vivo na tela inicial.");
            emp.setTextColor(C_TEXT_SUB);
            emp.setTextSize(15f);
            emp.setGravity(Gravity.CENTER);
            emp.setPadding(dp(d, 24), dp(d, 60), dp(d, 24), dp(d, 60));
            col.addView(emp);
        } else {
            TextView lbl = new TextView(act);
            lbl.setText(fallbackWeek ? "PRÓXIMOS JOGOS DA SEMANA  ·  PRESSIONE OK PARA ASSISTIR" : "JOGOS DE HOJE  ·  PRESSIONE OK PARA ABRIR OS CANAIS");
            lbl.setTextColor(C_GOLD);
            lbl.setTextSize(11f);
            lbl.setLetterSpacing(0.14f);
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setPadding(dp(d, 4), 0, 0, dp(d, 12));
            col.addView(lbl);

            // Grade widescreen de 2 colunas
            for (int i = 0; i < list.size(); i += 2) {
                LinearLayout row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(d, 12);

                View c1 = makeTvMatchCard(act, d, list.get(i), fallbackWeek, onPick);
                LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp1.rightMargin = dp(d, 7);
                row.addView(c1, lp1);

                if (i + 1 < list.size()) {
                    View c2 = makeTvMatchCard(act, d, list.get(i + 1), fallbackWeek, onPick);
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    lp2.leftMargin = dp(d, 7);
                    row.addView(c2, lp2);
                } else {
                    View sp = new View(act);
                    LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, 1, 1f);
                    lp2.leftMargin = dp(d, 7);
                    row.addView(sp, lp2);
                }
                col.addView(row, rlp);
            }
        }

        sv.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private static View buildLeaguesSplitView(Activity act, float d, final Handler h, List<TvSportsGuideHelper.League> leagues, MatchPick onPick) {
        LinearLayout split = new LinearLayout(act);
        split.setOrientation(LinearLayout.HORIZONTAL);

        // Painel Esquerdo (36%): Lista de Campeonatos
        ScrollView leftSv = new ScrollView(act);
        leftSv.setFocusable(false);
        leftSv.setVerticalScrollBarEnabled(false);
        leftSv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, dp(d, 2), dp(d, 12), dp(d, 14));
        leftSv.addView(leftCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Painel Direito (64%): Jogos do Campeonato selecionado
        final ScrollView rightSv = new ScrollView(act);
        rightSv.setFocusable(false);
        rightSv.setVerticalScrollBarEnabled(false);
        rightSv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(d, 12), dp(d, 2), dp(d, 2), dp(d, 14));
        rightSv.addView(rightCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        split.addView(leftSv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.36f));
        split.addView(rightSv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.64f));

        final int[] selIdx = {0};
        final int[] renderedIdx = {-1};
        final Runnable[] pendingRender = {null};

        final Runnable renderRightNow = () -> {
            if (leagues == null || leagues.isEmpty()) return;
            int idx = Math.min(selIdx[0], leagues.size() - 1);
            if (renderedIdx[0] == idx) return;
            renderedIdx[0] = idx;
            rightCol.removeAllViews();
            rightSv.scrollTo(0, 0);

            TvSportsGuideHelper.League lg = leagues.get(idx);

            TextView rTtl = new TextView(act);
            rTtl.setText(lg.name);
            rTtl.setTextColor(Color.WHITE);
            rTtl.setTextSize(19f);
            rTtl.setTypeface(TF_BOLD);
            rightCol.addView(rTtl);

            TextView rCh = new TextView(act);
            rCh.setText("Onde assistir: " + lg.channelsText());
            rCh.setTextColor(C_GOLD_LIGHT);
            rCh.setTextSize(12.5f);
            rCh.setPadding(0, dp(d, 2), 0, dp(d, 14));
            rightCol.addView(rCh);

            if (lg.upcoming.isEmpty()) {
                TextView emp = new TextView(act);
                emp.setText("Sem partidas pendentes nos próximos 7 dias para este campeonato.");
                emp.setTextColor(C_TEXT_MUTED);
                emp.setTextSize(14f);
                emp.setPadding(0, dp(d, 20), 0, 0);
                rightCol.addView(emp);
            } else {
                for (TvSportsGuideHelper.Match m : lg.upcoming) {
                    View card = makeTvMatchCard(act, d, m, true, onPick);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.bottomMargin = dp(d, 10);
                    rightCol.addView(card, clp);
                }
            }
        };

        final Runnable scheduleRenderRight = () -> {
            if (pendingRender[0] != null) h.removeCallbacks(pendingRender[0]);
            pendingRender[0] = renderRightNow;
            h.postDelayed(renderRightNow, 120L);
        };

        if (leagues != null) {
            final int dp1 = dp(d, 1);
            final int dp2 = dp(d, 2);
            for (int i = 0; i < leagues.size(); i++) {
                final int idx = i;
                final TvSportsGuideHelper.League lg = leagues.get(i);
                final boolean hasLive = lg.liveCount > 0;
                LinearLayout item = new LinearLayout(act);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(d, 14), dp(d, 12), dp(d, 14), dp(d, 12));
                item.setFocusable(true);
                if (Build.VERSION.SDK_INT >= 26) item.setDefaultFocusHighlightEnabled(false);
                item.setClickable(true);
                final GradientDrawable ibg = new GradientDrawable();
                ibg.setColor(hasLive ? C_BG_ITEM_LIVE : C_BG_CARD);
                ibg.setCornerRadius(dp(d, 12));
                ibg.setStroke(dp1, hasLive ? C_GREEN_ITEM : C_STROKE_IDLE);
                item.setBackground(ibg);

                TextView nm = new TextView(act);
                nm.setText(lg.shortName != null && !lg.shortName.isEmpty() ? lg.shortName : lg.name);
                nm.setTextColor(Color.WHITE);
                nm.setTextSize(14f);
                nm.setTypeface(TF_BOLD);
                nm.setMaxLines(1);
                nm.setEllipsize(TextUtils.TruncateAt.END);
                item.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView cnt = new TextView(act);
                if (hasLive) {
                    cnt.setText("● " + lg.liveCount);
                    cnt.setTextColor(C_GREEN);
                } else if (lg.upcomingCount > 0) {
                    cnt.setText(lg.upcomingCount + (lg.upcomingCount == 1 ? " jogo" : " jogos"));
                    cnt.setTextColor(C_GOLD_LIGHT);
                } else {
                    cnt.setText("Agenda");
                    cnt.setTextColor(C_TEXT_DIM);
                }
                cnt.setTextSize(11f);
                cnt.setTypeface(Typeface.DEFAULT_BOLD);
                item.addView(cnt);

                item.setOnFocusChangeListener((v, has) -> {
                    ibg.setColor(has ? C_BG_ITEM_FOCUS : (hasLive ? C_BG_ITEM_LIVE : C_BG_CARD));
                    ibg.setStroke(has ? dp2 : dp1, has ? C_GOLD : (hasLive ? C_GREEN_ITEM : C_STROKE_IDLE));
                    if (has && selIdx[0] != idx) {
                        selIdx[0] = idx;
                        scheduleRenderRight.run();
                    }
                });
                item.setOnClickListener(v -> {
                    selIdx[0] = idx;
                    if (pendingRender[0] != null) h.removeCallbacks(pendingRender[0]);
                    renderRightNow.run();
                });

                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.bottomMargin = dp(d, 8);
                leftCol.addView(item, ilp);
            }
        }

        renderRightNow.run();
        return split;
    }

    private static LinearLayout makeTvMatchCard(Activity act, float d, final TvSportsGuideHelper.Match m, boolean showDate, final MatchPick onPick) {
        final boolean isLive = "live".equals(m.status);
        final int dp1 = dp(d, 1);
        final int dp2 = dp(d, 2);
        final LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(d, 16), dp(d, 13), dp(d, 16), dp(d, 13));
        card.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        card.setClickable(true);

        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(isLive ? C_BG_CARD_LIVE : C_BG_CARD);
        bg.setCornerRadius(dp(d, 14));
        bg.setStroke(dp1, isLive ? C_GREEN_STROKE : C_STROKE_IDLE);
        card.setBackground(bg);

        card.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? C_BG_CARD_FOCUS : (isLive ? C_BG_CARD_LIVE : C_BG_CARD));
            bg.setStroke(has ? dp2 : dp1, has ? C_GOLD_LIGHT : (isLive ? C_GREEN_STROKE : C_STROKE_IDLE));
            v.animate().cancel();
            v.animate().scaleX(has ? 1.015f : 1f).scaleY(has ? 1.015f : 1f).setDuration(90).start();
        });

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvLg = new TextView(act);
        tvLg.setText(m.league);
        tvLg.setTextColor(C_TEXT_SUB);
        tvLg.setTextSize(11f);
        tvLg.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(tvLg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean isPost = "post".equalsIgnoreCase(m.status);
        TextView tvSt = new TextView(act);
        String stTxt = isLive
                ? ("● AO VIVO · " + m.clock)
                : (isPost ? "Encerrado"
                : (showDate && !m.dateBrt.isEmpty() ? (m.dateBrt + " às " + m.timeBrt) : ("Hoje · " + m.timeBrt)));
        tvSt.setText(stTxt);
        tvSt.setTextColor(isLive ? C_GREEN : (isPost ? C_TEXT_POST : C_GOLD_LIGHT));
        tvSt.setTextSize(11.5f);
        tvSt.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(tvSt);
        card.addView(top);

        TextView tvTeams = new TextView(act);
        boolean hasScore = m.homeScore != null && !m.homeScore.trim().isEmpty()
                && m.awayScore != null && !m.awayScore.trim().isEmpty();
        String score = ("pre".equalsIgnoreCase(m.status) || !hasScore)
                ? (m.home + "  ×  " + m.away)
                : (m.home + "  " + m.homeScore + " – " + m.awayScore + "  " + m.away);
        tvTeams.setText(score);
        tvTeams.setTextColor(Color.WHITE);
        tvTeams.setTextSize(16f);
        tvTeams.setTypeface(TF_BOLD);
        tvTeams.setMaxLines(1);
        tvTeams.setEllipsize(TextUtils.TruncateAt.END);
        tvTeams.setPadding(0, dp(d, 6), 0, dp(d, 4));
        card.addView(tvTeams);

        if (m.venue != null && !m.venue.isEmpty()) {
            TextView tvV = new TextView(act);
            tvV.setText(m.venue);
            tvV.setTextColor(C_TEXT_DIM);
            tvV.setTextSize(11f);
            tvV.setMaxLines(1);
            tvV.setEllipsize(TextUtils.TruncateAt.END);
            tvV.setPadding(0, 0, 0, dp(d, 4));
            card.addView(tvV);
        }

        LinearLayout bot = new LinearLayout(act);
        bot.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvCh = new TextView(act);
        tvCh.setText(m.channelsText());
        tvCh.setTextColor(C_GOLD);
        tvCh.setTextSize(12f);
        tvCh.setTypeface(TF_BOLD);
        bot.addView(tvCh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvGo = new TextView(act);
        tvGo.setText("Assistir ›");
        tvGo.setTextColor(C_TEXT_GO);
        tvGo.setTextSize(11.5f);
        bot.addView(tvGo);
        card.addView(bot);

        card.setOnClickListener(v -> { if (onPick != null) onPick.onPick(m); });
        return card;
    }

    private static String normalizeText(String s) {
        if (s == null || s.isEmpty()) return "";
        String nfd = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        return RE_DIACRITICS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT).trim();
    }

    /**
     * Ao apertar OK em um jogo na TV, busca canais esportivos correspondentes no CatalogDb
     * com parada antecipada (baixo custo SQLite) e trava anti-duplo-clique.
     */
    private static void openChannelsForMatch(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m, final List<IndexedLiveChannel>[] liveIndexHolder) {
        if (openingChannels) return;
        openingChannels = true;
        final android.content.Context appCtx = act.getApplicationContext();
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
                // 1a passada: sempre prioriza os canais reais de transmissao
                if (m.channels != null && !m.channels.isEmpty()) {
                    queries.addAll(m.channels);
                }
                // Fallback: nomes dos times so entram se a busca por canais retornar vazio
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

                // Se nenhum canal nomeado bateu na lista do cliente, tenta fallback por nome do confronto/time (ex: PPV/Eventos)
                if (found.isEmpty() && !fallbackTeamQueries.isEmpty()) {
                    for (String fq : fallbackTeamQueries) {
                        String fqNorm = normalizeText(fq);
                        if (fqNorm.length() < 4) continue;
                        for (IndexedLiveChannel ch : liveIdx) {
                            if (!ch.lowName.contains(fqNorm)) continue;
                            if (seen.add(ch.item.url)) found.add(ch.item);
                            if (found.size() >= 10) break;
                        }
                        if (found.size() >= 10) break;
                    }
                }

                // Pre-calcula rotulos EPG em background para zero trabalho de string na UI thread
                final List<String> labels = new ArrayList<>(found.size());
                for (CatalogDb.Item ch : found) {
                    String nowProg = TvEpgHelper.getNow(ch.name);
                    labels.add((nowProg != null && !nowProg.isEmpty()) ? (ch.name + "  ·  Agora: " + nowProg) : ch.name);
                }

                act.runOnUiThread(() -> {
                    openingChannels = false;
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (found.isEmpty()) {
                        parentDlg.dismiss();
                        Toast.makeText(act, "Abrindo canais Ao Vivo...", Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(act, MainActivity.class);
                        i.putExtra("category_type", 0);
                        act.startActivity(i);
                        return;
                    }
                    showChannelPickerModal(act, parentDlg, m, found, labels);
                });
            } catch (Exception ignored) {
                act.runOnUiThread(() -> openingChannels = false);
            }
        });
    }

    private static void showChannelPickerModal(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m, final List<CatalogDb.Item> channels, final List<String> labels) {
        final float d = act.getResources().getDisplayMetrics().density;
        final Dialog pick = new Dialog(act);
        pick.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(d, 24), dp(d, 20), dp(d, 24), dp(d, 20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_BG_MODAL);
        bg.setCornerRadius(dp(d, 18));
        bg.setStroke(dp(d, 1), C_GOLD_STROKE);
        box.setBackground(bg);

        TextView ey = new TextView(act);
        ey.setText("ESCOLHER CANAL PARA ASSISTIR");
        ey.setTextColor(C_GOLD);
        ey.setTextSize(11f);
        ey.setLetterSpacing(0.15f);
        ey.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(ey);

        TextView ttl = new TextView(act);
        ttl.setText(m.home + " × " + m.away);
        ttl.setTextColor(Color.WHITE);
        ttl.setTextSize(18f);
        ttl.setTypeface(TF_BOLD);
        ttl.setPadding(0, dp(d, 3), 0, dp(d, 14));
        box.addView(ttl);

        ScrollView sv = new ScrollView(act);
        sv.setFocusable(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout listCol = new LinearLayout(act);
        listCol.setOrientation(LinearLayout.VERTICAL);
        View firstBtn = null;

        for (int ci = 0; ci < channels.size(); ci++) {
            final CatalogDb.Item ch = channels.get(ci);
            String btnLbl = (labels != null && ci < labels.size()) ? labels.get(ci) : ch.name;
            TextView b = makeTvPill(act, d, btnLbl, 1);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            b.setOnClickListener(v -> {
                pick.dismiss();
                Intent i = new Intent(act, PlayerActivity.class);
                i.putExtra("title", ch.name);
                i.putExtra("url", ch.url);
                i.putExtra("type", 0);
                i.putExtra("group", ch.grp != null ? ch.grp : "");
                i.putExtra("logo", ch.logo != null ? ch.logo : "");
                act.startActivity(i);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(d, 520), dp(d, 46));
            lp.bottomMargin = dp(d, 8);
            listCol.addView(b, lp);
            if (firstBtn == null) firstBtn = b;
        }
        sv.addView(listCol);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.min(dp(d, 300), dp(d, channels.size() * 54))));

        pick.setContentView(box);
        if (pick.getWindow() != null) {
            pick.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            pick.getWindow().setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        pick.show();
        if (firstBtn != null) firstBtn.requestFocus();
    }

    private static TextView makeTvPill(Activity act, float d, String text, int initialTier) {
        final TextView tv = new TextView(act);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        tv.setClickable(true);
        tv.setTextSize(13f);
        tv.setPadding(dp(d, 18), 0, dp(d, 18), 0);

        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(d, 20));
        tv.setBackground(bg);
        tv.setTag(initialTier);
        applyPillStyle(tv, bg, d, initialTier, false);

        tv.setOnFocusChangeListener((v, has) -> {
            int curTier = (v.getTag() instanceof Integer) ? (Integer) v.getTag() : initialTier;
            applyPillStyle(tv, bg, d, curTier, has);
        });
        return tv;
    }

    private static void setPillTier(TextView tv, float d, int tier) {
        tv.setTag(tier);
        if (tv.getBackground() instanceof GradientDrawable) {
            applyPillStyle(tv, (GradientDrawable) tv.getBackground(), d, tier, tv.hasFocus());
        }
    }

    private static void applyPillStyle(TextView tv, GradientDrawable bg, float d, int tier, boolean hasFocus) {
        tv.setTypeface(tier == 2 ? TF_BOLD : TF_MED);
        if (tier == 2) {
            bg.setColor(hasFocus ? C_GOLD_FOCUS : C_GOLD);
            bg.setStroke(hasFocus ? dp(d, 2) : 0, Color.WHITE);
            tv.setTextColor(C_TEXT_DARK);
        } else if (tier == 1) {
            bg.setColor(hasFocus ? C_PILL1_FOCUS : C_PILL1_BG);
            bg.setStroke(dp(d, hasFocus ? 2 : 1), hasFocus ? C_GOLD_LIGHT : C_PILL1_STROKE);
            tv.setTextColor(C_PILL1_TEXT);
        } else {
            bg.setColor(hasFocus ? C_PILL0_FOCUS : C_BG_CARD);
            bg.setStroke(dp(d, hasFocus ? 2 : 1), hasFocus ? C_GOLD : C_STROKE_IDLE);
            tv.setTextColor(hasFocus ? Color.WHITE : C_PILL0_TEXT);
        }
    }

    private static int dp(float d, int v) { return Math.round(v * d); }
}
