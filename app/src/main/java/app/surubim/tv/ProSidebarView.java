package app.surubim.tv;

import android.content.Context;
import android.graphics.Canvas;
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
 * Menu Lateral Minimalista (estilo Max) para o SURUBIM TV Pro (60 FPS):
 * - Zero caixas, zero bordas, zero sombra lateral (elevation 0) e zero fundo quando recolhido
 * - Recolhido: apenas ícones centrais flutuando 100% transparentes sobre a Hero full-bleed
 * - Expandido: véu degradê largo e neutro (560dp), cores suaves, alinhamento pixel-a-pixel
 *   em coluna fixa (slot 24dp para todos os ícones + filete vertical "|" + rótulo)
 */
public class ProSidebarView extends FrameLayout {

    public interface OnNavListener {
        void onNavSelected(String key);
        void onExitRight();
    }

    // Cores neutras suaves (sem azul saturado ou branco estourado)
    private static final int C_WHITE       = 0xF5FFFFFF;
    private static final int C_TEXT_IDLE   = 0xA8FFFFFF;
    private static final int C_ICON_IDLE   = 0xB8FFFFFF;
    private static final int C_KIDS_ACCENT = 0xFF7DD3FC;

    private final int collapsedPx;
    private final int railExpandedPx;
    private final int totalExpandedPx;

    private final View scrimBg;
    private final LinearLayout railCol;
    private final LinearLayout topZone;
    private final LinearLayout bottomZone;

    private final List<TextView> labelViews = new ArrayList<>();
    private final List<View> navItems = new ArrayList<>();
    private final List<View> navIcons = new ArrayList<>();
    private final List<TextView> navLabels = new ArrayList<>();
    private final List<View> focusBars = new ArrayList<>();
    private final List<String> itemKeys = new ArrayList<>();

    private final GradientDrawable bgExpandedScrim;

    private LinearLayout profileRow;
    private ProfilePickerHelper.AvatarCrestView profileAvatar;
    private View profileFocusBar;
    private TextView profileNameTv;

    private boolean expanded = false;
    private boolean kidsMode = false;
    private String activeKey = "home";
    private final OnNavListener listener;

    private interface TintableIcon {
        void setIconColor(int color, boolean filled);
    }

    private static class HomeIconView extends View implements TintableIcon {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean isFilled = false;
        HomeIconView(Context ctx) {
            super(ctx);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(C_ICON_IDLE);
        }
        @Override
        public void setIconColor(int color, boolean filled) {
            if (p.getColor() != color || isFilled != filled) {
                p.setColor(color);
                isFilled = filled;
                invalidate();
            }
        }
        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStrokeWidth(Math.max(2f, w * 0.09f));
            path.reset();
            if (isFilled) {
                p.setStyle(Paint.Style.FILL);
                path.moveTo(w * 0.50f, h * 0.14f);
                path.lineTo(w * 0.86f, h * 0.47f);
                path.lineTo(w * 0.76f, h * 0.47f);
                path.lineTo(w * 0.76f, h * 0.84f);
                path.lineTo(w * 0.24f, h * 0.84f);
                path.lineTo(w * 0.24f, h * 0.47f);
                path.lineTo(w * 0.14f, h * 0.47f);
                path.close();
                c.drawPath(path, p);
            } else {
                p.setStyle(Paint.Style.STROKE);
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
        public void setIconColor(int color, boolean filled) {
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
            float r = w * 0.28f;
            float cx = w * 0.43f, cy = h * 0.43f;
            c.drawCircle(cx, cy, r, p);
            c.drawLine(cx + r * 0.72f, cy + r * 0.72f, w * 0.85f, h * 0.85f, p);
        }
    }

    private static class BookmarkIconView extends View implements TintableIcon {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean isFilled = false;
        BookmarkIconView(Context c) {
            super(c);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(C_ICON_IDLE);
        }
        @Override
        public void setIconColor(int color, boolean filled) {
            if (p.getColor() != color || isFilled != filled) {
                p.setColor(color);
                isFilled = filled;
                invalidate();
            }
        }
        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            p.setStyle(isFilled ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, w * 0.09f));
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
        this.collapsedPx = dp(68);
        this.railExpandedPx = dp(264);
        this.totalExpandedPx = dp(560);

        setClipChildren(true);
        setClipToPadding(true);
        // Zero elevation: evita qualquer linha/sombra vertical de "caixote" sobre a Hero
        if (Build.VERSION.SDK_INT >= 21) setElevation(0f);

