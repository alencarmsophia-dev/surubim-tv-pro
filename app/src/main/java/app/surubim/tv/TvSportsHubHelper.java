package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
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

/**
 * Central de Jogos para Fire TV (v3.17):
 * - Ultra-leve (Dialog fullscreen, zero Activity extra no Manifest, zero polling em background)
 * - Cortina de abertura limpa com a logo S oficial do Surubim
 * - Aba 1: Jogos de Hoje em grade widescreen de 2 colunas 100% DPAD
 * - Aba 2: Campeonatos em Split View Mestre-Detalhe (Esquerda = Ligas, Direita = Jogos Pendentes)
 * - OK em qualquer jogo abre seletor rápido dos canais correspondentes direto no PlayerActivity!
 */
public class TvSportsHubHelper {

    public static void open(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (ProfileManager.isKidsMode(act)) return;
        final float d = act.getResources().getDisplayMetrics().density;
        final Handler h = new Handler(Looper.getMainLooper());
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setOnDismissListener(d0 -> h.removeCallbacksAndMessages(null));

        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#07090E"));

        // ===== CONTEÚDO PRINCIPAL WIDESCREEN =====
        final LinearLayout main = new LinearLayout(act);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(d, 34), dp(d, 22), dp(d, 34), dp(d, 20));
        main.setAlpha(0f);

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
        tvTtl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleCol.addView(tvTtl);

        final TextView tvSub = new TextView(act);
        tvSub.setText("Jogos de hoje, campeonatos e acesso rápido aos canais");
        tvSub.setTextColor(Color.parseColor("#8A94A6"));
        tvSub.setTextSize(12f);
        titleCol.addView(tvSub);
        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView liveBadge = new TextView(act);
        liveBadge.setText("AGENDA ESPORTIVA");
        liveBadge.setTextColor(Color.parseColor("#E8BE68"));
        liveBadge.setTextSize(11f);
        liveBadge.setTypeface(Typeface.DEFAULT_BOLD);
        liveBadge.setPadding(dp(d, 12), dp(d, 6), dp(d, 12), dp(d, 6));
        final GradientDrawable lbBg = new GradientDrawable();
        lbBg.setColor(Color.parseColor("#111726"));
        lbBg.setCornerRadius(dp(d, 16));
        lbBg.setStroke(dp(d, 1), Color.parseColor("#44D9A441"));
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
        div.setBackgroundColor(Color.parseColor("#1AFFFFFF"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 1));
        dlp.bottomMargin = dp(d, 16);
        main.addView(div, dlp);

