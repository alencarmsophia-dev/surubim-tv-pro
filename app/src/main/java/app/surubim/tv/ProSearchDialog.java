package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Busca Global Cinema Pro — SURUBIM TV Pro (v1.2.3):
 * - Controle DPAD 100% amarrado entre teclado (esquerda) e grade de posters (direita) sem saltos ou becos sem saída
 * - Grade ampla de 4 colunas (144x212dp) usando posters oficiais HD w500 do TMDB (Filmes e Séries)
 * - Estética limpa branco/vidro obsidian sem bordas amarelas genéricas
 */
public class ProSearchDialog {

    public interface OnItemPicked {
        void onPick(CatalogDb.Item it);
    }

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
        final DecelerateInterpolator interp = new DecelerateInterpolator(1.8f);
        final StringBuilder query = new StringBuilder();
        final int[] filterType = { -1 }; // -1=Todos, 1=Filmes, 2=Séries, 0=Ao Vivo
        final View[] firstGridCardRef = { null };
        final View[] firstKeyRef = { null };

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(act, 38), dp(act, 28), dp(act, 38), dp(act, 24));

        // ==================== COLUNA ESQUERDA: TECLADO + FILTROS ====================
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, 0, dp(act, 28), 0);
        root.addView(leftCol, new LinearLayout.LayoutParams(dp(act, 294), ViewGroup.LayoutParams.MATCH_PARENT));

        // ==================== COLUNA DIREITA: CÁPSULA DE BUSCA + GRADE 4 COLUNAS ====================
        LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        root.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout queryBox = new LinearLayout(act);
        queryBox.setOrientation(LinearLayout.HORIZONTAL);
        queryBox.setGravity(Gravity.CENTER_VERTICAL);
        queryBox.setPadding(dp(act, 18), dp(act, 10), dp(act, 18), dp(act, 10));
        GradientDrawable qbBg = new GradientDrawable();
        qbBg.setCornerRadius(dp(act, 12));
        qbBg.setColor(Color.parseColor("#101624"));
        qbBg.setStroke(dp(act, 1), Color.parseColor("#24FFFFFF"));
        queryBox.setBackground(qbBg);

        final TextView tvQuery = new TextView(act);
        tvQuery.setText("Digite para buscar filmes, séries ou canais...");
        tvQuery.setTextColor(Color.parseColor("#64748B"));
        tvQuery.setTextSize(17.5f);
        tvQuery.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        queryBox.addView(tvQuery, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams qblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qblp.bottomMargin = dp(act, 10);
        rightCol.addView(queryBox, qblp);

        final TextView tvStatus = new TextView(act);
        tvStatus.setText("Sugestões do seu catálogo");
        tvStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setPadding(dp(act, 4), 0, 0, dp(act, 10));
        rightCol.addView(tvStatus);

        // Histórico das últimas 6 buscas recentes (pílulas clicáveis rápidas)
        final HorizontalScrollView histScroll = new HorizontalScrollView(act);
        histScroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout histRow = new LinearLayout(act);
        histRow.setOrientation(LinearLayout.HORIZONTAL);
        histRow.setPadding(dp(act, 2), 0, dp(act, 8), dp(act, 10));
        histScroll.addView(histRow);
        histScroll.setVisibility(View.GONE);
        rightCol.addView(histScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView gridScroll = new ScrollView(act);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setClipChildren(false);
        gridScroll.setClipToPadding(false);

        final GridLayout grid = new GridLayout(act);
        grid.setColumnCount(4);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(act, 6), dp(act, 8), dp(act, 10), dp(act, 28));
        gridScroll.addView(grid);
        rightCol.addView(gridScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] doSearch = new Runnable[1];
        final Runnable[] pendingRun = new Runnable[1];

        doSearch[0] = () -> {
            final String q = query.toString().trim();
            final int ft = filterType[0];
            if (q.isEmpty()) {
                tvQuery.setText("Digite para buscar filmes, séries ou canais...");
                tvQuery.setTextColor(Color.parseColor("#64748B"));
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
                    firstGridCardRef[0] = null;
                    if (finalRes.isEmpty()) {
                        tvStatus.setText(q.isEmpty() ? "Catálogo ainda sincronizando..." : ("Nenhum resultado para \"" + q + "\""));
                        return;
                    }
                    tvStatus.setText(q.isEmpty() ? "Sugestões do seu catálogo" : (finalRes.size() + " resultado(s) para \"" + q + "\""));
                    for (int i = 0; i < finalRes.size() && i < 28; i++) {
                        final int idx = i;
                        final CatalogDb.Item it = finalRes.get(i);
                        final FrameLayout card = new FrameLayout(act);
                        card.setFocusable(true);
                        card.setClickable(true);
                        card.setPadding(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
                        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                        if (Build.VERSION.SDK_INT >= 21) {
                            card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                                @Override public void getOutline(View v, android.graphics.Outline o) {
                                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(act, 10));
                                }
                            });
                            card.setClipToOutline(true);
                        }
                        styleCard(act, card, false, interp);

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
                        card.addView(grad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 56), Gravity.BOTTOM));

                        TextView lbl = new TextView(act);
                        lbl.setText(CatalogDb.stripYear2000(cleanName));
                        lbl.setTextColor(Color.parseColor("#F8FAFC"));
                        lbl.setTextSize(12f);
                        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                        lbl.setMaxLines(1);
                        lbl.setEllipsize(TextUtils.TruncateAt.END);
                        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
                        llp.leftMargin = dp(act, 8);
                        llp.rightMargin = dp(act, 8);
                        llp.bottomMargin = dp(act, 8);
                        card.addView(lbl, llp);

                        card.setOnFocusChangeListener((v, has) -> styleCard(act, card, has, interp));
                        // Coluna 0 da grade -> seta esquerda volta suavemente para o teclado!
                        if (idx % 4 == 0) {
                            card.setOnKeyListener((v, keyCode, ev) -> {
                                if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                    if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
                                    return true;
                                }
                                return false;
                            });
                        }
                        card.setOnClickListener(v -> {
                            saveRecentSearch(act, query.toString().trim());
                            dlg.dismiss();
                            if (onPick != null) onPick.onPick(it);
                        });

                        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                        glp.width = dp(act, 140);
                        glp.height = dp(act, 206);
                        glp.setMargins(dp(act, 7), dp(act, 7), dp(act, 7), dp(act, 7));
                        grid.addView(card, glp);
                        if (i == 0) firstGridCardRef[0] = card;
                    }
                });
            });
            h.postDelayed(pendingRun[0], q.isEmpty() ? 0L : 180L);
        };

        // Teclado 6x6 com DPAD_RIGHT na última coluna indo direto para o 1º resultado!
        GridLayout kb = new GridLayout(act);
        kb.setColumnCount(6);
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
            klp.width = dp(act, 40);
            klp.height = dp(act, 38);
            klp.setMargins(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
            kb.addView(keyBtn, klp);
            if (i == 0) firstKeyRef[0] = keyBtn;
        }
        leftCol.addView(kb);

        // Linha Espaço / Apagar / Limpar
        LinearLayout actRow = new LinearLayout(act);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, dp(act, 8), 0, dp(act, 16));

        TextView bSpace = makeKeyBtn(act, "Espaço");
        bSpace.setOnClickListener(v -> {
            if (query.length() > 0 && query.charAt(query.length() - 1) != ' ') {
                query.append(' ');
                doSearch[0].run();
            }
        });
        actRow.addView(bSpace, new LinearLayout.LayoutParams(0, dp(act, 38), 1f));

        TextView bDel = makeKeyBtn(act, "⌫");
        bDel.setOnClickListener(v -> {
            if (query.length() > 0) {
                query.deleteCharAt(query.length() - 1);
                doSearch[0].run();
            }
        });
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, dp(act, 38), 1f);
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
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(act, 38), 1f);
        clrLp.leftMargin = dp(act, 5);
        actRow.addView(bClr, clrLp);
        leftCol.addView(actRow);

        // Filtros de Tipo (Todos / Filmes / Séries / Ao Vivo) — padrão cinema limpo branco/obsidian!
        TextView fTitle = new TextView(act);
        fTitle.setText("Filtrar por");
        fTitle.setTextColor(Color.parseColor("#94A3B8"));
        fTitle.setTextSize(12f);
        fTitle.setPadding(dp(act, 2), 0, 0, dp(act, 8));
        leftCol.addView(fTitle);

        final String[] fLabels = { "Todos", "Filmes", "Séries", "Ao Vivo" };
        final int[] fVals = { -1, 1, 2, 0 };
        final TextView[] fBtns = new TextView[fLabels.length];
        for (int i = 0; i < fLabels.length; i++) {
            final int idx = i;
            final TextView fb = new TextView(act);
            fb.setText(fLabels[i]);
            fb.setTextSize(13.5f);
            fb.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            fb.setGravity(Gravity.CENTER_VERTICAL);
            fb.setPadding(dp(act, 14), 0, dp(act, 14), 0);
            fb.setFocusable(true);
            fb.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) fb.setDefaultFocusHighlightEnabled(false);
            fBtns[i] = fb;
            fb.setOnFocusChangeListener((v, has) -> styleFilterBtn(act, fb, filterType[0] == fVals[idx], has));
            fb.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (firstGridCardRef[0] != null) firstGridCardRef[0].requestFocus();
                    return true;
                }
                return false;
            });
            fb.setOnClickListener(v -> {
                filterType[0] = fVals[idx];
                for (int k = 0; k < fBtns.length; k++) {
                    styleFilterBtn(act, fBtns[k], filterType[0] == fVals[k], fBtns[k].hasFocus());
                }
                doSearch[0].run();
            });
            styleFilterBtn(act, fb, filterType[0] == fVals[i], false);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 38));
            flp.bottomMargin = dp(act, 6);
            leftCol.addView(fb, flp);
        }

        dlg.setOnDismissListener(d -> h.removeCallbacksAndMessages(null));
        dlg.setContentView(root);
        dlg.show();
        renderRecentChips(act, histScroll, histRow, query, doSearch[0]);
        if (firstKeyRef[0] != null) firstKeyRef[0].requestFocus();
        doSearch[0].run();
    }

    private static TextView makeKeyBtn(Activity act, String txt) {
        final TextView tv = new TextView(act);
        tv.setText(txt);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(txt.length() > 1 ? 11.5f : 13.5f);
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
            gd.setColor(Color.parseColor("#121826"));
            gd.setStroke(dp(act, 1), Color.parseColor("#20FFFFFF"));
            tv.setTextColor(Color.parseColor("#E2E8F0"));
        }
        tv.setBackground(gd);
    }

    private static void styleFilterBtn(Activity act, TextView tv, boolean selected, boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(act, 10));
        if (focused) {
            gd.setColor(Color.parseColor("#FFFFFF"));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else if (selected) {
            gd.setColor(Color.parseColor("#24FFFFFF"));
            gd.setStroke(dp(act, 1), Color.parseColor("#66FFFFFF"));
            tv.setTextColor(Color.parseColor("#FFFFFF"));
        } else {
            gd.setColor(Color.parseColor("#101624"));
            tv.setTextColor(Color.parseColor("#B8C4D4"));
        }
        tv.setBackground(gd);
    }

    private static void styleCard(Activity act, FrameLayout card, boolean focused, DecelerateInterpolator interp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#101624"));
        gd.setCornerRadius(dp(act, 10));
        gd.setStroke(dp(act, focused ? 2 : 1), Color.parseColor(focused ? "#F1F5F9" : "#1CFFFFFF"));
        card.setBackground(gd);
        card.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                .setDuration(180L).setInterpolator(interp).start();
        if (Build.VERSION.SDK_INT >= 21) card.setZ(focused ? 8f : 1f);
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
                g.setColor(Color.parseColor(f ? "#FFFFFF" : "#16FFFFFF"));
                g.setStroke(dp(act, 1), Color.parseColor(f ? "#FFFFFF" : "#26FFFFFF"));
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