        // Véu degradê largo em 6 níveis neutros somente ao expandir (recolhido = 100% transparente)
        bgExpandedScrim = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        0xE805070C,
                        0xD205070C,
                        0xA405070C,
                        0x6205070C,
                        0x2405070C,
                        0x0005070C
                }
        );

        scrimBg = new View(ctx);
        scrimBg.setBackground(null);
        addView(scrimBg, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        railCol = new LinearLayout(ctx);
        railCol.setOrientation(LinearLayout.VERTICAL);
        railCol.setPadding(dp(22), dp(26), dp(12), dp(26));
        addView(railCol, new LayoutParams(collapsedPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        // ZONA SUPERIOR (INVISIBLE quando recolhido -> zero salto vertical dos ícones centrais)
        topZone = new LinearLayout(ctx);
        topZone.setOrientation(LinearLayout.VERTICAL);
        topZone.setVisibility(View.INVISIBLE);
        topZone.setAlpha(0f);
        buildProfileItem(ctx, topZone);
        addNavItem(ctx, topZone, "mylist", -2, "Minha Lista", dp(4), dp(40));
        railCol.addView(topZone, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Respiro superior flexível (centraliza a navegação principal como no Max)
        railCol.addView(new View(ctx), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ZONA CENTRAL (sempre visível recolhida e expandida, mesma posição exata X/Y)
        addNavItem(ctx, railCol, "search", 0, "Buscar", 0, dp(42));
        addNavItem(ctx, railCol, "home", -1, "Início", dp(4), dp(42));
        addNavItem(ctx, railCol, "live", R.drawable.ic_home_live, "Ao Vivo", dp(4), dp(42));
        addNavItem(ctx, railCol, "movies", R.drawable.ic_home_movies, "Filmes", dp(4), dp(42));
        addNavItem(ctx, railCol, "series", R.drawable.ic_home_series, "Séries", dp(4), dp(42));
        addNavItem(ctx, railCol, "sports", R.drawable.ic_top_sports, "Esportes", dp(4), dp(42));

        // Respiro inferior flexível (empurra Ajustes para a base da TV)
        railCol.addView(new View(ctx), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f));

        // ZONA INFERIOR (revelada suavemente ao expandir)
        bottomZone = new LinearLayout(ctx);
        bottomZone.setOrientation(LinearLayout.VERTICAL);
        bottomZone.setVisibility(View.INVISIBLE);
        bottomZone.setAlpha(0f);
        addNavItem(ctx, bottomZone, "settings", R.drawable.ic_top_settings, "Ajustes", 0, dp(40));
        railCol.addView(bottomZone, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setActiveKey("home");
    }

    public int getCollapsedWidthPx() {
        return collapsedPx;
    }

    private FrameLayout wrapInIconSlot(Context ctx, View iconView, int iconSizePx) {
        FrameLayout slot = new FrameLayout(ctx);
        slot.addView(iconView, new FrameLayout.LayoutParams(iconSizePx, iconSizePx, Gravity.CENTER));
        return slot;
    }

    private void buildProfileItem(Context ctx, LinearLayout parent) {
        profileRow = new LinearLayout(ctx);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        profileRow.setFocusable(true);
        profileRow.setClickable(true);
        profileRow.setBackground(null);
        if (Build.VERSION.SDK_INT >= 26) profileRow.setDefaultFocusHighlightEnabled(false);

        profileAvatar = new ProfilePickerHelper.AvatarCrestView(ctx, "gold", "P");
        profileRow.addView(wrapInIconSlot(ctx, profileAvatar, dp(22)), new LinearLayout.LayoutParams(dp(24), dp(24)));

        profileFocusBar = new View(ctx);
        profileFocusBar.setBackgroundColor(C_WHITE);
        profileFocusBar.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(dp(2), dp(15));
        fblp.leftMargin = dp(12);
        fblp.rightMargin = dp(12);
        profileRow.addView(profileFocusBar, fblp);

        profileNameTv = new TextView(ctx);
        profileNameTv.setText("Perfil");
        profileNameTv.setTextColor(C_TEXT_IDLE);
        profileNameTv.setTextSize(14f);
        profileNameTv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        profileNameTv.setSingleLine(true);
        profileNameTv.setEllipsize(TextUtils.TruncateAt.END);
        profileRow.addView(profileNameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        profileRow.setOnFocusChangeListener((v, has) -> {
            profileFocusBar.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
            profileFocusBar.setBackgroundColor(kidsMode ? C_KIDS_ACCENT : C_WHITE);
            profileNameTv.setTextColor(has ? C_WHITE : (kidsMode ? C_KIDS_ACCENT : C_TEXT_IDLE));
            profileNameTv.setTypeface(Typeface.create(has ? "sans-serif-medium" : "sans-serif", has ? Typeface.BOLD : Typeface.NORMAL));
            checkExpandState();
        });
        profileRow.setOnKeyListener(this::handleSideKey);
        profileRow.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected("profile");
        });
        profileRow.setVisibility(View.GONE);
        parent.addView(profileRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
    }

    public void updateProfile(ProfileManager.Profile ap) {
        if (profileRow == null || profileAvatar == null || profileNameTv == null) return;
        this.kidsMode = (ap != null && ap.isKids);
        if (ap != null) {
            profileAvatar.update(ap.color, ap.name, ap.avatar);
            profileNameTv.setText(kidsMode ? (ap.name + " · Kids") : ap.name);
            profileNameTv.setTextColor(profileRow.hasFocus() ? C_WHITE : (kidsMode ? C_KIDS_ACCENT : C_TEXT_IDLE));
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

    private void addNavItem(Context ctx, LinearLayout parent, final String key, int iconRes, String label, int topGapPx, int heightPx) {
        final LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackground(null);
        if (Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);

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
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ic = iv;
        }
        row.addView(wrapInIconSlot(ctx, ic, dp(19)), new LinearLayout.LayoutParams(dp(24), dp(24)));

        // Assinatura minimalista estilo Max: filete vertical fino "|" no eixo exato entre ícone e texto
        final View bar = new View(ctx);
        bar.setBackgroundColor(C_WHITE);
        bar.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(2), dp(15));
        blp.leftMargin = dp(12);
        blp.rightMargin = dp(12);
        row.addView(bar, blp);

        final TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(C_TEXT_IDLE);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setAlpha(0f);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        labelViews.add(tv);

        final int idx = navItems.size();
        row.setOnFocusChangeListener((v, has) -> {
            applyNavVisual(idx, has);
            checkExpandState();
        });
        row.setOnKeyListener(this::handleSideKey);
        row.setOnClickListener(v -> {
            if (listener != null) listener.onNavSelected(key);
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
        lp.topMargin = topGapPx;
        parent.addView(row, lp);

        navItems.add(row);
        navIcons.add(ic);
        navLabels.add(tv);
        focusBars.add(bar);
        itemKeys.add(key);
    }

    private void applyNavVisual(int idx, boolean hasFocus) {
        if (idx < 0 || idx >= navItems.size()) return;
        View ic = navIcons.get(idx);
        TextView tv = navLabels.get(idx);
        View bar = focusBars.get(idx);
        boolean isAct = itemKeys.get(idx).equals(this.activeKey);

        if (hasFocus) {
            bar.setBackgroundColor(kidsMode ? C_KIDS_ACCENT : C_WHITE);
            bar.setVisibility(View.VISIBLE);
            tv.setTextColor(C_WHITE);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tintIcon(ic, C_WHITE, 1.0f, true);
        } else if (isAct) {
            bar.setVisibility(View.INVISIBLE);
            tv.setTextColor(C_WHITE);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tintIcon(ic, C_WHITE, 0.96f, true);
        } else {
            bar.setVisibility(View.INVISIBLE);
            tv.setTextColor(C_TEXT_IDLE);
            tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            tintIcon(ic, C_ICON_IDLE, 0.56f, false);
        }
    }

    private static void tintIcon(View ic, int color, float alpha, boolean filled) {
        ic.setAlpha(alpha);
        if (ic instanceof TintableIcon) {
            ((TintableIcon) ic).setIconColor(color, filled);
        } else if (ic instanceof ImageView) {
            ((ImageView) ic).setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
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

        scrimBg.setBackground(exp ? bgExpandedScrim : null);

        if (exp) {
            topZone.animate().cancel();
            topZone.setVisibility(View.VISIBLE);
            topZone.animate().alpha(1f).setDuration(150L).start();

            bottomZone.animate().cancel();
            bottomZone.setVisibility(View.VISIBLE);
            bottomZone.animate().alpha(1f).setDuration(150L).start();

            for (TextView tv : labelViews) {
                tv.animate().cancel();
                tv.animate().alpha(1f).setDuration(150L).start();
            }
        } else {
            topZone.animate().cancel();
            topZone.setAlpha(0f);
            topZone.setVisibility(View.INVISIBLE);

            bottomZone.animate().cancel();
            bottomZone.setAlpha(0f);
            bottomZone.setVisibility(View.INVISIBLE);

            for (TextView tv : labelViews) {
                tv.animate().cancel();
                tv.setAlpha(0f);
            }
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
