package app.surubim.tv;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tela de Detalhes de Filme — SURUBIM TV Pro (v1.11.21-beta):
 * - Layout Cinema OLED fiel à Opção 3 + transição vertical guiada 60 fps:
 *   Eyebrow "FILME", logo/título alinhado no topo esquerdo, metadados limpos sem bolhas,
 *   sinopse contida na área escura do scrim, botões horizontais 8dp (Assistir/Continuar + Minha Lista),
 *   aba "Você também pode gostar" com indicador exato na largura do texto e carrossel 2:3 sem corte.
 * - Pré-carregamento coordenado (backdrop + logo) antes da revelação suave.
 */
public class MovieDetailActivity extends AppCompatActivity {

    private static final int C_BG = 0xFF05070C;
    private static final int C_WHITE = 0xFFFFFFFF;
    private static final int C_TEXT_SUB = 0xFFCBD5E1;
    private static final int C_TEXT_MUTED = 0xFF8A97AB;

    private String movieTitle = "";
    private String movieUrl = "";
    private String movieLogo = "";
    private String movieGroup = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator smoothInterp = new DecelerateInterpolator(1.8f);

    private FrameLayout loaderOverlay;
    private boolean revealed = false;
    private boolean backdropReady = false;
    private boolean logoReady = false;
    private final Runnable revealSafetyRunnable = this::revealSmooth;
    private final Runnable logoGraceRunnable = this::tryRevealIfCoreReady;

    private boolean inLowerZone = false;
    private boolean suppressTabFocusSwitch = false;
    private boolean hasSimilar = false;
    private int lowerRestingOffsetPx = 0;
    private int logoDockDeltaPx = 0;

    private ImageView ivBackdrop;
    private View dimOverlay;
    private LinearLayout logoContainer;
    private ImageView ivTitleLogo;
    private TextView tvTitle;

    private LinearLayout heroDetailsBox;
    private TextView tvMetaLine;
    private TextView tvOverview;
    private TextView tvCast;
    private LinearLayout btnRow;
    private TextView btnPlay;
    private TextView btnFav;
    private TextView btnClearProg;

    private LinearLayout lowerZone;
    private TextView tabSimilar;
    private View tabSimilarUnderline;
    private RecyclerView rvSimilar;
    private SimilarMovieAdapter similarAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String t = getIntent().getStringExtra("title");
        movieTitle = t != null ? CatalogDb.stripYear2000(t) : "Filme";
        movieUrl = getIntent().getStringExtra("url");
        movieLogo = getIntent().getStringExtra("logo");
        movieGroup = getIntent().getStringExtra("group");
        if (movieUrl == null) movieUrl = "";
        if (movieLogo == null) movieLogo = "";
        if (movieGroup == null) movieGroup = "";

