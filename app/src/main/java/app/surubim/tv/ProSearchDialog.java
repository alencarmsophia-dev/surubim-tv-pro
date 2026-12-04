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
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Busca Global estilo Lumera para o SURUBIM TV Pro:
 * - Teclado na tela A-Z + 0-9 + Espaço / Apagar / Limpar à esquerda
 * - Filtros de tipo (Todos, Filmes, Séries, Ao Vivo)
 * - Grade instantânea de posters à direita consultando o SQLite local (<15ms)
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
        final StringBuilder query = new StringBuilder();
        final int[] filterType = { -1 }; // -1=Todos, 1=Filmes, 2=Séries, 0=Ao Vivo

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(act, 36), dp(act, 28), dp(act, 36), dp(act, 24));

        // ==================== COLUNA ESQUERDA: TECLADO + FILTROS ====================
        LinearLayout leftCol = new LinearLayout(act);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setPadding(0, 0, dp(act, 28), 0);
        root.addView(leftCol, new LinearLayout.LayoutParams(dp(act, 286), ViewGroup.LayoutParams.MATCH_PARENT));

        // ==================== COLUNA DIREITA: INPUT + GRADE DE POSTERS ====================
        LinearLayout rightCol = new LinearLayout(act);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        root.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        final TextView tvQuery = new TextView(act);
        tvQuery.setText("Digite para buscar...");
        tvQuery.setTextColor(Color.parseColor("#64748B"));
        tvQuery.setTextSize(20f);
        tvQuery.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvQuery.setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 14));
        rightCol.addView(tvQuery);

        final TextView tvStatus = new TextView(act);
        tvStatus.setText("Destaques do seu catálogo");
        tvStatus.setTextColor(Color.parseColor("#94A3B8"));
        tvStatus.setTextSize(12.5f);
        tvStatus.setPadding(dp(act, 4), 0, 0, dp(act, 10));
        rightCol.addView(tvStatus);

        ScrollView gridScroll = new ScrollView(act);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setClipChildren(false);
        gridScroll.setClipToPadding(false);
        // Evita recorte da borda dourada no foco 1.06x
        final GridLayout grid = new GridLayout(act);
        grid.setColumnCount(5);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(act, 4), dp(act, 6), dp(act, 8), dp(act, 24));
        gridScroll.addView(grid);
        rightCol.addView(gridScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] doSearch = new Runnable[1];
        final Runnable[] pendingRun = new Runnable[1];

        doSearch[0] = () -> {
            final String q = query.toString().trim();
            final int ft = filterType[0];
            if (q.isEmpty()) {
                tvQuery.setText("Digite para buscar...");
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
                    if (ft == -1 || ft == 1) res.addAll(db.queryPage(1, null, 15, 0));
                    if (ft == -1 || ft == 2) res.addAll(db.queryPage(2, null, 10, 0));
                    if (ft == 0) res.addAll(db.queryPage(0, null, 20, 0));
                } else {
                    if (ft == -1) {
                        res.addAll(db.searchByType(1, q, 12));
                        res.addAll(db.searchByType(2, q, 12));
                        res.addAll(db.searchByType(0, q, 8));
                    } else {
                        res.addAll(db.searchByType(ft, q, 30));
                    }
                }
                final List<CatalogDb.Item> finalRes = res;
                h.post(() -> {
                    if (!dlg.isShowing()) return;
                    grid.removeAllViews();
                    if (finalRes.isEmpty()) {
                        tvStatus.setText(q.isEmpty() ? "Catálogo ainda sincronizando..." : ("Nenhum resultado para \"" + q + "\""));
                        return;
                    }
                    tvStatus.setText(q.isEmpty() ? "Sugestões do seu catálogo" : (finalRes.size() + " resultado(s) para \"" + q + "\""));
                    for (int i = 0; i < finalRes.size() && i < 30; i++) {
                        final CatalogDb.Item it = finalRes.get(i);
                        final FrameLayout card = new FrameLayout(act);
                        card.setFocusable(true);
                        card.setClickable(true);
                        card.setPadding(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
                        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                        styleCard(act, card, false);

                        ImageView img = new ImageView(act);
                        img.setScaleType(it.type == 0 ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                        card.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                        String cleanName = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                        if (it.type == 0) {
                            if (it.logo != null && !it.logo.isEmpty()) ImageLoader.get(act).load(it.logo, img);
                        } else {
                            TmdbClient.loadCardPoster(act, it.type, cleanName, it.grp, it.logo, img, null);
                        }

                        View grad = new View(act);
                        grad.setBackground(new GradientDrawable(
                                GradientDrawable.Orientation.BOTTOM_TOP,
                                new int[]{ Color.parseColor("#E605070C"), Color.parseColor("#0005070C") }
                        ));
                        card.addView(grad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 48), Gravity.BOTTOM));

                        TextView lbl = new TextView(act);
                        lbl.setText(CatalogDb.stripYear2000(cleanName));
                        lbl.setTextColor(Color.parseColor("#F1F5F9"));
                        lbl.setTextSize(11f);
                        lbl.setMaxLines(1);
                        lbl.setEllipsize(TextUtils.TruncateAt.END);
                        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
                        llp.leftMargin = dp(act, 6);
                        llp.rightMargin = dp(act, 6);
                        llp.bottomMargin = dp(act, 6);
                        card.addView(lbl, llp);

                        card.setOnFocusChangeListener((v, has) -> styleCard(act, card, has));
                        card.setOnClickListener(v -> {
                            dlg.dismiss();
                            if (onPick != null) onPick.onPick(it);
                        });

                        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                        glp.width = dp(act, 108);
                        glp.height = dp(act, 158);
                        glp.setMargins(dp(act, 5), dp(act, 5), dp(act, 5), dp(act, 5));
                        grid.addView(card, glp);
                    }
                });
            });
            h.postDelayed(pendingRun[0], q.isEmpty() ? 0L : 180L);
        };

        // Monta teclado 6x6
        GridLayout kb = new GridLayout(act);
        kb.setColumnCount(6);
        View firstKey = null;
        for (int i = 0; i < KEYS.length; i++) {
            final String ch = KEYS[i];
            TextView keyBtn = makeKeyBtn(act, ch);
            keyBtn.setOnClickListener(v -> {
                if (query.length() < 32) {
                    query.append(ch);
                    doSearch[0].run();
                }
            });
            GridLayout.LayoutParams klp = new GridLayout.LayoutParams();
            klp.width = dp(act, 39);
            klp.height = dp(act, 36);
            klp.setMargins(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
            kb.addView(keyBtn, klp);
            if (i == 0) firstKey = keyBtn;
        }
        leftCol.addView(kb);

        // Linha Espaço / Apagar / Limpar
        LinearLayout actRow = new LinearLayout(act);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setPadding(0, dp(act, 6), 0, dp(act, 14));

        TextView bSpace = makeKeyBtn(act, "Espaço");
        bSpace.setOnClickListener(v -> {
            if (query.length() > 0 && query.charAt(query.length() - 1) != ' ') {
                query.append(' ');
                doSearch[0].run();
            }
        });
        actRow.addView(bSpace, new LinearLayout.LayoutParams(0, dp(act, 36), 1f));

        TextView bDel = makeKeyBtn(act, "⌫");
        bDel.setOnClickListener(v -> {
            if (query.length() > 0) {
                query.deleteCharAt(query.length() - 1);
                doSearch[0].run();
            }
        });
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, dp(act, 36), 1f);
        delLp.leftMargin = dp(act, 4);
        actRow.addView(bDel, delLp);

        TextView bClr = makeKeyBtn(act, "Limpar");
        bClr.setOnClickListener(v -> {
            query.setLength(0);
            doSearch[0].run();
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, dp(act, 36), 1f);
        clrLp.leftMargin = dp(act, 4);
        actRow.addView(bClr, clrLp);
        leftCol.addView(actRow);

        // Filtros de Tipo (Todos / Filmes / Séries / Ao Vivo)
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
            fb.setTextSize(13f);
            fb.setGravity(Gravity.CENTER_VERTICAL);
            fb.setPadding(dp(act, 14), 0, dp(act, 14), 0);
            fb.setFocusable(true);
            fb.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) fb.setDefaultFocusHighlightEnabled(false);
            fBtns[i] = fb;
            fb.setOnFocusChangeListener((v, has) -> styleFilterBtn(act, fb, filterType[0] == fVals[idx], has));
            fb.setOnClickListener(v -> {
                filterType[0] = fVals[idx];
                for (int k = 0; k < fBtns.length; k++) {
                    styleFilterBtn(act, fBtns[k], filterType[0] == fVals[k], fBtns[k].hasFocus());
                }
                doSearch[0].run();
            });
            styleFilterBtn(act, fb, filterType[0] == fVals[i], false);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 36));
            flp.bottomMargin = dp(act, 6);
            leftCol.addView(fb, flp);
        }

        dlg.setOnDismissListener(d -> h.removeCallbacksAndMessages(null));
        dlg.setContentView(root);
        dlg.show();
        if (firstKey != null) firstKey.requestFocus();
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
        gd.setCornerRadius(dp(act, 7));
        if (focused) {
            gd.setColor(Color.parseColor("#F1F5F9"));
            tv.setTextColor(Color.parseColor("#0A0D14"));
        } else {
            gd.setColor(Color.parseColor("#161D2E"));
            gd.setStroke(dp(act, 1), Color.parseColor("#24FFFFFF"));
            tv.setTextColor(Color.parseColor("#E2E8F0"));
        }
        tv.setBackground(gd);
    }

    private static void styleFilterBtn(Activity act, TextView tv, boolean selected, boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(act, 8));
        if (focused) {
            gd.setColor(Color.parseColor("#2AD9A441"));
            gd.setStroke(dp(act, 1), Color.parseColor("#F1F5F9"));
            tv.setTextColor(Color.WHITE);
        } else if (selected) {
            gd.setColor(Color.parseColor("#1ED9A441"));
            gd.setStroke(dp(act, 1), Color.parseColor("#66E8BC66"));
            tv.setTextColor(Color.parseColor("#F1F5F9"));
        } else {
            gd.setColor(Color.parseColor("#111726"));
            tv.setTextColor(Color.parseColor("#CBD5E1"));
        }
        tv.setBackground(gd);
    }

    private static void styleCard(Activity act, FrameLayout card, boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#111726"));
        gd.setCornerRadius(dp(act, 7));
        gd.setStroke(dp(act, focused ? 2 : 1), Color.parseColor(focused ? "#E8BC66" : "#1EFFFFFF"));
        card.setBackground(gd);
        card.animate().scaleX(focused ? 1.06f : 1f).scaleY(focused ? 1.06f : 1f).setDuration(130L).start();
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
