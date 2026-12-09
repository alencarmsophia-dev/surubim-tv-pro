package app.surubim.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Menu Lateral Cinema estilo Apple TV para o SURUBIM TV Pro (60 FPS):
 * - Altura total (MATCH_PARENT) com cortina degradê horizontal suave (sem borda dura cortando posters)
 * - 3 zonas claras com respiro de sala: Marca+Perfil no topo, Navegação espaçada (42dp) no centro, Ajustes no rodapé
 * - Foco em cápsula preenchida de alto contraste (Dourado Champanhe no padrão / Azul Celeste no Kids)
 * - Zero alocação em listeners de foco e zero requestLayout() por quadro
 */
public class ProSidebarView extends FrameLayout {

    public interface OnNavListener {
        void onNavSelected(String key);
        void onExitRight();
    }

    private static final int C_DARK_INK       = 0xFF05070C;
    private static final int C_GOLD_START     = 0xFFF6D98E;
    private static final int C_GOLD_END       = 0xFFD9A441;
    private static final int C_KIDS_START     = 0xFF38BDF8;
    private static final int C_KIDS_END       = 0xFF2DD4BF;
    private static final int C_TEXT_IDLE      = 0xFFCBD5E1;
    private static final int C_TEXT_MUTED     = 0xFF8A94A6;
    private static final int C_TEXT_ACTIVE    = 0xFFF6D98E;
    private static final int C_TEXT_ACT_KIDS  = 0xFF7DD3FC;
    private static final int C_ICON_IDLE      = 0xFFE2E8F0;

    private final int collapsedPx;
    private final int railExpandedPx;
    private final int totalExpandedPx;

    private final View scrimBg;
    private final LinearLayout railCol;
    private final List<View> revealViews = new ArrayList<>();
    private final List<View> navItems = new ArrayList<>();
    private final List<View> navIcons = new ArrayList<>();
    private final List<TextView> navLabels = new ArrayList<>();
    private final List<View> activeBars = new ArrayList<>();
    private final List<String> itemKeys = new ArrayList<>();

    private final GradientDrawable bgCollapsedScrim;
    private final GradientDrawable bgExpandedScrim;

    private TextView brandTitle;
    private TextView brandBadge;
    private LinearLayout profileRow;
    private ProfilePickerHelper.AvatarCrestView profileAvatar;
    private TextView profileNameTv;
    private TextView profileSubTv;

    private boolean expanded = false;
    private boolean kidsMode = false;
    private String activeKey = "home";
    private final OnNavListener listener;

    private interface TintableIcon {
        void setIconColor(int color);
    }

    private static class HomeIconView extends View implements TintableIcon {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        HomeIconView(Context ctx) {
            super(ctx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(C_ICON_IDLE);
        }
        @Override
        public void setIconColor(int color) {
            if (p.getColor() != color) {
                p.setColor(color);
                invalidate();
            }
        }
        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStrokeWidth(Math.max(2f, w * 0.10f));
            path.reset();
            path.moveTo(w * 0.15f, h * 0.48f);
            path.lineTo(w * 0.50f, h * 0.17f);
            path.lineTo(w * 0.85f, h * 0.48f);
            path.moveTo(w * 0.25f, h * 0.44f);
            path.lineTo(w * 0.25f, h * 0.83f);
            path.lineTo(w * 0.75f, h * 0.83f);
            path.lineTo(w * 0.75f, h * 0.44f);
            c.drawPath(path, p);
        }
    }

