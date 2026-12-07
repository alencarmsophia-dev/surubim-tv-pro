package app.surubim.tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Barra lateral retrátil estilo Lumera para o SURUBIM TV Pro:
 * - Recolhida (68dp): ícones minimalistas + avatar do perfil ativo
 * - Expandida ao receber foco DPAD (224dp): revela marca SURUBIM PRO + rótulos nítidos com destaque dourado
 * - Zero tremor DPAD e devolução limpa de foco ao pressionar Seta para a Direita
 */
public class ProSidebarView extends FrameLayout {

    public interface OnNavListener {
        void onNavSelected(String key);
        void onExitRight();
    }

    private final int collapsedPx;
    private final int expandedPx;
    private final LinearLayout railCol;
    private final List<TextView> labelViews = new ArrayList<>();
    private final List<View> navItems = new ArrayList<>();
    private final List<View> activeBars = new ArrayList<>();
    private final List<String> itemKeys = new ArrayList<>();
    private TextView brandTitle;
    private TextView brandBadge;
    private LinearLayout profileRow;
    private ProfilePickerHelper.AvatarCrestView profileAvatar;
    private TextView profileNameTv;
    private boolean expanded = false;
    private ValueAnimator widthAnim;
    private String activeKey = "home";
    private OnNavListener listener;

