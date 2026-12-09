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
 * Menu Lateral Editorial Cinema estilo Max para o SURUBIM TV Pro (60 FPS):
 * - Altura total (MATCH_PARENT) com cortina degradê horizontal suave (zero borda dura)
 * - Estado recolhido ultra-limpo (62dp): apenas ícones alinhados sem nenhum vazamento visual
 * - Estado expandido (236dp + 114dp de véu degradê): foco escuro translúcido sofisticado
 *   com borda dourada fina, filete lateral aceso e texto branco puro (azul celeste no Kids)
 * - Ícones ancorados na mesma coordenada X ao expandir/recolher (zero salto visual)
 * - Zero alocação em listeners de foco e zero requestLayout() por quadro
 */
public class ProSidebarView extends FrameLayout {

    public interface OnNavListener {
        void onNavSelected(String key);
        void onExitRight();
    }

    private static final int C_GOLD          = 0xFFE8BE66;
    private static final int C_GOLD_BRIGHT   = 0xFFF6D98E;
    private static final int C_GOLD_STROKE   = 0xB8E8BE66;
    private static final int C_KIDS          = 0xFF38BDF8;
    private static final int C_KIDS_BRIGHT   = 0xFF7DD3FC;
    private static final int C_KIDS_STROKE   = 0xB838BDF8;

    private static final int C_FOCUS_BG      = 0xFF172033;
    private static final int C_FOCUS_BG_KIDS = 0xFF0E263D;
    private static final int C_TEXT_IDLE     = 0xFF9AA6B8;
    private static final int C_TEXT_MUTED    = 0xFF707C91;
    private static final int C_ICON_IDLE     = 0xFFD0D9E8;
    private static final int C_DIVIDER       = 0x16FFFFFF;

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

    private View topDivider;
    private LinearLayout profileRow;
    private ProfilePickerHelper.AvatarCrestView profileAvatar;
    private TextView profileNameTv;
    private TextView profileSubTv;
    private GradientDrawable profFocusGold;
    private GradientDrawable profFocusKids;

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
            p.setStrokeWidth(Math.max(2f, w * 0.095f));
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
            p.setStrokeWidth(Math.max(2f, w * 0.10f));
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
            p.setStrokeWidth(Math.max(2f, w * 0.095f));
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
        this.collapsedPx = dp(62);
        this.railExpandedPx = dp(236);
        this.totalExpandedPx = dp(350);

        setClipChildren(true);
        setClipToPadding(true);
        if (Build.VERSION.SDK_INT >= 21) setElevation(dp(24));