    private static class SearchIconView extends View implements TintableIcon {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        SearchIconView(Context ctx) {
            super(ctx);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(C_ICON_IDLE);
        }
        @Override
        public void setIconColor(int color) {
            if (p.getColor() != color) {
                p.setColor(color);
                invalidate();
            }
        }
        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStrokeWidth(Math.max(2f, w * 0.105f));
            float r = w * 0.28f;
            float cx = w * 0.43f, cy = h * 0.43f;
            c.drawCircle(cx, cy, r, p);
            c.drawLine(cx + r * 0.72f, cy + r * 0.72f, w * 0.85f, h * 0.85f, p);
        }
    }

    private static class BookmarkIconView extends View implements TintableIcon {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        BookmarkIconView(Context c) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(C_ICON_IDLE);
        }
        @Override
        public void setIconColor(int color) {
            if (p.getColor() != color) {
                p.setColor(color);
                invalidate();
            }
        }
        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStrokeWidth(Math.max(2f, w * 0.10f));
            path.reset();
            path.moveTo(w * 0.24f, h * 0.15f);
            path.lineTo(w * 0.76f, h * 0.15f);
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
        this.collapsedPx = dp(64);
        this.railExpandedPx = dp(244);
        this.totalExpandedPx = dp(350);

        setClipChildren(false);
        setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 21) setElevation(dp(24));

        // Degradê suave de altura total (zero caixa com borda dura cortando os posters)
        bgCollapsedScrim = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xB805070C, 0x6605070C, 0x0005070C}
        );
        bgExpandedScrim = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFA05070C, 0xEE070B14, 0xA805070C, 0x0005070C}
        );

        scrimBg = new View(ctx);
        scrimBg.setBackground(bgCollapsedScrim);
        addView(scrimBg, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        railCol = new LinearLayout(ctx);
        railCol.setOrientation(LinearLayout.VERTICAL);
        railCol.setPadding(dp(12), dp(26), dp(14), dp(24));
        railCol.setClipChildren(false);
        railCol.setClipToPadding(false);
        addView(railCol, new LayoutParams(railExpandedPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // ZONA 1: Marca + Perfil
        buildBrandHeader(ctx);
        buildProfileItem(ctx);

        // Respiro limpo entre conta e navegação
        View topGap = new View(ctx);
        railCol.addView(topGap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)));

        // ZONA 2: Ação rápida (Buscar) + Catálogo espaçado
        addNavItem(ctx, "search", 0, "Buscar", 0);
        addNavItem(ctx, "home", -1, "Início", dp(10));
        addNavItem(ctx, "live", R.drawable.ic_home_live, "Ao Vivo", dp(4));
        addNavItem(ctx, "movies", R.drawable.ic_home_movies, "Filmes", dp(4));
        addNavItem(ctx, "series", R.drawable.ic_home_series, "Séries", dp(4));
        addNavItem(ctx, "mylist", -2, "Minha Lista", dp(4));
        addNavItem(ctx, "sports", R.drawable.ic_top_sports, "Esportes", dp(4));

        // ZONA 3: Espaçador flexível ancora Ajustes no rodapé da TV
        View flexSpacer = new View(ctx);
        railCol.addView(flexSpacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addNavItem(ctx, "settings", R.drawable.ic_top_settings, "Ajustes", 0);

        setActiveKey("home");
    }

    public int getCollapsedWidthPx() {
        return collapsedPx;
    }

    private void buildBrandHeader(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(2), dp(4), dp(12));

        ImageView mark = new ImageView(ctx);
        mark.setImageResource(R.drawable.ic_brand_s_gold);
        row.addView(mark, new LinearLayout.LayoutParams(dp(26), dp(26)));

        brandTitle = new TextView(ctx);
        brandTitle.setText("SURUBIM");
        brandTitle.setTextColor(0xFFF5F7FC);
        brandTitle.setTextSize(13.5f);
        brandTitle.setLetterSpacing(0.16f);
        brandTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandTitle.setPadding(dp(11), 0, 0, 0);
        brandTitle.setSingleLine(true);
        brandTitle.setAlpha(0f);
        row.addView(brandTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        revealViews.add(brandTitle);

        brandBadge = new TextView(ctx);
        brandBadge.setText("PRO");
        brandBadge.setTextColor(C_DARK_INK);
        brandBadge.setTextSize(9f);
        brandBadge.setLetterSpacing(0.12f);
        brandBadge.setTypeface(Typeface.DEFAULT_BOLD);
        brandBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable badgeBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{C_GOLD_START, C_GOLD_END}
        );
        badgeBg.setCornerRadius(dp(6));
        brandBadge.setBackground(badgeBg);
        brandBadge.setAlpha(0f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(8);
        row.addView(brandBadge, blp);
        revealViews.add(brandBadge);

        railCol.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildProfileItem(Context ctx) {
        profileRow = new LinearLayout(ctx);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        profileRow.setPadding(dp(6), dp(6), dp(12), dp(6));
        profileRow.setFocusable(true);
        profileRow.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) profileRow.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable profIdleBg = new GradientDrawable();
        profIdleBg.setCornerRadius(dp(24));
        profIdleBg.setColor(Color.TRANSPARENT);

        final GradientDrawable profFocusGold = makeFocusPillDrawable(false);
        final GradientDrawable profFocusKids = makeFocusPillDrawable(true);
        profileRow.setBackground(profIdleBg);

        profileAvatar = new ProfilePickerHelper.AvatarCrestView(ctx, "gold", "P");
        profileRow.addView(profileAvatar, new LinearLayout.LayoutParams(dp(30), dp(30)));

        LinearLayout pTxtCol = new LinearLayout(ctx);
        pTxtCol.setOrientation(LinearLayout.VERTICAL);
        pTxtCol.setPadding(dp(11), 0, 0, 0);
        pTxtCol.setAlpha(0f);
        revealViews.add(pTxtCol);

        profileNameTv = new TextView(ctx);
        profileNameTv.setText("Perfil");
        profileNameTv.setTextColor(Color.WHITE);
        profileNameTv.setTextSize(13.5f);
        profileNameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        profileNameTv.setSingleLine(true);
        profileNameTv.setEllipsize(TextUtils.TruncateAt.END);
        pTxtCol.addView(profileNameTv);

        profileSubTv = new TextView(ctx);
        profileSubTv.setText("Trocar perfil");
        profileSubTv.setTextColor(C_TEXT_MUTED);
        profileSubTv.setTextSize(10f);
        profileSubTv.setSingleLine(true);
        pTxtCol.addView(profileSubTv);

        profileRow.addView(pTxtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        profileRow.setOnFocusChangeListener((v, has) -> {
            v.setBackground(has ? (kidsMode ? profFocusKids : profFocusGold) : profIdleBg);
            profileNameTv.setTextColor(has ? C_DARK_INK : (kidsMode ? C_TEXT_ACT_KIDS : Color.WHITE));
            profileSubTv.setTextColor(has ? 0xCC05070C : C_TEXT_MUTED);
            v.animate().cancel();
            v.animate().scaleX(has ? 1.03f : 1f).scaleY(has ? 1.03f : 1f).setDuration(110L).start();
            checkExpandState();
        });
        profileRow.setOnKeyListener(this::handleSideKey);
        profileRow.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected("profile");
        });
        profileRow.setVisibility(View.GONE);
        railCol.addView(profileRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
    }

    public void updateProfile(ProfileManager.Profile ap) {
        if (profileRow == null || profileAvatar == null || profileNameTv == null) return;
        this.kidsMode = (ap != null && ap.isKids);
        if (ap != null) {
            profileAvatar.update(ap.color, ap.name, ap.avatar);
            profileNameTv.setText(kidsMode ? (ap.name + " · KIDS") : ap.name);
            profileNameTv.setTextColor(profileRow.hasFocus() ? C_DARK_INK : (kidsMode ? C_TEXT_ACT_KIDS : Color.WHITE));
            if (profileSubTv != null) {
                profileSubTv.setText(kidsMode ? "Modo Kids · Trocar" : "Trocar perfil");
            }
            profileRow.setVisibility(View.VISIBLE);
        } else {
            profileRow.setVisibility(View.GONE);
        }
        // No Perfil Kids: oculta 100% Canais ao Vivo e Esportes
        for (int i = 0; i < itemKeys.size() && i < navItems.size(); i++) {
            String k = itemKeys.get(i);
            if ("live".equals(k) || "sports".equals(k)) {
                navItems.get(i).setVisibility(kidsMode ? View.GONE : View.VISIBLE);
            }
        }
        setActiveKey(activeKey);
    }

    private void addNavItem(Context ctx, final String key, int iconRes, String label, int topGapPx) {
        final FrameLayout wrap = new FrameLayout(ctx);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        if (Build.VERSION.SDK_INT >= 26) wrap.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable bgFocusGold = makeFocusPillDrawable(false);
        final GradientDrawable bgFocusKids = makeFocusPillDrawable(true);
        final GradientDrawable bgActive = new GradientDrawable();
        bgActive.setCornerRadius(dp(22));
        bgActive.setColor(0x14FFFFFF);

        View bar = new View(ctx);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(C_GOLD_START);
        barBg.setCornerRadius(dp(4));
        bar.setBackground(barBg);
        bar.setVisibility(View.INVISIBLE);
        LayoutParams barLp = new LayoutParams(dp(3), dp(18), Gravity.START | Gravity.CENTER_VERTICAL);
        barLp.leftMargin = dp(2);
        wrap.addView(bar, barLp);

        LinearLayout inner = new LinearLayout(ctx);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(11), 0, dp(14), 0);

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
        inner.addView(ic, new LinearLayout.LayoutParams(dp(19), dp(19)));

        final TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(C_TEXT_IDLE);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(14), 0, 0, 0);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setAlpha(0f);
        inner.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        revealViews.add(tv);

        wrap.addView(inner, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final int idx = navItems.size();
        wrap.setTag(new Object[]{bgFocusGold, bgFocusKids, bgActive});

        wrap.setOnFocusChangeListener((v, has) -> {
            applyNavVisual(idx, has);
            v.animate().cancel();
            v.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f).setDuration(110L).start();
            checkExpandState();
        });
        wrap.setOnKeyListener(this::handleSideKey);
        wrap.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected(key);
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        lp.topMargin = topGapPx;
        railCol.addView(wrap, lp);

        navItems.add(wrap);
        navIcons.add(ic);
        navLabels.add(tv);
        activeBars.add(bar);
        itemKeys.add(key);
    }

    private void applyNavVisual(int idx, boolean hasFocus) {
        if (idx < 0 || idx >= navItems.size()) return;
        View wrap = navItems.get(idx);
        View ic = navIcons.get(idx);
        TextView tv = navLabels.get(idx);
        View bar = activeBars.get(idx);
        boolean isAct = itemKeys.get(idx).equals(this.activeKey);

        Object tag = wrap.getTag();
        GradientDrawable bgGold = null, bgKids = null, bgAct = null;
        if (tag instanceof Object[]) {
            Object[] arr = (Object[]) tag;
            if (arr.length >= 3) {
                bgGold = (GradientDrawable) arr[0];
                bgKids = (GradientDrawable) arr[1];
                bgAct  = (GradientDrawable) arr[2];
            }
        }

        if (hasFocus) {
            wrap.setBackground(kidsMode ? bgKids : bgGold);
            bar.setVisibility(View.INVISIBLE);
            tv.setTextColor(C_DARK_INK);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tintIcon(ic, C_DARK_INK, 1.0f);
        } else if (isAct) {
            wrap.setBackground(bgAct);
            bar.setVisibility(View.VISIBLE);
            if (bar.getBackground() instanceof GradientDrawable) {
                ((GradientDrawable) bar.getBackground()).setColor(kidsMode ? C_KIDS_START : C_GOLD_START);
            }
            int actCol = kidsMode ? C_TEXT_ACT_KIDS : C_TEXT_ACTIVE;
            tv.setTextColor(actCol);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tintIcon(ic, actCol, 1.0f);
        } else {
            wrap.setBackground(null);
            bar.setVisibility(View.INVISIBLE);
            tv.setTextColor(C_TEXT_IDLE);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tintIcon(ic, C_ICON_IDLE, 0.78f);
        }
    }

    private static void tintIcon(View ic, int color, float alpha) {
        ic.setAlpha(alpha);
        if (ic instanceof TintableIcon) {
            ((TintableIcon) ic).setIconColor(color);
        } else if (ic instanceof ImageView) {
            ((ImageView) ic).setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }

    private GradientDrawable makeFocusPillDrawable(boolean forKids) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                forKids ? new int[]{C_KIDS_START, C_KIDS_END} : new int[]{C_GOLD_START, C_GOLD_END}
        );
        gd.setCornerRadius(dp(22));
        return gd;
    }

    public void setActiveKey(String key) {
        this.activeKey = key != null ? key : "home";
        for (int i = 0; i < navItems.size(); i++) {
            applyNavVisual(i, navItems.get(i).hasFocus());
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
                return true;
            } else {
                if (idx < ordered.size() - 1) ordered.get(idx + 1).requestFocus();
                return true;
            }
        }
        return false;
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

        // 1 unica troca de largura (sem ValueAnimator chamando setLayoutParams a cada frame!)
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null) {
            lp.width = exp ? totalExpandedPx : collapsedPx;
            setLayoutParams(lp);
        }

        scrimBg.setBackground(exp ? bgExpandedScrim : bgCollapsedScrim);
        scrimBg.animate().cancel();
        scrimBg.setAlpha(exp ? 0.65f : 1f);
        scrimBg.animate().alpha(1f).setDuration(150L).start();

        float targetAlpha = exp ? 1f : 0f;
        float startShift = exp ? -dp(8) : 0f;
        for (View rv : revealViews) {
            rv.animate().cancel();
            if (exp) rv.setTranslationX(startShift);
            rv.animate().alpha(targetAlpha).translationX(0f).setDuration(exp ? 160L : 100L).start();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