    private static class HomeIconView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        HomeIconView(Context ctx) {
            super(ctx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Color.parseColor("#F1F5F9"));
        }
        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStrokeWidth(Math.max(2f, w * 0.095f));
            path.reset();
            path.moveTo(w * 0.16f, h * 0.48f);
            path.lineTo(w * 0.50f, h * 0.18f);
            path.lineTo(w * 0.84f, h * 0.48f);
            path.moveTo(w * 0.25f, h * 0.44f);
            path.lineTo(w * 0.25f, h * 0.82f);
            path.lineTo(w * 0.75f, h * 0.82f);
            path.lineTo(w * 0.75f, h * 0.44f);
            c.drawPath(path, p);
        }
    }

    private static class SearchIconView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        SearchIconView(Context ctx) {
            super(ctx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(Color.parseColor("#F1F5F9"));
        }
        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStrokeWidth(Math.max(2f, w * 0.10f));
            float r = w * 0.28f;
            float cx = w * 0.43f, cy = h * 0.43f;
            c.drawCircle(cx, cy, r, p);
            c.drawLine(cx + r * 0.72f, cy + r * 0.72f, w * 0.84f, h * 0.84f, p);
        }
    }


    private static class BookmarkIconView extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        BookmarkIconView(Context c) {
            super(c);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            p.setColor(Color.parseColor("#E2E8F0"));
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStrokeWidth(Math.max(2f, w * 0.095f));
            path.reset();
            path.moveTo(w * 0.24f, h * 0.16f);
            path.lineTo(w * 0.76f, h * 0.16f);
            path.lineTo(w * 0.76f, h * 0.86f);
            path.lineTo(w * 0.50f, h * 0.68f);
            path.lineTo(w * 0.24f, h * 0.86f);
            path.close();
            c.drawPath(path, p);
        }
    }

    public ProSidebarView(Context ctx, OnNavListener listener) {
        super(ctx);
        this.listener = listener;
        this.collapsedPx = dp(52);
        this.expandedPx = dp(178);

        setClipChildren(false);
        setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 21) setElevation(dp(24));

        setBackground(makeDockBg(false));

        railCol = new LinearLayout(ctx);
        railCol.setOrientation(LinearLayout.VERTICAL);
        railCol.setPadding(dp(5), dp(10), dp(5), dp(10));
        railCol.setClipChildren(false);
        railCol.setClipToPadding(false);
        addView(railCol, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildBrandHeader(ctx);
        buildProfileItem(ctx);

        View div = new View(ctx);
        div.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(6);
        dlp.bottomMargin = dp(6);
        railCol.addView(div, dlp);

        addNavItem(ctx, "search", 0, "Buscar");
        addNavItem(ctx, "home", -1, "Início");
        addNavItem(ctx, "live", R.drawable.ic_home_live, "Ao Vivo");
        addNavItem(ctx, "movies", R.drawable.ic_home_movies, "Filmes");
        addNavItem(ctx, "series", R.drawable.ic_home_series, "Séries");
        addNavItem(ctx, "mylist", -2, "Minha Lista");
        addNavItem(ctx, "sports", R.drawable.ic_top_sports, "Esportes");

        View div2 = new View(ctx);
        div2.setBackgroundColor(Color.parseColor("#14FFFFFF"));
        LinearLayout.LayoutParams d2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        d2lp.topMargin = dp(6);
        d2lp.bottomMargin = dp(6);
        railCol.addView(div2, d2lp);

        addNavItem(ctx, "settings", R.drawable.ic_top_settings, "Ajustes");

        setActiveKey("home");
    }

    public int getCollapsedWidthPx() {
        return collapsedPx;
    }

    private void buildBrandHeader(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(2), dp(4), dp(8));

        ImageView mark = new ImageView(ctx);
        mark.setImageResource(R.drawable.ic_brand_s_gold);
        row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));

        brandTitle = new TextView(ctx);
        brandTitle.setText("SURUBIM");
        brandTitle.setTextColor(Color.parseColor("#F5F7FC"));
        brandTitle.setTextSize(12.5f);
        brandTitle.setLetterSpacing(0.16f);
        brandTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandTitle.setPadding(dp(10), 0, 0, 0);
        brandTitle.setSingleLine(true);
        brandTitle.setAlpha(0f);
        row.addView(brandTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        labelViews.add(brandTitle);

        brandBadge = new TextView(ctx);
        brandBadge.setText("PRO");
        brandBadge.setTextColor(Color.parseColor("#0A0D14"));
        brandBadge.setTextSize(9f);
        brandBadge.setLetterSpacing(0.12f);
        brandBadge.setTypeface(Typeface.DEFAULT_BOLD);
        brandBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.parseColor("#E8BC66"));
        badgeBg.setCornerRadius(dp(6));
        brandBadge.setBackground(badgeBg);
        brandBadge.setAlpha(0f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(7);
        row.addView(brandBadge, blp);
        labelViews.add(brandBadge);

        railCol.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildProfileItem(Context ctx) {
        profileRow = new LinearLayout(ctx);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        profileRow.setPadding(dp(8), dp(4), dp(8), dp(4));
        profileRow.setFocusable(true);
        profileRow.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) profileRow.setDefaultFocusHighlightEnabled(false);

        profileAvatar = new ProfilePickerHelper.AvatarCrestView(ctx, "gold", "P");
        profileRow.addView(profileAvatar, new LinearLayout.LayoutParams(dp(24), dp(24)));

        profileNameTv = new TextView(ctx);
        profileNameTv.setText("Perfil");
        profileNameTv.setTextColor(Color.parseColor("#E8BC66"));
        profileNameTv.setTextSize(12.5f);
        profileNameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        profileNameTv.setPadding(dp(10), 0, 0, 0);
        profileNameTv.setSingleLine(true);
        profileNameTv.setAlpha(0f);
        profileRow.addView(profileNameTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        labelViews.add(profileNameTv);

        profileRow.setOnFocusChangeListener((v, has) -> {
            styleRowFocus(v, has, false);
            checkExpandState();
        });
        profileRow.setOnKeyListener(this::handleSideKey);
        profileRow.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected("profile");
        });
        profileRow.setVisibility(View.GONE);
        railCol.addView(profileRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)));
    }

    public void updateProfile(ProfileManager.Profile ap) {
        if (profileRow == null || profileAvatar == null || profileNameTv == null) return;
        boolean kids = (ap != null && ap.isKids);
        if (ap != null) {
            profileAvatar.update(ap.color, ap.name, ap.avatar);
            profileNameTv.setText(kids ? (ap.name + " · KIDS") : ap.name);
            profileNameTv.setTextColor(Color.parseColor(kids ? "#7DD3FC" : "#F8FAFC"));
            profileRow.setVisibility(View.VISIBLE);
        } else {
            profileRow.setVisibility(View.GONE);
        }
        // No Perfil Kids: oculta 100% Canais ao Vivo e Esportes
        for (int i = 0; i < itemKeys.size() && i < navItems.size(); i++) {
            String k = itemKeys.get(i);
            if ("live".equals(k) || "sports".equals(k)) {
                navItems.get(i).setVisibility(kids ? View.GONE : View.VISIBLE);
            }
        }
    }

    private void addNavItem(Context ctx, final String key, int iconRes, String label) {
        final FrameLayout wrap = new FrameLayout(ctx);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) wrap.setDefaultFocusHighlightEnabled(false);

        View bar = new View(ctx);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.parseColor("#E8BC66"));
        barBg.setCornerRadius(dp(4));
        bar.setBackground(barBg);
        bar.setVisibility(View.INVISIBLE);
        wrap.addView(bar, new LayoutParams(dp(3), dp(20), Gravity.START | Gravity.CENTER_VERTICAL));

        LinearLayout inner = new LinearLayout(ctx);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(11), 0, dp(8), 0);

        final View ic;
        if (iconRes == 0) {
            ic = new SearchIconView(ctx);
        } else if (iconRes == -1) {
            ic = new HomeIconView(ctx);
        } else if (iconRes == -2) {
            ic = new BookmarkIconView(ctx);
        } else {
            ImageView iv = new ImageView(ctx);
            iv.setImageResource(iconRes);
            ic = iv;
        }
        ic.setAlpha(0.86f);
        inner.addView(ic, new LinearLayout.LayoutParams(dp(17), dp(17)));

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(Color.parseColor("#DCE3F0"));
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(12), 0, 0, 0);
        tv.setSingleLine(true);
        tv.setAlpha(0f);
        inner.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        labelViews.add(tv);

        wrap.addView(inner, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        wrap.setOnFocusChangeListener((v, has) -> {
            styleRowFocus(v, has, key.equals(activeKey));
            ic.setAlpha(has || key.equals(activeKey) ? 1.0f : 0.72f);
            tv.setTextColor(Color.parseColor(has ? "#FFFFFF" : (key.equals(activeKey) ? "#E8BC66" : "#CBD5E1")));
            checkExpandState();
        });
        wrap.setOnKeyListener(this::handleSideKey);
        wrap.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected(key);
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32));
        lp.topMargin = dp(2);
        railCol.addView(wrap, lp);

        navItems.add(wrap);
        activeBars.add(bar);
        itemKeys.add(key);
    }

    public void setActiveKey(String key) {
        this.activeKey = key != null ? key : "home";
        for (int i = 0; i < navItems.size(); i++) {
            boolean isAct = itemKeys.get(i).equals(this.activeKey);
            activeBars.get(i).setVisibility(isAct ? View.VISIBLE : View.INVISIBLE);
            styleRowFocus(navItems.get(i), navItems.get(i).hasFocus(), isAct);
        }
    }

    public void focusActiveItem() {
        for (int i = 0; i < navItems.size(); i++) {
            if (itemKeys.get(i).equals(activeKey) && navItems.get(i).getVisibility() == View.VISIBLE) {
                navItems.get(i).requestFocus();
                return;
            }
        }
        for (View item : navItems) {
            if (item != null && item.getVisibility() == View.VISIBLE) {
                item.requestFocus();
                return;
            }
        }
    }

    private boolean handleSideKey(View v, int keyCode, KeyEvent ev) {
        if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (listener != null) listener.onExitRight();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            List<View> ordered = new ArrayList<>();
            if (profileRow != null && profileRow.getVisibility() == View.VISIBLE) ordered.add(profileRow);
            for (View item : navItems) {
                if (item != null && item.getVisibility() == View.VISIBLE) ordered.add(item);
            }
            int idx = ordered.indexOf(v);
            if (idx < 0) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (idx > 0) ordered.get(idx - 1).requestFocus();
                return true; // 100% determinístico — nunca escapa para o teclado ou conteúdo!
            } else {
                if (idx < ordered.size() - 1) ordered.get(idx + 1).requestFocus();
                return true; // 100% determinístico — nunca escapa para o teclado ou conteúdo!
            }
        }
        return false;
    }

    private void styleRowFocus(View v, boolean hasFocus, boolean isActive) {
        if (hasFocus) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(Color.parseColor("#26FFFFFF"));
            gd.setCornerRadius(dp(10));
            v.setBackground(gd);
        } else if (isActive) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(Color.parseColor("#10FFFFFF"));
            gd.setCornerRadius(dp(10));
            v.setBackground(gd);
        } else {
            v.setBackground(null);
        }
    }

    private void checkExpandState() {
        post(() -> {
            boolean anyFocused = hasFocus();
            setExpanded(anyFocused);
        });
    }

    public void setExpanded(boolean exp) {
        if (this.expanded == exp) return;
        this.expanded = exp;
        int from = getLayoutParams() != null && getLayoutParams().width > 0 ? getLayoutParams().width : collapsedPx;
        int to = exp ? expandedPx : collapsedPx;
        if (widthAnim != null) widthAnim.cancel();
        widthAnim = ValueAnimator.ofInt(from, to);
        widthAnim.setDuration(180L);
        widthAnim.setInterpolator(new DecelerateInterpolator());
        widthAnim.addUpdateListener(a -> {
            ViewGroup.LayoutParams lp = getLayoutParams();
            if (lp != null) {
                lp.width = (int) a.getAnimatedValue();
                setLayoutParams(lp);
            }
        });
        widthAnim.start();

        setBackground(makeDockBg(exp));

        float targetAlpha = exp ? 1f : 0f;
        for (TextView tv : labelViews) {
            tv.animate().alpha(targetAlpha).setDuration(exp ? 180L : 110L).start();
        }
    }

    private GradientDrawable makeDockBg(boolean exp) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(exp ? 16 : 14));
        g.setColor(Color.parseColor(exp ? "#F0060911" : "#8C060911"));
        g.setStroke(dp(1), Color.parseColor(exp ? "#1AFFFFFF" : "#0EFFFFFF"));
        return g;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
