package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Central de Jogos Broadcast Cinema 60 FPS para TV (v5.0):
 * - Matchday Hero Card no topo com escudos reais, placar broadcast e emissoras
 * - Cards de jogos com barra de cor oficial da liga, escudos reais e chips de transmissao
 * - Filtro instantaneo por modalidade (Todos, Futebol, Basquete, Lutas)
 * - Seletor de canais redesenhado com logo do canal, selo 4K/FHD/HD e EPG
 * - Zero alocacao em listeners de foco, cache em RAM e busca de canais em < 5ms
 */
public class TvSportsHubHelper {

    private static final int C_BG_ROOT       = 0xFF05070C;
    private static final int C_BG_DOCK       = 0xFF0C1220;
    private static final int C_BG_CARD       = 0xFF0D1322;
    private static final int C_BG_CARD_LIVE  = 0xFF0B1F19;
    private static final int C_BG_CARD_FOCUS = 0xFF17233B;
    private static final int C_BG_HERO_A     = 0xFF131D33;
    private static final int C_BG_HERO_B     = 0xFF0A0F1B;
    private static final int C_BG_HERO_LIVEA = 0xFF0D281F;
    private static final int C_BG_HERO_LIVEB = 0xFF091217;
    private static final int C_BG_HERO_FOCUSA= 0xFF1A2946;
    private static final int C_BG_HERO_FOCUSB= 0xFF10182B;
    private static final int C_BG_CREST      = 0xFF141D30;
    private static final int C_BG_CHIP       = 0xFF151E32;
    private static final int C_BG_ITEM_LIVE  = 0xFF0E1E19;
    private static final int C_BG_ITEM_FOCUS = 0xFF1A2540;
    private static final int C_BG_BADGE      = 0xFF111726;
    private static final int C_BG_BADGE_LIVE = 0xFF0C241B;
    private static final int C_BG_MODAL      = 0xFF0A0F1A;

    private static final int C_GOLD          = 0xFFD9A441;
    private static final int C_GOLD_LIGHT    = 0xFFF6D98E;
    private static final int C_GOLD_FOCUS    = 0xFFF8DF9B;
    private static final int C_GOLD_STROKE   = 0x55E5B85C;
    private static final int C_GREEN         = 0xFF34D399;
    private static final int C_GREEN_STROKE  = 0x6634D399;
    private static final int C_GREEN_BADGE   = 0x8834D399;
    private static final int C_GREEN_ITEM    = 0x5534D399;
    private static final int C_SKY           = 0xFF38BDF8;

    private static final int C_STROKE_IDLE   = 0x22FFFFFF;
    private static final int C_STROKE_CREST  = 0x26FFFFFF;
    private static final int C_STROKE_CHIP   = 0x1EFFFFFF;
    private static final int C_DIVIDER       = 0x18FFFFFF;
    private static final int C_TEXT_MUTED    = 0xFF8A94A6;
    private static final int C_TEXT_SUB      = 0xFF9BA5B8;
    private static final int C_TEXT_DIM      = 0xFF7D879C;
    private static final int C_TEXT_POST     = 0xFF94A3B8;
    private static final int C_TEXT_CHIP     = 0xFFD6DFEE;
    private static final int C_TEXT_DARK     = 0xFF080A0F;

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
    private static final Pattern RE_CLEAN_TAG  = Pattern.compile("(?i)(\\[[^\\]]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^\\]]*\\]|\\([^)]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^)]*\\)|\\b(4k|uhd|fhd|full\\s*hd|hd|sd|h265|hevc|1080p|720p)\\b)");
    private static final Pattern RE_SPACES     = Pattern.compile("\\s+");
    private static final Pattern RE_HAS_DIGIT  = Pattern.compile(".*\\d.*");
    private static final Pattern RE_HD_WORD    = Pattern.compile("\\bHD\\b");
    private static final Pattern RE_SD_WORD    = Pattern.compile("\\bSD\\b");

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
        root.setClipChildren(false);
        root.setClipToPadding(false);

        final TvSportsGuideHelper.GuideData freshCache = TvSportsGuideHelper.getFreshCacheOrNull();
        final boolean instantOpen = (freshCache != null);

