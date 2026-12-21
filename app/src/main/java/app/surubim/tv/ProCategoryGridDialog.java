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

import java.util.List;

/**
 * Grade Completa de Categoria — SURUBIM TV Pro (Etapa 3, 6 colunas de posters 2:3 limpos):
 * - Cabeçalho "« Nome da Categoria"
 * - Posters 2:3 sem poluição visual com borda fina dourada no foco + paginação leve
 */
public class ProCategoryGridDialog {

    public interface OnPick {
        void onPick(CatalogDb.Item it);
    }

    public static void show(final Activity act, final String title, final int type, final String groupName, final OnPick onPick) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#05070C")));
        }

        final Handler h = new Handler(Looper.getMainLooper());
        final int[] offset = { 0 };
        final int PAGE = 36;

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(act, 42), dp(act, 28), dp(act, 42), dp(act, 24));

        root.addView(buildEditorialHeader(act, "CATÁLOGO SURUBIM", title, "", dlg));

        ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(true);
        scroll.setClipToPadding(true);
        // Evita recorte da borda dourada no foco 1.06x
        LinearLayout inner = new LinearLayout(act);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setClipChildren(false);
        inner.setClipToPadding(false);

        final GridLayout grid = new GridLayout(act);
        grid.setColumnCount(5);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(act, 4), dp(act, 6), dp(act, 4), dp(act, 16));
        inner.addView(grid);

        final TextView btnMore = new TextView(act);
        btnMore.setText("Carregar mais");
        btnMore.setGravity(Gravity.CENTER);
        btnMore.setTextColor(Color.parseColor("#F1F5F9"));
        btnMore.setTextSize(13.5f);
        btnMore.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnMore.setPadding(dp(act, 28), dp(act, 10), dp(act, 28), dp(act, 10));
        btnMore.setFocusable(true);
        btnMore.setClickable(true);
        btnMore.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= 26) btnMore.setDefaultFocusHighlightEnabled(false);
        styleMore(act, btnMore, false);
        btnMore.setOnFocusChangeListener((v, has) -> styleMore(act, btnMore, has));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.gravity = Gravity.CENTER_HORIZONTAL;
        mlp.bottomMargin = dp(act, 24);
        inner.addView(btnMore, mlp);

        scroll.addView(inner);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] loadPage = new Runnable[1];
        final int[] shownCount = { 0 };
        loadPage[0] = () -> AppExecutors.io(() -> {
            final List<CatalogDb.Item> rawBatch = CatalogDb.get(act).queryPage(type, groupName, PAGE, offset[0]);
            final boolean kidsMode = ProfileManager.isKidsMode(act);
            final boolean hideAdult = AdultContentFilter.isEnabled(act);
            final List<CatalogDb.Item> batch = new java.util.ArrayList<>();
            if (rawBatch != null) {
                for (CatalogDb.Item it : rawBatch) {
                    if (kidsMode) {
                        if (KidsContentFilter.isAllowed(it)) batch.add(it);
                    } else if (!hideAdult || !AdultContentFilter.isAdultItem(it)) {
                        batch.add(it);
                    }
                }
            }
            final int rawSize = rawBatch != null ? rawBatch.size() : 0;
            h.post(() -> {
                if (act.isFinishing() || act.isDestroyed() || !dlg.isShowing()) return;
                if (rawSize == 0) {
                    btnMore.setVisibility(View.GONE);
                    return;
                }
                View firstAdded = null;
                for (int bi = 0; bi < batch.size(); bi++) {
                    final int colIdx = (shownCount[0] + bi) % 5;
                    final CatalogDb.Item it = batch.get(bi);
                    final FrameLayout card = new FrameLayout(act);
                    card.setFocusable(true);
                    card.setClickable(true);
                    card.setPadding(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
                    if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
                    styleCard(act, card, false);

                    ImageView poster = new ImageView(act);
                    poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    card.addView(poster, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    String cleanName = (type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    TmdbClient.loadProPoster(act, type, cleanName, it.grp, it.logo, poster);

                    card.setOnFocusChangeListener((v, has) -> styleCard(act, card, has));
                    if (colIdx == 4) card.setOnKeyListener((v, kc, ev) -> ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                    card.setOnClickListener(v -> {
                        long nowMs = android.os.SystemClock.elapsedRealtime();
                        if (nowMs - lastGridPickMs < 550L) return;
                        lastGridPickMs = nowMs;
                        if (onPick != null) onPick.onPick(it);
                    });

                    GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                    int cw = calc5ColWidth(act);
                    glp.width = cw;
                    glp.height = Math.round(cw * 1.47f);
                    glp.setMargins(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6));
                    grid.addView(card, glp);
                    if (firstAdded == null) firstAdded = card;
                }
                if (shownCount[0] == 0 && firstAdded != null) firstAdded.requestFocus();
                shownCount[0] += batch.size();
                offset[0] += rawSize;
                btnMore.setVisibility(rawSize >= PAGE ? View.VISIBLE : View.GONE);
                if (shownCount[0] == 0 && rawSize >= PAGE) {
                    btnMore.requestFocus();
                }
            });
        });

        btnMore.setOnClickListener(v -> loadPage[0].run());
        dlg.setOnDismissListener(d -> h.removeCallbacksAndMessages(null));
        dlg.setContentView(root);
        dlg.show();
        loadPage[0].run();
    }


    public static void showList(final Activity act, final String title, final List<CatalogDb.Item> items, final OnPick onPick) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (items == null || items.isEmpty()) return;

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#05070C")));
        }

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(act, 42), dp(act, 28), dp(act, 42), dp(act, 24));

        root.addView(buildEditorialHeader(act, "SUA SELEÇÃO", title, items.size() + (items.size() == 1 ? " título" : " títulos"), dlg));

        ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(true);
        scroll.setClipToPadding(true);

        GridLayout grid = new GridLayout(act);
        grid.setColumnCount(5);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(dp(act, 6), dp(act, 8), dp(act, 6), dp(act, 24));

        View firstFocus = null;
        for (int i = 0; i < items.size(); i++) {
            final CatalogDb.Item it = items.get(i);
            FrameLayout card = new FrameLayout(act);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            card.setPadding(dp(act, 2), dp(act, 2), dp(act, 2), dp(act, 2));
            if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
            styleCard(act, card, false);

            ImageView iv = new ImageView(act);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Color.parseColor("#111723"));
            card.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            if (it.logo != null && !it.logo.isEmpty()) {
                String cn = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                if (it.type == 0) ImageLoader.get(act).load(it.logo, iv); else TmdbClient.loadProPoster(act, it.type, cn, it.grp, it.logo, iv);
            }

            if (Build.VERSION.SDK_INT >= 21) {
                card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(act, 8));
                    }
                });
                card.setClipToOutline(true);
            }

            card.setOnFocusChangeListener((v, has) -> {
                styleCard(act, card, has);
                v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(130).start();
                if (Build.VERSION.SDK_INT >= 21) v.setZ(has ? 12f : 0f);
            });
            final int listCol = i % 5;
            if (listCol == 4) card.setOnKeyListener((v, kc, ev) -> ev.getAction() == android.view.KeyEvent.ACTION_DOWN && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
            card.setOnClickListener(v -> {
                long nowMs = android.os.SystemClock.elapsedRealtime();
                if (nowMs - lastGridPickMs < 550L) return;
                lastGridPickMs = nowMs;
                if (onPick != null) onPick.onPick(it);
            });

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            int cw = calc5ColWidth(act);
            glp.width = cw;
            glp.height = Math.round(cw * 1.47f);
            glp.setMargins(dp(act, 7), dp(act, 7), dp(act, 7), dp(act, 7));
            grid.addView(card, glp);
            if (firstFocus == null) firstFocus = card;
        }

        scroll.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dlg.setContentView(root);
        dlg.show();
        if (firstFocus != null) {
            final View ff = firstFocus;
            scroll.post(ff::requestFocus);
        }
    }

    private static long lastGridPickMs = 0L;
    private static float cachedGridDensity = -1f;
    private static android.graphics.drawable.Drawable gridCardFocus;
    private static android.graphics.drawable.Drawable gridCardIdle;

    private static void styleCard(Activity act, FrameLayout card, boolean focused) {
        float d = act.getResources().getDisplayMetrics().density;
        if (cachedGridDensity != d || gridCardFocus == null) {
            cachedGridDensity = d;
            int rad = dp(act, 10);
            GradientDrawable innerGap = new GradientDrawable();
            innerGap.setColor(Color.TRANSPARENT);
            innerGap.setCornerRadius(rad);
            innerGap.setStroke(dp(act, 4), Color.parseColor("#E605070C"));

            GradientDrawable outerRing = new GradientDrawable();
            outerRing.setColor(Color.TRANSPARENT);
            outerRing.setCornerRadius(rad);
            outerRing.setStroke(Math.max(2, Math.round(2.5f * d)), Color.parseColor("#E5B85C"));
            gridCardFocus = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{ innerGap, outerRing });

            GradientDrawable idle = new GradientDrawable();
            idle.setColor(Color.TRANSPARENT);
            idle.setCornerRadius(rad);
            idle.setStroke(dp(act, 1), Color.parseColor("#18FFFFFF"));
            gridCardIdle = idle;
        }
        if (Build.VERSION.SDK_INT >= 23) {
            android.graphics.drawable.Drawable proto = focused ? gridCardFocus : gridCardIdle;
            android.graphics.drawable.Drawable.ConstantState cs = (proto != null) ? proto.getConstantState() : null;
            card.setForeground(cs != null ? cs.newDrawable().mutate() : proto);
        }
        card.animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f).setDuration(160L).start();
        if (Build.VERSION.SDK_INT >= 21) card.setZ(focused ? 14f : 1f);
    }

    private static LinearLayout buildEditorialHeader(final Activity act, String eyebrow, String title, String badgeText, final Dialog dlg) {
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(act, 14));

        final TextView btnBack = new TextView(act);
        btnBack.setText("‹  Voltar");
        btnBack.setTextSize(12.5f);
        btnBack.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnBack.setPadding(dp(act, 14), dp(act, 7), dp(act, 16), dp(act, 7));
        btnBack.setFocusable(true);
        btnBack.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnBack.setDefaultFocusHighlightEnabled(false);
        Runnable paintBack = () -> {
            boolean f = btnBack.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(act, 99));
            g.setColor(Color.parseColor(f ? "#28E5B85C" : "#12FFFFFF"));
            g.setStroke(dp(act, 1), Color.parseColor(f ? "#E5B85C" : "#22FFFFFF"));
            btnBack.setTextColor(Color.parseColor(f ? "#FDF8EC" : "#CBD5E1"));
            btnBack.setBackground(g);
        };
        paintBack.run();
        btnBack.setOnFocusChangeListener((v, has) -> paintBack.run());
        btnBack.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.rightMargin = dp(act, 18);
        bar.addView(btnBack, blp);

        LinearLayout titleCol = new LinearLayout(act);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvEye = new TextView(act);
        tvEye.setText(eyebrow);
        tvEye.setTextColor(Color.parseColor("#E5B85C"));
        tvEye.setTextSize(10f);
        tvEye.setLetterSpacing(0.18f);
        tvEye.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleCol.addView(tvEye);

        TextView tvTitle = new TextView(act);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(22f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleCol.addView(tvTitle);
        bar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (badgeText != null && !badgeText.isEmpty()) {
            TextView tvBadge = new TextView(act);
            tvBadge.setText(badgeText);
            tvBadge.setTextColor(Color.parseColor("#F4D58D"));
            tvBadge.setTextSize(12f);
            tvBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvBadge.setPadding(dp(act, 14), dp(act, 6), dp(act, 14), dp(act, 6));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(act, 99));
            bg.setColor(Color.parseColor("#1CE5B85C"));
            bg.setStroke(dp(act, 1), Color.parseColor("#44E5B85C"));
            tvBadge.setBackground(bg);
            bar.addView(tvBadge);
        }

        wrap.addView(bar);

        View div = new View(act);
        div.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 1));
        dlp.bottomMargin = dp(act, 14);
        wrap.addView(div, dlp);
        return wrap;
    }

    private static void styleMore(Activity act, TextView tv, boolean focused) {
        GradientDrawable gd;
        if (focused) {
            gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{ Color.parseColor("#F6D98E"), Color.parseColor("#D9A441") });
            gd.setCornerRadius(dp(act, 99));
            tv.setTextColor(Color.parseColor("#05070C"));
        } else {
            gd = new GradientDrawable();
            gd.setCornerRadius(dp(act, 99));
            gd.setColor(Color.parseColor("#1AE5B85C"));
            gd.setStroke(dp(act, 1), Color.parseColor("#66E5B85C"));
            tv.setTextColor(Color.parseColor("#FDF8EC"));
        }
        tv.setBackground(gd);
    }

    private static int calc5ColWidth(Activity act) {
        int sw = act.getResources().getDisplayMetrics().widthPixels;
        int avail = Math.max(dp(act, 600), sw - dp(act, 84) - dp(act, 16) - dp(act, 60));
        return Math.max(dp(act, 112), Math.min(dp(act, 152), avail / 5));
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
