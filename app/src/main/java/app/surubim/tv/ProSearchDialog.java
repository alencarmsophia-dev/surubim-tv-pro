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
 * Busca Global Cinema Pro — SURUBIM TV Pro (v1.5.2):
 * - Largura dinâmica das 4 colunas calculada pela tela (zero corte à direita)
 * - Filtros em cápsulas 2x2 elegantes e compactas (zero corte embaixo)
 * - Moldura dupla Cinema no foreground dos cards + ScrollView com recorte limpo
 * - Mantém a busca aberta ao entrar em um título: Voltar retorna exatamente aos resultados
 */
public class ProSearchDialog {

    public interface OnItemPicked {
        void onPick(CatalogDb.Item it);
    }

    private static final String PLACEHOLDER = "O que vamos assistir hoje?";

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

        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        int padH = dp(act, 30);
        int leftW = dp(act, 272);
        int colGap = dp(act, 22);
        int rightAvail = Math.max(dp(act, 420), screenW - (padH * 2) - leftW - colGap);
        final int cardMargin = dp(act, 6);
        final int gridPadH = dp(act, 10);
        final int cardW = Math.max(dp(act, 108), Math.min(dp(act, 146), (rightAvail - (gridPadH * 2) - (cardMargin * 8)) / 4));
        final int cardH = Math.round(cardW * 1.46f);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(padH, dp(act, 22), padH, dp(act, 18));