        buildUi();
        loadDetails();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshButtons();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!revealed && loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                return super.dispatchKeyEvent(event);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (inLowerZone) {
            exitLowerZone(true);
            return;
        }
        super.onBackPressed();
    }

    private void buildUi() {
        int sh = getResources().getDisplayMetrics().heightPixels;
        int sw = getResources().getDisplayMetrics().widthPixels;
        int safeX = dp(52);
        int logoTopPx = Math.round(sh * 0.135f);
        int heroDetailsTopPx = logoTopPx + dp(126);
        logoDockDeltaPx = -(logoTopPx - Math.round(sh * 0.055f));
        int lowerExpandedTopPx = Math.round(sh * 0.215f);
        int lowerRestingTopPx = Math.round(sh * 0.80f);
        lowerRestingOffsetPx = Math.max(dp(180), lowerRestingTopPx - lowerExpandedTopPx);
        int lowerHeightPx = Math.max(dp(340), sh - lowerExpandedTopPx);
        int overviewMaxW = Math.min(dp(420), Math.round(sw * 0.44f));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        root.setClipChildren(true);
        root.setClipToPadding(true);

        // 1. Backdrop HD full-bleed + Scrims cinematográficos
        ivBackdrop = new ImageView(this);
        ivBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivBackdrop.setAlpha(0f);
        root.addView(ivBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View leftScrim = new View(this);
        leftScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        0xFF05070C,
                        0xF605070C,
                        0xB805070C,
                        0x3A05070C,
                        0x0005070C
                }
        ));
        root.addView(leftScrim, new FrameLayout.LayoutParams(
                Math.round(sw * 0.68f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        View botScrim = new View(this);
        botScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{ 0xF505070C, 0x8C05070C, 0x0005070C }
        ));
        root.addView(botScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(sh * 0.42f), Gravity.BOTTOM));

        dimOverlay = new View(this);
        dimOverlay.setBackgroundColor(C_BG);
        dimOverlay.setAlpha(0f);
        root.addView(dimOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Eyebrow "FILME" + Logo/Título fixo no topo esquerdo
        logoContainer = new LinearLayout(this);
        logoContainer.setOrientation(LinearLayout.VERTICAL);
        logoContainer.setPivotX(0f);
        logoContainer.setPivotY(0f);
        logoContainer.setClipChildren(false);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText("FILME");
        tvEyebrow.setTextColor(0xFFB8C4D6);
        tvEyebrow.setTextSize(10.5f);
        tvEyebrow.setLetterSpacing(0.18f);
        tvEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eyeLp.bottomMargin = dp(5);
        logoContainer.addView(tvEyebrow, eyeLp);

        FrameLayout logoSlot = new FrameLayout(this);
        logoSlot.setClipChildren(false);

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setVisibility(View.GONE);
        logoSlot.addView(ivTitleLogo, new FrameLayout.LayoutParams(
                dp(340), dp(76), Gravity.START | Gravity.TOP));

        tvTitle = new TextView(this);
        tvTitle.setText(movieTitle);
        tvTitle.setTextColor(0xFFF8FAFC);
        tvTitle.setTextSize(30f);
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(12f, 0f, 3f, 0xCC000000);
        logoSlot.addView(tvTitle, new FrameLayout.LayoutParams(
                overviewMaxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.TOP));

        logoContainer.addView(logoSlot, new LinearLayout.LayoutParams(
                Math.max(dp(360), overviewMaxW), dp(80)));

        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        logoLp.leftMargin = safeX;
        logoLp.topMargin = logoTopPx;
        root.addView(logoContainer, logoLp);

        // 3. Bloco Hero (metadados limpos + sinopse na área escura + elenco + botões 8dp)
        heroDetailsBox = new LinearLayout(this);
        heroDetailsBox.setOrientation(LinearLayout.VERTICAL);
        heroDetailsBox.setPadding(dp(10), 0, dp(10), dp(10));
        heroDetailsBox.setClipChildren(false);
        heroDetailsBox.setClipToPadding(false);

        tvMetaLine = new TextView(this);
        tvMetaLine.setText("Filme");
        tvMetaLine.setTextColor(C_TEXT_SUB);
        tvMetaLine.setTextSize(13f);
        tvMetaLine.setLetterSpacing(0.015f);
        tvMetaLine.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvMetaLine.setMaxLines(1);
        tvMetaLine.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                Math.min(dp(480), Math.round(sw * 0.50f)), ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.leftMargin = dp(8);
        heroDetailsBox.addView(tvMetaLine, metaLp);

        tvOverview = new TextView(this);
        tvOverview.setText("");
        tvOverview.setTextColor(0xFFDCE3F0);
        tvOverview.setTextSize(13.5f);
        tvOverview.setMaxLines(3);
        tvOverview.setEllipsize(TextUtils.TruncateAt.END);
        tvOverview.setLineSpacing(dp(4), 1f);
        tvOverview.setFocusable(true);
        tvOverview.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tvOverview.setDefaultFocusHighlightEnabled(false);
        tvOverview.setBackground(null);
        tvOverview.setOnFocusChangeListener((v, has) -> tvOverview.setTextColor(has ? C_WHITE : 0xFFDCE3F0));
        tvOverview.setOnClickListener(v -> {
            String full = tvOverview.getText() != null ? tvOverview.getText().toString() : "";
            String meta = tvMetaLine != null && tvMetaLine.getText() != null ? tvMetaLine.getText().toString() : "";
            if (!full.isEmpty()) showSynopsisModal(movieTitle, meta, full);
        });
        tvOverview.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN && btnPlay != null) {
                    btnPlay.requestFocus();
                    return true;
                }
            }
            return false;
        });
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(overviewMaxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = dp(12);
        ovLp.leftMargin = dp(8);
        heroDetailsBox.addView(tvOverview, ovLp);

        tvCast = new TextView(this);
        tvCast.setTextColor(C_TEXT_MUTED);
        tvCast.setTextSize(11.5f);
        tvCast.setMaxLines(1);
        tvCast.setEllipsize(TextUtils.TruncateAt.END);
        tvCast.setVisibility(View.GONE);
        LinearLayout.LayoutParams castLp = new LinearLayout.LayoutParams(overviewMaxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        castLp.topMargin = dp(8);
        castLp.leftMargin = dp(8);
        heroDetailsBox.addView(tvCast, castLp);

        // Botões horizontais 8dp (Assistir/Continuar + Minha Lista + Reiniciar se houver progresso)
        btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);
        btnRow.setPadding(dp(8), dp(8), dp(12), dp(8));

        btnPlay = makeActionBtn("▶  Assistir", true);
        btnPlay.setOnClickListener(v -> launchPlayer());
        btnRow.addView(btnPlay, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnFav = makeActionBtn("+  Minha Lista", false);
        btnFav.setOnClickListener(v -> toggleFav());
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2Lp.leftMargin = dp(12);
        btnRow.addView(btnFav, b2Lp);

        btnClearProg = makeActionBtn("✕  Reiniciar", false);
        btnClearProg.setVisibility(View.GONE);
        btnClearProg.setOnClickListener(v -> {
            final String targetUrl = movieUrl;
            AppExecutors.io(() -> {
                CatalogDb.get(this).clearProgress(targetUrl);
                CloudSyncHelper.pushAsync(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "Progresso limpo.", Toast.LENGTH_SHORT).show();
                    refreshButtons();
                    btnPlay.requestFocus();
                });
            });
        });
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3Lp.leftMargin = dp(12);
        btnRow.addView(btnClearProg, b3Lp);

        View.OnKeyListener heroBtnKeyListener = (v, kc, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (hasSimilar) {
                    enterLowerZone();
                }
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                String ov = tvOverview.getText() != null ? tvOverview.getText().toString().trim() : "";
                if (!ov.isEmpty()) tvOverview.requestFocus();
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (v == btnPlay) return true;
                if (v == btnFav) { btnPlay.requestFocus(); return true; }
                if (v == btnClearProg) { btnFav.requestFocus(); return true; }
            }
            if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (v == btnPlay) { btnFav.requestFocus(); return true; }
                if (v == btnFav) {
                    if (btnClearProg.getVisibility() == View.VISIBLE) btnClearProg.requestFocus();
                    return true;
                }
                if (v == btnClearProg) return true;
            }
            return false;
        };
        btnPlay.setOnKeyListener(heroBtnKeyListener);
        btnFav.setOnKeyListener(heroBtnKeyListener);
        btnClearProg.setOnKeyListener(heroBtnKeyListener);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(18);
        rowLp.leftMargin = 0;
        heroDetailsBox.addView(btnRow, rowLp);

        FrameLayout.LayoutParams heroLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        heroLp.leftMargin = Math.max(0, safeX - dp(18));
        heroLp.topMargin = heroDetailsTopPx;
        root.addView(heroDetailsBox, heroLp);

        // 4. Zona Inferior (Aba "Você também pode gostar" + Carrossel horizontal 2:3 60 fps)
        lowerZone = new LinearLayout(this);
        lowerZone.setOrientation(LinearLayout.VERTICAL);
        lowerZone.setPadding(safeX, 0, safeX, dp(14));
        lowerZone.setClipChildren(false);
        lowerZone.setClipToPadding(false);
        lowerZone.setVisibility(View.INVISIBLE);
        lowerZone.setAlpha(0f);
        lowerZone.setTranslationY(lowerRestingOffsetPx);

        LinearLayout tabWrap = new LinearLayout(this);
        tabWrap.setOrientation(LinearLayout.VERTICAL);
        tabWrap.setGravity(Gravity.START);
        tabWrap.setClipChildren(false);

        tabSimilar = new TextView(this);
        tabSimilar.setText("Você também pode gostar");
        tabSimilar.setTextColor(C_TEXT_SUB);
        tabSimilar.setTextSize(14.5f);
        tabSimilar.setSingleLine(true);
        tabSimilar.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tabSimilar.setPadding(dp(2), dp(6), dp(2), dp(8));
        tabSimilar.setFocusable(true);
        tabSimilar.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tabSimilar.setDefaultFocusHighlightEnabled(false);

        int simLineW = Math.max(dp(120), Math.round(tabSimilar.getPaint().measureText("Você também pode gostar")) + dp(4));
        tabSimilarUnderline = new View(this);
        tabSimilarUnderline.setBackground(makeRoundBg(C_WHITE, dp(2), 0, Color.TRANSPARENT));
        tabSimilarUnderline.setAlpha(0.55f);

        tabWrap.addView(tabSimilar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tabWrap.addView(tabSimilarUnderline, new LinearLayout.LayoutParams(simLineW, dp(2)));
        lowerZone.addView(tabWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View tabDiv = new View(this);
        tabDiv.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.bottomMargin = dp(16);
        lowerZone.addView(tabDiv, divLp);

        tabSimilar.setOnFocusChangeListener((v, has) -> {
            tabSimilar.setTextColor(has ? C_WHITE : C_TEXT_SUB);
            tabSimilarUnderline.setAlpha(has ? 1f : 0.55f);
            if (has && !inLowerZone && !suppressTabFocusSwitch) {
                enterLowerZone();
            }
        });
        tabSimilar.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                exitLowerZone(true);
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusRvItem(rvSimilar, 0, 3);
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            return false;
        });
        tabSimilar.setOnClickListener(v -> focusRvItem(rvSimilar, 0, 3));

        rvSimilar = new RecyclerView(this);
        LinearLayoutManager simLm = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false) {
            @Override
            public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child,
                    @NonNull Rect rect, boolean immediate, boolean focusedChildVisible) {
                int left = child.getLeft();
                int right = child.getRight();
                int pad = dp(48);
                int dx = 0;
                if (left < pad) dx = left - pad;
                else if (right > parent.getWidth() - pad) dx = right - (parent.getWidth() - pad);
                if (dx != 0) {
                    if (immediate) parent.scrollBy(dx, 0);
                    else parent.smoothScrollBy(dx, 0);
                    return true;
                }
                return false;
            }

            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                View item = findContainingItemView(focused);
                int pos = (item != null) ? getPosition(item) : RecyclerView.NO_POSITION;
                int count = getItemCount();
                if (direction == View.FOCUS_RIGHT) {
                    if (pos == RecyclerView.NO_POSITION || pos >= count - 1) return focused;
                    View next = findViewByPosition(pos + 1);
                    if (next != null) return next;
                    scrollToPosition(pos + 1);
                    return focused;
                }
                if (direction == View.FOCUS_LEFT) {
                    if (pos <= 0) return focused;
                    View prev = findViewByPosition(pos - 1);
                    if (prev != null) return prev;
                    scrollToPosition(pos - 1);
                    return focused;
                }
                if (direction == View.FOCUS_DOWN) return focused;
                if (direction == View.FOCUS_UP && tabSimilar != null) return tabSimilar;
                return super.onInterceptFocusSearch(focused, direction);
            }

            @Override
            public View onFocusSearchFailed(@NonNull View focused, int focusDirection,
                    @NonNull RecyclerView.Recycler recycler, @NonNull RecyclerView.State state) {
                if (focusDirection == View.FOCUS_RIGHT || focusDirection == View.FOCUS_LEFT
                        || focusDirection == View.FOCUS_DOWN) {
                    return focused;
                }
                return super.onFocusSearchFailed(focused, focusDirection, recycler, state);
            }
        };
        simLm.setInitialPrefetchItemCount(6);
        rvSimilar.setLayoutManager(simLm);
        rvSimilar.setItemAnimator(null);
        rvSimilar.setHasFixedSize(true);
        rvSimilar.setItemViewCacheSize(12);
        rvSimilar.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rvSimilar.setHorizontalScrollBarEnabled(false);
        rvSimilar.setClipChildren(false);
        rvSimilar.setClipToPadding(false);
        rvSimilar.setPadding(dp(12), dp(10), dp(48), dp(14));
        rvSimilar.setAlpha(0f);

        similarAdapter = new SimilarMovieAdapter();
        rvSimilar.setAdapter(similarAdapter);
        LinearLayout.LayoutParams rvSimLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(252));
        rvSimLp.leftMargin = -dp(12);
        lowerZone.addView(rvSimilar, rvSimLp);

        FrameLayout.LayoutParams lowerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, lowerHeightPx, Gravity.TOP | Gravity.START);
        lowerLp.topMargin = lowerExpandedTopPx;
        root.addView(lowerZone, lowerLp);

        // 5. Overlay de carregamento paciente (intercepta foco enquanto visível)
        loaderOverlay = buildPatientOverlay();
        root.addView(loaderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        loaderOverlay.requestFocus();
    }

    private void enterLowerZone() {
        if (inLowerZone || !hasSimilar) return;
        inLowerZone = true;

        heroDetailsBox.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        heroDetailsBox.animate().cancel();
        heroDetailsBox.animate()
                .alpha(0f)
                .translationY(-dp(28))
                .setDuration(210L)
                .setInterpolator(smoothInterp)
                .start();

        dimOverlay.animate().cancel();
        dimOverlay.animate()
                .alpha(0.82f)
                .setDuration(240L)
                .setInterpolator(smoothInterp)
                .start();

        logoContainer.animate().cancel();
        logoContainer.animate()
                .scaleX(0.62f)
                .scaleY(0.62f)
                .translationY(logoDockDeltaPx)
                .setDuration(240L)
                .setInterpolator(smoothInterp)
                .start();

        lowerZone.animate().cancel();
        lowerZone.setVisibility(View.VISIBLE);
        lowerZone.setAlpha(1f);
        lowerZone.animate()
                .translationY(0f)
                .setDuration(250L)
                .setInterpolator(smoothInterp)
                .start();

        rvSimilar.animate().cancel();
        rvSimilar.setTranslationY(dp(16));
        rvSimilar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(smoothInterp)
                .start();

        // Foca suavemente o primeiro pôster (ou aba) sem pular a animação
        suppressTabFocusSwitch = true;
        tabSimilar.setTextColor(C_WHITE);
        tabSimilarUnderline.setAlpha(1f);
        suppressTabFocusSwitch = false;
        focusRvItem(rvSimilar, 0, 3);
    }

    private void exitLowerZone(boolean focusPlay) {
        if (!inLowerZone) return;
        inLowerZone = false;

        heroDetailsBox.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        heroDetailsBox.animate().cancel();
        heroDetailsBox.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(230L)
                .setInterpolator(smoothInterp)
                .start();

        dimOverlay.animate().cancel();
        dimOverlay.animate()
                .alpha(0f)
                .setDuration(220L)
                .setInterpolator(smoothInterp)
                .start();

        logoContainer.animate().cancel();
        logoContainer.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(smoothInterp)
                .start();

        lowerZone.animate().cancel();
        lowerZone.animate()
                .translationY(lowerRestingOffsetPx)
                .setDuration(250L)
                .setInterpolator(smoothInterp)
                .start();

        rvSimilar.animate().cancel();
        rvSimilar.animate()
                .alpha(0f)
                .setDuration(170L)
                .setInterpolator(smoothInterp)
                .start();

        tabSimilar.setTextColor(C_TEXT_SUB);
        tabSimilarUnderline.setAlpha(0.55f);

        if (focusPlay && btnPlay != null) {
            btnPlay.requestFocus();
        }
    }

    private void focusRvItem(final RecyclerView rv, final int pos, final int retriesLeft) {
        if (rv == null || rv.getAdapter() == null || rv.getAdapter().getItemCount() <= pos) return;
        rv.post(() -> {
            if (isFinishing() || isDestroyed() || !inLowerZone) return;
            RecyclerView.ViewHolder vh = rv.findViewHolderForAdapterPosition(pos);
            if (vh != null) {
                vh.itemView.requestFocus();
            } else if (retriesLeft > 0) {
                rv.scrollToPosition(pos);
                focusRvItem(rv, pos, retriesLeft - 1);
            }
        });
    }

    private FrameLayout buildPatientOverlay() {
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(C_BG);
        ov.setFocusable(true);
        ov.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) ov.setDefaultFocusHighlightEnabled(false);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_brand_s_gold);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(54), dp(54));
        llp.bottomMargin = dp(18);
        box.addView(logo, llp);

        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            pb.setIndeterminateTintList(ColorStateList.valueOf(0xFFF1F5F9));
        }
        box.addView(pb, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView lbl = new TextView(this);
        lbl.setText("Aguarde...");
        lbl.setGravity(Gravity.CENTER);
        lbl.setSingleLine(true);
        lbl.setTextColor(0xFF94A3B8);
        lbl.setTextSize(13.5f);
        lbl.setLetterSpacing(0.08f);
        lbl.setPadding(0, dp(14), 0, 0);
        box.addView(lbl, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));

        ov.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return ov;
    }

    private void checkReadyToReveal() {
        if (revealed || isFinishing() || isDestroyed()) return;
        if (backdropReady && logoReady) {
            handler.postDelayed(this::revealSmooth, 50L);
        } else if (backdropReady) {
            handler.removeCallbacks(logoGraceRunnable);
            handler.postDelayed(logoGraceRunnable, 450L);
        }
    }

    private void tryRevealIfCoreReady() {
        if (revealed || isFinishing() || isDestroyed()) return;
        if (backdropReady) {
            revealSmooth();
        }
    }

    private void revealSmooth() {
        if (revealed || isFinishing() || isDestroyed()) return;
        revealed = true;
        handler.removeCallbacks(revealSafetyRunnable);
        handler.removeCallbacks(logoGraceRunnable);
        if (loaderOverlay != null && loaderOverlay.getVisibility() == View.VISIBLE) {
            loaderOverlay.animate()
                    .alpha(0f)
                    .setDuration(300L)
                    .setInterpolator(smoothInterp)
                    .withEndAction(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        loaderOverlay.setVisibility(View.GONE);
                        if (btnPlay != null) btnPlay.requestFocus();
                    })
                    .start();
        } else if (btnPlay != null) {
            btnPlay.requestFocus();
        }
    }

    private void renderMetaLine(CatalogDb.TmdbEntry entry) {
        List<String> parts = new ArrayList<>();
        if (entry != null && entry.year != null && !entry.year.isEmpty()) parts.add(entry.year);
        if (entry != null && entry.runtime != null && !entry.runtime.isEmpty()) parts.add(entry.runtime);
        if (entry != null && entry.rating != null && !entry.rating.isEmpty()) parts.add("★ " + entry.rating);
        if (parts.isEmpty() && !movieGroup.isEmpty()) parts.add(movieGroup);
        if (parts.isEmpty()) parts.add("Filme");
        tvMetaLine.setText(TextUtils.join("  ·  ", parts));
    }

    private void loadDetails() {
        handler.postDelayed(revealSafetyRunnable, 2000L);

        loadSimilarMoviesAsync();
        TmdbClient.fetchDetailsPriority(this, 1, movieTitle, movieGroup, entry -> {
            if (isFinishing() || isDestroyed()) return;
            if (entry != null) {
                renderMetaLine(entry);
                if (entry.overview != null && !entry.overview.isEmpty()) tvOverview.setText(entry.overview);
                if (entry.castText != null && !entry.castText.isEmpty()) {
                    tvCast.setText("Elenco: " + entry.castText);
                    tvCast.setVisibility(View.VISIBLE);
                }
                if (entry.backdrop != null && !entry.backdrop.isEmpty()) {
                    ProCinemaHomeHelper.loadHdBackdropStatic(this, entry.backdrop, ivBackdrop, false, () -> {
                        backdropReady = true;
                        checkReadyToReveal();
                    });
                    return;
                }
            }
            backdropReady = true;
            checkReadyToReveal();
        });

        // Chamada única de logo (sem prefetchTitleLogoAsync duplicado!)
        TmdbClient.fetchTitleLogoPriority(this, 1, movieTitle, movieGroup, bmp -> {
            if (isFinishing() || isDestroyed()) return;
            if (bmp != null && !bmp.isRecycled()) {
                ivTitleLogo.setImageBitmap(bmp);
                ivTitleLogo.setVisibility(View.VISIBLE);
                tvTitle.setVisibility(View.GONE);
            }
            logoReady = true;
            checkReadyToReveal();
        });
    }

    private void refreshButtons() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            final long saved = db.getProgress(movieUrl);
            final boolean fav = db.isFavorite(buildItem());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (saved > 15000L) {
                    btnPlay.setText("▶  Continuar " + fmtTime(saved));
                    btnClearProg.setVisibility(View.VISIBLE);
                } else {
                    btnPlay.setText("▶  Assistir");
                    btnClearProg.setVisibility(View.GONE);
                }
                btnFav.setText(fav ? "✓  Na Minha Lista" : "+  Minha Lista");
            });
        });
    }

    private CatalogDb.Item buildItem() {
        CatalogDb.Item tmp = new CatalogDb.Item();
        tmp.type = 1;
        tmp.name = movieTitle;
        tmp.url = movieUrl;
        tmp.logo = movieLogo;
        tmp.grp = movieGroup;
        return tmp;
    }

    private void toggleFav() {
        final CatalogDb.Item favItem = buildItem();
        AppExecutors.io(() -> {
            final boolean nowFav = CatalogDb.get(this).toggleFavorite(favItem);
            CloudSyncHelper.pushAsync(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                btnFav.setText(nowFav ? "✓  Na Minha Lista" : "+  Minha Lista");
                Toast.makeText(this, nowFav ? "Adicionado à Minha Lista" : "Removido da Minha Lista", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private long lastNavLaunchMs = 0L;

    private void launchPlayer() {
        long nowMs = android.os.SystemClock.elapsedRealtime();
        if (nowMs - lastNavLaunchMs < 550L) return;
        lastNavLaunchMs = nowMs;
        if (movieUrl.isEmpty()) {
            Toast.makeText(this, "Link indisponível.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("title", movieTitle);
        i.putExtra("url", movieUrl);
        i.putExtra("type", 1);
        i.putExtra("group", movieGroup);
        i.putExtra("logo", movieLogo);
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }


    private void showSynopsisModal(String title, String meta, String synopsis) {
        if (isFinishing() || isDestroyed() || synopsis == null || synopsis.trim().isEmpty()) return;
        final android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setDimAmount(0.76f);
        }

        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int cardW = Math.min(dp(520), Math.round(sw * 0.56f));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(28), dp(24), dp(28), dp(22));
        card.setBackground(makeRoundBg(0xF50C101A, dp(16), dp(1), 0x22FFFFFF));
        card.setClipChildren(false);
        card.setClipToPadding(false);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText("SINOPSE");
        tvEyebrow.setTextColor(0xFF94A3B8);
        tvEyebrow.setTextSize(10f);
        tvEyebrow.setLetterSpacing(0.18f);
        tvEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(tvEyebrow);

        TextView tvHead = new TextView(this);
        tvHead.setText(title != null ? title : "");
        tvHead.setTextColor(C_WHITE);
        tvHead.setTextSize(18.5f);
        tvHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvHead.setMaxLines(2);
        tvHead.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(4);
        card.addView(tvHead, hLp);

        if (meta != null && !meta.trim().isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(meta.trim());
            tvSub.setTextColor(C_TEXT_SUB);
            tvSub.setTextSize(12f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(4);
            card.addView(tvSub, sLp);
        }

        View div = new View(this);
        div.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dLp.topMargin = dp(14);
        dLp.bottomMargin = dp(14);
        card.addView(div, dLp);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setFocusable(false);

        TextView tvBody = new TextView(this);
        tvBody.setText(synopsis.trim());
        tvBody.setTextColor(0xFFE2E8F0);
        tvBody.setTextSize(14f);
        tvBody.setLineSpacing(dp(5), 1f);
        sv.addView(tvBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxBodyH = Math.round(sh * 0.40f);
        sv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            if (b - t > maxBodyH) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp.height != maxBodyH) {
                    lp.height = maxBodyH;
                    v.setLayoutParams(lp);
                }
            }
        });
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.setClipChildren(false);
        footer.setClipToPadding(false);
        footer.setPadding(dp(4), dp(18), dp(4), dp(4));

        final TextView btnClose = makeActionBtn("Fechar", true);
        btnClose.setMinHeight(dp(38));
        btnClose.setPadding(dp(24), dp(8), dp(24), dp(8));
        btnClose.setOnClickListener(v -> {
            try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
        });
        btnClose.setOnKeyListener((v, kc, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (kc == KeyEvent.KEYCODE_DPAD_UP) { sv.smoothScrollBy(0, -dp(72)); return true; }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) { sv.smoothScrollBy(0, dp(72)); return true; }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            }
            return false;
        });
        footer.addView(btnClose);
        card.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dlg.setContentView(card, new ViewGroup.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        try {
            dlg.show();
            btnClose.requestFocus();
        } catch (Throwable ignored) {}
    }

    private TextView makeActionBtn(String text, final boolean primary) {
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(42));
        tv.setPadding(dp(22), dp(9), dp(22), dp(9));
        tv.setTextSize(primary ? 13.5f : 13f);
        tv.setLetterSpacing(0.015f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        tv.setPaintFlags(tv.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        if (Build.VERSION.SDK_INT >= 21) {
            tv.setElevation(0f);
            tv.setStateListAnimator(null);
        }

        final GradientDrawable bgIdle = primary
                ? makeRoundBg(0xD9272D3B, dp(8), 0, Color.TRANSPARENT)
                : makeRoundBg(0xCC1F2430, dp(8), 0, Color.TRANSPARENT);
        final GradientDrawable bgFocus = makeRoundBg(C_WHITE, dp(8), 0, Color.TRANSPARENT);

        tv.setBackground(bgIdle);
        tv.setTextColor(primary ? C_WHITE : 0xFFE6EDF7);
        tv.setOnFocusChangeListener((v, has) -> {
            tv.setBackground(has ? bgFocus : bgIdle);
            tv.setTextColor(has ? C_BG : (primary ? C_WHITE : 0xFFE6EDF7));
            tv.animate().scaleX(has ? 1.035f : 1f).scaleY(has ? 1.035f : 1f)
                    .setDuration(150L).setInterpolator(smoothInterp).start();
        });
        return tv;
    }

    private void loadSimilarMoviesAsync() {
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> raw = !movieGroup.isEmpty() ? db.queryPage(1, movieGroup, 18, 0) : db.queryPage(1, null, 18, 0);
            final List<CatalogDb.Item> sim = new ArrayList<>();
            if (raw != null) {
                for (CatalogDb.Item it : raw) {
                    if (it == null || it.name == null) continue;
                    if (CatalogDb.stripYear2000(it.name).equalsIgnoreCase(movieTitle)) continue;
                    if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isAllowed(it)) continue;
                    sim.add(it);
                    if (sim.size() >= 12) break;
                }
            }
            handler.post(() -> {
                if (isFinishing() || isDestroyed() || sim.isEmpty()) return;
                hasSimilar = true;
                similarAdapter.setItems(sim);
                lowerZone.setVisibility(View.VISIBLE);
                lowerZone.animate().alpha(1f).setDuration(220L).setInterpolator(smoothInterp).start();
            });
        });
    }

    private final class SimilarMovieAdapter extends RecyclerView.Adapter<SimilarMovieAdapter.VH> {
        private final List<CatalogDb.Item> items = new ArrayList<>();

        void setItems(List<CatalogDb.Item> list) {
            items.clear();
            if (list != null) items.addAll(list);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            final FrameLayout card = new FrameLayout(MovieDetailActivity.this);
            card.setFocusable(true);
            card.setClickable(true);
            card.setBackgroundColor(0xFF111726);
            if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
            if (Build.VERSION.SDK_INT >= 21) {
                card.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View v, Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(8));
                    }
                });
                card.setClipToOutline(true);
            }

            ImageView iv = new ImageView(MovieDetailActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            final GradientDrawable fgIdle = makeRoundBg(Color.TRANSPARENT, dp(8), dp(1), 0x1EFFFFFF);
            final GradientDrawable fgFocus = makeRoundBg(Color.TRANSPARENT, dp(8), dp(3), C_WHITE);
            if (Build.VERSION.SDK_INT >= 23) card.setForeground(fgIdle);

            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(144), dp(214));
            lp.rightMargin = dp(14);
            card.setLayoutParams(lp);

            VH vh = new VH(card, iv, fgIdle, fgFocus);
            card.setOnFocusChangeListener((v, has) -> {
                if (Build.VERSION.SDK_INT >= 23) card.setForeground(has ? fgFocus : fgIdle);
                v.animate().scaleX(has ? 1.045f : 1f).scaleY(has ? 1.045f : 1f)
                        .setDuration(155L).setInterpolator(smoothInterp).start();
            });
            card.setOnKeyListener((v, kc, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                int pos = vh.getBindingAdapterPosition();
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    if (tabSimilar != null) tabSimilar.requestFocus();
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) return true;
                if (pos == RecyclerView.NO_POSITION) {
                    return kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (pos <= 0) return true;
                    RecyclerView.ViewHolder prevVh = rvSimilar.findViewHolderForAdapterPosition(pos - 1);
                    if (prevVh != null && prevVh.itemView != null) {
                        prevVh.itemView.requestFocus();
                        return true;
                    }
                    rvSimilar.scrollToPosition(pos - 1);
                    return true;
                }
                if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (pos >= items.size() - 1) return true;
                    RecyclerView.ViewHolder nextVh = rvSimilar.findViewHolderForAdapterPosition(pos + 1);
                    if (nextVh != null && nextVh.itemView != null) {
                        nextVh.itemView.requestFocus();
                        return true;
                    }
                    rvSimilar.scrollToPosition(pos + 1);
                    return true;
                }
                return false;
            });
            card.setOnClickListener(v -> {
                long nowMs = android.os.SystemClock.elapsedRealtime();
                if (nowMs - lastNavLaunchMs < 550L) return;
                lastNavLaunchMs = nowMs;
                CatalogDb.Item it = vh.bound;
                if (it == null) return;
                Intent ni = new Intent(MovieDetailActivity.this, MovieDetailActivity.class);
                ni.putExtra("title", it.name);
                ni.putExtra("url", it.url);
                ni.putExtra("logo", it.logo);
                ni.putExtra("group", it.grp);
                startActivity(ni);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            });
            return vh;
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            CatalogDb.Item it = items.get(position);
            h.bound = it;
            h.iv.setImageDrawable(null);
            TmdbClient.loadProPoster(MovieDetailActivity.this, 1, it.name, it.grp, it.logo, h.iv);
            if (Build.VERSION.SDK_INT >= 23) {
                h.itemView.setForeground(h.itemView.hasFocus() ? h.fgFocus : h.fgIdle);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final ImageView iv;
            final GradientDrawable fgIdle;
            final GradientDrawable fgFocus;
            CatalogDb.Item bound;
            VH(View itemView, ImageView iv, GradientDrawable fgIdle, GradientDrawable fgFocus) {
                super(itemView);
                this.iv = iv;
                this.fgIdle = fgIdle;
                this.fgFocus = fgFocus;
            }
        }
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private GradientDrawable makeRoundBg(int color, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private String fmtTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            ImageLoader.trimMemoryIfInitialized();
            ProCinemaHomeHelper.trimMemoryCaches();
            TmdbClient.trimMemoryCaches();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.trimMemoryIfInitialized();
        ProCinemaHomeHelper.trimMemoryCaches();
        TmdbClient.trimMemoryCaches();
    }
}
