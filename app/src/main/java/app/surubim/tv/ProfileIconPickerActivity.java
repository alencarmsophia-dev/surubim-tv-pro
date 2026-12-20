package app.surubim.tv;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.List;

/**
 * TELA 3 (TV Pro Beta) — Escolha um ícone (estilo nativo Netflix TV OLED #000000):
 * - Top bar fixa e limpa: ic_arrow_back_24 + "Escolha um ícone" alinhada na guia de 48dp
 * - Seções unificadas (Header/Logo + Fileira horizontal) com alinhamento exato à esquerda (48dp),
 *   ritmo vertical constante e rolagem D-Pad inteligente que nunca corta o título da seção
 * - Seguro para TVs de 1 GB de RAM (RGB_565 192px via AvatarCatalog) + foco D-Pad 3dp branco.
 */
public class ProfileIconPickerActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID      = "profile_id";
    public static final String EXTRA_CURRENT_AVATAR  = "current_avatar";
    public static final String EXTRA_CURRENT_COLOR   = "current_color";
    public static final String EXTRA_PROFILE_NAME    = "profile_name";
    public static final String EXTRA_KIDS_ONLY       = "kids_only";
    public static final String EXTRA_SELECTED_AVATAR = "selected_avatar";

    private static final int EDGE_DP = 48;
    private static final int TILE_OUTER_DP = 108;
    private static final int TILE_CREST_DP = 102;
    private static final int TILE_INSET_DP = (TILE_OUTER_DP - TILE_CREST_DP) / 2; // 3dp
    private static final int TILE_GAP_DP = 14;

    private String profileId;
    private String currentAvatar;
    private String currentColor;
    private String profileName;
    private boolean kidsOnly;
    private View firstIconTile;
    private View selectedIconTile;
    private ScrollView mainScroll;
    private Runnable pendingScrollTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent it = getIntent();
        profileId     = it != null ? it.getStringExtra(EXTRA_PROFILE_ID) : "p1";
        currentAvatar = it != null ? it.getStringExtra(EXTRA_CURRENT_AVATAR) : "orig:leao";
        currentColor  = it != null ? it.getStringExtra(EXTRA_CURRENT_COLOR) : "gold";
        profileName   = it != null ? it.getStringExtra(EXTRA_PROFILE_NAME) : "Perfil";
        kidsOnly      = it != null && it.getBooleanExtra(EXTRA_KIDS_ONLY, false);

        if (currentAvatar == null) currentAvatar = "";
        if (currentColor == null) currentColor = kidsOnly ? "kids" : "gold";
        if (profileName == null || profileName.isEmpty()) profileName = "Perfil";

        setContentView(buildUi());
        final View initialFocus = selectedIconTile != null ? selectedIconTile : firstIconTile;
        if (initialFocus != null) {
            initialFocus.requestFocus();
        }
        if (mainScroll != null) {
            mainScroll.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    if (selectedIconTile != null) {
                        selectedIconTile.requestFocus();
                    } else {
                        mainScroll.scrollTo(0, 0);
                    }
                }
            });
        }
    }

    @Override
    public void finish() {
        super.finish();
        try {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable ignored) {}
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#000000"));

        // ==================== TOP BAR ====================
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.parseColor("#000000"));
        topBar.setPadding(dp(EDGE_DP), dp(22), dp(EDGE_DP), dp(14));

        FrameLayout btnBack = new FrameLayout(this);
        btnBack.setFocusable(true);
        btnBack.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnBack.setDefaultFocusHighlightEnabled(false);
        GradientDrawable bBg = new GradientDrawable();
        bBg.setColor(Color.parseColor("#161618"));
        bBg.setCornerRadius(dp(10));
        btnBack.setBackground(bBg);

        ImageView ivBack = new ImageView(this);
        ivBack.setImageResource(R.drawable.ic_arrow_back_24);
        ivBack.setColorFilter(Color.WHITE);
        btnBack.addView(ivBack, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        final GradientDrawable backGd = new GradientDrawable();
        backGd.setColor(0xFF161618);
        backGd.setCornerRadius(dp(10));
        btnBack.setBackground(backGd);
        btnBack.setOnFocusChangeListener((v, has) -> {
            backGd.setColor(has ? 0xFF2C2C2E : 0xFF161618);
            backGd.setStroke(has ? dp(2) : 0, has ? Color.WHITE : 0);
            if (has && mainScroll != null) {
                mainScroll.smoothScrollTo(0, 0);
            }
        });
        btnBack.setOnClickListener(v -> finish());
        topBar.addView(btnBack, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Escolha um ícone");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(23f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = dp(16);
        topBar.addView(tvTitle, tLp);

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ==================== CARROSSÉIS ====================
        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setClipChildren(true);
        mainScroll.setClipToPadding(true);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(0, dp(4), 0, dp(42));

        // 1. Originais SURUBIM
        LinearLayout origSection = createSectionContainer(content, true);
        addTextHeader(origSection, "Os clássicos");
        HorizontalScrollView origHsv = createHorizontalRow(origSection);
        LinearLayout origRow = (LinearLayout) origHsv.getChildAt(0);
        for (AvatarCatalog.AvatarOption opt : AvatarCatalog.getOriginals()) {
            View tile = buildTvIconTile(origHsv, origSection, true, opt.id);
            if (firstIconTile == null) firstIconTile = tile;
            origRow.addView(tile, tileLp(origRow.getChildCount() > 0));
        }

        // 2. Histórico (oculto se vazio)
        List<String> history = AvatarCatalog.getHistory(this, profileId, kidsOnly);
        if (!history.isEmpty()) {
            LinearLayout histSection = createSectionContainer(content, false);
            addTextHeader(histSection, "Histórico");
            HorizontalScrollView histHsv = createHorizontalRow(histSection);
            LinearLayout histRow = (LinearLayout) histHsv.getChildAt(0);
            for (String avId : history) {
                histRow.addView(buildTvIconTile(histHsv, histSection, false, avId),
                        tileLp(histRow.getChildCount() > 0));
            }
        }

        // 3. Fileiras por série com LOGO OFICIAL PNG (TMDB) + personagens/artes
        List<AvatarCatalog.SeriesShelf> shelves = AvatarCatalog.getSeriesShelves(kidsOnly);
        for (AvatarCatalog.SeriesShelf shelf : shelves) {
            LinearLayout serSection = createSectionContainer(content, false);
            addSeriesLogoHeader(serSection, shelf);
            HorizontalScrollView serHsv = createHorizontalRow(serSection);
            LinearLayout serRow = (LinearLayout) serHsv.getChildAt(0);
            for (AvatarCatalog.AvatarOption opt : shelf.slots) {
                serRow.addView(buildTvIconTile(serHsv, serSection, false, opt.id),
                        tileLp(serRow.getChildCount() > 0));
            }
        }

        mainScroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(mainScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private LinearLayout createSectionContainer(LinearLayout parent, boolean isFirst) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setClipChildren(false);
        section.setClipToPadding(false);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(isFirst ? 2 : 18);
        parent.addView(section, sLp);
        return section;
    }

    private void addTextHeader(LinearLayout section, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(17.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(EDGE_DP);
        lp.rightMargin = dp(EDGE_DP);
        lp.bottomMargin = dp(2);
        section.addView(tv, lp);
    }

    private void addSeriesLogoHeader(LinearLayout section, AvatarCatalog.SeriesShelf shelf) {
        FrameLayout headerBox = new FrameLayout(this);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        hLp.leftMargin = dp(EDGE_DP);
        hLp.rightMargin = dp(EDGE_DP);
        hLp.bottomMargin = dp(2);

        final TextView fallbackTv = new TextView(this);
        fallbackTv.setText(shelf.title.toUpperCase());
        fallbackTv.setTextColor(Color.parseColor("#F5F5F5"));
        fallbackTv.setTextSize(16f);
        fallbackTv.setLetterSpacing(0.08f);
        fallbackTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        headerBox.addView(fallbackTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL));

        final ImageView logoIv = new ImageView(this);
        logoIv.setAdjustViewBounds(true);
        logoIv.setScaleType(ImageView.ScaleType.FIT_START);
        logoIv.setMaxWidth(dp(240));
        logoIv.setMaxHeight(dp(34));
        logoIv.setVisibility(View.GONE);
        headerBox.addView(logoIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34), Gravity.START | Gravity.CENTER_VERTICAL));

        if (shelf.logoRes != 0) {
            logoIv.setImageResource(shelf.logoRes);
            logoIv.setAlpha(1f);
            logoIv.setVisibility(View.VISIBLE);
            fallbackTv.setVisibility(View.GONE);
        } else {
            AvatarCatalog.loadSeriesLogoAsync(this, shelf.tvId, (tvId, bmp) -> {
                if (!isFinishing() && !isDestroyed() && bmp != null && !bmp.isRecycled()) {
                    logoIv.setImageBitmap(bmp);
                    logoIv.setAlpha(0f);
                    logoIv.setVisibility(View.VISIBLE);
                    logoIv.animate().alpha(1f).setDuration(200L).start();
                    fallbackTv.setVisibility(View.GONE);
                }
            });
        }

        section.addView(headerBox, hLp);
    }

    private HorizontalScrollView createHorizontalRow(LinearLayout section) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        // Compensa exatamente o recuo interno de 3dp do anel de foco para alinhar a arte na guia de 48dp
        hsv.setPadding(dp(EDGE_DP - TILE_INSET_DP), dp(8), dp(EDGE_DP), dp(10));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        hsv.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        section.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hsv;
    }

    private LinearLayout.LayoutParams tileLp(boolean addGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(TILE_OUTER_DP), dp(TILE_OUTER_DP));
        if (addGap) lp.leftMargin = dp(TILE_GAP_DP);
        return lp;
    }

    private View buildTvIconTile(final HorizontalScrollView hsv, final View sectionBox,
                                 final boolean isFirstSection, final String avatarId) {
        boolean isSelected = avatarId.equals(currentAvatar);

        final FrameLayout box = new FrameLayout(this);
        box.setFocusable(true);
        box.setClickable(true);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 26) box.setDefaultFocusHighlightEnabled(false);
        box.setContentDescription(AvatarCatalog.labelFor(avatarId));

        ProfilePickerHelper.AvatarCrestView crest = new ProfilePickerHelper.AvatarCrestView(
                this, currentColor, profileName, avatarId);
        box.addView(crest, new FrameLayout.LayoutParams(dp(TILE_CREST_DP), dp(TILE_CREST_DP), Gravity.CENTER));

        final View focusRing = new View(this);
        GradientDrawable fGd = new GradientDrawable();
        fGd.setColor(Color.TRANSPARENT);
        fGd.setCornerRadius(dp(12));
        fGd.setStroke(dp(3), Color.WHITE);
        focusRing.setBackground(fGd);
        focusRing.setAlpha(0f);
        box.addView(focusRing, new FrameLayout.LayoutParams(dp(TILE_OUTER_DP), dp(TILE_OUTER_DP), Gravity.CENTER));

        if (isSelected) {
            if (selectedIconTile == null) selectedIconTile = box;
            FrameLayout chkWrap = new FrameLayout(this);
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(kidsOnly ? "#38BDF8" : "#FFFFFF"));
            cBg.setCornerRadius(dp(99));
            chkWrap.setBackground(cBg);

            ImageView chkIv = new ImageView(this);
            chkIv.setImageResource(R.drawable.ic_check_24);
            chkIv.setColorFilter(Color.BLACK);
            chkWrap.addView(chkIv, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));

            FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                    dp(22), dp(22), Gravity.TOP | Gravity.END);
            cLp.topMargin = dp(7);
            cLp.rightMargin = dp(7);
            box.addView(chkWrap, cLp);
        }

        box.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.06f : 1.0f).scaleY(has ? 1.06f : 1.0f).setDuration(140L).start();
            focusRing.animate().alpha(has ? 1f : 0f).setDuration(120L).start();
            if (has) {
                try {
                    int pad = dp(14);
                    Rect r = new Rect(-pad, 0, v.getWidth() + pad, v.getHeight());
                    hsv.requestChildRectangleOnScreen(v, r, false);
                } catch (Throwable ignored) {}
                if (mainScroll != null && sectionBox != null) {
                    if (pendingScrollTask != null) mainScroll.removeCallbacks(pendingScrollTask);
                    pendingScrollTask = () -> {
                        if (isFinishing() || isDestroyed()) return;
                        int targetY = isFirstSection ? 0 : Math.max(0, sectionBox.getTop() - dp(10));
                        mainScroll.smoothScrollTo(0, targetY);
                    };
                    mainScroll.post(pendingScrollTask);
                }
            }
        });

        box.setOnClickListener(v -> {
            if (kidsOnly && !AvatarCatalog.isKidsSafe(avatarId)) return;
            Intent res = new Intent();
            res.putExtra(EXTRA_SELECTED_AVATAR, avatarId);
            setResult(RESULT_OK, res);
            finish();
        });

        return box;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
