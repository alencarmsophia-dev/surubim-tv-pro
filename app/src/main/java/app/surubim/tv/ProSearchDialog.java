package app.surubim.tv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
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
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Busca Global Integrada — SURUBIM TV Pro (v1.6.4):
 * - Integrada diretamente ao lado do ProSidebarView real (menu lateral sempre acessível na esquerda!)
 * - Sem histórico de buscas anteriores (limpo e privado)
 * - Título limpo "O que vamos assistir hoje?" sem caixa/botão
 * - Filtros editoriais proporcionais e bem espaçados (Tudo · Filmes · Séries · Ao Vivo) acessíveis por cima do teclado e dos cartazes
 * - Teclado compacto minimalista + grade 4 colunas Cinema com moldura dupla
 */
public class ProSearchDialog {

    public interface OnItemPicked {
        void onPick(CatalogDb.Item it);
    }

    public static final class EmbeddedController {
        public final View rootView;
        private final Runnable focusInitialAction;
        private final Runnable refreshAction;
        private final Runnable destroyAction;

        EmbeddedController(View rootView, Runnable focusInitialAction, Runnable refreshAction, Runnable destroyAction) {
            this.rootView = rootView;
            this.focusInitialAction = focusInitialAction;
            this.refreshAction = refreshAction;
            this.destroyAction = destroyAction;
        }

        public void focusInitial() { if (focusInitialAction != null) focusInitialAction.run(); }
        public void refresh() { if (refreshAction != null) refreshAction.run(); }
        public void destroy() { if (destroyAction != null) destroyAction.run(); }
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

    public static EmbeddedController createEmbedded(final Activity act, final Runnable onOpenSidebar, final OnItemPicked onPick) {
        // Limpa qualquer histórico antigo de pesquisas anteriores
        try { ApiClient.prefs(act).edit().remove("pro_recent_searches").apply(); } catch (Exception ignored) {}

        final Handler h = new Handler(Looper.getMainLooper());
        final Interpolator interp = (Build.VERSION.SDK_INT >= 21)
                ? new PathInterpolator(0.22f, 1f, 0.36f, 1f)
                : new DecelerateInterpolator(2.0f);
        final StringBuilder query = new StringBuilder();
        final int[] filterType = { -1 }; // -1=Tudo, 1=Filmes, 2=Séries, 0=Ao Vivo
        final View[] firstGridCardRef = { null };
        final View[] firstKeyRef = { null };

        int screenW = act.getResources().getDisplayMetrics().widthPixels;
        int railW = dp(act, 68);
        int leftW = dp(act, 214);
        int colGap = dp(act, 24);
        int padL = dp(act, 18);
        int padR = dp(act, 28);
        int rightAvail = Math.max(dp(act, 440), screenW - railW - padL - leftW - colGap - padR);
        final int cardMargin = dp(act, 6);
        final int gridPadH = dp(act, 10);
        final int cardW = Math.max(dp(act, 112), Math.min(dp(act, 152), (rightAvail - (gridPadH * 2) - (cardMargin * 8)) / 4));
        final int cardH = Math.round(cardW * 1.46f);

        final LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(padL, dp(act, 20), padR, dp(act, 14));

        // ==================== COLUNA ESQUERDA: TECLADO COMPACTO MINIMALISTA ====================
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, dp(act, 4), colGap, 0);
        root.addView(leftCol, new LinearLayout.LayoutParams(leftW + colGap, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView tvTyped = new TextView(act);
        tvTyped.setText("Digite letras...");
        tvTyped.setTextColor(Color.parseColor("#64748B"));
        tvTyped.setTextSize(15f);
        tvTyped.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTyped.setSingleLine(true);
        tvTyped.setEllipsize(TextUtils.TruncateAt.START);
        tvTyped.setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 8));
        leftCol.addView(tvTyped);

