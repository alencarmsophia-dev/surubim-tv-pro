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
 * Busca Global Integrada — SURUBIM TV Pro (v1.7.0):
 * - Aba nativa isolada ao lado do ProSidebarView real (menu lateral sempre acessível na esquerda)
 * - Sem histórico de buscas anteriores
 * - Topo da coluna direita limpo: apenas "O que vamos assistir hoje?" + grade de cartazes 4 colunas
 * - Filtros (Tudo, Filmes, Séries, Ao Vivo) abaixo do teclado estilo Netflix TV em grade 2x2 de largura fixa (impossível cortar texto)
 * - Navegação DPAD 100% determinística nas 4 direções em todo o teclado, ações, filtros e cartazes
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

        // ==================== COLUNA ESQUERDA: TECLADO + AÇÕES + FILTROS ABAIXO (ESTILO NETFLIX) ====================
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
        tllp.bottomMargin = dp(act, 12);
        leftCol.addView(typedLine, tllp);

        // ==================== COLUNA DIREITA: TÍTULO LIMPO + GRADE 4 COLUNAS ====================
        LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        root.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout headerRow = new LinearLayout(act);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(act, 6), 0, dp(act, 8), dp(act, 12));

        TextView tvHeadline = new TextView(act);
        tvHeadline.setText(HEADLINE_FIXED);
        tvHeadline.setTextColor(Color.parseColor("#F8FAFC"));
        tvHeadline.setTextSize(22f);
        tvHeadline.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        headerRow.addView(tvHeadline, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView tvStatus = new TextView(act);
        tvStatus.setText("Catálogo em destaque");
        tvStatus.setTextColor(Color.parseColor("#7C8BA1"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        headerRow.addView(tvStatus, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightCol.addView(headerRow);

        final ScrollView gridScroll = new ScrollView(act);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gridScroll.setClipChildren(true);
        gridScroll.setClipToPadding(true);

        final GridLayout grid = new GridLayout(act);
        grid.setColumnCount(4);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(gridPadH, dp(act, 8), gridPadH, dp(act, 28));
        gridScroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightCol.addView(gridScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] doSearch = new Runnable[1];
        final Runnable[] pendingRun = new Runnable[1];
        final int[] searchEpoch = { 0 };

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
            final int myEpoch = ++searchEpoch[0];
            pendingRun[0] = () -> AppExecutors.io(() -> {
                if (searchEpoch[0] != myEpoch) return;
                CatalogDb db = CatalogDb.get(act);
                final boolean kidsMode = ProfileManager.isKidsMode(act);
                List<CatalogDb.Item> res = new ArrayList<>();
                if (q.isEmpty()) {
                    if (ft == -1) {
                        res.addAll(db.queryPage(1, null, kidsMode ? 80 : 12, 0));
                        res.addAll(db.queryPage(2, null, kidsMode ? 80 : 12, 0));
                    } else if (ft == 1) {
                        res.addAll(db.queryPage(1, null, kidsMode ? 120 : 24, 0));
                    } else if (ft == 2) {
                        res.addAll(db.queryPage(2, null, kidsMode ? 120 : 24, 0));
                    } else if (ft == 0 && !kidsMode) {
                        res.addAll(db.queryPage(0, null, 24, 0));
                    }
                } else {
                    if (ft == -1) {
                        res.addAll(db.searchByType(1, q, kidsMode ? 40 : 12));
                        res.addAll(db.searchByType(2, q, kidsMode ? 40 : 12));
                        if (!kidsMode) res.addAll(db.searchByType(0, q, 8));
                    } else if (ft != 0 || !kidsMode) {
                        res.addAll(db.searchByType(ft, q, kidsMode ? 60 : 28));
                    }
                }
                final List<CatalogDb.Item> finalRes = kidsMode ? KidsContentFilter.filterList(act, res) : AdultContentFilter.filterList(act, res);
                final String filterName = (ft == 1) ? "Filmes" : (ft == 2) ? "Séries" : (ft == 0) ? "Ao Vivo" : "Catálogo";
                h.post(() -> {
                    if (act.isFinishing() || act.isDestroyed() || searchEpoch[0] != myEpoch) return;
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
                                return true; // Topo limpo da grade — nunca escapa!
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
            h.postDelayed(pendingRun[0], q.isEmpty() ? 0L : (AppExecutors.isLowMemoryDevice() ? 240L : 170L));
        };

        // Teclado 6x6 100% determinístico em todas as 4 direções
        GridLayout kb = new GridLayout(act);
        kb.setColumnCount(6);
        int keySz = Math.min(dp(act, 32), (leftW - dp(act, 18)) / 6);
        final TextView[] keyBtns = new TextView[KEYS.length];
        final TextView bSpace = makeMinimalKeyBtn(act, "Espaço", interp);
        final TextView bDel = makeMinimalKeyBtn(act, "⌫", interp);
        final TextView bClr = makeMinimalKeyBtn(act, "Limpar", interp);

        // Referências para os 4 filtros abaixo do teclado (estilo Netflix TV)
        final String[] fLabels = { "Tudo", "Filmes", "Séries", "Ao Vivo" };
        final int[] fVals = { -1, 1, 2, 0 };
        final TextView[] filterBtns = new TextView[4];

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

        // Linha minimalista: Espaço / Apagar / Limpar
        LinearLayout actRow = new LinearLayout(act);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, dp(act, 10), 0, dp(act, 10));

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
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { if (filterBtns[0] != null) filterBtns[0].requestFocus(); return true; }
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
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { if (filterBtns[0] != null) filterBtns[0].requestFocus(); return true; }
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
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { if (filterBtns[1] != null) filterBtns[1].requestFocus(); return true; }
            return false;
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(act, 32), 1f);
        clrLp.leftMargin = dp(act, 4);
        actRow.addView(bClr, clrLp);
        leftCol.addView(actRow);

        // ==================== FILTROS ABAIXO DO TECLADO (ESTILO NETFLIX TV) ====================
        View filterDiv = new View(act);
        filterDiv.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        LinearLayout.LayoutParams fdlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1));
        fdlp.topMargin = dp(act, 2);
        fdlp.bottomMargin = dp(act, 10);
        leftCol.addView(filterDiv, fdlp);

        TextView tvFilterCap = new TextView(act);
        tvFilterCap.setText("FILTRAR POR");
        tvFilterCap.setTextColor(Color.parseColor("#64748B"));
        tvFilterCap.setTextSize(11f);
        tvFilterCap.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 21) tvFilterCap.setLetterSpacing(0.10f);
        tvFilterCap.setPadding(dp(act, 2), 0, 0, dp(act, 8));
        leftCol.addView(tvFilterCap);

        // Grade 2x2 com peso igual (cada botão tem ~104dp de largura fixa -> impossível cortar qualquer palavra!)
        for (int r = 0; r < 2; r++) {
            LinearLayout fRow = new LinearLayout(act);
            fRow.setOrientation(LinearLayout.HORIZONTAL);
            fRow.setClipChildren(false);
            fRow.setClipToPadding(false);
            for (int c = 0; c < 2; c++) {
                final int idx = r * 2 + c;
                final TextView btn = new TextView(act);
                btn.setText(fLabels[idx]);
                btn.setGravity(Gravity.CENTER);
                btn.setTextSize(12f);
                btn.setTypeface(Typeface.DEFAULT_BOLD);
                btn.setMaxLines(1);
                btn.setIncludeFontPadding(false);
                btn.setFocusable(true);
                btn.setClickable(true);
                if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);

                filterBtns[idx] = btn;
                if (idx == 3 && ProfileManager.isKidsMode(act)) {
                    btn.setVisibility(View.INVISIBLE);
                    btn.setFocusable(false);
                    btn.setClickable(false);
                }
                styleNetflixFilterBtn(act, btn, filterType[0] == fVals[idx], false, interp);

                btn.setOnFocusChangeListener((v, has) ->
                        styleNetflixFilterBtn(act, btn, filterType[0] == fVals[idx], has, interp));

                btn.setOnClickListener(v -> {
                    filterType[0] = fVals[idx];
                    for (int k = 0; k < filterBtns.length; k++) {
                        if (filterBtns[k] != null) {
                            styleNetflixFilterBtn(act, filterBtns[k], filterType[0] == fVals[k], filterBtns[k].hasFocus(), interp);
                        }
                    }
                    if (doSearch[0] != null) doSearch[0].run();
                });

                btn.setOnKeyListener((v, keyCode, ev) -> {
                    if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                    int row = idx / 2;
                    int col = idx % 2;
                    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        if (col == 1) filterBtns[idx - 1].requestFocus();
                        else if (onOpenSidebar != null) onOpenSidebar.run();
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        if (col == 0 && filterBtns[idx + 1] != null && filterBtns[idx + 1].isFocusable()) {
                            filterBtns[idx + 1].requestFocus();
                        } else if (firstGridCardRef[0] != null) {
                            firstGridCardRef[0].requestFocus();
                        }
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                        if (row == 1) filterBtns[idx - 2].requestFocus();
                        else if (col == 0) bSpace.requestFocus();
                        else bClr.requestFocus();
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (row == 0) {
                            TextView tgt = (filterBtns[idx + 2] != null && filterBtns[idx + 2].isFocusable())
                                    ? filterBtns[idx + 2] : filterBtns[2];
                            if (tgt != null && tgt.isFocusable()) tgt.requestFocus();
                        }
                        return true; // Trava na última linha de filtros!
                    }
                    return false;
                });

                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(act, 34), 1f);
                if (c == 1) blp.leftMargin = dp(act, 6);
                fRow.addView(btn, blp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r == 1) rlp.topMargin = dp(act, 6);
            leftCol.addView(fRow, rlp);
        }

        return new EmbeddedController(
                root,
                () -> { if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus(); },
                () -> {
                    boolean kidsNow = ProfileManager.isKidsMode(act);
                    if (filterBtns[3] != null) {
                        filterBtns[3].setVisibility(kidsNow ? View.INVISIBLE : View.VISIBLE);
                        filterBtns[3].setFocusable(!kidsNow);
                        filterBtns[3].setClickable(!kidsNow);
                    }
                    if (kidsNow && filterType[0] == fVals[3]) {
                        filterType[0] = fVals[0];
                        for (int k = 0; k < filterBtns.length; k++) {
                            if (filterBtns[k] != null) {
                                styleNetflixFilterBtn(act, filterBtns[k], filterType[0] == fVals[k], filterBtns[k].hasFocus(), interp);
                            }
                        }
                    }
                    if (doSearch[0] != null) doSearch[0].run();
                },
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

    private static Drawable cachedKeyFoc, cachedKeyIdle;
    private static Drawable cachedFilterFoc, cachedFilterSel, cachedFilterIdle;
    private static Drawable cachedCardFoc, cachedCardIdle;
    private static float cachedDensity = -1f;

    private static void ensureSearchDrawables(Activity act) {
        float d = act.getResources().getDisplayMetrics().density;
        if (cachedKeyFoc != null && Math.abs(d - cachedDensity) < 0.01f) return;
        cachedDensity = d;

        GradientDrawable kf = new GradientDrawable();
        kf.setCornerRadius(dp(act, 99));
        kf.setColor(Color.parseColor("#FFFFFF"));
        cachedKeyFoc = kf;

        GradientDrawable ki = new GradientDrawable();
        ki.setCornerRadius(dp(act, 99));
        ki.setColor(Color.TRANSPARENT);
        cachedKeyIdle = ki;

        GradientDrawable ff = new GradientDrawable();
        ff.setCornerRadius(dp(act, 8));
        ff.setColor(Color.parseColor("#FFFFFF"));
        cachedFilterFoc = ff;

        GradientDrawable fs = new GradientDrawable();
        fs.setCornerRadius(dp(act, 8));
        fs.setColor(Color.parseColor("#24E8BC66"));
        fs.setStroke(dp(act, 1), Color.parseColor("#E8BC66"));
        cachedFilterSel = fs;

        GradientDrawable fi = new GradientDrawable();
        fi.setCornerRadius(dp(act, 8));
        fi.setColor(Color.parseColor("#10FFFFFF"));
        fi.setStroke(dp(act, 1), Color.parseColor("#1AFFFFFF"));
        cachedFilterIdle = fi;

        int rad = dp(act, 10);
        GradientDrawable innerGap = new GradientDrawable();
        innerGap.setColor(Color.TRANSPARENT);
        innerGap.setCornerRadius(rad);
        innerGap.setStroke(dp(act, 4), Color.parseColor("#E605070C"));

        GradientDrawable outerRing = new GradientDrawable();
        outerRing.setColor(Color.TRANSPARENT);
        outerRing.setCornerRadius(rad);
        outerRing.setStroke(Math.max(2, Math.round(2.5f * d)), Color.parseColor("#FFFFFF"));
        cachedCardFoc = new LayerDrawable(new Drawable[]{ innerGap, outerRing });

        GradientDrawable ci = new GradientDrawable();
        ci.setColor(Color.TRANSPARENT);
        ci.setCornerRadius(rad);
        ci.setStroke(dp(act, 1), Color.parseColor("#18FFFFFF"));
        cachedCardIdle = ci;
    }

    private static TextView makeMinimalKeyBtn(Activity act, String txt, Interpolator interp) {
        final TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(txt.length() > 1 ? 11f : 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        styleMinimalKey(act, tv, false, interp);
        tv.setOnFocusChangeListener((v, has) -> styleMinimalKey(act, tv, has, interp));
        return tv;
    }

    private static void styleMinimalKey(Activity act, TextView tv, boolean focused, Interpolator interp) {
        ensureSearchDrawables(act);
        tv.setBackground(focused ? cachedKeyFoc : cachedKeyIdle);
        tv.setTextColor(Color.parseColor(focused ? "#05070C" : "#CBD5E1"));
        tv.animate().scaleX(focused ? 1.12f : 1f).scaleY(focused ? 1.12f : 1f)
                .setDuration(130L).setInterpolator(interp).start();
    }

    private static void styleNetflixFilterBtn(Activity act, TextView btn, boolean selected, boolean focused, Interpolator interp) {
        ensureSearchDrawables(act);
        if (focused) {
            btn.setBackground(cachedFilterFoc);
            btn.setTextColor(Color.parseColor("#05070C"));
        } else if (selected) {
            btn.setBackground(cachedFilterSel);
            btn.setTextColor(Color.parseColor("#FFFFFF"));
        } else {
            btn.setBackground(cachedFilterIdle);
            btn.setTextColor(Color.parseColor("#94A3B8"));
        }
        btn.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                .setDuration(130L).setInterpolator(interp).start();
    }

    private static void styleCardCinema(Activity act, FrameLayout card, boolean focused, Interpolator interp) {
        ensureSearchDrawables(act);
        if (Build.VERSION.SDK_INT >= 23) {
            card.setForeground(focused ? cachedCardFoc : cachedCardIdle);
        }
        card.animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f)
                .setDuration(180L).setInterpolator(interp).start();
        if (Build.VERSION.SDK_INT >= 21) card.setZ(focused ? 14f : 1f);
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