        // Container do corpo (alterna entre Aba Hoje e Split View Campeonatos)
        final FrameLayout bodyWrap = new FrameLayout(act);
        main.addView(bodyWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(main, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== CORTINA LIMPA DE ABERTURA (Logo S oficial + spinner dourado) =====
        final FrameLayout curtain = new FrameLayout(act);
        curtain.setBackgroundColor(Color.parseColor("#07090E"));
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

        final TvSportsGuideHelper.GuideData[] holder = {new TvSportsGuideHelper.GuideData()};
        final int[] curTab = {0};

        final Runnable[] renderBody = new Runnable[1];
        renderBody[0] = () -> {
            styleTvPill(tabToday, d, curTab[0] == 0 ? 2 : 1, tabToday.hasFocus());
            styleTvPill(tabLeagues, d, curTab[0] == 1 ? 2 : 1, tabLeagues.hasFocus());
            bodyWrap.removeAllViews();

            if (curTab[0] == 0) {
                renderTodayGrid(act, d, bodyWrap, holder[0], m -> openChannelsForMatch(act, dlg, m));
            } else {
                renderLeaguesSplitView(act, d, bodyWrap, holder[0].leagues, m -> openChannelsForMatch(act, dlg, m));
            }
        };

        tabToday.setOnClickListener(v -> { curTab[0] = 0; renderBody[0].run(); });
        tabLeagues.setOnClickListener(v -> { curTab[0] = 1; renderBody[0].run(); });

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dlg.show();

        final boolean[] apiDone = {false};
        final boolean[] minDone = {false};
        final boolean[] revealed = {false};

        Runnable tryReveal = () -> {
            if (revealed[0] || !dlg.isShowing() || !apiDone[0] || !minDone[0]) return;
            revealed[0] = true;
            int liveCnt = 0;
            for (TvSportsGuideHelper.Match m : holder[0].matches) if ("live".equals(m.status)) liveCnt++;
            if (liveCnt > 0) {
                liveBadge.setText("●  " + liveCnt + " AO VIVO");
                liveBadge.setTextColor(Color.parseColor("#34D399"));
                lbBg.setStroke(dp(d, 1), Color.parseColor("#8834D399"));
            } else {
                liveBadge.setText(holder[0].matches.size() > 0 ? (holder[0].matches.size() + " JOGOS HOJE") : "PRÓXIMAS RODADAS");
            }
            renderBody[0].run();
            main.animate().alpha(1f).setDuration(240).start();
            curtain.animate().alpha(0f).setDuration(260).withEndAction(() -> {
                curtain.setVisibility(View.GONE);
                tabToday.requestFocus();
            }).start();
        };

        h.postDelayed(() -> { minDone[0] = true; tryReveal.run(); }, 1500L);
        h.postDelayed(() -> { apiDone[0] = true; minDone[0] = true; tryReveal.run(); }, 6500L);

        TvSportsGuideHelper.fetchAsync(data -> {
            if (data != null) holder[0] = data;
            apiDone[0] = true;
            tryReveal.run();
        });
    }

    private interface MatchPick { void onPick(TvSportsGuideHelper.Match m); }

    private static void renderTodayGrid(Activity act, float d, FrameLayout parent, TvSportsGuideHelper.GuideData data, MatchPick onPick) {
        ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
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
            emp.setTextColor(Color.parseColor("#9BA5B8"));
            emp.setTextSize(15f);
            emp.setGravity(Gravity.CENTER);
            emp.setPadding(dp(d, 24), dp(d, 60), dp(d, 24), dp(d, 60));
            col.addView(emp);
        } else {
            TextView lbl = new TextView(act);
            lbl.setText(fallbackWeek ? "PRÓXIMOS JOGOS DA SEMANA  ·  PRESSIONE OK PARA ASSISTIR" : "JOGOS DE HOJE  ·  PRESSIONE OK PARA ABRIR OS CANAIS");
            lbl.setTextColor(Color.parseColor("#D9A441"));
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
        parent.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static void renderLeaguesSplitView(Activity act, float d, FrameLayout parent, List<TvSportsGuideHelper.League> leagues, MatchPick onPick) {
        LinearLayout split = new LinearLayout(act);
        split.setOrientation(LinearLayout.HORIZONTAL);

        // Painel Esquerdo (34%): Lista de Campeonatos
        ScrollView leftSv = new ScrollView(act);
        leftSv.setVerticalScrollBarEnabled(false);
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, dp(d, 2), dp(d, 12), dp(d, 14));
        leftSv.addView(leftCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Painel Direito (66%): Jogos do Campeonato selecionado
        ScrollView rightSv = new ScrollView(act);
        rightSv.setVerticalScrollBarEnabled(false);
        final LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(d, 12), dp(d, 2), dp(d, 2), dp(d, 14));
        rightSv.addView(rightCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        split.addView(leftSv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.36f));
        split.addView(rightSv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.64f));

        final int[] selIdx = {0};
        final Runnable[] renderRight = new Runnable[1];
        renderRight[0] = () -> {
            rightCol.removeAllViews();
            if (leagues == null || leagues.isEmpty()) return;
            TvSportsGuideHelper.League lg = leagues.get(Math.min(selIdx[0], leagues.size() - 1));

            TextView rTtl = new TextView(act);
            rTtl.setText(lg.name);
            rTtl.setTextColor(Color.WHITE);
            rTtl.setTextSize(19f);
            rTtl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            rightCol.addView(rTtl);

            TextView rCh = new TextView(act);
            rCh.setText("Onde assistir: " + lg.channelsText());
            rCh.setTextColor(Color.parseColor("#E8BE68"));
            rCh.setTextSize(12.5f);
            rCh.setPadding(0, dp(d, 2), 0, dp(d, 14));
            rightCol.addView(rCh);

            if (lg.upcoming.isEmpty()) {
                TextView emp = new TextView(act);
                emp.setText("Sem partidas pendentes nos próximos 7 dias para este campeonato.");
                emp.setTextColor(Color.parseColor("#8A94A6"));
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

        if (leagues != null) {
            for (int i = 0; i < leagues.size(); i++) {
                final int idx = i;
                final TvSportsGuideHelper.League lg = leagues.get(i);
                LinearLayout item = new LinearLayout(act);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(d, 14), dp(d, 12), dp(d, 14), dp(d, 12));
                item.setFocusable(true);
                item.setClickable(true);
                final GradientDrawable ibg = new GradientDrawable();
                ibg.setColor(Color.parseColor(lg.liveCount > 0 ? "#0E1E19" : "#0D1322"));
                ibg.setCornerRadius(dp(d, 12));
                ibg.setStroke(dp(d, 1), Color.parseColor(lg.liveCount > 0 ? "#5534D399" : "#22FFFFFF"));
                item.setBackground(ibg);

                TextView nm = new TextView(act);
                nm.setText(lg.shortName != null && !lg.shortName.isEmpty() ? lg.shortName : lg.name);
                nm.setTextColor(Color.WHITE);
                nm.setTextSize(14f);
                nm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                nm.setMaxLines(1);
                nm.setEllipsize(TextUtils.TruncateAt.END);
                item.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView cnt = new TextView(act);
                if (lg.liveCount > 0) {
                    cnt.setText("● " + lg.liveCount);
                    cnt.setTextColor(Color.parseColor("#34D399"));
                } else if (lg.upcomingCount > 0) {
                    cnt.setText(lg.upcomingCount + (lg.upcomingCount == 1 ? " jogo" : " jogos"));
                    cnt.setTextColor(Color.parseColor("#E8BE68"));
                } else {
                    cnt.setText("Agenda");
                    cnt.setTextColor(Color.parseColor("#7D879C"));
                }
                cnt.setTextSize(11f);
                cnt.setTypeface(Typeface.DEFAULT_BOLD);
                item.addView(cnt);

                item.setOnFocusChangeListener((v, has) -> {
                    ibg.setColor(Color.parseColor(has ? "#1A2540" : (lg.liveCount > 0 ? "#0E1E19" : "#0D1322")));
                    ibg.setStroke(dp(d, has ? 2 : 1), Color.parseColor(has ? "#D9A441" : (lg.liveCount > 0 ? "#5534D399" : "#22FFFFFF")));
                    if (has && selIdx[0] != idx) {
                        selIdx[0] = idx;
                        renderRight[0].run();
                    }
                });
                item.setOnClickListener(v -> {
                    selIdx[0] = idx;
                    renderRight[0].run();
                });

                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.bottomMargin = dp(d, 8);
                leftCol.addView(item, ilp);
            }
        }

        renderRight[0].run();
        parent.addView(split, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static LinearLayout makeTvMatchCard(Activity act, float d, final TvSportsGuideHelper.Match m, boolean showDate, final MatchPick onPick) {
        final boolean isLive = "live".equals(m.status);
        final LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(d, 16), dp(d, 13), dp(d, 16), dp(d, 13));
        card.setFocusable(true);
        card.setClickable(true);

        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(isLive ? "#0D1E19" : "#0D1322"));
        bg.setCornerRadius(dp(d, 14));
        bg.setStroke(dp(d, 1), Color.parseColor(isLive ? "#6634D399" : "#22FFFFFF"));
        card.setBackground(bg);

        card.setOnFocusChangeListener((v, has) -> {
            bg.setColor(Color.parseColor(has ? "#18233B" : (isLive ? "#0D1E19" : "#0D1322")));
            bg.setStroke(dp(d, has ? 2 : 1), Color.parseColor(has ? "#E8BE68" : (isLive ? "#6634D399" : "#22FFFFFF")));
            v.animate().scaleX(has ? 1.02f : 1f).scaleY(has ? 1.02f : 1f).setDuration(110).start();
        });

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView tvLg = new TextView(act);
        tvLg.setText(m.league);
        tvLg.setTextColor(Color.parseColor("#9BA5B8"));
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
        tvSt.setTextColor(Color.parseColor(isLive ? "#34D399" : (isPost ? "#94A3B8" : "#E8BE68")));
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
        tvTeams.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTeams.setMaxLines(1);
        tvTeams.setEllipsize(TextUtils.TruncateAt.END);
        tvTeams.setPadding(0, dp(d, 6), 0, dp(d, 4));
        card.addView(tvTeams);

        if (m.venue != null && !m.venue.isEmpty()) {
            TextView tvV = new TextView(act);
            tvV.setText(m.venue);
            tvV.setTextColor(Color.parseColor("#7D879C"));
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
        tvCh.setTextColor(Color.parseColor("#D9A441"));
        tvCh.setTextSize(12f);
        tvCh.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        bot.addView(tvCh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvGo = new TextView(act);
        tvGo.setText("Assistir ›");
        tvGo.setTextColor(Color.parseColor("#E6ECF6"));
        tvGo.setTextSize(11.5f);
        bot.addView(tvGo);
        card.addView(bot);

        card.setOnClickListener(v -> { if (onPick != null) onPick.onPick(m); });
        return card;
    }

    /**
     * Ao apertar OK em um jogo na Fire TV, busca canais esportivos correspondentes no CatalogDb
     * e mostra um seletor rápido para dar Play direto no PlayerActivity!
     */
    private static void openChannelsForMatch(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m) {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(act);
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
                String qTrim = q.trim();
                String qNorm = java.text.Normalizer.normalize(qTrim, java.text.Normalizer.Form.NFD)
                        .replaceAll("\\p{InCombiningDiacriticalMarks}+", "").toLowerCase(Locale.ROOT).trim();
                List<String> terms = new ArrayList<>();
                terms.add(qTrim);
                if (!qNorm.equalsIgnoreCase(qTrim)) terms.add(qNorm);
                String qComp = qNorm.replaceAll("[^a-z0-9]", "");
                if (qComp.length() >= 3 && !terms.contains(qComp)) terms.add(qComp);
                if (qNorm.contains("caze")) { terms.add("cazetv"); terms.add("caze tv"); terms.add("caze"); terms.add("casimiro"); terms.add("cazetv 1"); terms.add("cazetv 2"); terms.add("cazetv 3"); }
                else if (qNorm.contains("sportv") || qNorm.equals("stv")) { terms.add("sportv"); terms.add("sport tv"); terms.add("stv"); terms.add("sportv 1"); }
                else if (qNorm.contains("premiere") || qNorm.equals("pfc")) { terms.add("premiere"); terms.add("pfc"); terms.add("premiere clubes"); terms.add("premiere fc"); }
                else if (qNorm.contains("disney") || qNorm.contains("star+")) { terms.add("disney+"); terms.add("disney plus"); terms.add("disney"); terms.add("star+"); terms.add("star plus"); }
                else if (qNorm.contains("paramount")) { terms.add("paramount+"); terms.add("paramount plus"); terms.add("paramount"); }
                else if (qNorm.contains("prime") || qNorm.contains("amazon")) { terms.add("prime video"); terms.add("amazon prime"); terms.add("amazon"); terms.add("prime"); }
                else if (qNorm.contains("ge tv") || qNorm.contains("getv") || qNorm.contains("globo esporte")) { terms.add("ge tv"); terms.add("getv"); terms.add("globo esporte"); terms.add("globoesporte"); terms.add("globoplay"); terms.add("globo"); }
                else if (qNorm.contains("globo")) { terms.add("globo"); terms.add("tv globo"); terms.add("globo sp"); terms.add("globo rj"); terms.add("ge tv"); terms.add("getv"); terms.add("globoplay"); }
                else if (qNorm.contains("goat")) { terms.add("canal goat"); terms.add("goat"); terms.add("goat tv"); }
                else if (qNorm.contains("bandsports") || qNorm.contains("band sports")) { terms.add("bandsports"); terms.add("band sports"); }
                else if (qNorm.equals("band")) { terms.add("band"); terms.add("bandeirantes"); terms.add("tv band"); }
                else if (qNorm.contains("sbt")) { terms.add("sbt"); terms.add("sbt sports"); terms.add("sbt+"); }
                else if (qNorm.contains("redetv") || qNorm.contains("rede tv")) { terms.add("redetv"); terms.add("rede tv"); }
                else if (qNorm.contains("record")) { terms.add("record"); terms.add("record tv"); terms.add("record news"); }
                else if (qNorm.contains("sportynet") || qNorm.contains("nosso futebol")) { terms.add("sportynet"); terms.add("sporty net"); terms.add("nosso futebol"); }
                else if (qNorm.contains("xsports") || qNorm.contains("x sports")) { terms.add("xsports"); terms.add("x sports"); }
                else if (qNorm.contains("apple tv") || qNorm.equals("mls")) { terms.add("apple tv"); terms.add("appletv"); terms.add("mls"); }
                else if (qNorm.contains("espn brasil")) { terms.add("espn"); terms.add("espn brasil"); terms.add("espn 2"); }
                else if (qNorm.contains("espn extra")) { terms.add("espn extra"); terms.add("espn 6"); }
                else if (qNorm.contains("espn 4") || qNorm.equals("espn4")) { terms.add("espn 4"); terms.add("espn4"); terms.add("fox sports"); }
                else if (qNorm.contains("espn 5") || qNorm.equals("espn5")) { terms.add("espn 5"); terms.add("espn5"); terms.add("fox sports 2"); }
                else if (qNorm.equals("tnt") || qNorm.equals("max") || qNorm.equals("space")) { terms.add("tnt"); terms.add("tnt sports"); terms.add("max"); terms.add("hbo max"); terms.add("space"); }
                else if (qNorm.contains("combate") || qNorm.contains("ufc")) { terms.add("combate"); terms.add("ufc"); terms.add("ufc fight pass"); }
                else if (qNorm.contains("nba")) { terms.add("nba"); terms.add("nba league pass"); terms.add("nba tv"); }
                else if (qNorm.contains("dazn")) { terms.add("dazn"); }
                else if (qNorm.contains("nsports") || qNorm.contains("n sports")) { terms.add("nsports"); terms.add("n sports"); }
                else if (qNorm.contains("desimpedidos")) { terms.add("desimpedidos"); }
                else if (qNorm.contains("tv brasil")) { terms.add("tv brasil"); }

                List<CatalogDb.Item> hits = new ArrayList<>();
                for (String term : terms) {
                    if (term != null && term.length() >= 3) hits.addAll(db.searchByType(0, term, 10));
                }
                int perNetwork = 0;
                boolean qHasNum = qNorm.matches(".*\\d.*");
                for (CatalogDb.Item it : hits) {
                    if (it.url == null || it.name == null) continue;
                    String lowName = java.text.Normalizer.normalize(it.name, java.text.Normalizer.Form.NFD)
                            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "").toLowerCase(Locale.ROOT).trim();
                    if (lowName.matches("^(24h|24\\s*h|24\\s*horas)\\b.*")) continue;
                    String grpLow = it.grp == null ? "" : java.text.Normalizer.normalize(it.grp, java.text.Normalizer.Form.NFD)
                            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "").toLowerCase(Locale.ROOT);
                    if (grpLow.contains("24h") || grpLow.contains("24 horas") || grpLow.contains("infantil") || grpLow.contains("religios")) continue;
                    if (qHasNum && !lowName.contains(qNorm) && !lowName.replaceAll("[^a-z0-9]", "").contains(qComp)) {
                        if (!(qNorm.contains("espn 4") && lowName.contains("fox sports"))) continue;
                    }
                    String baseKey = lowName.replaceAll("\\b(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p|alt|backup|bkp)\\b", "")
                            .replaceAll("\\s+", " ").trim();
                    if (!seenNames.add(baseKey) || !seen.add(it.url)) continue;
                    found.add(it);
                    perNetwork++;
                    if (perNetwork >= 6 || found.size() >= 20) break;
                }
                if (found.size() >= 20) break;
            }

            // Se nenhum canal nomeado bateu na lista do cliente, tenta fallback por nome do confronto/time (ex: PPV/Eventos)
            if (found.isEmpty() && !fallbackTeamQueries.isEmpty()) {
                for (String fq : fallbackTeamQueries) {
                    if (fq == null || fq.trim().length() < 4) continue;
                    List<CatalogDb.Item> fHits = db.searchByType(0, fq.trim(), 8);
                    for (CatalogDb.Item it : fHits) {
                        if (it.url == null || it.name == null) continue;
                        String grpLow = it.grp == null ? "" : it.grp.toLowerCase(Locale.ROOT);
                        if (grpLow.contains("24h") || grpLow.contains("infantil") || grpLow.contains("religios")) continue;
                        if (seen.add(it.url)) found.add(it);
                        if (found.size() >= 10) break;
                    }
                    if (found.size() >= 10) break;
                }
            }

            act.runOnUiThread(() -> {
                if (act.isFinishing() || act.isDestroyed()) return;
                if (found.isEmpty()) {
                    parentDlg.dismiss();
                    Toast.makeText(act, "Abrindo canais Ao Vivo...", Toast.LENGTH_SHORT).show();
                    Intent i = new Intent(act, MainActivity.class);
                    i.putExtra("category_type", 0);
                    act.startActivity(i);
                    return;
                }
                showChannelPickerModal(act, parentDlg, m, found);
            });
        });
    }

    private static void showChannelPickerModal(final Activity act, final Dialog parentDlg, final TvSportsGuideHelper.Match m, final List<CatalogDb.Item> channels) {
        final float d = act.getResources().getDisplayMetrics().density;
        final Dialog pick = new Dialog(act);
        pick.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(d, 24), dp(d, 20), dp(d, 24), dp(d, 20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#0B101B"));
        bg.setCornerRadius(dp(d, 18));
        bg.setStroke(dp(d, 1), Color.parseColor("#44D9A441"));
        box.setBackground(bg);

        TextView ey = new TextView(act);
        ey.setText("ESCOLHER CANAL PARA ASSISTIR");
        ey.setTextColor(Color.parseColor("#D9A441"));
        ey.setTextSize(10.5f);
        ey.setLetterSpacing(0.15f);
        ey.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(ey);

        TextView ttl = new TextView(act);
        ttl.setText(m.home + " × " + m.away);
        ttl.setTextColor(Color.WHITE);
        ttl.setTextSize(18f);
        ttl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        ttl.setPadding(0, dp(d, 3), 0, dp(d, 14));
        box.addView(ttl);

        ScrollView sv = new ScrollView(act);
        LinearLayout listCol = new LinearLayout(act);
        listCol.setOrientation(LinearLayout.VERTICAL);
        View firstBtn = null;

        for (final CatalogDb.Item ch : channels) {
            String nowProg = TvEpgHelper.getNow(ch.name);
            String btnLbl = (nowProg != null && !nowProg.isEmpty()) ? (ch.name + "  ·  Agora: " + nowProg) : ch.name;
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

    private static TextView makeTvPill(Activity act, float d, String text, final int tier) {
        final TextView tv = new TextView(act);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setFocusable(true);
        tv.setClickable(true);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", tier == 2 ? Typeface.BOLD : Typeface.NORMAL));
        tv.setPadding(dp(d, 18), 0, dp(d, 18), 0);
        styleTvPill(tv, d, tier, false);
        tv.setOnFocusChangeListener((v, has) -> styleTvPill(tv, d, tier, has));
        return tv;
    }

    private static void styleTvPill(TextView tv, float d, int tier, boolean hasFocus) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(d, 20));
        if (tier == 2) {
            bg.setColor(Color.parseColor(hasFocus ? "#F3C767" : "#D9A441"));
            bg.setStroke(hasFocus ? dp(d, 2) : 0, Color.WHITE);
            tv.setTextColor(Color.parseColor("#120E08"));
        } else if (tier == 1) {
            bg.setColor(Color.parseColor(hasFocus ? "#1E2B46" : "#131B2C"));
            bg.setStroke(dp(d, hasFocus ? 2 : 1), Color.parseColor(hasFocus ? "#E8BE68" : "#2A354B"));
            tv.setTextColor(Color.parseColor("#F1F5FA"));
        } else {
            bg.setColor(Color.parseColor(hasFocus ? "#1A2336" : "#0D1322"));
            bg.setStroke(dp(d, hasFocus ? 2 : 1), Color.parseColor(hasFocus ? "#D9A441" : "#22FFFFFF"));
            tv.setTextColor(Color.parseColor(hasFocus ? "#FFFFFF" : "#B8C4D8"));
        }
        tv.setBackground(bg);
    }

    private static int dp(float d, int v) { return Math.round(v * d); }
}
