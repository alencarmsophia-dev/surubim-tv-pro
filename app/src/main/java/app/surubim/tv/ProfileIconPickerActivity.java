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
 * - Top bar limpa: ic_arrow_back_24 + "Escolha um ícone"
 * - Fileiras horizontais (avatares quadrados 112dp, raio 10dp, gap 14dp, ZERO texto embaixo):
 *   1. Originais SURUBIM
 *   2. Histórico (oculto se vazio)
 *   3. 1 fileira por série icônica com LOGO OFICIAL PNG da série via TMDB + 3 personagens/artes
 * - Seguro para TVs de 1 GB de RAM (RGB_565 192px via AvatarCatalog) + foco D-Pad 3dp branco.
 */
public class ProfileIconPickerActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID      = "profile_id";
    public static final String EXTRA_CURRENT_AVATAR  = "current_avatar";
    public static final String EXTRA_CURRENT_COLOR   = "current_color";
    public static final String EXTRA_PROFILE_NAME    = "profile_name";
    public static final String EXTRA_KIDS_ONLY       = "kids_only";
    public static final String EXTRA_SELECTED_AVATAR = "selected_avatar";

    private String profileId;
    private String currentAvatar;
    private String currentColor;
    private String profileName;
    private boolean kidsOnly;
    private View firstIconTile;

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
        if (firstIconTile != null) firstIconTile.requestFocus();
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
        topBar.setPadding(dp(44), dp(24), dp(44), dp(14));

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
        btnBack.setOnFocusChangeListener((v, has) -> {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(Color.parseColor(has ? "#2C2C2E" : "#161618"));
            gd.setCornerRadius(dp(10));
            if (has) gd.setStroke(dp(2), Color.WHITE);
            v.setBackground(gd);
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
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(0, dp(6), 0, dp(36));

        // 1. Originais SURUBIM
        addTextHeader(content, "Os clássicos", false);
        HorizontalScrollView origHsv = createHorizontalRow(content);
        LinearLayout origRow = (LinearLayout) origHsv.getChildAt(0);
        for (AvatarCatalog.AvatarOption opt : AvatarCatalog.getOriginals()) {
            View tile = buildTvIconTile(origHsv, opt.id);
            if (firstIconTile == null) firstIconTile = tile;
            origRow.addView(tile, tileLp(origRow.getChildCount() > 0));
        }

        // 2. Histórico (oculto se vazio)
        List<String> history = AvatarCatalog.getHistory(this, profileId, kidsOnly);
        if (!history.isEmpty()) {
            addTextHeader(content, "Histórico", true);
            HorizontalScrollView histHsv = createHorizontalRow(content);
            LinearLayout histRow = (LinearLayout) histHsv.getChildAt(0);
            for (String avId : history) {
                histRow.addView(buildTvIconTile(histHsv, avId), tileLp(histRow.getChildCount() > 0));
            }
        }

        // 3. Fileiras por série com LOGO OFICIAL PNG (TMDB) + 3 personagens/artes
        List<AvatarCatalog.SeriesShelf> shelves = AvatarCatalog.getSeriesShelves(kidsOnly);
        for (AvatarCatalog.SeriesShelf shelf : shelves) {
            addSeriesLogoHeader(content, shelf);
            HorizontalScrollView serHsv = createHorizontalRow(content);
            LinearLayout serRow = (LinearLayout) serHsv.getChildAt(0);
            for (AvatarCatalog.AvatarOption opt : shelf.slots) {
                serRow.addView(buildTvIconTile(serHsv, opt.id), tileLp(serRow.getChildCount() > 0));
            }
        }

        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void addTextHeader(LinearLayout parent, String text, boolean withTopMargin) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(17.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(44);
        lp.topMargin = dp(withTopMargin ? 20 : 4);
        lp.bottomMargin = dp(8);
        parent.addView(tv, lp);
    }

    private void addSeriesLogoHeader(LinearLayout parent, AvatarCatalog.SeriesShelf shelf) {
        FrameLayout headerBox = new FrameLayout(this);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        hLp.leftMargin = dp(44);
        hLp.rightMargin = dp(44);
        hLp.topMargin = dp(20);
        hLp.bottomMargin = dp(8);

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
        logoIv.setMaxWidth(dp(230));
        logoIv.setMaxHeight(dp(32));
        logoIv.setVisibility(View.GONE);
        headerBox.addView(logoIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32), Gravity.START | Gravity.CENTER_VERTICAL));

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

        parent.addView(headerBox, hLp);
    }

    private HorizontalScrollView createHorizontalRow(LinearLayout parent) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        hsv.setPadding(dp(44), dp(8), dp(44), dp(8));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        hsv.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hsv;
    }

    private LinearLayout.LayoutParams tileLp(boolean addGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(116), dp(116));
        if (addGap) lp.leftMargin = dp(14);
        return lp;
    }

    private View buildTvIconTile(final HorizontalScrollView hsv, final String avatarId) {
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
        box.addView(crest, new FrameLayout.LayoutParams(dp(110), dp(110), Gravity.CENTER));

        final View focusRing = new View(this);
        GradientDrawable fGd = new GradientDrawable();
        fGd.setColor(Color.TRANSPARENT);
        fGd.setCornerRadius(dp(12));
        fGd.setStroke(dp(3), Color.WHITE);
        focusRing.setBackground(fGd);
        focusRing.setAlpha(0f);
        box.addView(focusRing, new FrameLayout.LayoutParams(dp(116), dp(116), Gravity.CENTER));

        if (isSelected) {
            FrameLayout chkWrap = new FrameLayout(this);
            GradientDrawable cBg = new GradientDrawable();
            cBg.setColor(Color.parseColor(kidsOnly ? "#38BDF8" : "#FFFFFF"));
            cBg.setCornerRadius(dp(99));
            chkWrap.setBackground(cBg);

            ImageView chkIv = new ImageView(this);
            chkIv.setImageResource(R.drawable.ic_check_24);
            chkIv.setColorFilter(Color.BLACK);
            chkWrap.addView(chkIv, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));

            FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                    dp(22), dp(22), Gravity.TOP | Gravity.END);
            cLp.topMargin = dp(8);
            cLp.rightMargin = dp(8);
            box.addView(chkWrap, cLp);
        }

        box.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.09f : 1.0f).scaleY(has ? 1.09f : 1.0f).setDuration(150L).start();
            focusRing.animate().alpha(has ? 1f : 0f).setDuration(130L).start();
            if (has) {
                try {
                    Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
                    hsv.requestChildRectangleOnScreen(v, r, false);
                } catch (Throwable ignored) {}
            }
        });

        box.setOnClickListener(v -> {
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