        // ===== CONTEUDO PRINCIPAL WIDESCREEN =====
        final LinearLayout main = new LinearLayout(act);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(d, 38), dp(d, 20), dp(d, 38), dp(d, 16));
        main.setClipChildren(false);
        main.setClipToPadding(false);
        main.setAlpha(instantOpen ? 1f : 0f);

        // Barra superior Broadcast Cinema
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setClipChildren(false);

        final TextView btnBack = makeTvPill(act, d, "‹  Voltar", 0);
        btnBack.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 38));
        bblp.rightMargin = dp(d, 18);
        top.addView(btnBack, bblp);

        LinearLayout titleCol = new LinearLayout(act);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvEyebrow = new TextView(act);
        tvEyebrow.setText("SURUBIM ESPORTES  ·  TRANSMISSÃO AO VIVO");
        tvEyebrow.setTextColor(C_GOLD);
        tvEyebrow.setTextSize(9.5f);
        tvEyebrow.setLetterSpacing(0.16f);
        tvEyebrow.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(tvEyebrow);

        TextView tvTtl = new TextView(act);
        tvTtl.setText("Central de Jogos");
        tvTtl.setTextColor(Color.WHITE);
        tvTtl.setTextSize(22f);
        tvTtl.setTypeface(TF_BOLD);
        titleCol.addView(tvTtl);

        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView liveBadge = new TextView(act);
        liveBadge.setText("AGENDA ESPORTIVA");
        liveBadge.setTextColor(C_GOLD_LIGHT);
        liveBadge.setTextSize(10.5f);
        liveBadge.setLetterSpacing(0.08f);
        liveBadge.setTypeface(Typeface.DEFAULT_BOLD);
        liveBadge.setPadding(dp(d, 13), dp(d, 6), dp(d, 13), dp(d, 6));
        final GradientDrawable lbBg = new GradientDrawable();
        lbBg.setColor(C_BG_BADGE);
        lbBg.setCornerRadius(dp(d, 18));
        lbBg.setStroke(dp(d, 1), C_GOLD_STROKE);
        liveBadge.setBackground(lbBg);
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblp.rightMargin = dp(d, 14);
        top.addView(liveBadge, lblp);

        // Segmented Dock das Abas Principais
        LinearLayout tabDock = new LinearLayout(act);
        tabDock.setOrientation(LinearLayout.HORIZONTAL);
        tabDock.setGravity(Gravity.CENTER_VERTICAL);
        tabDock.setPadding(dp(d, 4), dp(d, 4), dp(d, 4), dp(d, 4));
        GradientDrawable dockBg = new GradientDrawable();
        dockBg.setColor(C_BG_DOCK);
        dockBg.setCornerRadius(dp(d, 24));
        dockBg.setStroke(dp(d, 1), C_STROKE_IDLE);
        tabDock.setBackground(dockBg);

        final TextView tabToday = makeTvPill(act, d, "Jogos de Hoje", 2);
        final TextView tabLeagues = makeTvPill(act, d, "Campeonatos", 1);
        LinearLayout.LayoutParams t1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 36));
        t1lp.rightMargin = dp(d, 6);
        tabDock.addView(tabToday, t1lp);
        tabDock.addView(tabLeagues, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 36)));
        top.addView(tabDock, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams toplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toplp.bottomMargin = dp(d, 14);
        main.addView(top, toplp);

        View div = new View(act);
        div.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 1));
        dlp.bottomMargin = dp(d, 14);
        main.addView(div, dlp);

        // Container do corpo (mantem as 2 abas montadas em cache de View — troca em 0ms!)
        final FrameLayout bodyWrap = new FrameLayout(act);
        bodyWrap.setClipChildren(false);
        bodyWrap.setClipToPadding(false);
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
                    cachedTabs[0] = buildTodayTab(act, d, holder[0], m -> openChannelsForMatch(act, dlg, m, liveIndexHolder));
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
                lbBg.setColor(C_BG_BADGE_LIVE);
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

    private static View buildTodayTab(final Activity act, final float d, final TvSportsGuideHelper.GuideData data, final MatchPick onPick) {
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);

        final List<TvSportsGuideHelper.Match> allMatches = new ArrayList<>(data.matches);
        boolean fallbackWeekFlag = false;
        if (allMatches.isEmpty()) {
            fallbackWeekFlag = true;
            for (TvSportsGuideHelper.League lg : data.leagues) {
                for (int i = 0; i < Math.min(3, lg.upcoming.size()); i++) allMatches.add(lg.upcoming.get(i));
            }
        }
        final boolean fallbackWeek = fallbackWeekFlag;

        // Conta modalidades presentes para gerar chips de filtro sem itens vazios
        Map<String, Integer> sportCounts = new LinkedHashMap<>();
        for (TvSportsGuideHelper.Match m : allMatches) {
            String sp = (m.sport != null && !m.sport.isEmpty()) ? m.sport : "futebol";
            Integer prev = sportCounts.get(sp);
            sportCounts.put(sp, prev == null ? 1 : (prev + 1));
        }

        final ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);

        final LinearLayout contentCol = new LinearLayout(act);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        contentCol.setPadding(dp(d, 4), dp(d, 4), dp(d, 4), dp(d, 36));
        contentCol.setClipChildren(false);
        contentCol.setClipToPadding(false);
        sv.addView(contentCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final String[] selectedSport = {"all"};
        final List<TextView> filterPills = new ArrayList<>();
        final List<String> filterKeys = new ArrayList<>();

        final Runnable renderMatches = () -> {
            contentCol.removeAllViews();
            sv.scrollTo(0, 0);

            List<TvSportsGuideHelper.Match> filtered = new ArrayList<>();
            for (TvSportsGuideHelper.Match m : allMatches) {
                if ("all".equals(selectedSport[0])) {
                    filtered.add(m);
                } else {
                    String sp = (m.sport != null && !m.sport.isEmpty()) ? m.sport : "futebol";
                    if (selectedSport[0].equals(sp)) filtered.add(m);
                }
            }

            if (filtered.isEmpty()) {
                TextView emp = new TextView(act);
                emp.setText("Nenhum jogo listado nesta modalidade no momento. Verifique a aba Campeonatos ou abra Ao Vivo.");
                emp.setTextColor(C_TEXT_SUB);
                emp.setTextSize(15f);
                emp.setGravity(Gravity.CENTER);
                emp.setPadding(dp(d, 24), dp(d, 60), dp(d, 24), dp(d, 60));
                contentCol.addView(emp);
                return;
            }

            // Escolhe o jogo de destaque (prioridade: 1o ao vivo, senao 1o agendado, senao 1o da lista)
            int heroIdx = 0;
            boolean foundLive = false;
            for (int i = 0; i < filtered.size(); i++) {
                if ("live".equalsIgnoreCase(filtered.get(i).status)) {
                    heroIdx = i;
                    foundLive = true;
                    break;
                }
            }
            if (!foundLive) {
                for (int i = 0; i < filtered.size(); i++) {
                    if ("pre".equalsIgnoreCase(filtered.get(i).status)) {
                        heroIdx = i;
                        break;
                    }
                }
            }

            TvSportsGuideHelper.Match heroMatch = filtered.get(heroIdx);
            View heroView = buildMatchdayHero(act, d, heroMatch, fallbackWeek, onPick);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.bottomMargin = dp(d, 18);
            contentCol.addView(heroView, hlp);

            // Demais jogos em grade broadcast de 2 colunas
            List<TvSportsGuideHelper.Match> rest = new ArrayList<>(Math.max(0, filtered.size() - 1));
            for (int i = 0; i < filtered.size(); i++) {
                if (i != heroIdx) rest.add(filtered.get(i));
            }

            if (!rest.isEmpty()) {
                TextView lbl = new TextView(act);
                lbl.setText(fallbackWeek ? "PRÓXIMOS JOGOS DA SEMANA  ·  PRESSIONE OK PARA ASSISTIR" : "OUTROS CONFRONTOS DE HOJE  ·  PRESSIONE OK PARA ABRIR OS CANAIS");
                lbl.setTextColor(C_GOLD);
                lbl.setTextSize(10.5f);
                lbl.setLetterSpacing(0.15f);
                lbl.setTypeface(Typeface.DEFAULT_BOLD);
                lbl.setPadding(dp(d, 2), 0, 0, dp(d, 12));
                contentCol.addView(lbl);

                for (int i = 0; i < rest.size(); i += 2) {
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setClipChildren(false);
                    row.setClipToPadding(false);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = dp(d, 12);

                    View c1 = makeTvMatchCard(act, d, rest.get(i), fallbackWeek, onPick);
                    LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    lp1.rightMargin = dp(d, 7);
                    row.addView(c1, lp1);

                    if (i + 1 < rest.size()) {
                        View c2 = makeTvMatchCard(act, d, rest.get(i + 1), fallbackWeek, onPick);
                        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        lp2.leftMargin = dp(d, 7);
                        row.addView(c2, lp2);
                    } else {
                        View sp = new View(act);
                        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, 1, 1f);
                        lp2.leftMargin = dp(d, 7);
                        row.addView(sp, lp2);
                    }
                    contentCol.addView(row, rlp);
                }
            }
        };

        // Barra de filtros por modalidade (so exibida quando ha 2+ modalidades)
        if (sportCounts.size() >= 2) {
            HorizontalScrollView hsv = new HorizontalScrollView(act);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hsv.setClipChildren(false);
            hsv.setClipToPadding(false);

            LinearLayout fRow = new LinearLayout(act);
            fRow.setOrientation(LinearLayout.HORIZONTAL);
            fRow.setGravity(Gravity.CENTER_VERTICAL);
            fRow.setPadding(dp(d, 2), dp(d, 2), dp(d, 2), dp(d, 12));
            fRow.setClipChildren(false);

            filterKeys.add("all");
            TextView pAll = makeTvPill(act, d, "Todos (" + allMatches.size() + ")", 2);
            filterPills.add(pAll);

            for (Map.Entry<String, Integer> e : sportCounts.entrySet()) {
                filterKeys.add(e.getKey());
                TextView pSp = makeTvPill(act, d, sportDisplayName(e.getKey()) + " (" + e.getValue() + ")", 0);
                filterPills.add(pSp);
            }

            for (int fi = 0; fi < filterPills.size(); fi++) {
                final String fKey = filterKeys.get(fi);
                TextView fp = filterPills.get(fi);
                fp.setTextSize(12f);
                fp.setPadding(dp(d, 15), 0, dp(d, 15), 0);
                fp.setOnClickListener(v -> {
                    if (selectedSport[0].equals(fKey)) return;
                    selectedSport[0] = fKey;
                    for (int j = 0; j < filterPills.size(); j++) {
                        setPillTier(filterPills.get(j), d, filterKeys.get(j).equals(fKey) ? 2 : 0);
                    }
                    renderMatches.run();
                });
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 34));
                flp.rightMargin = dp(d, 8);
                fRow.addView(fp, flp);
            }

            hsv.addView(fRow);
            wrap.addView(hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        wrap.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        renderMatches.run();
        return wrap;
    }

    private static View buildMatchdayHero(Activity act, float d, final TvSportsGuideHelper.Match m, boolean showDate, final MatchPick onPick) {
        final boolean isLive = "live".equalsIgnoreCase(m.status);
        final boolean isPost = "post".equalsIgnoreCase(m.status);
        final int accentColor = isLive ? C_GREEN : parseColorSafe(m.leagueColor, C_GOLD);
        final int dp1 = dp(d, 1);
        final int dp2 = dp(d, 2);

        final LinearLayout hero = new LinearLayout(act);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setFocusable(true);
        hero.setClickable(true);
        hero.setClipChildren(false);
        disableDefaultHighlight(hero);

        final GradientDrawable bgIdle = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                isLive ? new int[]{C_BG_HERO_LIVEA, C_BG_HERO_LIVEB} : new int[]{C_BG_HERO_A, C_BG_HERO_B}
        );
        bgIdle.setCornerRadius(dp(d, 16));
        bgIdle.setStroke(dp1, isLive ? C_GREEN_STROKE : C_GOLD_STROKE);

        final GradientDrawable bgFocus = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{C_BG_HERO_FOCUSA, C_BG_HERO_FOCUSB}
        );
        bgFocus.setCornerRadius(dp(d, 16));
        bgFocus.setStroke(dp2, C_GOLD_LIGHT);

        hero.setBackground(bgIdle);
        hero.setOnFocusChangeListener((v, has) -> {
            hero.setBackground(has ? bgFocus : bgIdle);
            v.animate().cancel();
            v.animate().scaleX(has ? 1.012f : 1f).scaleY(has ? 1.012f : 1f).setDuration(90).start();
        });

        // Barra vertical de acento da liga
        View accentBar = new View(act);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(accentColor);
        barBg.setCornerRadius(dp(d, 4));
        accentBar.setBackground(barBg);
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(dp(d, 4), ViewGroup.LayoutParams.MATCH_PARENT);
        ablp.setMargins(dp(d, 10), dp(d, 14), 0, dp(d, 14));
        hero.addView(accentBar, ablp);

        LinearLayout inner = new LinearLayout(act);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(d, 18), dp(d, 14), dp(d, 22), dp(d, 14));

        // Topo do Hero: Logo + Liga + Badge Destaque/Ao Vivo
        LinearLayout topRow = new LinearLayout(act);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        if (m.leagueLogo != null && m.leagueLogo.startsWith("http")) {
            ImageView ivLg = new ImageView(act);
            ivLg.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ImageLoader.get(act).load(m.leagueLogo, ivLg);
            LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(dp(d, 20), dp(d, 20));
            lglp.rightMargin = dp(d, 8);
            topRow.addView(ivLg, lglp);
        }

        TextView tvLg = new TextView(act);
        String lgTitle = (m.leagueFull != null && !m.leagueFull.isEmpty()) ? m.leagueFull : m.league;
        tvLg.setText(lgTitle.toUpperCase(Locale.ROOT));
        tvLg.setTextColor(C_TEXT_CHIP);
        tvLg.setTextSize(10.5f);
        tvLg.setLetterSpacing(0.14f);
        tvLg.setTypeface(Typeface.DEFAULT_BOLD);
        tvLg.setMaxLines(1);
        tvLg.setEllipsize(TextUtils.TruncateAt.END);
        topRow.addView(tvLg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(act);
        String stText = isLive
                ? ("●  AO VIVO · " + (m.clock != null && !m.clock.isEmpty() ? m.clock : "EM ANDAMENTO"))
                : (isPost ? "ENCERRADO" : ("DESTAQUE  ·  " + (showDate && !m.dateBrt.isEmpty() ? (m.dateBrt + " " + m.timeBrt) : ("HOJE " + m.timeBrt))));
        badge.setText(stText);
        badge.setTextColor(isLive ? C_GREEN : (isPost ? C_TEXT_POST : C_GOLD_LIGHT));
        badge.setTextSize(10.5f);
        badge.setLetterSpacing(0.08f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(d, 10), dp(d, 4), dp(d, 10), dp(d, 4));
        GradientDrawable stBg = new GradientDrawable();
        stBg.setColor(isLive ? C_BG_BADGE_LIVE : C_BG_CHIP);
        stBg.setCornerRadius(dp(d, 12));
        stBg.setStroke(dp1, isLive ? C_GREEN_STROKE : C_GOLD_STROKE);
        badge.setBackground(stBg);
        topRow.addView(badge);
        inner.addView(topRow);

        // Centro do Hero: Mandante | Placar Gigante | Visitante
        LinearLayout scoreRow = new LinearLayout(act);
        scoreRow.setOrientation(LinearLayout.HORIZONTAL);
        scoreRow.setGravity(Gravity.CENTER_VERTICAL);
        scoreRow.setPadding(0, dp(d, 12), 0, dp(d, 12));

        // Mandante
        LinearLayout homeBox = new LinearLayout(act);
        homeBox.setOrientation(LinearLayout.HORIZONTAL);
        homeBox.setGravity(Gravity.CENTER_VERTICAL);
        View homeCrest = makeCrestBadge(act, d, m.homeLogo, m.home, 50);
        LinearLayout.LayoutParams hclp = new LinearLayout.LayoutParams(dp(d, 50), dp(d, 50));
        hclp.rightMargin = dp(d, 12);
        homeBox.addView(homeCrest, hclp);

        TextView tvHome = new TextView(act);
        tvHome.setText(m.home);
        tvHome.setTextColor(Color.WHITE);
        tvHome.setTextSize(17.5f);
        tvHome.setTypeface(TF_BOLD);
        tvHome.setMaxLines(2);
        tvHome.setEllipsize(TextUtils.TruncateAt.END);
        homeBox.addView(tvHome, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        scoreRow.addView(homeBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Placar / Horario central
        LinearLayout midBox = new LinearLayout(act);
        midBox.setOrientation(LinearLayout.VERTICAL);
        midBox.setGravity(Gravity.CENTER);
        midBox.setPadding(dp(d, 16), 0, dp(d, 16), 0);

        boolean hasScore = m.homeScore != null && !m.homeScore.trim().isEmpty()
                && m.awayScore != null && !m.awayScore.trim().isEmpty();
        TextView tvMainScore = new TextView(act);
        if (!"pre".equalsIgnoreCase(m.status) && hasScore) {
            tvMainScore.setText(m.homeScore + "  –  " + m.awayScore);
            tvMainScore.setTextColor(Color.WHITE);
            tvMainScore.setTextSize(26f);
        } else {
            tvMainScore.setText(m.timeBrt != null && !m.timeBrt.isEmpty() ? m.timeBrt : "VS");
            tvMainScore.setTextColor(C_GOLD_LIGHT);
            tvMainScore.setTextSize(22f);
        }
        tvMainScore.setTypeface(TF_BOLD);
        tvMainScore.setGravity(Gravity.CENTER);
        midBox.addView(tvMainScore);

        TextView tvSubMid = new TextView(act);
        tvSubMid.setText(isLive ? (m.clock != null && !m.clock.isEmpty() ? m.clock : "AO VIVO") : (isPost ? "FINAL" : (m.dateBrt != null && !m.dateBrt.isEmpty() ? m.dateBrt + " · BRT" : "HOJE")));
        tvSubMid.setTextColor(isLive ? C_GREEN : C_TEXT_MUTED);
        tvSubMid.setTextSize(10.5f);
        tvSubMid.setLetterSpacing(0.10f);
        tvSubMid.setTypeface(Typeface.DEFAULT_BOLD);
        tvSubMid.setGravity(Gravity.CENTER);
        midBox.addView(tvSubMid);
        scoreRow.addView(midBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Visitante
        LinearLayout awayBox = new LinearLayout(act);
        awayBox.setOrientation(LinearLayout.HORIZONTAL);
        awayBox.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);

        TextView tvAway = new TextView(act);
        tvAway.setText(m.away);
        tvAway.setTextColor(Color.WHITE);
        tvAway.setTextSize(17.5f);
        tvAway.setTypeface(TF_BOLD);
        tvAway.setGravity(Gravity.END);
        tvAway.setMaxLines(2);
        tvAway.setEllipsize(TextUtils.TruncateAt.END);
        awayBox.addView(tvAway, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View awayCrest = makeCrestBadge(act, d, m.awayLogo, m.away, 50);
        LinearLayout.LayoutParams aclp = new LinearLayout.LayoutParams(dp(d, 50), dp(d, 50));
        aclp.leftMargin = dp(d, 12);
        awayBox.addView(awayCrest, aclp);
        scoreRow.addView(awayBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        inner.addView(scoreRow);

        // Rodape do Hero: Estadio + Chips de Emissoras + CTA Dourado
        LinearLayout footRow = new LinearLayout(act);
        footRow.setOrientation(LinearLayout.HORIZONTAL);
        footRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout chipsWrap = new LinearLayout(act);
        chipsWrap.setOrientation(LinearLayout.HORIZONTAL);
        chipsWrap.setGravity(Gravity.CENTER_VERTICAL);

        int maxChips = Math.min(4, m.channels.size());
        if (maxChips == 0) {
            chipsWrap.addView(makeChannelChip(act, d, "Canais de Esportes", false));
        } else {
            for (int ci = 0; ci < maxChips; ci++) {
                View chip = makeChannelChip(act, d, m.channels.get(ci), false);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(d, 6);
                chipsWrap.addView(chip, clp);
            }
            if (m.channels.size() > maxChips) {
                chipsWrap.addView(makeChannelChip(act, d, "+" + (m.channels.size() - maxChips), false));
            }
        }

        if (m.venue != null && !m.venue.isEmpty()) {
            TextView tvVenue = new TextView(act);
            tvVenue.setText("  ·  " + m.venue);
            tvVenue.setTextColor(C_TEXT_DIM);
            tvVenue.setTextSize(11f);
            tvVenue.setMaxLines(1);
            tvVenue.setEllipsize(TextUtils.TruncateAt.END);
            chipsWrap.addView(tvVenue);
        }
        footRow.addView(chipsWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView cta = new TextView(act);
        cta.setText("▶   Assistir agora");
        cta.setTextColor(C_TEXT_DARK);
        cta.setTextSize(12f);
        cta.setTypeface(TF_BOLD);
        cta.setPadding(dp(d, 16), dp(d, 7), dp(d, 16), dp(d, 7));
        GradientDrawable ctaBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{C_GOLD_LIGHT, C_GOLD});
        ctaBg.setCornerRadius(dp(d, 20));
        cta.setBackground(ctaBg);
        footRow.addView(cta);

        inner.addView(footRow);
        hero.addView(inner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        hero.setOnClickListener(v -> { if (onPick != null) onPick.onPick(m); });
        return hero;
    }

    private static View buildLeaguesSplitView(Activity act, float d, final Handler h, List<TvSportsGuideHelper.League> leagues, MatchPick onPick) {
        LinearLayout split = new LinearLayout(act);
        split.setOrientation(LinearLayout.HORIZONTAL);
        split.setClipChildren(false);
        split.setClipToPadding(false);

        // Painel Esquerdo (34%): Lista de Campeonatos com logo e cor oficial
        ScrollView leftSv = new ScrollView(act);
        leftSv.setVerticalScrollBarEnabled(false);
        leftSv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        leftSv.setClipChildren(false);
        leftSv.setClipToPadding(false);
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(dp(d, 2), dp(d, 2), dp(d, 12), dp(d, 24));
        leftCol.setClipChildren(false);
        leftSv.addView(leftCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Painel Direito (66%): Jogos do Campeonato selecionado
        final ScrollView rightSv = new ScrollView(act);
        rightSv.setVerticalScrollBarEnabled(false);
        rightSv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rightSv.setClipChildren(false);
        rightSv.setClipToPadding(false);
        final LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(d, 12), dp(d, 2), dp(d, 4), dp(d, 28));
        rightCol.setClipChildren(false);
        rightSv.addView(rightCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        split.addView(leftSv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.34f));
        split.addView(rightSv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.66f));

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
            int lgColor = parseColorSafe(lg.color, C_GOLD);

            // Cabecalho da Liga com Logo + Modalidade + Emissoras
            LinearLayout hdr = new LinearLayout(act);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            hdr.setPadding(dp(d, 14), dp(d, 12), dp(d, 14), dp(d, 12));
            GradientDrawable hdrBg = new GradientDrawable();
            hdrBg.setColor(C_BG_CARD);
            hdrBg.setCornerRadius(dp(d, 14));
            hdrBg.setStroke(dp(d, 1), C_STROKE_IDLE);
            hdr.setBackground(hdrBg);

            View lgBadge = makeCrestBadge(act, d, lg.logo, lg.shortName != null ? lg.shortName : lg.name, 40);
            LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(dp(d, 40), dp(d, 40));
            lglp.rightMargin = dp(d, 12);
            hdr.addView(lgBadge, lglp);

            LinearLayout hdrInfo = new LinearLayout(act);
            hdrInfo.setOrientation(LinearLayout.VERTICAL);

            LinearLayout titleLine = new LinearLayout(act);
            titleLine.setOrientation(LinearLayout.HORIZONTAL);
            titleLine.setGravity(Gravity.CENTER_VERTICAL);

            TextView rTtl = new TextView(act);
            rTtl.setText(lg.name);
            rTtl.setTextColor(Color.WHITE);
            rTtl.setTextSize(17.5f);
            rTtl.setTypeface(TF_BOLD);
            rTtl.setMaxLines(1);
            rTtl.setEllipsize(TextUtils.TruncateAt.END);
            titleLine.addView(rTtl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView spTag = new TextView(act);
            spTag.setText(sportDisplayName(lg.sport).toUpperCase(Locale.ROOT));
            spTag.setTextColor(lgColor);
            spTag.setTextSize(9.5f);
            spTag.setLetterSpacing(0.12f);
            spTag.setTypeface(Typeface.DEFAULT_BOLD);
            spTag.setPadding(dp(d, 8), dp(d, 3), dp(d, 8), dp(d, 3));
            GradientDrawable spBg = new GradientDrawable();
            spBg.setColor(C_BG_CHIP);
            spBg.setCornerRadius(dp(d, 10));
            spBg.setStroke(dp(d, 1), C_STROKE_CHIP);
            spTag.setBackground(spBg);
            titleLine.addView(spTag);
            hdrInfo.addView(titleLine);

            TextView rCh = new TextView(act);
            rCh.setText("Onde assistir: " + lg.channelsText());
            rCh.setTextColor(C_GOLD_LIGHT);
            rCh.setTextSize(11.5f);
            rCh.setPadding(0, dp(d, 3), 0, 0);
            hdrInfo.addView(rCh);

            hdr.addView(hdrInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams hdrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hdrlp.bottomMargin = dp(d, 14);
            rightCol.addView(hdr, hdrlp);

            if (lg.upcoming.isEmpty()) {
                TextView emp = new TextView(act);
                emp.setText("Sem partidas pendentes nos próximos 7 dias para este campeonato.");
                emp.setTextColor(C_TEXT_MUTED);
                emp.setTextSize(14f);
                emp.setPadding(dp(d, 4), dp(d, 16), 0, 0);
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
                final int lgAccent = hasLive ? C_GREEN : parseColorSafe(lg.color, C_GOLD);

                LinearLayout item = new LinearLayout(act);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(d, 10), dp(d, 10), dp(d, 12), dp(d, 10));
                item.setFocusable(true);
                item.setClickable(true);
                disableDefaultHighlight(item);

                final GradientDrawable ibg = new GradientDrawable();
                ibg.setColor(hasLive ? C_BG_ITEM_LIVE : C_BG_CARD);
                ibg.setCornerRadius(dp(d, 12));
                ibg.setStroke(dp1, hasLive ? C_GREEN_ITEM : C_STROKE_IDLE);
                item.setBackground(ibg);

                View bar = new View(act);
                GradientDrawable barBg = new GradientDrawable();
                barBg.setColor(lgAccent);
                barBg.setCornerRadius(dp(d, 2));
                bar.setBackground(barBg);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(d, 3), dp(d, 22));
                blp.rightMargin = dp(d, 10);
                item.addView(bar, blp);

                View lgIcon = makeCrestBadge(act, d, lg.logo, lg.shortName != null ? lg.shortName : lg.name, 26);
                LinearLayout.LayoutParams ilogolp = new LinearLayout.LayoutParams(dp(d, 26), dp(d, 26));
                ilogolp.rightMargin = dp(d, 10);
                item.addView(lgIcon, ilogolp);

                TextView nm = new TextView(act);
                nm.setText(lg.shortName != null && !lg.shortName.isEmpty() ? lg.shortName : lg.name);
                nm.setTextColor(Color.WHITE);
                nm.setTextSize(13.5f);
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
                cnt.setTextSize(10.5f);
                cnt.setTypeface(Typeface.DEFAULT_BOLD);
                item.addView(cnt);

                item.setOnFocusChangeListener((v, has) -> {
                    ibg.setColor(has ? C_BG_ITEM_FOCUS : (hasLive ? C_BG_ITEM_LIVE : C_BG_CARD));
                    ibg.setStroke(has ? dp2 : dp1, has ? C_GOLD_LIGHT : (hasLive ? C_GREEN_ITEM : C_STROKE_IDLE));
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
        final boolean isLive = "live".equalsIgnoreCase(m.status);
        final boolean isPost = "post".equalsIgnoreCase(m.status);
        final int accentColor = isLive ? C_GREEN : parseColorSafe(m.leagueColor, C_GOLD);
        final int dp1 = dp(d, 1);
        final int dp2 = dp(d, 2);

        final LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        disableDefaultHighlight(card);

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

        // Barra lateral de cor da liga
        View accent = new View(act);
        GradientDrawable accBg = new GradientDrawable();
        accBg.setColor(accentColor);
        accBg.setCornerRadius(dp(d, 3));
        accent.setBackground(accBg);
        LinearLayout.LayoutParams acclp = new LinearLayout.LayoutParams(dp(d, 3), ViewGroup.LayoutParams.MATCH_PARENT);
        acclp.setMargins(dp(d, 8), dp(d, 12), 0, dp(d, 12));
        card.addView(accent, acclp);

        LinearLayout inner = new LinearLayout(act);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(d, 12), dp(d, 11), dp(d, 14), dp(d, 11));

        // Topo: Logo Liga + Nome Liga + Pilula Status
        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        if (m.leagueLogo != null && m.leagueLogo.startsWith("http")) {
            ImageView ivLg = new ImageView(act);
            ivLg.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ImageLoader.get(act).load(m.leagueLogo, ivLg);
            LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(dp(d, 15), dp(d, 15));
            lglp.rightMargin = dp(d, 6);
            top.addView(ivLg, lglp);
        }

        TextView tvLg = new TextView(act);
        tvLg.setText(m.league);
        tvLg.setTextColor(C_TEXT_SUB);
        tvLg.setTextSize(10.5f);
        tvLg.setTypeface(Typeface.DEFAULT_BOLD);
        tvLg.setMaxLines(1);
        tvLg.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(tvLg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvSt = new TextView(act);
        String stTxt = isLive
                ? ("● " + (m.clock != null && !m.clock.isEmpty() ? m.clock : "AO VIVO"))
                : (isPost ? "FINAL"
                : (showDate && !m.dateBrt.isEmpty() ? (m.dateBrt + " · " + m.timeBrt) : m.timeBrt));
        tvSt.setText(stTxt);
        tvSt.setTextColor(isLive ? C_GREEN : (isPost ? C_TEXT_POST : C_GOLD_LIGHT));
        tvSt.setTextSize(10.5f);
        tvSt.setTypeface(Typeface.DEFAULT_BOLD);
        tvSt.setPadding(dp(d, 8), dp(d, 2), dp(d, 8), dp(d, 2));
        GradientDrawable stPill = new GradientDrawable();
        stPill.setColor(isLive ? C_BG_BADGE_LIVE : C_BG_CHIP);
        stPill.setCornerRadius(dp(d, 10));
        tvSt.setBackground(stPill);
        top.addView(tvSt);
        inner.addView(top);

        boolean showScore = !"pre".equalsIgnoreCase(m.status)
                && m.homeScore != null && !m.homeScore.trim().isEmpty()
                && m.awayScore != null && !m.awayScore.trim().isEmpty();

        // Linha Mandante
        LinearLayout homeRow = makeTeamRow(act, d, m.homeLogo, m.home, showScore ? m.homeScore : null, isLive);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrlp.topMargin = dp(d, 8);
        inner.addView(homeRow, hrlp);

        // Linha Visitante
        LinearLayout awayRow = makeTeamRow(act, d, m.awayLogo, m.away, showScore ? m.awayScore : null, isLive);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = dp(d, 6);
        inner.addView(awayRow, arlp);

        // Divisor sutil
        View sep = new View(act);
        sep.setBackgroundColor(C_DIVIDER);
        LinearLayout.LayoutParams seplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 1));
        seplp.topMargin = dp(d, 9);
        seplp.bottomMargin = dp(d, 8);
        inner.addView(sep, seplp);

        // Rodape: Chips de canais + Assistir
        LinearLayout bot = new LinearLayout(act);
        bot.setOrientation(LinearLayout.HORIZONTAL);
        bot.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout chWrap = new LinearLayout(act);
        chWrap.setOrientation(LinearLayout.HORIZONTAL);
        chWrap.setGravity(Gravity.CENTER_VERTICAL);
        int maxCh = Math.min(3, m.channels.size());
        if (maxCh == 0) {
            chWrap.addView(makeChannelChip(act, d, "Canais de Esportes", false));
        } else {
            for (int ci = 0; ci < maxCh; ci++) {
                View chip = makeChannelChip(act, d, m.channels.get(ci), false);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(d, 5);
                chWrap.addView(chip, clp);
            }
            if (m.channels.size() > maxCh) {
                chWrap.addView(makeChannelChip(act, d, "+" + (m.channels.size() - maxCh), false));
            }
        }
        bot.addView(chWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvGo = new TextView(act);
        tvGo.setText("Assistir ›");
        tvGo.setTextColor(C_GOLD_LIGHT);
        tvGo.setTextSize(11f);
        tvGo.setTypeface(TF_BOLD);
        bot.addView(tvGo);
        inner.addView(bot);

        card.addView(inner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.setOnClickListener(v -> { if (onPick != null) onPick.onPick(m); });
        return card;
    }

    private static LinearLayout makeTeamRow(Activity act, float d, String logoUrl, String teamName, String scoreText, boolean isLive) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View crest = makeCrestBadge(act, d, logoUrl, teamName, 26);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(d, 26), dp(d, 26));
        clp.rightMargin = dp(d, 10);
        row.addView(crest, clp);

        TextView tvName = new TextView(act);
        tvName.setText(teamName != null ? teamName : "");
        tvName.setTextColor(Color.WHITE);
        tvName.setTextSize(14f);
        tvName.setTypeface(TF_BOLD);
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tvName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (scoreText != null) {
            TextView tvSc = new TextView(act);
            tvSc.setText(scoreText);
            tvSc.setTextColor(isLive ? Color.WHITE : C_TEXT_CHIP);
            tvSc.setTextSize(16.5f);
            tvSc.setTypeface(TF_BOLD);
            tvSc.setGravity(Gravity.END);
            tvSc.setMinWidth(dp(d, 24));
            row.addView(tvSc);
        }
        return row;
    }

    private static View makeCrestBadge(Activity act, float d, String logoUrl, String fallbackName, int sizeDp) {
        FrameLayout box = new FrameLayout(act);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(C_BG_CREST);
        bg.setStroke(dp(d, 1), C_STROKE_CREST);
        box.setBackground(bg);

        if (logoUrl != null && logoUrl.startsWith("http")) {
            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int pad = dp(d, sizeDp >= 44 ? 6 : 3);
            iv.setPadding(pad, pad, pad, pad);
            ImageLoader.get(act).load(logoUrl, iv);
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            TextView mono = new TextView(act);
            mono.setText(makeMonogram(fallbackName));
            mono.setTextColor(C_TEXT_CHIP);
            mono.setTextSize(sizeDp >= 44 ? 13f : 9f);
            mono.setTypeface(TF_BOLD);
            mono.setGravity(Gravity.CENTER);
            box.addView(mono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return box;
    }

    private static String makeMonogram(String name) {
        if (name == null) return "SP";
        String clean = name.trim();
        if (clean.isEmpty()) return "SP";
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.substring(0, Math.min(3, clean.length())).toUpperCase(Locale.ROOT);
    }

    private static View makeChannelChip(Activity act, float d, String label, boolean goldAccent) {
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextColor(goldAccent ? C_GOLD_LIGHT : C_TEXT_CHIP);
        tv.setTextSize(9.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(dp(d, 7), dp(d, 3), dp(d, 7), dp(d, 3));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_BG_CHIP);
        bg.setCornerRadius(dp(d, 8));
        bg.setStroke(dp(d, 1), goldAccent ? C_GOLD_STROKE : C_STROKE_CHIP);
        tv.setBackground(bg);
        return tv;
    }

    private static String sportDisplayName(String sp) {
        if (sp == null) return "Esportes";
        String s = sp.toLowerCase(Locale.ROOT).trim();
        if ("futebol".equals(s)) return "Futebol";
        if ("basquete".equals(s)) return "Basquete";
        if ("lutas".equals(s) || "ufc".equals(s) || "mma".equals(s)) return "UFC / Lutas";
        if ("tenis".equals(s) || "tênis".equals(s)) return "Tênis";
        if ("automobilismo".equals(s) || "f1".equals(s)) return "Automobilismo";
        if (s.isEmpty()) return "Esportes";
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    private static int parseColorSafe(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            return Color.parseColor(hex.trim());
        } catch (Exception ignored) {
            return fallback;
        }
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

    /**
     * Ao apertar OK em um jogo na TV, busca canais esportivos correspondentes no indice em RAM (< 5ms)
     * com trava anti-duplo-clique e pre-calculo de EPG/qualidade em background.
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

                // Pre-calcula nome limpo, selo de qualidade e EPG em background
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

                act.runOnUiThread(() -> {
                    openingChannels = false;
                    if (act.isFinishing() || act.isDestroyed()) return;
                    if (options.isEmpty()) {
                        parentDlg.dismiss();
                        Toast.makeText(act, "Abrindo canais Ao Vivo...", Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(act, MainActivity.class);
                        i.putExtra("category_type", 0);
                        act.startActivity(i);
                        return;
                    }
                    showChannelPickerModal(act, parentDlg, m, options);
                });
            } catch (Exception ignored) {
                act.runOnUiThread(() -> openingChannels = false);
            }
        });
    }

    private static void showChannelPickerModal(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m, final List<ChannelOption> options) {
        final float d = act.getResources().getDisplayMetrics().density;
        final int dp1 = dp(d, 1);
        final int dp2 = dp(d, 2);
        final Dialog pick = new Dialog(act);
        pick.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(d, 26), dp(d, 22), dp(d, 26), dp(d, 22));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_BG_MODAL);
        bg.setCornerRadius(dp(d, 20));
        bg.setStroke(dp1, C_GOLD_STROKE);
        box.setBackground(bg);

        // Cabecalho Broadcast do Modal
        TextView ey = new TextView(act);
        String lgLabel = (m.leagueFull != null && !m.leagueFull.isEmpty()) ? m.leagueFull : m.league;
        ey.setText(("ESCOLHER TRANSMISSÃO  ·  " + lgLabel).toUpperCase(Locale.ROOT));
        ey.setTextColor(C_GOLD);
        ey.setTextSize(10f);
        ey.setLetterSpacing(0.14f);
        ey.setTypeface(Typeface.DEFAULT_BOLD);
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
        ttl.setText(m.home + "  ×  " + m.away);
        ttl.setTextColor(Color.WHITE);
        ttl.setTextSize(17.5f);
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

            final GradientDrawable rbg = new GradientDrawable();
            rbg.setColor(C_BG_CARD);
            rbg.setCornerRadius(dp(d, 13));
            rbg.setStroke(dp1, C_STROKE_IDLE);
            row.setBackground(rbg);

            // Logo do canal em moldura escura
            FrameLayout logoFrame = new FrameLayout(act);
            GradientDrawable lfBg = new GradientDrawable();
            lfBg.setColor(C_BG_CREST);
            lfBg.setCornerRadius(dp(d, 8));
            lfBg.setStroke(dp1, C_STROKE_CHIP);
            logoFrame.setBackground(lfBg);
            if (ch.logo != null && ch.logo.startsWith("http")) {
                ImageView iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setPadding(dp(d, 4), dp(d, 4), dp(d, 4), dp(d, 4));
                ImageLoader.get(act).load(ch.logo, iv);
                logoFrame.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                TextView tvMono = new TextView(act);
                tvMono.setText("TV");
                tvMono.setTextColor(C_GOLD_LIGHT);
                tvMono.setTextSize(11f);
                tvMono.setTypeface(TF_BOLD);
                tvMono.setGravity(Gravity.CENTER);
                logoFrame.addView(tvMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            LinearLayout.LayoutParams lflp = new LinearLayout.LayoutParams(dp(d, 48), dp(d, 36));
            lflp.rightMargin = dp(d, 12);
            row.addView(logoFrame, lflp);

            // Nome limpo + EPG/Grupo
            LinearLayout infoCol = new LinearLayout(act);
            infoCol.setOrientation(LinearLayout.VERTICAL);

            TextView tvNm = new TextView(act);
            tvNm.setText(opt.cleanName);
            tvNm.setTextColor(Color.WHITE);
            tvNm.setTextSize(14f);
            tvNm.setTypeface(TF_BOLD);
            tvNm.setMaxLines(1);
            tvNm.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(tvNm);

            TextView tvSub = new TextView(act);
            tvSub.setText(opt.subtitle);
            tvSub.setTextColor(opt.subtitle.startsWith("Agora:") ? C_GOLD_LIGHT : C_TEXT_MUTED);
            tvSub.setTextSize(11f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(tvSub);

            row.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // Selo de qualidade (4K / FHD / HD / H265 / SD)
            if (opt.qualityBadge != null && !opt.qualityBadge.isEmpty()) {
                TextView qBadge = new TextView(act);
                qBadge.setText(opt.qualityBadge);
                int qCol = "4K".equals(opt.qualityBadge) ? C_GOLD_LIGHT
                        : ("FHD".equals(opt.qualityBadge) || "H265".equals(opt.qualityBadge)) ? C_SKY
                        : ("HD".equals(opt.qualityBadge) ? C_GREEN : C_TEXT_POST);
                qBadge.setTextColor(qCol);
                qBadge.setTextSize(10f);
                qBadge.setTypeface(Typeface.DEFAULT_BOLD);
                qBadge.setPadding(dp(d, 7), dp(d, 3), dp(d, 7), dp(d, 3));
                GradientDrawable qBg = new GradientDrawable();
                qBg.setColor(C_BG_CHIP);
                qBg.setCornerRadius(dp(d, 7));
                qBg.setStroke(dp1, C_STROKE_CHIP);
                qBadge.setBackground(qBg);
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                qlp.leftMargin = dp(d, 10);
                qlp.rightMargin = dp(d, 10);
                row.addView(qBadge, qlp);
            }

            final TextView playIcon = new TextView(act);
            playIcon.setText("▶");
            playIcon.setTextColor(C_TEXT_MUTED);
            playIcon.setTextSize(12f);
            row.addView(playIcon);

            row.setOnFocusChangeListener((v, has) -> {
                rbg.setColor(has ? C_BG_CARD_FOCUS : C_BG_CARD);
                rbg.setStroke(has ? dp2 : dp1, has ? C_GOLD_LIGHT : C_STROKE_IDLE);
                playIcon.setTextColor(has ? C_GOLD_LIGHT : C_TEXT_MUTED);
            });

            row.setOnClickListener(v -> {
                pick.dismiss();
                Intent i = new Intent(act, PlayerActivity.class);
                i.putExtra("title", ch.name);
                i.putExtra("url", ch.url);
                i.putExtra("type", 0);
                i.putExtra("group", ch.grp != null ? ch.grp : "");
                i.putExtra("logo", ch.logo != null ? ch.logo : "");
                act.startActivity(i);
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(d, 560), dp(d, 60));
            lp.bottomMargin = dp(d, 8);
            listCol.addView(row, lp);
            if (firstBtn == null) firstBtn = row;
        }
        sv.addView(listCol);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.min(dp(d, 340), dp(d, options.size() * 68))));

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
        tv.setClickable(true);
        disableDefaultHighlight(tv);
        tv.setTextSize(12.5f);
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
            bg.setStroke(dp(d, hasFocus ? 2 : 1), hasFocus ? C_GOLD_LIGHT : C_STROKE_IDLE);
            tv.setTextColor(hasFocus ? Color.WHITE : C_PILL0_TEXT);
        }
    }

    private static int dp(float d, int v) { return Math.round(v * d); }
}
