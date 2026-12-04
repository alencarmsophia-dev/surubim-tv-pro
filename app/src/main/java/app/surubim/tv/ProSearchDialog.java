package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Busca Global Cinema Pro — SURUBIM TV Pro (v1.6.3):
 * - Barra lateral esquerda preservada (68dp, logo S dourada + Voltar) mantendo continuidade do menu
 * - Título limpo "O que vamos assistir hoje?" sem caixa/botão genérico
 * - Teclado compacto minimalista sem bordas pesadas (foco branco nítido estilo Apple TV+ / Max)
 * - Filtros editoriais em abas horizontais com filete dourado (sem botões genéricos)
 * - Grade 4 colunas dinâmica + moldura dupla Cinema + pilha Voltar preservada
 */
public class ProSearchDialog {

    public interface OnItemPicked {
        void onPick(CatalogDb.Item it);
    }

    private static final String HEADLINE_FIXED = "O que vamos assistir hoje?";

    private static final String[] KEYS = {
            "A","B","C","D","E","F",
            "G","H","I","J","K","L",
            "M","N","O","P","Q","R",
            "S","T","U","V","W","X",
            "Y","Z","1","2","3","4",
            "5","6","7","8","9","0"
    };

    public static void show(final Activity act, final OnItemPicked onPick) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#05070C")));
        }

        final Handler h = new Handler(Looper.getMainLooper());
        final Interpolator interp = (Build.VERSION.SDK_INT >= 21)
                ? new PathInterpolator(0.22f, 1f, 0.36f, 1f)
                : new DecelerateInterpolator(2.0f);
        final StringBuilder query = new StringBuilder();
        final int[] filterType = { -1 }; // -1=Tudo, 1=Filmes, 2=Séries, 0=Ao Vivo
        final View[] firstGridCardRef = { null };
        final View[] firstKeyRef = { null };
        final View[] railBackRef = { null };

        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        int railW = dp(act, 68);
        int leftW = dp(act, 218);
        int colGap = dp(act, 24);
        int padR = dp(act, 28);
        int rightAvail = Math.max(dp(act, 440), screenW - railW - dp(act, 16) - leftW - colGap - padR);
        final int cardMargin = dp(act, 6);
        final int gridPadH = dp(act, 10);
        final int cardW = Math.max(dp(act, 112), Math.min(dp(act, 152), (rightAvail - (gridPadH * 2) - (cardMargin * 8)) / 4));
        final int cardH = Math.round(cardW * 1.46f);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));

        // ==================== RAIL LATERAL PRESERVADO (68dp — CONTINUIDADE DO MENU) ====================
        LinearLayout rail = new LinearLayout(act);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setBackgroundColor(Color.parseColor("#080C15"));
        rail.setPadding(0, dp(act, 22), 0, dp(act, 22));

        ImageView railLogo = new ImageView(act);
        railLogo.setImageResource(R.drawable.ic_brand_s_gold);
        railLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams rllp = new LinearLayout.LayoutParams(dp(act, 30), dp(act, 30));
        rllp.bottomMargin = dp(act, 34);
        rail.addView(railLogo, rllp);

        final TextView railBack = new TextView(act);
        railBack.setText("←");
        railBack.setGravity(Gravity.CENTER);
        railBack.setTextSize(19f);
        railBack.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        railBack.setFocusable(true);
        railBack.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) railBack.setDefaultFocusHighlightEnabled(false);
        styleRailBtn(act, railBack, false);
        railBack.setOnFocusChangeListener((v, has) -> styleRailBtn(act, railBack, has));
        railBack.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
                return true;
            }
            if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                return true;
            }
            return false;
        });
        railBack.setOnClickListener(v -> dlg.dismiss());
        railBackRef[0] = railBack;
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(dp(act, 42), dp(act, 42));
        rblp.bottomMargin = dp(act, 14);
        rail.addView(railBack, rblp);

        // Indicador visual discreto da busca ativa na barra lateral
        View activeDot = new View(act);
        GradientDrawable adBg = new GradientDrawable();
        adBg.setShape(GradientDrawable.OVAL);
        adBg.setColor(Color.parseColor("#E8BC66"));
        activeDot.setBackground(adBg);
        rail.addView(activeDot, new LinearLayout.LayoutParams(dp(act, 6), dp(act, 6)));

        root.addView(rail, new LinearLayout.LayoutParams(railW, ViewGroup.LayoutParams.MATCH_PARENT));

        View railDivider = new View(act);
        railDivider.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        root.addView(railDivider, new LinearLayout.LayoutParams(dp(act, 1), ViewGroup.LayoutParams.MATCH_PARENT));

        // ==================== ÁREA PRINCIPAL DA BUSCA ====================
        LinearLayout contentWrap = new LinearLayout(act);
        contentWrap.setOrientation(LinearLayout.HORIZONTAL);
        contentWrap.setPadding(dp(act, 18), dp(act, 20), padR, dp(act, 14));
        root.addView(contentWrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // ==================== COLUNA ESQUERDA: TECLADO COMPACTO MINIMALISTA ====================
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, dp(act, 4), colGap, 0);
        contentWrap.addView(leftCol, new LinearLayout.LayoutParams(leftW + colGap, ViewGroup.LayoutParams.MATCH_PARENT));

        // Campo tipográfico minimalista do que está sendo digitado (só filete inferior, sem caixa pesada)
        final TextView tvTyped = new TextView(act);
        tvTyped.setText("Digite letras...");
        tvTyped.setTextColor(Color.parseColor("#64748B"));
        tvTyped.setTextSize(15f);
        tvTyped.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTyped.setSingleLine(true);
        tvTyped.setEllipsize(TextUtils.TruncateAt.START);
        tvTyped.setPadding(dp(act, 4), dp(act, 2), dp(act, 4), dp(act, 8));
        leftCol.addView(tvTyped);

        View typedLine = new View(act);
        typedLine.setBackgroundColor(Color.parseColor("#2AFFFFFF"));
        LinearLayout.LayoutParams tllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1));
        tllp.bottomMargin = dp(act, 14);
        leftCol.addView(typedLine, tllp);

        // ==================== COLUNA DIREITA: TÍTULO FIXO + ABAS EDITORIAIS + GRADE ====================
        LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        contentWrap.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Título fixo limpo — SEM caixa/botão, puramente tipográfico
        TextView tvHeadline = new TextView(act);
        tvHeadline.setText(HEADLINE_FIXED);
        tvHeadline.setTextColor(Color.parseColor("#F8FAFC"));
        tvHeadline.setTextSize(22f);
        tvHeadline.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHeadline.setPadding(dp(act, 6), 0, 0, dp(act, 10));
        rightCol.addView(tvHeadline);

        // Abas editoriais horizontais (Tudo · Filmes · Séries · Ao Vivo) com filete dourado — ZERO botões genéricos!
        LinearLayout tabsRow = new LinearLayout(act);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_VERTICAL);
        tabsRow.setPadding(dp(act, 4), 0, 0, dp(act, 8));

        final String[] fLabels = { "Tudo", "Filmes", "Séries", "Ao Vivo" };
        final int[] fVals = { -1, 1, 2, 0 };
        final LinearLayout[] tabWraps = new LinearLayout[fLabels.length];
        final TextView[] tabTexts = new TextView[fLabels.length];
        final View[] tabLines = new View[fLabels.length];

        final Runnable[] doSearch = new Runnable[1];
        final Runnable[] pendingRun = new Runnable[1];

        for (int i = 0; i < fLabels.length; i++) {
            final int idx = i;
            final LinearLayout tab = new LinearLayout(act);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.setPadding(dp(act, 12), dp(act, 5), dp(act, 12), dp(act, 4));
            tab.setFocusable(true);
            tab.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) tab.setDefaultFocusHighlightEnabled(false);

            final TextView lbl = new TextView(act);
            lbl.setText(fLabels[i]);
            lbl.setTextSize(13.5f);
            lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tab.addView(lbl);

            final View uline = new View(act);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(act, 24), dp(act, 2));
            ulp.topMargin = dp(act, 5);
            tab.addView(uline, ulp);

            tabWraps[i] = tab;
            tabTexts[i] = lbl;
            tabLines[i] = uline;

            tab.setOnFocusChangeListener((v, has) -> styleEditorialTab(act, tab, lbl, uline, filterType[0] == fVals[idx], has));
            tab.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && idx == 0) {
                    if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                    return true;
                }
                return false;
            });
            tab.setOnClickListener(v -> {
                filterType[0] = fVals[idx];
                for (int k = 0; k < tabWraps.length; k++) {
                    styleEditorialTab(act, tabWraps[k], tabTexts[k], tabLines[k], filterType[0] == fVals[k], tabWraps[k].hasFocus());
                }
                if (doSearch[0] != null) doSearch[0].run();
            });
            styleEditorialTab(act, tab, lbl, uline, filterType[0] == fVals[i], false);

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) tlp.leftMargin = dp(act, 6);
            tabsRow.addView(tab, tlp);
        }

        final TextView tvStatus = new TextView(act);
        tvStatus.setText("Em destaque");
        tvStatus.setTextColor(Color.parseColor("#64748B"));
        tvStatus.setTextSize(12f);
        tvStatus.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stlp.rightMargin = dp(act, 8);
        tabsRow.addView(tvStatus, stlp);
        rightCol.addView(tabsRow);

        // Histórico das últimas 6 buscas recentes
        final HorizontalScrollView histScroll = new HorizontalScrollView(act);
        histScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout histRow = new LinearLayout(act);
        histRow.setOrientation(LinearLayout.HORIZONTAL);
        histRow.setPadding(dp(act, 4), dp(act, 2), dp(act, 8), dp(act, 6));
        histScroll.addView(histRow);
        histScroll.setVisibility(View.GONE);
        rightCol.addView(histScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ScrollView com recorte limpo
        final ScrollView gridScroll = new ScrollView(act);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gridScroll.setClipChildren(true);
        gridScroll.setClipToPadding(true);

        final GridLayout grid = new GridLayout(act);
        grid.setColumnCount(4);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(gridPadH, dp(act, 10), gridPadH, dp(act, 28));
        gridScroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightCol.addView(gridScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        doSearch[0] = () -> {
            final String q = query.toString().trim();
            final int ft = filterType[0];
            if (q.isEmpty()) {
                tvTyped.setText("Digite letras...");
                tvTyped.setTextColor(Color.parseColor("#64748B"));
            } else {
                tvTyped.setText(q);
                tvTyped.setTextColor(Color.parseColor("#F8FAFC"));
            }

            if (pendingRun[0] != null) h.removeCallbacks(pendingRun[0]);
            pendingRun[0] = () -> AppExecutors.io(() -> {
                CatalogDb db = CatalogDb.get(act);
                List<CatalogDb.Item> res = new ArrayList<>();
                if (q.isEmpty()) {
                    if (ft == -1 || ft == 1) res.addAll(db.queryPage(1, null, 12, 0));
                    if (ft == -1 || ft == 2) res.addAll(db.queryPage(2, null, 12, 0));
                    if (ft == 0) res.addAll(db.queryPage(0, null, 16, 0));
                } else {
                    if (ft == -1) {
                        res.addAll(db.searchByType(1, q, 12));
                        res.addAll(db.searchByType(2, q, 12));
                        res.addAll(db.searchByType(0, q, 8));
                    } else {
                        res.addAll(db.searchByType(ft, q, 28));
                    }
                }
                final List<CatalogDb.Item> finalRes = res;
                h.post(() -> {
                    if (!dlg.isShowing()) return;
                    grid.removeAllViews();
                    gridScroll.scrollTo(0, 0);
                    firstGridCardRef[0] = null;
                    if (finalRes.isEmpty()) {
                        tvStatus.setText(q.isEmpty() ? "Sincronizando..." : "Sem resultados");
                        return;
                    }
                    tvStatus.setText(q.isEmpty() ? "Em destaque" : (finalRes.size() + " encontrado(s)"));
                    for (int i = 0; i < finalRes.size() && i < 28; i++) {
                        final int idx = i;
                        final CatalogDb.Item it = finalRes.get(i);
                        final FrameLayout card = new FrameLayout(act);
                        card.setFocusable(true);
                        card.setClickable(true);
                        card.setBackgroundColor(Color.parseColor("#101624"));
                        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                        if (Build.VERSION.SDK_INT >= 21) {
                            card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                                @Override public void getOutline(View v, android.graphics.Outline o) {
                                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(act, 10));
                                }
                            });
                            card.setClipToOutline(true);
                        }
                        styleCardCinema(act, card, false, interp);

                        ImageView img = new ImageView(act);
                        img.setScaleType(it.type == 0 ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                        img.setBackgroundColor(Color.parseColor("#101624"));
                        card.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                        String cleanName = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                        if (it.type == 0) {
                            if (it.logo != null && !it.logo.isEmpty()) ImageLoader.get(act).load(it.logo, img);
                        } else {
                            TmdbClient.loadProPoster(act, it.type, cleanName, it.grp, it.logo, img);
                        }

                        View grad = new View(act);
                        grad.setBackground(new GradientDrawable(
                                GradientDrawable.Orientation.BOTTOM_TOP,
                                new int[]{ Color.parseColor("#EB05070C"), Color.parseColor("#0005070C") }
                        ));
                        card.addView(grad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 52), Gravity.BOTTOM));

                        TextView lbl = new TextView(act);
                        lbl.setText(CatalogDb.stripYear2000(cleanName));
                        lbl.setTextColor(Color.parseColor("#F8FAFC"));
                        lbl.setTextSize(11.5f);
                        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                        lbl.setMaxLines(1);
                        lbl.setEllipsize(TextUtils.TruncateAt.END);
                        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
                        llp.leftMargin = dp(act, 8);
                        llp.rightMargin = dp(act, 8);
                        llp.bottomMargin = dp(act, 8);
                        card.addView(lbl, llp);

                        card.setOnFocusChangeListener((v, has) -> {
                            styleCardCinema(act, card, has, interp);
                            if (has) smoothEnsureVisible(gridScroll, card, dp(act, 18));
                        });
                        card.setOnKeyListener((v, keyCode, ev) -> {
                            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && idx % 4 == 0) {
                                if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
                                return true;
                            }
                            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && (idx % 4 == 3 || idx == Math.min(finalRes.size(), 28) - 1)) {
                                return true;
                            }
                            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && idx < 4) {
                                if (tabWraps[0] != null) tabWraps[0].requestFocus();
                                return true;
                            }
                            return false;
                        });
                        card.setOnClickListener(v -> {
                            saveRecentSearch(act, query.toString().trim());
                            renderRecentChips(act, histScroll, histRow, query, doSearch[0]);
                            if (onPick != null) onPick.onPick(it);
                        });

                        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                        glp.width = cardW;
                        glp.height = cardH;
                        glp.setMargins(cardMargin, cardMargin, cardMargin, cardMargin);
                        grid.addView(card, glp);
                        if (i == 0) firstGridCardRef[0] = card;
                    }
                });
            });
            h.postDelayed(pendingRun[0], q.isEmpty() ? 0L : 170L);
        };

        // Teclado 6x6 compacto e minimalista (sem caixas cinzas pesadas — estilo Apple TV+ / Max!)
        GridLayout kb = new GridLayout(act);
        kb.setColumnCount(6);
        int keySz = Math.min(dp(act, 32), (leftW - dp(act, 18)) / 6);
        for (int i = 0; i < KEYS.length; i++) {
            final int kIdx = i;
            final String ch = KEYS[i];
            TextView keyBtn = makeMinimalKeyBtn(act, ch, interp);
            keyBtn.setOnClickListener(v -> {
                if (query.length() < 32) {
                    query.append(ch);
                    doSearch[0].run();
                }
            });
            keyBtn.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && kIdx % 6 == 5) {
                    if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && kIdx % 6 == 0) {
                    if (railBackRef[0] != null) railBackRef[0].requestFocus();
                    return true;
                }
                return false;
            });
            GridLayout.LayoutParams klp = new GridLayout.LayoutParams();
            klp.width = keySz;
            klp.height = keySz;
            klp.setMargins(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
            kb.addView(keyBtn, klp);
            if (i == 0) firstKeyRef[0] = keyBtn;
        }
        leftCol.addView(kb);

        // Linha minimalista: Espaço / Apagar / Limpar
        LinearLayout actRow = new LinearLayout(act);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, dp(act, 12), 0, dp(act, 6));

        TextView bSpace = makeMinimalKeyBtn(act, "Espaço", interp);
        bSpace.setOnClickListener(v -> {
            if (query.length() > 0 && query.charAt(query.length() - 1) != ' ') {
                query.append(' ');
                doSearch[0].run();
            }
        });
        bSpace.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (railBackRef[0] != null) railBackRef[0].requestFocus();
                return true;
            }
            return false;
        });
        actRow.addView(bSpace, new LinearLayout.LayoutParams(0, dp(act, 32), 1.15f));

        TextView bDel = makeMinimalKeyBtn(act, "⌫", interp);
        bDel.setOnClickListener(v -> {
            if (query.length() > 0) {
                query.deleteCharAt(query.length() - 1);
                doSearch[0].run();
            }
        });
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, dp(act, 32), 0.85f);
        delLp.leftMargin = dp(act, 4);
        actRow.addView(bDel, delLp);

        TextView bClr = makeMinimalKeyBtn(act, "Limpar", interp);
        bClr.setOnClickListener(v -> {
            query.setLength(0);
            doSearch[0].run();
        });
        bClr.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(act, 32), 1f);
        clrLp.leftMargin = dp(act, 4);
        actRow.addView(bClr, clrLp);
        leftCol.addView(actRow);

        dlg.setOnDismissListener(d -> h.removeCallbacksAndMessages(null));
        dlg.setContentView(root);
        dlg.show();
        renderRecentChips(act, histScroll, histRow, query, doSearch[0]);
        if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
        doSearch[0].run();
    }

    private static void smoothEnsureVisible(ScrollView sv, View child, int pad) {
        if (sv == null || child == null) return;
        int top = child.getTop();
        int bot = child.getBottom();
        int curY = sv.getScrollY();
        int h = sv.getHeight();
        if (h <= 0) return;
        if (top - pad < curY) {
            sv.smoothScrollTo(0, Math.max(0, top - pad));
        } else if (bot + pad > curY + h) {
            sv.smoothScrollTo(0, Math.max(0, bot + pad - h));
        }
    }

    private static void styleRailBtn(Activity act, TextView tv, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (focused) {
            g.setColor(Color.parseColor("#FFFFFF"));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else {
            g.setColor(Color.parseColor("#14FFFFFF"));
            tv.setTextColor(Color.parseColor("#CBD5E1"));
        }
        tv.setBackground(g);
    }

    private static TextView makeMinimalKeyBtn(Activity act, String txt, Interpolator interp) {
        final TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(txt.length() > 1 ? 10.5f : 13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        styleMinimalKey(act, tv, false, interp);
        tv.setOnFocusChangeListener((v, has) -> styleMinimalKey(act, tv, has, interp));
        return tv;
    }

    private static void styleMinimalKey(Activity act, TextView tv, boolean focused, Interpolator interp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(act, 99));
        if (focused) {
            gd.setColor(Color.parseColor("#FFFFFF"));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else {
            gd.setColor(Color.TRANSPARENT);
            tv.setTextColor(Color.parseColor("#CBD5E1"));
        }
        tv.setBackground(gd);
        tv.animate().scaleX(focused ? 1.12f : 1f).scaleY(focused ? 1.12f : 1f)
                .setDuration(130L).setInterpolator(interp).start();
    }

    private static void styleEditorialTab(Activity act, LinearLayout tab, TextView lbl, View uline, boolean selected, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(act, 8));
        bg.setColor(focused ? Color.parseColor("#24FFFFFF") : Color.TRANSPARENT);
        tab.setBackground(bg);

        if (focused) {
            lbl.setTextColor(Color.parseColor("#FFFFFF"));
        } else if (selected) {
            lbl.setTextColor(Color.parseColor("#F8FAFC"));
        } else {
            lbl.setTextColor(Color.parseColor("#7C8BA1"));
        }

        GradientDrawable lg = new GradientDrawable();
        lg.setCornerRadius(dp(act, 99));
        if (selected) {
            lg.setColor(Color.parseColor("#E8BC66"));
            uline.setAlpha(1f);
        } else if (focused) {
            lg.setColor(Color.parseColor("#88FFFFFF"));
            uline.setAlpha(0.7f);
        } else {
            lg.setColor(Color.TRANSPARENT);
            uline.setAlpha(0f);
        }
        uline.setBackground(lg);
    }

    private static void styleCardCinema(Activity act, FrameLayout card, boolean focused, Interpolator interp) {
        int rad = dp(act, 10);
        if (Build.VERSION.SDK_INT >= 23) {
            if (focused) {
                GradientDrawable innerGap = new GradientDrawable();
                innerGap.setColor(Color.TRANSPARENT);
                innerGap.setCornerRadius(rad);
                innerGap.setStroke(dp(act, 4), Color.parseColor("#E605070C"));

                GradientDrawable outerRing = new GradientDrawable();
                outerRing.setColor(Color.TRANSPARENT);
                outerRing.setCornerRadius(rad);
                outerRing.setStroke(Math.max(2, Math.round(2.5f * act.getResources().getDisplayMetrics().density)), Color.parseColor("#FFFFFF"));

                LayerDrawable ld = new LayerDrawable(new Drawable[]{ innerGap, outerRing });
                card.setForeground(ld);
            } else {
                GradientDrawable idle = new GradientDrawable();
                idle.setColor(Color.TRANSPARENT);
                idle.setCornerRadius(rad);
                idle.setStroke(dp(act, 1), Color.parseColor("#18FFFFFF"));
                card.setForeground(idle);
            }
        }
        card.animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f)
                .setDuration(180L).setInterpolator(interp).start();
        if (Build.VERSION.SDK_INT >= 21) card.setZ(focused ? 14f : 1f);
    }

    private static void saveRecentSearch(Activity act, String q) {
        if (q == null || q.length() < 2) return;
        android.content.SharedPreferences sp = ApiClient.prefs(act);
        String raw = sp.getString("pro_recent_searches", "");
        List<String> list = new ArrayList<>();
        list.add(q);
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split("\\|")) {
                String t = s.trim();
                if (!t.isEmpty() && !t.equalsIgnoreCase(q) && list.size() < 6) list.add(t);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("|");
            sb.append(list.get(i));
        }
        sp.edit().putString("pro_recent_searches", sb.toString()).apply();
    }

    private static void renderRecentChips(final Activity act, HorizontalScrollView scroll, LinearLayout row,
                                          final StringBuilder query, final Runnable onRun) {
        row.removeAllViews();
        String raw = ApiClient.prefs(act).getString("pro_recent_searches", "");
        if (raw == null || raw.trim().isEmpty()) {
            scroll.setVisibility(View.GONE);
            return;
        }
        String[] parts = raw.split("\\|");
        int added = 0;
        for (String p : parts) {
            final String term = p.trim();
            if (term.isEmpty()) continue;
            final TextView chip = new TextView(act);
            chip.setText("↺  " + term);
            chip.setTextSize(11.5f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setPadding(dp(act, 11), dp(act, 5), dp(act, 11), dp(act, 5));
            chip.setFocusable(true);
            chip.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) chip.setDefaultFocusHighlightEnabled(false);
            final Runnable paint = () -> {
                boolean f = chip.hasFocus();
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(act, 99));
                g.setColor(Color.parseColor(f ? "#FFFFFF" : "#12FFFFFF"));
                chip.setTextColor(Color.parseColor(f ? "#05070C" : "#94A3B8"));
                chip.setBackground(g);
            };
            paint.run();
            chip.setOnFocusChangeListener((v, has) -> paint.run());
            chip.setOnClickListener(v -> {
                query.setLength(0);
                query.append(term);
                if (onRun != null) onRun.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (added > 0) lp.leftMargin = dp(act, 8);
            row.addView(chip, lp);
            added++;
        }
        scroll.setVisibility(added > 0 ? View.VISIBLE : View.GONE);
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