        // Véu degradê horizontal suave (altura total, sem caixa nem borda dura)
        bgCollapsedScrim = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xA605070C, 0x5205070C, 0x0005070C}
        );
        bgExpandedScrim = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFA05070C, 0xF0070B14, 0xB805070C, 0x0005070C}
        );

        scrimBg = new View(ctx);
        scrimBg.setBackground(bgCollapsedScrim);
        addView(scrimBg, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        railCol = new LinearLayout(ctx);
        railCol.setOrientation(LinearLayout.VERTICAL);
        railCol.setPadding(dp(10), dp(24), dp(10), dp(22));
        addView(railCol, new LayoutParams(collapsedPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // ZONA 1: Marca + Perfil
        buildBrandHeader(ctx);
        buildProfileItem(ctx);

        topDivider = new View(ctx);
        topDivider.setBackgroundColor(C_DIVIDER);
        topDivider.setAlpha(0f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.setMargins(dp(10), dp(10), dp(10), dp(12));
        railCol.addView(topDivider, dlp);

        // ZONA 2: Busca + Catálogo espaçado
        addNavItem(ctx, "search", 0, "Buscar", 0);
        addNavItem(ctx, "home", -1, "Início", dp(8));
        addNavItem(ctx, "live", R.drawable.ic_home_live, "Ao Vivo", dp(4));
        addNavItem(ctx, "movies", R.drawable.ic_home_movies, "Filmes", dp(4));
        addNavItem(ctx, "series", R.drawable.ic_home_series, "Séries", dp(4));
        addNavItem(ctx, "mylist", -2, "Minha Lista", dp(4));
        addNavItem(ctx, "sports", R.drawable.ic_top_sports, "Esportes", dp(4));

        // ZONA 3: Ajustes ancorado no rodapé da TV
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
        row.setPadding(dp(9), dp(2), dp(6), dp(12));

        ImageView mark = new ImageView(ctx);
        mark.setImageResource(R.drawable.ic_brand_s_gold);
        row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout brandTxtWrap = new LinearLayout(ctx);
        brandTxtWrap.setOrientation(LinearLayout.HORIZONTAL);
        brandTxtWrap.setGravity(Gravity.CENTER_VERTICAL);
        brandTxtWrap.setPadding(dp(11), 0, 0, 0);
        brandTxtWrap.setVisibility(View.GONE);
        brandTxtWrap.setAlpha(0f);

        TextView brandTitle = new TextView(ctx);
        brandTitle.setText("SURUBIM");
        brandTitle.setTextColor(0xFFF5F7FC);
        brandTitle.setTextSize(13f);
        brandTitle.setLetterSpacing(0.20f);
        brandTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandTitle.setSingleLine(true);
        brandTxtWrap.addView(brandTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Selo PRO sofisticado em contorno dourado fino (estilo editorial)
        TextView brandBadge = new TextView(ctx);
        brandBadge.setText("PRO");
        brandBadge.setTextColor(C_GOLD_BRIGHT);
        brandBadge.setTextSize(8.5f);
        brandBadge.setLetterSpacing(0.14f);
        brandBadge.setTypeface(Typeface.DEFAULT_BOLD);
        brandBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(0x1AE8BE66);
        badgeBg.setCornerRadius(dp(5));
        badgeBg.setStroke(dp(1), 0x88E8BE66);
        brandBadge.setBackground(badgeBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = dp(8);
        brandTxtWrap.addView(brandBadge, blp);

        row.addView(brandTxtWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        revealViews.add(brandTxtWrap);

        railCol.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildProfileItem(Context ctx) {
        profileRow = new LinearLayout(ctx);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        profileRow.setPadding(dp(8), dp(6), dp(10), dp(6));
        profileRow.setFocusable(true);
        profileRow.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) profileRow.setDefaultFocusHighlightEnabled(false);

        profFocusGold = makeMaxFocusDrawable(false);
        profFocusKids = makeMaxFocusDrawable(true);

        profileAvatar = new ProfilePickerHelper.AvatarCrestView(ctx, "gold", "P");
        profileRow.addView(profileAvatar, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout pTxtCol = new LinearLayout(ctx);
        pTxtCol.setOrientation(LinearLayout.VERTICAL);
        pTxtCol.setPadding(dp(11), 0, 0, 0);
        pTxtCol.setVisibility(View.GONE);
        pTxtCol.setAlpha(0f);
        revealViews.add(pTxtCol);

        profileNameTv = new TextView(ctx);
        profileNameTv.setText("Perfil");
        profileNameTv.setTextColor(0xFFE6ECF6);
        profileNameTv.setTextSize(13f);
        profileNameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        profileNameTv.setSingleLine(true);
        profileNameTv.setEllipsize(TextUtils.TruncateAt.END);
        pTxtCol.addView(profileNameTv);

        profileSubTv = new TextView(ctx);
        profileSubTv.setText("Trocar perfil");
        profileSubTv.setTextColor(C_TEXT_MUTED);
        profileSubTv.setTextSize(9.5f);
        profileSubTv.setSingleLine(true);
        pTxtCol.addView(profileSubTv);

        profileRow.addView(pTxtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        profileRow.setOnFocusChangeListener((v, has) -> {
            v.setBackground(has ? (kidsMode ? profFocusKids : profFocusGold) : null);
            profileNameTv.setTextColor(has ? Color.WHITE : (kidsMode ? C_KIDS_BRIGHT : 0xFFE6ECF6));
            profileSubTv.setTextColor(has ? (kidsMode ? C_KIDS_BRIGHT : C_GOLD) : C_TEXT_MUTED);
            checkExpandState();
        });
        profileRow.setOnKeyListener(this::handleSideKey);
        profileRow.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected("profile");
        });
        profileRow.setVisibility(View.GONE);
        railCol.addView(profileRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
    }

    public void updateProfile(ProfileManager.Profile ap) {
        if (profileRow == null || profileAvatar == null || profileNameTv == null) return;
        this.kidsMode = (ap != null && ap.isKids);
        if (ap != null) {
            profileAvatar.update(ap.color, ap.name, ap.avatar);
            profileNameTv.setText(kidsMode ? (ap.name + " · KIDS") : ap.name);
            profileNameTv.setTextColor(profileRow.hasFocus() ? Color.WHITE : (kidsMode ? C_KIDS_BRIGHT : 0xFFE6ECF6));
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
        if (Build.VERSION.SDK_INT >= 26) wrap.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable bgFocusGold = makeMaxFocusDrawable(false);
        final GradientDrawable bgFocusKids = makeMaxFocusDrawable(true);

        // Filete vertical de assinatura (ativo ou focado)
        View bar = new View(ctx);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(C_GOLD_BRIGHT);
        barBg.setCornerRadius(dp(3));
        bar.setBackground(barBg);
        bar.setVisibility(View.INVISIBLE);
        LayoutParams barLp = new LayoutParams(dp(3), dp(18), Gravity.START | Gravity.CENTER_VERTICAL);
        barLp.leftMargin = dp(1);
        wrap.addView(bar, barLp);

        LinearLayout inner = new LinearLayout(ctx);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        // Coordenada X fixa do icone: paddingLeft=12dp (identico recolhido e expandido -> zero salto!)
        inner.setPadding(dp(12), 0, dp(12), 0);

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
        inner.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));

        final TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(C_TEXT_IDLE);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(14), 0, 0, 0);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setVisibility(View.GONE);
        tv.setAlpha(0f);
        inner.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        revealViews.add(tv);

        wrap.addView(inner, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final int idx = navItems.size();
        wrap.setTag(new Object[]{bgFocusGold, bgFocusKids});

        wrap.setOnFocusChangeListener((v, has) -> {
            applyNavVisual(idx, has);
            checkExpandState();
        });
        wrap.setOnKeyListener(this::handleSideKey);
        wrap.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected(key);
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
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

        GradientDrawable bgGold = null, bgKids = null;
        Object tag = wrap.getTag();
        if (tag instanceof Object[]) {
            Object[] arr = (Object[]) tag;
            if (arr.length >= 2) {
                bgGold = (GradientDrawable) arr[0];
                bgKids = (GradientDrawable) arr[1];
            }
        }

        int accentBright = kidsMode ? C_KIDS_BRIGHT : C_GOLD_BRIGHT;
        int accentSoft   = kidsMode ? C_KIDS : C_GOLD;
        if (bar.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) bar.getBackground()).setColor(hasFocus ? accentBright : accentSoft);
        }

        if (hasFocus) {
            wrap.setBackground(kidsMode ? bgKids : bgGold);
            bar.setVisibility(View.VISIBLE);
            tv.setTextColor(Color.WHITE);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tintIcon(ic, Color.WHITE, 1.0f);
        } else if (isAct) {
            // Sem caixa no estado inativo/recolhido -> visual 100% limpo sem vazamento!
            wrap.setBackground(null);
            bar.setVisibility(View.VISIBLE);
            tv.setTextColor(accentSoft);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tintIcon(ic, accentSoft, 1.0f);
        } else {
            wrap.setBackground(null);
            bar.setVisibility(View.INVISIBLE);
            tv.setTextColor(C_TEXT_IDLE);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tintIcon(ic, C_ICON_IDLE, 0.64f);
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

    private GradientDrawable makeMaxFocusDrawable(boolean forKids) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(forKids ? C_FOCUS_BG_KIDS : C_FOCUS_BG);
        gd.setCornerRadius(dp(12));
        gd.setStroke(dp(1), forKids ? C_KIDS_STROKE : C_GOLD_STROKE);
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

        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null) {
            lp.width = exp ? totalExpandedPx : collapsedPx;
            setLayoutParams(lp);
        }
        ViewGroup.LayoutParams rlp = railCol.getLayoutParams();
        if (rlp != null) {
            rlp.width = exp ? railExpandedPx : collapsedPx;
            railCol.setLayoutParams(rlp);
        }

        scrimBg.setBackground(exp ? bgExpandedScrim : bgCollapsedScrim);
        if (topDivider != null) {
            topDivider.animate().cancel();
            topDivider.animate().alpha(exp ? 1f : 0f).setDuration(140L).start();
        }

        if (exp) {
            for (View rv : revealViews) {
                rv.animate().cancel();
                rv.setVisibility(View.VISIBLE);
                rv.setAlpha(0f);
                rv.animate().alpha(1f).setDuration(150L).start();
            }
        } else {
            for (View rv : revealViews) {
                rv.animate().cancel();
                rv.setAlpha(0f);
                rv.setVisibility(View.GONE);
            }
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