        // ==================== COLUNA ESQUERDA: TECLADO + FILTROS 2x2 ====================
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, 0, colGap, 0);
        root.addView(leftCol, new LinearLayout.LayoutParams(leftW + colGap, ViewGroup.LayoutParams.MATCH_PARENT));

        // ==================== COLUNA DIREITA: BARRA CINEMA + GRADE 4 COLUNAS ====================
        LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        root.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout queryBox = new LinearLayout(act);
        queryBox.setOrientation(LinearLayout.HORIZONTAL);
        queryBox.setGravity(Gravity.CENTER_VERTICAL);
        queryBox.setPadding(dp(act, 18), dp(act, 11), dp(act, 18), dp(act, 11));
        GradientDrawable qbBg = new GradientDrawable();
        qbBg.setCornerRadius(dp(act, 14));
        qbBg.setColor(Color.parseColor("#0E1422"));
        qbBg.setStroke(dp(act, 1), Color.parseColor("#2AFFFFFF"));
        queryBox.setBackground(qbBg);

        final TextView tvQuery = new TextView(act);
        tvQuery.setText(PLACEHOLDER);
        tvQuery.setTextColor(Color.parseColor("#7C8BA1"));
        tvQuery.setTextSize(17.5f);
        tvQuery.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvQuery.setSingleLine(true);
        tvQuery.setEllipsize(TextUtils.TruncateAt.END);
        queryBox.addView(tvQuery, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams qblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qblp.bottomMargin = dp(act, 8);
        rightCol.addView(queryBox, qblp);

        final TextView tvStatus = new TextView(act);
        tvStatus.setText("Em destaque no seu catálogo");
        tvStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setPadding(dp(act, 4), 0, 0, dp(act, 6));
        rightCol.addView(tvStatus);

        // Histórico das últimas 6 buscas recentes
        final HorizontalScrollView histScroll = new HorizontalScrollView(act);
        histScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout histRow = new LinearLayout(act);
        histRow.setOrientation(LinearLayout.HORIZONTAL);
        histRow.setPadding(dp(act, 2), dp(act, 2), dp(act, 8), dp(act, 8));
        histScroll.addView(histRow);
        histScroll.setVisibility(View.GONE);
        rightCol.addView(histScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ScrollView com recorte limpo para os cards de cima nunca vazarem sobre o cabeçalho
        final ScrollView gridScroll = new ScrollView(act);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gridScroll.setClipChildren(true);
        gridScroll.setClipToPadding(true);

        final GridLayout grid = new GridLayout(act);
        grid.setColumnCount(4);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(gridPadH, dp(act, 12), gridPadH, dp(act, 28));
        gridScroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightCol.addView(gridScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] doSearch = new Runnable[1];
        final Runnable[] pendingRun = new Runnable[1];

        doSearch[0] = () -> {
            final String q = query.toString().trim();
            final int ft = filterType[0];
            if (q.isEmpty()) {
                tvQuery.setText(PLACEHOLDER);
                tvQuery.setTextColor(Color.parseColor("#7C8BA1"));
            } else {
                tvQuery.setText(q);
                tvQuery.setTextColor(Color.parseColor("#F8FAFC"));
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
                        tvStatus.setText(q.isEmpty() ? "Catálogo ainda sincronizando..." : ("Nenhum resultado para \"" + q + "\""));
                        return;
                    }
                    tvStatus.setText(q.isEmpty() ? "Em destaque no seu catálogo" : (finalRes.size() + " resultado(s) para \"" + q + "\""));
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
                                return true; // Trava borda direita sem saltar de linha
                            }
                            return false;
                        });
                        // Mantém a busca aberta para Voltar retornar exatamente aos resultados!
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

        // Teclado 6x6 compacto (cabe inteiro com folga vertical junto dos filtros!)
        GridLayout kb = new GridLayout(act);
        kb.setColumnCount(6);
        int keyW = (leftW - dp(act, 24)) / 6;
        int keyH = dp(act, 34);
        for (int i = 0; i < KEYS.length; i++) {
            final int kIdx = i;
            final String ch = KEYS[i];
            TextView keyBtn = makeKeyBtn(act, ch);
            keyBtn.setOnClickListener(v -> {
                if (query.length() < 32) {
                    query.append(ch);
                    doSearch[0].run();
                }
            });
            if (kIdx % 6 == 5) {
                keyBtn.setOnKeyListener((v, keyCode, ev) -> {
                    if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                        return true;
                    }
                    return false;
                });
            }
            GridLayout.LayoutParams klp = new GridLayout.LayoutParams();
            klp.width = keyW;
            klp.height = keyH;
            klp.setMargins(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
            kb.addView(keyBtn, klp);
            if (i == 0) firstKeyRef[0] = keyBtn;
        }
        leftCol.addView(kb);

        // Linha Espaço / Apagar / Limpar
        LinearLayout actRow = new LinearLayout(act);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, dp(act, 8), 0, dp(act, 14));

        TextView bSpace = makeKeyBtn(act, "Espaço");
        bSpace.setOnClickListener(v -> {
            if (query.length() > 0 && query.charAt(query.length() - 1) != ' ') {
                query.append(' ');
                doSearch[0].run();
            }
        });
        actRow.addView(bSpace, new LinearLayout.LayoutParams(0, dp(act, 36), 1.1f));

        TextView bDel = makeKeyBtn(act, "⌫");
        bDel.setOnClickListener(v -> {
            if (query.length() > 0) {
                query.deleteCharAt(query.length() - 1);
                doSearch[0].run();
            }
        });
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, dp(act, 36), 0.9f);
        delLp.leftMargin = dp(act, 5);
        actRow.addView(bDel, delLp);

        TextView bClr = makeKeyBtn(act, "Limpar");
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
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(act, 36), 1f);
        clrLp.leftMargin = dp(act, 5);
        actRow.addView(bClr, clrLp);
        leftCol.addView(actRow);

        // Filtros em cápsulas 2x2 estilo Cinema (nunca cortam embaixo, foco nítido e elegante!)
        TextView fTitle = new TextView(act);
        fTitle.setText("EXPLORAR POR");
        fTitle.setTextColor(Color.parseColor("#7C8BA1"));
        fTitle.setTextSize(10.5f);
        fTitle.setLetterSpacing(0.12f);
        fTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        fTitle.setPadding(dp(act, 2), 0, 0, dp(act, 8));
        leftCol.addView(fTitle);

        GridLayout filterGrid = new GridLayout(act);
        filterGrid.setColumnCount(2);
        final String[] fLabels = { "Tudo", "Filmes", "Séries", "Ao Vivo" };
        final int[] fVals = { -1, 1, 2, 0 };
        final TextView[] fBtns = new TextView[fLabels.length];
        int fBtnW = (leftW - dp(act, 10)) / 2;

        for (int i = 0; i < fLabels.length; i++) {
            final int idx = i;
            final TextView fb = new TextView(act);
            fb.setText(fLabels[i]);
            fb.setTextSize(13f);
            fb.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            fb.setGravity(Gravity.CENTER);
            fb.setFocusable(true);
            fb.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) fb.setDefaultFocusHighlightEnabled(false);
            fBtns[i] = fb;
            fb.setOnFocusChangeListener((v, has) -> styleFilterCapsule(act, fb, filterType[0] == fVals[idx], has, interp));
            fb.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && (idx % 2 == 1)) {
                    if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && idx >= 2) {
                    return true; // Trava inferior nos filtros
                }
                return false;
            });
            fb.setOnClickListener(v -> {
                filterType[0] = fVals[idx];
                for (int k = 0; k < fBtns.length; k++) {
                    styleFilterCapsule(act, fBtns[k], filterType[0] == fVals[k], fBtns[k].hasFocus(), interp);
                }
                doSearch[0].run();
            });
            styleFilterCapsule(act, fb, filterType[0] == fVals[i], false, interp);
            GridLayout.LayoutParams flp = new GridLayout.LayoutParams();
            flp.width = fBtnW;
            flp.height = dp(act, 36);
            flp.setMargins(idx % 2 == 1 ? dp(act, 6) : 0, 0, 0, dp(act, 6));
            filterGrid.addView(fb, flp);
        }
        leftCol.addView(filterGrid);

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

    private static TextView makeKeyBtn(Activity act, String txt) {
        final TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(txt.length() > 1 ? 11f : 13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        styleKey(act, tv, false);
        tv.setOnFocusChangeListener((v, has) -> styleKey(act, tv, has));
        return tv;
    }

    private static void styleKey(Activity act, TextView tv, boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(act, 8));
        if (focused) {
            gd.setColor(Color.parseColor("#FFFFFF"));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else {
            gd.setColor(Color.parseColor("#111726"));
            gd.setStroke(dp(act, 1), Color.parseColor("#1EFFFFFF"));
            tv.setTextColor(Color.parseColor("#E2E8F0"));
        }
        tv.setBackground(gd);
    }

    private static void styleFilterCapsule(Activity act, TextView tv, boolean selected, boolean focused, Interpolator interp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(act, 99));
        if (focused) {
            gd.setColor(Color.parseColor("#FFFFFF"));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else if (selected) {
            gd.setColor(Color.parseColor("#24E8BC66"));
            gd.setStroke(dp(act, 1), Color.parseColor("#AAE8BC66"));
            tv.setTextColor(Color.parseColor("#F6DA93"));
        } else {
            gd.setColor(Color.parseColor("#111726"));
            gd.setStroke(dp(act, 1), Color.parseColor("#1CFFFFFF"));
            tv.setTextColor(Color.parseColor("#CBD5E1"));
        }
        tv.setBackground(gd);
        tv.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                .setDuration(150L).setInterpolator(interp).start();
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
            chip.setTextSize(12f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6));
            chip.setFocusable(true);
            chip.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) chip.setDefaultFocusHighlightEnabled(false);
            final Runnable paint = () -> {
                boolean f = chip.hasFocus();
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(act, 99));
                g.setColor(Color.parseColor(f ? "#FFFFFF" : "#14FFFFFF"));
                g.setStroke(dp(act, 1), Color.parseColor(f ? "#FFFFFF" : "#22FFFFFF"));
                chip.setTextColor(Color.parseColor(f ? "#05070C" : "#CBD5E1"));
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