        View typedLine = new View(act);
        typedLine.setBackgroundColor(Color.parseColor("#2AFFFFFF"));
        LinearLayout.LayoutParams tllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1));
        tllp.bottomMargin = dp(act, 14);
        leftCol.addView(typedLine, tllp);

        // ==================== COLUNA DIREITA: TÍTULO FIXO + ABAS PROPORCIONAIS + GRADE ====================
        LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        root.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Cabeçalho limpo: Título fixo à esquerda + contagem discreta à direita (sem espremer os filtros!)
        LinearLayout headerRow = new LinearLayout(act);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(act, 6), 0, dp(act, 8), dp(act, 8));

        TextView tvHeadline = new TextView(act);
        tvHeadline.setText(HEADLINE_FIXED);
        tvHeadline.setTextColor(Color.parseColor("#F8FAFC"));
        tvHeadline.setTextSize(22f);
        tvHeadline.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        headerRow.addView(tvHeadline, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView tvStatus = new TextView(act);
        tvStatus.setText("Em destaque");
        tvStatus.setTextColor(Color.parseColor("#7C8BA1"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        headerRow.addView(tvStatus, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightCol.addView(headerRow);

        // Barra de filtros editoriais bem proporcionada (espaçamento generoso, sem corte, 100% funcional)
        LinearLayout tabsRow = new LinearLayout(act);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_VERTICAL);
        tabsRow.setClipChildren(false);
        tabsRow.setClipToPadding(false);
        tabsRow.setPadding(dp(act, 6), dp(act, 2), dp(act, 6), dp(act, 10));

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
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(act, 18), dp(act, 8), dp(act, 18), dp(act, 7));
            tab.setMinimumHeight(dp(act, 38));
            tab.setFocusable(true);
            tab.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) tab.setDefaultFocusHighlightEnabled(false);

            final TextView lbl = new TextView(act);
            lbl.setText(fLabels[i]);
            lbl.setTextSize(13.5f);
            lbl.setIncludeFontPadding(false);
            lbl.setSingleLine(true);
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
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (idx > 0 && tabWraps[idx - 1] != null) tabWraps[idx - 1].requestFocus();
                    else if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (idx < fLabels.length - 1 && tabWraps[idx + 1] != null) tabWraps[idx + 1].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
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
            if (i > 0) tlp.leftMargin = dp(act, 14);
            tabsRow.addView(tab, tlp);
        }
        rightCol.addView(tabsRow);

        // ScrollView com recorte limpo para os cards não vazarem sobre os filtros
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
                    if (ft == -1) {
                        res.addAll(db.queryPage(1, null, 12, 0));
                        res.addAll(db.queryPage(2, null, 12, 0));
                    } else if (ft == 1) {
                        res.addAll(db.queryPage(1, null, 24, 0));
                    } else if (ft == 2) {
                        res.addAll(db.queryPage(2, null, 24, 0));
                    } else if (ft == 0) {
                        res.addAll(db.queryPage(0, null, 24, 0));
                    }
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
                final String filterName = (ft == 1) ? "Filmes" : (ft == 2) ? "Séries" : (ft == 0) ? "Ao Vivo" : "Catálogo";
                h.post(() -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    grid.removeAllViews();
                    gridScroll.scrollTo(0, 0);
                    firstGridCardRef[0] = null;
                    if (finalRes.isEmpty()) {
                        tvStatus.setText(q.isEmpty() ? "Sincronizando..." : (filterName + " · Sem resultados"));
                        return;
                    }
                    tvStatus.setText(q.isEmpty()
                            ? (filterName + " em destaque")
                            : (filterName + " · " + finalRes.size() + " encontrado(s)"));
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
                                int activeTabIdx = 0;
                                for (int k = 0; k < fVals.length; k++) if (fVals[k] == filterType[0]) activeTabIdx = k;
                                if (tabWraps[activeTabIdx] != null) tabWraps[activeTabIdx].requestFocus();
                                return true;
                            }
                            int totalShown = Math.min(finalRes.size(), 28);
                            int lastRowStart = ((totalShown - 1) / 4) * 4;
                            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && idx >= lastRowStart) {
                                return true; // Trava na última linha da busca — nunca escapa para o menu!
                            }
                            return false;
                        });
                        card.setOnClickListener(v -> {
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

        // Teclado 6x6 100% determinístico em todas as 4 direções (zero fuga de foco!)
        GridLayout kb = new GridLayout(act);
        kb.setColumnCount(6);
        int keySz = Math.min(dp(act, 32), (leftW - dp(act, 18)) / 6);
        final TextView[] keyBtns = new TextView[KEYS.length];
        final TextView bSpace = makeMinimalKeyBtn(act, "Espaço", interp);
        final TextView bDel = makeMinimalKeyBtn(act, "⌫", interp);
        final TextView bClr = makeMinimalKeyBtn(act, "Limpar", interp);

        for (int i = 0; i < KEYS.length; i++) {
            final int kIdx = i;
            final String ch = KEYS[i];
            TextView keyBtn = makeMinimalKeyBtn(act, ch, interp);
            keyBtns[i] = keyBtn;
            keyBtn.setOnClickListener(v -> {
                if (query.length() < 32) {
                    query.append(ch);
                    doSearch[0].run();
                }
            });
            keyBtn.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                int col = kIdx % 6;
                int row = kIdx / 6;
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (col > 0) keyBtns[kIdx - 1].requestFocus();
                    else if (onOpenSidebar != null) onOpenSidebar.run();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (col < 5) keyBtns[kIdx + 1].requestFocus();
                    else if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (row > 0) keyBtns[kIdx - 6].requestFocus();
                    else if (tabWraps[0] != null) tabWraps[0].requestFocus();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (row < 5) keyBtns[kIdx + 6].requestFocus();
                    else if (col < 2) bSpace.requestFocus();
                    else if (col < 4) bDel.requestFocus();
                    else bClr.requestFocus();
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

        // Linha minimalista: Espaço / Apagar / Limpar (100% determinística)
        LinearLayout actRow = new LinearLayout(act);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, dp(act, 12), 0, dp(act, 6));

        bSpace.setOnClickListener(v -> {
            if (query.length() > 0 && query.charAt(query.length() - 1) != ' ') {
                query.append(' ');
                doSearch[0].run();
            }
        });
        bSpace.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { if (onOpenSidebar != null) onOpenSidebar.run(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { bDel.requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { keyBtns[30].requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            return false;
        });
        actRow.addView(bSpace, new LinearLayout.LayoutParams(0, dp(act, 32), 1.15f));

        bDel.setOnClickListener(v -> {
            if (query.length() > 0) {
                query.deleteCharAt(query.length() - 1);
                doSearch[0].run();
            }
        });
        bDel.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { bSpace.requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { bClr.requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { keyBtns[32].requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            return false;
        });
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, dp(act, 32), 0.85f);
        delLp.leftMargin = dp(act, 4);
        actRow.addView(bDel, delLp);

        bClr.setOnClickListener(v -> {
            query.setLength(0);
            doSearch[0].run();
        });
        bClr.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { bDel.requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) { keyBtns[34].requestFocus(); return true; }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            return false;
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(act, 32), 1f);
        clrLp.leftMargin = dp(act, 4);
        actRow.addView(bClr, clrLp);
        leftCol.addView(actRow);

        return new EmbeddedController(
                root,
                () -> { if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus(); },
                () -> { if (doSearch[0] != null) doSearch[0].run(); },
                () -> h.removeCallbacksAndMessages(null)
        );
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
        bg.setCornerRadius(dp(act, 99));
        if (focused) {
            bg.setColor(Color.parseColor("#FFFFFF"));
            lbl.setTextColor(Color.parseColor("#05070C"));
        } else if (selected) {
            bg.setColor(Color.parseColor("#16FFFFFF"));
            bg.setStroke(dp(act, 1), Color.parseColor("#28FFFFFF"));
            lbl.setTextColor(Color.parseColor("#FFFFFF"));
        } else {
            bg.setColor(Color.TRANSPARENT);
            lbl.setTextColor(Color.parseColor("#8B9BB4"));
        }
        tab.setBackground(bg);

        GradientDrawable lg = new GradientDrawable();
        lg.setCornerRadius(dp(act, 99));
        if (selected && !focused) {
            lg.setColor(Color.parseColor("#E8BC66"));
            uline.setAlpha(1f);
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

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
