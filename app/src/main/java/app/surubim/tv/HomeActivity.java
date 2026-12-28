package app.surubim.tv;

import android.app.AlertDialog;
import android.view.WindowManager;
import android.view.Window;
import android.graphics.drawable.GradientDrawable;
import android.widget.Button;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Bitmap;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;
import android.widget.HorizontalScrollView;
import android.text.TextUtils;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class HomeActivity extends AppCompatActivity {
    private static boolean introShown = false;
    private static boolean profilePickedThisSession = false;
    private static boolean expiryRemindedThisSession = false;
    private boolean introFinished = false;
    private boolean syncLocked = false;
    private boolean firstSetupActive = false;
    private boolean updateCheckScheduled = false;
    public static volatile boolean catalogUpdatedPendingRefresh = false;
    private int pendingCatalogUpdateVer = 0;
    private boolean catalogUpdatePromptShown = false;
    private boolean hasPanelAdminNotice = false;
    private boolean sessionEnding = false;
    private long lastSessionCheckMs = 0L;
    private LinearLayout homeRootView;
    private FrameLayout introOverlayView;
    public static void markIntroShown() { introShown = true; }
    public static void resetSessionFlags() { introShown = false; profilePickedThisSession = false; expiryRemindedThisSession = false; }
    private FrameLayout btnProfileTop;
    private ProfilePickerHelper.AvatarCrestView topAvatarView;
    private ProSidebarView proSidebar;
    private ProCinemaHomeHelper proHome;
    private ProSearchDialog.EmbeddedController proSearchCtrl;
    private FrameLayout proSearchHost;
    private String lastNonSearchTab = "home";
    private TextView tvClock, tvNotice, tvActionHint;
    private View firstTile;
    private LinearLayout continueSection, continueRow;
    private long lastBackMs = 0;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            if (tvClock != null) {
                tvClock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            }
            clockHandler.postDelayed(this, 30000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        QrBitmapHelper.init(this);
        buildUi();
        CloudSyncHelper.pullAsync(this, this::onProfilesSynced);
        if (!firstSetupActive) {
            checkVersionAsync();
            ProfilePickerHelper.warmupTop10Banners(this);
            CatalogDb.get(this).warmGroupsCacheAsync();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ApiClient.prefs(this).getString("token", "").isEmpty()) {
            Intent i = new Intent(this, LoginActivity.class);
            i.putExtra("force_login", true);
            startActivity(i);
            finish();
            return;
        }
        if (sessionEnding || firstSetupActive || syncLocked) return;
        if (System.currentTimeMillis() - lastSessionCheckMs > 15000L) {
            checkVersionAsync();
        }
        refreshHeader();
        refreshProfileBadge();
        refreshContinueWatching();
        int curCatVer = ApiClient.prefs(this).getInt("version", 0);
        if (pendingCatalogUpdateVer > 0 && curCatVer >= pendingCatalogUpdateVer) {
            pendingCatalogUpdateVer = 0;
        }
        if (tvNotice != null && !hasPanelAdminNotice) {
            tvNotice.setVisibility(View.GONE);
        }
        if (catalogUpdatedPendingRefresh) {
            catalogUpdatedPendingRefresh = false;
            pendingCatalogUpdateVer = 0;
            TmdbClient.clearNegativeCaches();
            if (proHome != null) proHome.loadRowsAsync();
        }
        if (homeRootView == null || homeRootView.getVisibility() == View.VISIBLE) {
            maybeShowExpiryReminder();
            maybeShowCatalogUpdatePrompt();
        }
        clockHandler.removeCallbacks(clockTick);
        if (proHome != null) proHome.pauseBackgroundWork();
        clockHandler.post(clockTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        clockHandler.removeCallbacks(clockTick);
    }

    @Override
    protected void onDestroy() {
        if (proHome != null) proHome.destroy();
        if (proSearchCtrl != null) proSearchCtrl.destroy();
        super.onDestroy();
        clockHandler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onBackPressed() {
        if (sessionEnding || firstSetupActive || syncLocked) return;
        if (proSearchHost != null && proSearchHost.getVisibility() == View.VISIBLE) {
            closeEmbeddedSearch();
            if (proSidebar != null) {
                proSidebar.setActiveKey(lastNonSearchTab);
                proSidebar.setExpanded(false);
            }
            if (firstTile != null) firstTile.requestFocus();
            return;
        }
        if (proHome != null && proHome.isStageCompact()) {
            proHome.expandHeroAndFocusPlay();
            return;
        }
        if (proSidebar != null && proSidebar.hasFocus()) {
            ProCinemaDialog.showConfirm(
                    this,
                    "SURUBIM TV PRO",
                    "Sair do aplicativo?",
                    "Deseja encerrar o Surubim TV Pro agora?",
                    "Continuar assistindo",
                    null,
                    "Sair",
                    () -> {
                        resetSessionFlags();
                        finishAffinity();
                        android.os.Process.killProcess(android.os.Process.myPid());
                    }
            );
            return;
        }
        if (proHome != null && proHome.getMode() != ProCinemaHomeHelper.MODE_HOME) {
            proHome.setMode(ProCinemaHomeHelper.MODE_HOME);
            if (proSidebar != null) proSidebar.setActiveKey("home");
            if (firstTile != null) firstTile.requestFocus();
            return;
        }
        if (proSidebar != null && proSidebar.getVisibility() == View.VISIBLE) {
            proSidebar.setExpanded(true);
            proSidebar.focusActiveItem();
            return;
        }
        ProCinemaDialog.showConfirm(
                this,
                "SURUBIM TV PRO",
                "Sair do aplicativo?",
                "Deseja encerrar o Surubim TV Pro agora?",
                "Continuar assistindo",
                null,
                "Sair",
                () -> {
                    resetSessionFlags();
                    finishAffinity();
                    android.os.Process.killProcess(android.os.Process.myPid());
                }
        );
    }

    private void buildUi() {
        FrameLayout wrapper = new FrameLayout(this);
        // Fundo cinema profundo com brilho ambiente dourado bem sutil no topo (100% nativo, peso zero)
        GradientDrawable screenBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#0D1018"), Color.parseColor("#07090E"), Color.parseColor("#05070B") }
        );
        wrapper.setBackground(screenBg);
        wrapper.setClipChildren(false);
        wrapper.setClipToPadding(false);

        LinearLayout root = new LinearLayout(this);
        homeRootView = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setPadding(dp(92), dp(28), dp(44), dp(28));
        wrapper.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Sidebar retrátil estilo Lumera (68dp recolhida -> 224dp expandida ao focar)
        proSidebar = new ProSidebarView(this, new ProSidebarView.OnNavListener() {
            @Override
            public void onNavSelected(String key) {
                if ("search".equals(key)) {
                    openEmbeddedSearch();
                } else if ("home".equals(key)) {
                    closeEmbeddedSearch();
                    lastNonSearchTab = "home";
                    if (proHome != null) proHome.setMode(ProCinemaHomeHelper.MODE_HOME);
                    if (proSidebar != null) { proSidebar.setActiveKey("home"); proSidebar.setExpanded(false); }
                    if (firstTile != null) firstTile.requestFocus();
                } else if ("live".equals(key)) {
                    if (ProfileManager.isKidsMode(HomeActivity.this)) return;
                    startActivity(new Intent(HomeActivity.this, MainActivity.class).putExtra("category_type", 0));
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                } else if ("movies".equals(key)) {
                    closeEmbeddedSearch();
                    lastNonSearchTab = "movies";
                    if (proHome != null) proHome.setMode(ProCinemaHomeHelper.MODE_MOVIES);
                    if (proSidebar != null) { proSidebar.setActiveKey("movies"); proSidebar.setExpanded(false); }
                    if (firstTile != null) firstTile.requestFocus();
                } else if ("series".equals(key)) {
                    closeEmbeddedSearch();
                    lastNonSearchTab = "series";
                    if (proHome != null) proHome.setMode(ProCinemaHomeHelper.MODE_SERIES);
                    if (proSidebar != null) { proSidebar.setActiveKey("series"); proSidebar.setExpanded(false); }
                    if (firstTile != null) firstTile.requestFocus();
                } else if ("mylist".equals(key)) {
                    if (proSidebar != null) proSidebar.setExpanded(false);
                    AppExecutors.io(() -> {
                        final java.util.List<CatalogDb.Item> rawFavs = CatalogDb.get(HomeActivity.this).getFavorites();
                        final java.util.List<CatalogDb.Item> favs = KidsContentFilter.filterList(HomeActivity.this, rawFavs);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (favs == null || favs.isEmpty()) {
                                Toast.makeText(HomeActivity.this, "Sua lista ainda está vazia. Salve filmes ou séries nos detalhes.", Toast.LENGTH_LONG).show();
                                return;
                            }
                            ProCategoryGridDialog.showList(HomeActivity.this, "Minha Lista", favs, it -> {
                                if (it.type == 0) openContinueItem(it);
                                else openContentDetails(it);
                            });
                        });
                    });
                } else if ("sports".equals(key)) {
                    if (ProfileManager.isKidsMode(HomeActivity.this)) return;
                    TvSportsHubHelper.open(HomeActivity.this);
                } else if ("settings".equals(key)) {
                    startActivity(new Intent(HomeActivity.this, SettingsActivity.class));
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                } else if ("profile".equals(key)) {
                    ProfilePickerHelper.showPickerDialog(HomeActivity.this, () -> {
                        refreshProfileBadge();
                        refreshContinueWatching();
                        if (proHome != null) proHome.loadRowsAsync();
                    });
                }
            }

            @Override
            public void onExitRight() {
                if (proSearchHost != null && proSearchHost.getVisibility() == View.VISIBLE && proSearchCtrl != null) {
                    proSearchCtrl.focusInitial();
                } else if (proHome != null) {
                    proHome.restoreLastFocus();
                } else if (firstTile != null) {
                    firstTile.requestFocus();
                }
            }
        });
        proSearchHost = new FrameLayout(this);
        proSearchHost.setBackgroundColor(Color.parseColor("#05070C"));
        proSearchHost.setVisibility(View.GONE);
        FrameLayout.LayoutParams shLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        shLp.leftMargin = dp(62);
        wrapper.addView(proSearchHost, shLp);

        FrameLayout.LayoutParams sbLp = new FrameLayout.LayoutParams(
                proSidebar.getCollapsedWidthPx(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL);
        sbLp.leftMargin = dp(8);
        wrapper.addView(proSidebar, sbLp);

        // Etapa 2: Dashboard Cinematográfico SURUBIM TV Pro (Hero Full-Bleed + Hubs + Fileiras Poster)
        root.setPadding(0, 0, 0, 0);
        proHome = new ProCinemaHomeHelper(this, new ProCinemaHomeHelper.HostCallbacks() {
            @Override public void onFocusSidebar() { if (proSidebar != null) proSidebar.focusActiveItem(); }
            @Override public void onOpenCategory(int type) {
                Intent i = new Intent(HomeActivity.this, MainActivity.class);
                i.putExtra("category_type", type);
                startActivity(i);
            }
            @Override public void onOpenSports() { if (!ProfileManager.isKidsMode(HomeActivity.this)) TvSportsHubHelper.open(HomeActivity.this); }
            @Override public void onOpenPair() { /* Wi-Fi Local removido */ }
            @Override public void onOpenContinueItem(CatalogDb.Item it) { openContinueItem(it); }
            @Override public void onOpenDetails(CatalogDb.Item it) { openContentDetails(it); }
            @Override public void onShowContinueOptions(CatalogDb.Item it) { showContinueOptionsDialog(it); }
            @Override public void onFirstSetupComplete() {
                if (isFinishing() || isDestroyed()) return;
                firstSetupActive = false;
                syncLocked = false;
                HomeActivity.resetSessionFlags();
                Intent restart = new Intent(HomeActivity.this, HomeActivity.class);
                restart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(restart);
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                finish();
            }
            @Override public void onSyncLockChanged(boolean locked) {
                syncLocked = locked;
                if (proSidebar != null) {
                    if (locked) {
                        proSidebar.setExpanded(false);
                        proSidebar.setVisibility(View.GONE);
                    } else if (proSidebar.getVisibility() != View.VISIBLE) {
                        proSidebar.setAlpha(0f);
                        proSidebar.setVisibility(View.VISIBLE);
                        proSidebar.animate().alpha(1f).setDuration(320L).start();
                    }
                }
                if (tvClock != null) tvClock.setVisibility(locked ? View.GONE : View.VISIBLE);
                if (!locked && introFinished && (homeRootView == null || homeRootView.getVisibility() == View.VISIBLE)) {
                    scheduleTvAppUpdateCheck();
                }
            }
        });
        FrameLayout cinemaStage = proHome.buildStage();
        root.addView(cinemaStage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        firstTile = proHome.getPrimaryFocusTarget();

        // Relógio discreto flutuante no canto superior direito
        tvClock = new TextView(this);
        tvClock.setTextColor(Color.parseColor("#CBD5E1"));
        tvClock.setTextSize(14f);
        tvClock.setLetterSpacing(0.06f);
        tvClock.setShadowLayer(8f, 0f, 2f, Color.parseColor("#CC000000"));
        FrameLayout.LayoutParams clkLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        clkLp.topMargin = dp(24);
        clkLp.rightMargin = dp(36);
        cinemaStage.addView(tvClock, clkLp);

        // Faixa de aviso discreta (se houver recado do Painel)
        tvNotice = new TextView(this);
        tvNotice.setBackgroundResource(R.drawable.bg_pill);
        tvNotice.setTextColor(Color.parseColor("#E5B85C"));
        tvNotice.setTextSize(12f);
        tvNotice.setPadding(dp(16), dp(6), dp(16), dp(6));
        tvNotice.setVisibility(View.GONE);
        FrameLayout.LayoutParams nLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        nLp.topMargin = dp(20);
        cinemaStage.addView(tvNotice, nLp);

        SharedPreferences initSp = ApiClient.prefs(this);
        final boolean needsFirstSetup = !initSp.getBoolean("loaded_1", false) || !initSp.getBoolean("loaded_2", false);
        if (needsFirstSetup) {
            firstSetupActive = true;
            syncLocked = true;
            introShown = true;
            introFinished = false;
            if (proSidebar != null) proSidebar.setVisibility(View.GONE);
            if (tvClock != null) tvClock.setVisibility(View.GONE);
            setContentView(wrapper);
            proHome.startFirstAccessPreparation();
            return;
        }

        proHome.loadRowsAsync();

        // 4. Vinheta animada cinematografica original da TV (S transparente + SURUBIM)
        // Fluxo nativo: Logo -> Escolha de Perfis (se Conta Dupla) -> Carrega dados do perfil -> Revela Home
        if (!introShown) {
            introShown = true;
            introFinished = false;
            root.setVisibility(View.INVISIBLE);
            root.setAlpha(0f);
            root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            if (proSidebar != null) {
                proSidebar.setVisibility(View.INVISIBLE);
                proSidebar.setAlpha(0f);
            }

            final FrameLayout intro = new FrameLayout(this);
            introOverlayView = intro;
            intro.setBackgroundColor(Color.parseColor("#05070C"));
            intro.setClickable(true);
            intro.setFocusable(true);

            final TvSurubimIntroView introView = new TvSurubimIntroView(this);
            intro.addView(introView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wrapper.addView(intro, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            setContentView(wrapper);
            // Pre-carrega suavemente o banner Top 10 dos Perfis enquanto o S + arco dourado giram (zero sobrecarga)
            final boolean[] minBeatDone = { false };
            final boolean[] bannerReady = { false };
            final boolean[] launchedFinale = { false };
            final boolean hasProfiles = !profilePickedThisSession && !ProfileManager.getDisplayProfiles(HomeActivity.this).isEmpty();

            final Runnable maybeLaunchFinale = () -> {
                if (launchedFinale[0] || isFinishing() || isDestroyed()) return;
                if (!minBeatDone[0] || !bannerReady[0]) return;
                launchedFinale[0] = true;
                introView.triggerFinale(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    introFinished = true;
                    introView.stopIntro();
                    if (hasProfiles) {
                        profilePickedThisSession = true;
                        ProfilePickerHelper.showStartupPickerDialog(
                                HomeActivity.this,
                                () -> {
                                    refreshHeader();
                                    refreshProfileBadge();
                                    refreshContinueWatching();
                                    if (proHome != null) proHome.loadRowsAsync();
                                    revealHomeSmooth();
                                },
                                () -> { refreshProfileBadge(); revealHomeSmooth(); }
                        );
                        // Dissolve suavemente o overlay da vinheta (650ms) sem cortar o audio nem dar corte seco
                        introView.animate().alpha(0f).setDuration(650L).withEndAction(() -> {
                            introView.setVisibility(View.GONE);
                        }).start();
                    } else {
                        introView.animate().alpha(0f).setDuration(650L).withEndAction(() -> {
                            introView.setVisibility(View.GONE);
                            revealHomeSmooth();
                        }).start();
                    }
                });
            };

            // Tempo ideal (~7.3s no S centralizado + arco dourado) para pre-carregar TMDB, banners e logos da Home sem sobrecarga
            clockHandler.postDelayed(() -> {
                minBeatDone[0] = true;
                maybeLaunchFinale.run();
            }, 9800L);

            if (hasProfiles) {
                ProfilePickerHelper.waitUntilBannerReady(HomeActivity.this, 11800L, () -> {
                    bannerReady[0] = true;
                    maybeLaunchFinale.run();
                });
            } else {
                bannerReady[0] = true;
            }
        } else {
            introFinished = true;
            setContentView(wrapper);
            if (firstTile != null) firstTile.post(() -> firstTile.requestFocus());
            if (profilePickedThisSession || ProfileManager.getDisplayProfiles(this).isEmpty()) {
                scheduleTvAppUpdateCheck();
            }
        }
    }

    private FrameLayout makeTopIconBtn(int iconRes, final String label, final Runnable action) {
        FrameLayout btn = new FrameLayout(this);
        btn.setBackgroundResource(R.drawable.bg_top_icon_btn);
        btn.setFocusable(true);
        btn.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);

        ImageView ic = new ImageView(this);
        ic.setImageResource(iconRes);
        btn.addView(ic, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));

        btn.setOnFocusChangeListener((v, has) -> {
            if (tvActionHint != null) {
                if (has) tvActionHint.setText(label);
                else if (label.equals(tvActionHint.getText().toString())) tvActionHint.setText("");
            }
        });
        btn.setOnClickListener(v -> action.run());
        return btn;
    }

    private FrameLayout makeTile(int iconRes, int watermarkRes, String titleText, final int type) {
        FrameLayout card = new FrameLayout(this);
        card.setBackgroundResource(R.drawable.bg_home_tile);
        card.setFocusable(true);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);

        // Marca d'água vetorial arquitetural sutil no canto superior direito (profundidade sem peso)
        ImageView wm = new ImageView(this);
        wm.setImageResource(watermarkRes);
        FrameLayout.LayoutParams wmlp = new FrameLayout.LayoutParams(dp(132), dp(132), Gravity.TOP | Gravity.END);
        wmlp.topMargin = dp(-14);
        wmlp.rightMargin = dp(-14);
        card.addView(wm, wmlp);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(28), dp(28), dp(28), dp(26));
        card.addView(inner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView ic = new ImageView(this);
        ic.setImageResource(iconRes);
        inner.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));

        View spacer = new View(this);
        inner.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));

        final TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(Color.parseColor("#E6EAF2"));
        title.setTextSize(27f);
        title.setLetterSpacing(-0.01f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        inner.addView(title);

        final View accentBar = new View(this);
        final GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(Color.parseColor("#2AFFFFFF"));
        barBg.setCornerRadius(dp(2));
        accentBar.setBackground(barBg);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(28), dp(3));
        barLp.topMargin = dp(12);
        inner.addView(accentBar, barLp);

        card.setOnFocusChangeListener((v, has) -> {
            title.setTextColor(Color.parseColor(has ? "#FFFFFF" : "#D6DCE8"));
            barBg.setColor(Color.parseColor(has ? "#D9A441" : "#24FFFFFF"));
        });

        card.setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("category_type", type);
            startActivity(i);
        });
        return card;
    }

    private void refreshHeader() {
        // Cabeçalho minimalista: relógio atualizado via clockTick; validade disponível em Configurações
    }

    private String formatExpiry(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equals(iso)) return "Sem vencimento";
        try {
            if (iso.length() >= 10) {
                String[] parts = iso.substring(0, 10).split("-");
                if (parts.length == 3) return parts[2] + "/" + parts[1] + "/" + parts[0];
            }
        } catch (Exception ignored) {}
        return iso;
    }

    private void triggerSessionEndedOverlay(final String rawReason) {
        if (sessionEnding || isFinishing() || isDestroyed()) return;
        sessionEnding = true;
        clockHandler.removeCallbacks(clockTick);
        if (proHome != null) {
            try { proHome.pauseBackgroundWork(); } catch (Exception ignored) {}
        }

        final String reason = (rawReason != null && !rawReason.trim().isEmpty())
                ? rawReason.trim()
                : "Seu acesso foi encerrado ou desativado.";

        // Limpa credenciais imediatamente para impedir reentrada caso a TV seja desligada
        ApiClient.prefs(this).edit()
                .remove("token")
                .remove("dual_profiles_json")
                .remove("active_profile_id")
                .remove("prof_snap_p1")
                .remove("prof_snap_p2")
                .remove("expires_at")
                .remove("user_note")
                .apply();
        resetSessionFlags();

        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.parseColor("#F505070C"));
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setFocusableInTouchMode(true);
        overlay.setAlpha(0f);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#0D1320"));
        cardBg.setCornerRadius(dp(22));
        cardBg.setStroke(dp(1), Color.parseColor("#66E5B85C"));
        card.setBackground(cardBg);
        card.setPadding(dp(42), dp(34), dp(42), dp(34));
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.setTranslationY(dp(14));

        FrameLayout spinnerWrap = new FrameLayout(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.parseColor("#18E5B85C"));
        ringBg.setStroke(dp(1), Color.parseColor("#44E5B85C"));
        spinnerWrap.setBackground(ringBg);
        android.widget.ProgressBar pb = new android.widget.ProgressBar(this);
        pb.setIndeterminate(true);
        if (Build.VERSION.SDK_INT >= 21) {
            pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#E5B85C")));
        }
        FrameLayout.LayoutParams pblp = new FrameLayout.LayoutParams(dp(34), dp(34));
        pblp.gravity = Gravity.CENTER;
        spinnerWrap.addView(pb, pblp);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(dp(64), dp(64));
        swlp.bottomMargin = dp(20);
        card.addView(spinnerWrap, swlp);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText("SESSÃO ENCERRADA");
        tvEyebrow.setTextColor(Color.parseColor("#E5B85C"));
        tvEyebrow.setTextSize(10.5f);
        tvEyebrow.setLetterSpacing(0.18f);
        tvEyebrow.setTypeface(Typeface.DEFAULT_BOLD);
        tvEyebrow.setGravity(Gravity.CENTER);
        card.addView(tvEyebrow);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Encerrando sua sessão...");
        tvTitle.setTextColor(Color.parseColor("#FAF4E8"));
        tvTitle.setTextSize(22f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setGravity(Gravity.CENTER);
        tvTitle.setPadding(0, dp(10), 0, dp(8));
        card.addView(tvTitle);

        TextView tvMsg = new TextView(this);
        tvMsg.setText(reason + "\nRedirecionando para a tela de login...");
        tvMsg.setTextColor(Color.parseColor("#A8B3C5"));
        tvMsg.setTextSize(13.5f);
        tvMsg.setLineSpacing(dp(3), 1.0f);
        tvMsg.setGravity(Gravity.CENTER);
        card.addView(tvMsg);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(440), ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        overlay.addView(card, clp);

        View decor = getWindow() != null ? getWindow().getDecorView() : null;
        if (decor instanceof ViewGroup) {
            ((ViewGroup) decor).addView(overlay, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            overlay.requestFocus();
            overlay.animate().alpha(1f).setDuration(260).start();
            card.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(320).start();
        }

        final long shownAt = System.currentTimeMillis();
        CatalogDb.get(this).clearAllAsync(() -> {
            long elapsed = System.currentTimeMillis() - shownAt;
            long waitMs = Math.max(0L, 1650L - elapsed);
            clockHandler.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                Runnable goLogin = () -> {
                    if (isFinishing() || isDestroyed()) return;
                    Intent i = new Intent(this, LoginActivity.class);
                    i.putExtra("force_login", true);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(i);
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                    finish();
                };
                overlay.animate().alpha(0f).setDuration(220).withEndAction(goLogin).start();
            }, waitMs);
        });
    }

    private void checkVersionAsync() {
        if (sessionEnding) return;
        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) return;
        lastSessionCheckMs = System.currentTimeMillis();
        AppExecutors.io(() -> {
            ApiClient.ApiResult r = ApiClient.checkVersion(this, tok);
            if (r.code == 401 || r.code == 403) {
                runOnUiThread(() -> triggerSessionEndedOverlay(r.error));
                return;
            }
            if (r.code == 200 && r.json != null) {
                String notice = r.json.optString("notice", "").trim();
                String note = r.json.optString("user_note", "").trim();
                String exp = r.json.optString("expires_at", "").trim();
                int remoteVer = r.json.optInt("version", 0);
                int localVer = sp.getInt("version", 0);

                SharedPreferences.Editor ed = sp.edit();
                if (!"null".equals(note) && !note.isEmpty()) ed.putString("user_note", note);
                if (!"null".equals(exp)) ed.putString("expires_at", exp);
                org.json.JSONArray tk = r.json.optJSONArray("tmdb_keys");
                if (tk != null && tk.length() > 0) ed.putString("tmdb_keys", tk.toString());
                org.json.JSONArray ok = r.json.optJSONArray("omdb_keys");
                if (ok != null && ok.length() > 0) ed.putString("omdb_keys", ok.toString());
                ed.apply();

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    refreshHeader();
                    if (!notice.isEmpty() && !"null".equals(notice)) {
                        hasPanelAdminNotice = true;
                        tvNotice.setText("Aviso  ·  " + notice);
                        tvNotice.setVisibility(View.VISIBLE);
                    } else {
                        hasPanelAdminNotice = false;
                        tvNotice.setVisibility(View.GONE);
                    }
                    int latestLocalVer = ApiClient.prefs(this).getInt("version", 0);
                    if (remoteVer > latestLocalVer && latestLocalVer > 0) {
                        pendingCatalogUpdateVer = remoteVer;
                        maybeShowCatalogUpdatePrompt();
                    } else {
                        pendingCatalogUpdateVer = 0;
                    }
                });
            }
        });
    }

    private long installedVersionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    private void scheduleTvAppUpdateCheck() {
        if (updateCheckScheduled || syncLocked || isFinishing() || isDestroyed()) return;
        updateCheckScheduled = true;
        clockHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || syncLocked) return;
            if (homeRootView != null && homeRootView.getVisibility() != View.VISIBLE) return;
            if (introOverlayView != null && introOverlayView.getVisibility() == View.VISIBLE) return;
            checkTvAppUpdateAsync();
        }, 5000L);
    }

    private void checkTvAppUpdateAsync() {
        ProUpdaterHelper.checkAuto(this);
    }

    public void onCatalogUpdatedInPlace() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            catalogUpdatedPendingRefresh = false;
            pendingCatalogUpdateVer = 0;
            if (tvNotice != null && !hasPanelAdminNotice) {
                tvNotice.setVisibility(View.GONE);
            }
            TmdbClient.clearNegativeCaches();
            if (proHome != null) proHome.loadRowsAsync();
        });
    }

    private void maybeShowCatalogUpdatePrompt() {
        if (catalogUpdatePromptShown || syncLocked || isFinishing() || isDestroyed()) return;
        if (pendingCatalogUpdateVer <= 0) return;
        if (!introFinished) return;
        if (homeRootView != null && homeRootView.getVisibility() != View.VISIBLE) return;
        if (introOverlayView != null && introOverlayView.getVisibility() == View.VISIBLE) return;
        SharedPreferences sp = ApiClient.prefs(this);
        int localVer = sp.getInt("version", 0);
        if (pendingCatalogUpdateVer <= localVer) {
            pendingCatalogUpdateVer = 0;
            return;
        }
        int skipVer = sp.getInt("cat_upd_skip_ver", 0);
        long skipUntil = sp.getLong("cat_upd_skip_until", 0L);
        if (skipVer == pendingCatalogUpdateVer && System.currentTimeMillis() < skipUntil) {
            return;
        }
        final int targetVer = pendingCatalogUpdateVer;
        catalogUpdatePromptShown = true;
        clockHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || syncLocked) return;
            if (ApiClient.prefs(this).getInt("version", 0) >= targetVer) {
                pendingCatalogUpdateVer = 0;
                return;
            }
            Runnable snooze = () -> ApiClient.prefs(this).edit()
                    .putInt("cat_upd_skip_ver", targetVer)
                    .putLong("cat_upd_skip_until", System.currentTimeMillis() + 12L * 3600L * 1000L)
                    .apply();
            ProCinemaDialog.showConfirm(
                    this,
                    "ATUALIZAÇÃO DISPONÍVEL",
                    "Novo catálogo pronto",
                    "A versão v" + targetVer + " já está disponível com filmes, séries e banners atualizados.\n\nDeseja ir direto para a aba de atualização agora?",
                    "Atualizar agora",
                    () -> {
                        if (isFinishing() || isDestroyed()) return;
                        snooze.run();
                        Intent i = new Intent(this, SettingsActivity.class);
                        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        i.putExtra("open_section_catalog", true);
                        startActivity(i);
                        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                    },
                    "Depois",
                    snooze
            );
        }, 900L);
    }

    private void showTvUpdateDialog(final long code, String name, final String url) {
        if (isFinishing() || isDestroyed()) return;
        Runnable snooze = () -> ApiClient.prefs(this).edit()
                .putLong("tv_upd_skip", code)
                .putLong("tv_upd_until", System.currentTimeMillis() + 24L * 3600L * 1000L).apply();
        ProCinemaDialog.showConfirm(
                this,
                "ATUALIZAÇÃO",
                "Atualização disponível",
                "Nova versão do Surubim TV Pro" + (name.isEmpty() ? "" : " (" + name + ")") + " pronta para instalar direto pelo app.",
                "Baixar e instalar",
                () -> {
                    snooze.run();
                    AppUpdater.downloadAndInstall(this, url, name);
                },
                "Depois",
                snooze
        );
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void refreshContinueWatching() {
        if (proHome != null) { proHome.refreshContinueOnlyAsync(); return; }
        if (continueSection == null || continueRow == null) return;
        AppExecutors.io(() -> {
            List<CatalogDb.Item> rawCw = CatalogDb.get(this).getContinueWatching(10);
            final List<CatalogDb.Item> items = new ArrayList<>();
            boolean hideAd = AdultContentFilter.isEnabled(this);
            for (CatalogDb.Item ci : rawCw) {
                if (!hideAd || !AdultContentFilter.isAdultItem(ci)) items.add(ci);
            }
            final long[] times = new long[items.size()];
            for (int i = 0; i < items.size(); i++) {
                times[i] = CatalogDb.get(this).getProgress(items.get(i).url);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || continueSection == null || continueRow == null) return;
                continueRow.removeAllViews();
                if (items.isEmpty()) {
                    continueSection.setVisibility(View.GONE);
                    return;
                }
                continueSection.setVisibility(View.VISIBLE);
                for (int i = 0; i < items.size(); i++) {
                    final CatalogDb.Item it = items.get(i);
                    final long posMs = times[i];
                    LinearLayout card = new LinearLayout(this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(dp(16), dp(12), dp(16), dp(12));
                    card.setFocusable(true);
                    card.setClickable(true);
                    card.setLongClickable(true);
                    card.setBackground(makeContinueCardBg());
                    if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);

                    TextView tag = new TextView(this);
                    tag.setText(it.type == 2 ? "SÉRIE" : (it.type == 0 ? "AO VIVO" : "FILME"));
                    tag.setTextColor(Color.parseColor("#C9A253"));
                    tag.setTextSize(9.5f);
                    tag.setLetterSpacing(0.14f);
                    tag.setTypeface(Typeface.DEFAULT_BOLD);
                    card.addView(tag);

                    TextView nm = new TextView(this);
                    nm.setText(it.name != null ? it.name : "Vídeo");
                    nm.setTextColor(Color.parseColor("#F4F6FA"));
                    nm.setTextSize(13.5f);
                    nm.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                    nm.setMaxLines(1);
                    nm.setEllipsize(TextUtils.TruncateAt.END);
                    nm.setPadding(0, dp(2), 0, dp(3));
                    card.addView(nm);

                    TextView sub = new TextView(this);
                    sub.setText(posMs > 0 ? ("Retomar em " + fmtShortTime(posMs)) : "Continuar agora");
                    sub.setTextColor(Color.parseColor("#8A94A6"));
                    sub.setTextSize(11.5f);
                    card.addView(sub);

                    card.setOnClickListener(v -> openContinueItem(it));
                    card.setOnLongClickListener(v -> {
                        showContinueOptionsDialog(it);
                        return true;
                    });

                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(228), ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) clp.leftMargin = dp(12);
                    continueRow.addView(card, clp);
                }
            });
        });
    }

    private StateListDrawable makeContinueCardBg() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.parseColor("#1C1A15"));
        focused.setCornerRadius(dp(14));
        focused.setStroke(dp(2), Color.parseColor("#D9A441"));

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#0E121B"));
        normal.setCornerRadius(dp(14));
        normal.setStroke(dp(2), Color.parseColor("#171D2B"));

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    private void openContinueItem(CatalogDb.Item it) {
        if (it != null && (it.type == 1 || it.type == 2)) {
            String prefTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.trim().isEmpty()) ? it.seriesName : it.name;
            TmdbClient.prefetchTitleLogoAsync(this, it.type, prefTitle, it.grp != null ? it.grp : "");
        }
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("title", it.name);
        intent.putExtra("url", it.url);
        intent.putExtra("type", it.type);
        intent.putExtra("group", it.grp != null ? it.grp : "");
        intent.putExtra("logo", it.logo != null ? it.logo : "");
        if (it.seriesName != null && !it.seriesName.isEmpty()) {
            intent.putExtra("series_name", it.seriesName);
        }
        startActivity(intent);
    }

    private void openContentDetails(CatalogDb.Item it) {
        if (it == null) return;
        if (it.type == 2) {
            Intent intent = new Intent(this, SeriesActivity.class);
            String sName = (it.seriesName != null && !it.seriesName.trim().isEmpty()) ? it.seriesName : it.name;
            intent.putExtra("series_name", sName != null ? sName : "");
            intent.putExtra("logo", it.logo != null ? it.logo : "");
            startActivity(intent);
        } else if (it.type == 1) {
            Intent intent = new Intent(this, MovieDetailActivity.class);
            intent.putExtra("title", it.name != null ? it.name : "");
            intent.putExtra("url", it.url != null ? it.url : "");
            intent.putExtra("logo", it.logo != null ? it.logo : "");
            intent.putExtra("group", it.grp != null ? it.grp : "");
            startActivity(intent);
        }
    }

    private TextView makeMinimalActionPill(String label, final int styleKind) {
        // styleKind: 0 = primário dourado, 1 = secundário vidro, 2 = destrutivo coral, 3 = discreto fechar
        final TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tv.setPadding(dp(20), 0, dp(20), 0);
        tv.setTextSize(styleKind == 3 ? 13f : 14f);
        tv.setLetterSpacing(0.02f);
        tv.setTypeface(Typeface.create("sans-serif-medium", styleKind == 3 ? Typeface.NORMAL : Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        final android.view.animation.DecelerateInterpolator interp = new android.view.animation.DecelerateInterpolator(1.8f);
        final Runnable paint = () -> {
            boolean f = tv.hasFocus();
            GradientDrawable gd;
            if (styleKind == 0 && f) {
                gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{ Color.parseColor("#F6D98E"), Color.parseColor("#D9A441") });
                gd.setCornerRadius(dp(22));
                tv.setTextColor(Color.parseColor("#05070C"));
            } else {
                gd = new GradientDrawable();
                gd.setCornerRadius(dp(22));
                if (styleKind == 0) {
                    gd.setColor(Color.parseColor("#1CE5B85C"));
                    gd.setStroke(dp(1), Color.parseColor("#66E5B85C"));
                    tv.setTextColor(Color.parseColor("#FDF8EC"));
                } else if (styleKind == 2) {
                    gd.setColor(Color.parseColor(f ? "#2CF87171" : "#0DFFFFFF"));
                    gd.setStroke(dp(1), Color.parseColor(f ? "#FCA5A5" : "#18FFFFFF"));
                    tv.setTextColor(Color.parseColor(f ? "#FEE2E2" : "#E2A3A3"));
                } else if (styleKind == 3) {
                    gd.setColor(Color.parseColor(f ? "#1EFFFFFF" : "#00000000"));
                    gd.setStroke(dp(1), Color.parseColor(f ? "#66FFFFFF" : "#14FFFFFF"));
                    tv.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#8B98B0"));
                } else {
                    gd.setColor(Color.parseColor(f ? "#24FFFFFF" : "#10FFFFFF"));
                    gd.setStroke(dp(1), Color.parseColor(f ? "#E5B85C" : "#1FFFFFFF"));
                    tv.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#DCE3F0"));
                }
            }
            tv.setBackground(gd);
        };
        paint.run();
        tv.setOnFocusChangeListener((v, has) -> {
            paint.run();
            tv.animate().scaleX(has ? 1.03f : 1f).scaleY(has ? 1.03f : 1f)
                    .setDuration(160L).setInterpolator(interp).start();
        });
        return tv;
    }

    private void showContinueOptionsDialog(final CatalogDb.Item it) {
        if (isFinishing() || isDestroyed()) return;
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(22), dp(28), dp(24));
        box.setClipChildren(false);
        box.setClipToPadding(false);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ Color.parseColor("#F50C1220"), Color.parseColor("#F5060911") });
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Color.parseColor("#38E5B85C"));
        box.setBackground(bg);

        // Barra fina dourada de identidade SURUBIM no topo
        View accent = new View(this);
        GradientDrawable accBg = new GradientDrawable();
        accBg.setCornerRadius(dp(4));
        accBg.setColor(Color.parseColor("#E5B85C"));
        accent.setBackground(accBg);
        LinearLayout.LayoutParams accLp = new LinearLayout.LayoutParams(dp(36), dp(3));
        accLp.bottomMargin = dp(12);
        box.addView(accent, accLp);

        TextView tvEye = new TextView(this);
        tvEye.setText("OPÇÕES DO TÍTULO");
        tvEye.setTextColor(Color.parseColor("#E5B85C"));
        tvEye.setTextSize(10f);
        tvEye.setLetterSpacing(0.18f);
        tvEye.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        box.addView(tvEye);

        String displayTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.trim().isEmpty())
                ? CatalogDb.stripYear2000(it.seriesName)
                : (it.name != null ? CatalogDb.stripYear2000(it.name) : "Continuar assistindo");
        TextView tvTitle = new TextView(this);
        tvTitle.setText(displayTitle);
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(18f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setMaxLines(2);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setPadding(0, dp(4), 0, dp(2));
        box.addView(tvTitle, new LinearLayout.LayoutParams(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT));

        String kindLabel = it.type == 2 ? "Série" : (it.type == 1 ? "Filme" : "Ao Vivo");
        String subTxt = (it.grp != null && !it.grp.trim().isEmpty()) ? (kindLabel + "  ·  " + it.grp.trim()) : kindLabel;
        TextView tvSub = new TextView(this);
        tvSub.setText(subTxt);
        tvSub.setTextColor(Color.parseColor("#8B98B0"));
        tvSub.setTextSize(12f);
        tvSub.setMaxLines(1);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(tvSub, new LinearLayout.LayoutParams(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT));

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(340), dp(1));
        dlp.topMargin = dp(14);
        dlp.bottomMargin = dp(16);
        box.addView(div, dlp);

        TextView btnResume = makeMinimalActionPill("▶   Continuar assistindo", 0);
        btnResume.setOnClickListener(v -> {
            dlg.dismiss();
            openContinueItem(it);
        });
        box.addView(btnResume, new LinearLayout.LayoutParams(dp(340), dp(46)));

        if (it.type == 1 || it.type == 2) {
            TextView btnGoContent = makeMinimalActionPill("◉   Ver detalhes do título", 1);
            btnGoContent.setOnClickListener(v -> {
                dlg.dismiss();
                openContentDetails(it);
            });
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(340), dp(44));
            glp.topMargin = dp(10);
            box.addView(btnGoContent, glp);
        }

        TextView btnRemove = makeMinimalActionPill("✕   Remover de Continuar", 2);
        btnRemove.setOnClickListener(v -> {
            dlg.dismiss();
            AppExecutors.io(() -> {
                if (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) {
                    CatalogDb.get(HomeActivity.this).clearProgressForSeries(it.seriesName, it.url);
                } else {
                    CatalogDb.get(HomeActivity.this).clearProgress(it.url);
                }
                CloudSyncHelper.pushAsync(HomeActivity.this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(HomeActivity.this, "Removido de Continuar assistindo", Toast.LENGTH_SHORT).show();
                    refreshContinueWatching();
                });
            });
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(340), dp(44));
        rlp.topMargin = dp(10);
        box.addView(btnRemove, rlp);

        TextView btnCancel = makeMinimalActionPill("Fechar", 3);
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(340), dp(40));
        clp.topMargin = dp(12);
        box.addView(btnCancel, clp);

        dlg.setContentView(box);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dlg.show();
        btnResume.requestFocus();
    }

    private Button makeDialogOptionBtn(String text, String textColorHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(textColorHex));
        b.setTextSize(14f);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) b.setDefaultFocusHighlightEnabled(false);
        GradientDrawable foc = new GradientDrawable();
        foc.setColor(Color.parseColor("#1B263C"));
        foc.setCornerRadius(dp(12));
        foc.setStroke(dp(2), Color.parseColor("#D9A441"));
        GradientDrawable norm = new GradientDrawable();
        norm.setColor(Color.parseColor("#131B2C"));
        norm.setCornerRadius(dp(12));
        norm.setStroke(dp(2), Color.parseColor("#222E44"));
        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{ android.R.attr.state_focused }, foc);
        sld.addState(new int[]{}, norm);
        b.setBackground(sld);
        return b;
    }

    private String fmtShortTime(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private void revealHomeSmooth() {
        if (homeRootView != null) homeRootView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (proSidebar != null) {
            proSidebar.setVisibility(View.VISIBLE);
            proSidebar.animate().alpha(1f).setDuration(280L).start();
        }
        if (isFinishing() || isDestroyed()) return;
        if (homeRootView != null && homeRootView.getVisibility() != View.VISIBLE) {
            homeRootView.setVisibility(View.VISIBLE);
            homeRootView.animate().alpha(1f).setDuration(260).start();
        }
        if (introOverlayView != null && introOverlayView.getVisibility() == View.VISIBLE) {
            final FrameLayout ov = introOverlayView;
            ov.animate().alpha(0f).setDuration(260).withEndAction(() -> ov.setVisibility(View.GONE)).start();
        }
        if (firstTile != null) firstTile.post(() -> firstTile.requestFocus());
        maybeShowExpiryReminder();
        maybeShowCatalogUpdatePrompt();
        scheduleTvAppUpdateCheck();
    }

    private void onProfilesSynced() {
        refreshProfileBadge();
        refreshContinueWatching();
        if (introFinished) maybeShowProfilePicker();
    }

    private void refreshProfileBadge() {
        ProfileManager.Profile apPro = ProfileManager.getActiveDisplayProfile(this);
        if (proSidebar != null) proSidebar.updateProfile(apPro);
        if (btnProfileTop == null || topAvatarView == null) return;
        ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(this);
        if (ap != null) {
            topAvatarView.update(ap.color, ap.name, ap.avatar);
            if (proSidebar != null) proSidebar.updateProfile(ap);
            btnProfileTop.setVisibility(View.VISIBLE);
        } else {
            btnProfileTop.setVisibility(View.GONE);
            if (proSidebar != null) proSidebar.updateProfile(null);
        }
    }

    private void maybeShowProfilePicker() {
        if (firstSetupActive || syncLocked || profilePickedThisSession || isFinishing() || isDestroyed()) return;
        if (ProfileManager.getDisplayProfiles(this).isEmpty()) return;
        profilePickedThisSession = true;
        ProfilePickerHelper.showStartupPickerDialog(
                this,
                () -> {
                    refreshHeader();
                    refreshProfileBadge();
                    refreshContinueWatching();
                    if (proHome != null) proHome.loadRowsAsync();
                    revealHomeSmooth();
                },
                () -> { refreshProfileBadge(); revealHomeSmooth(); }
        );
    }



    private void maybeShowExpiryReminder() {
        if (expiryRemindedThisSession || isFinishing() || isDestroyed()) return;
        String raw = ApiClient.prefs(this).getString("expires_at", "");
        if (raw == null || raw.trim().isEmpty()) return;
        long expMs = parseIsoExpiryMs(raw.trim());
        if (expMs <= 0L) return;
        long diffMs = expMs - System.currentTimeMillis();
        if (diffMs < 0L || diffMs > 3L * 86400000L) return;
        expiryRemindedThisSession = true;
        int daysLeft = (int) Math.ceil(diffMs / 86400000.0);
        String msg = (daysLeft <= 0) ? "Seu acesso vence hoje. Lembre-se de renovar."
                : (daysLeft == 1 ? "Seu acesso vence amanhã. Lembre-se de renovar."
                : ("Seu acesso vence em " + daysLeft + " dias. Lembre-se de renovar."));
        ViewGroup content = findViewById(android.R.id.content);
        if (content == null) return;
        TextView pill = new TextView(this);
        pill.setText(msg);
        pill.setTextColor(Color.parseColor("#F5D487"));
        pill.setTextSize(14);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(22), dp(11), dp(22), dp(11));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#E614120C"));
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), Color.parseColor("#88D9A441"));
        pill.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(28);
        pill.setAlpha(0f);
        content.addView(pill, lp);
        pill.animate().alpha(1f).setDuration(260).start();
        clockHandler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) {
                pill.animate().alpha(0f).setDuration(320).withEndAction(() -> {
                    try { content.removeView(pill); } catch (Exception ignored) {}
                }).start();
            }
        }, 5500L);
    }

    private static long parseIsoExpiryMs(String iso) {
        String[] fmts = { "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd" };
        for (String f : fmts) {
            try {
                java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat(f, java.util.Locale.US);
                if (f.endsWith("'Z'")) sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                java.util.Date d = sdf.parse(iso);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return -1L;
    }


    private void openEmbeddedSearch() {
        if (proSearchHost == null) return;
        if (proSearchCtrl == null) {
            proSearchCtrl = ProSearchDialog.createEmbedded(
                    this,
                    () -> { if (proSidebar != null) proSidebar.focusActiveItem(); },
                    it -> {
                        if (it.type == 0) openContinueItem(it);
                        else openContentDetails(it);
                    }
            );
            proSearchHost.addView(proSearchCtrl.rootView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        // Isola 100% a Home para ser impossível navegar ou clicar em conteúdo escondido atrás da Busca!
        if (homeRootView != null) {
            homeRootView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            homeRootView.setVisibility(View.GONE);
        }
        proSearchHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        proSearchHost.setAlpha(0f);
        proSearchHost.setVisibility(View.VISIBLE);
        proSearchHost.animate().alpha(1f).setDuration(180L).start();
        if (proSidebar != null) {
            proSidebar.bringToFront();
            proSidebar.setActiveKey("search");
            proSidebar.setExpanded(false);
        }
        proSearchCtrl.refresh();
        proSearchHost.post(() -> { if (proSearchCtrl != null) proSearchCtrl.focusInitial(); });
    }

    private void closeEmbeddedSearch() {
        if (proSearchHost != null && proSearchHost.getVisibility() == View.VISIBLE) {
            proSearchHost.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            proSearchHost.setVisibility(View.GONE);
        }
        if (homeRootView != null) {
            homeRootView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            homeRootView.setVisibility(View.VISIBLE);
        }
    }


    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        int threshold = AppExecutors.isLowMemoryDevice()
                ? TRIM_MEMORY_RUNNING_MODERATE
                : TRIM_MEMORY_RUNNING_LOW;
        if (level >= threshold || level == TRIM_MEMORY_UI_HIDDEN) {
            AppExecutors.trimAllMemoryCaches();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        AppExecutors.trimAllMemoryCaches();
    }

}
