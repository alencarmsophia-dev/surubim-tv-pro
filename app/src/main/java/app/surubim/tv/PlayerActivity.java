package app.surubim.tv;

import android.content.SharedPreferences;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.graphics.PorterDuff;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class PlayerActivity extends AppCompatActivity {
    private static volatile PlayerActivity activeInstance = null;

    public static boolean handleRemoteControl(final String op, final long posMs, final long deltaMs) {
        final PlayerActivity pa = activeInstance;
        if (pa == null || pa.isFinishing() || pa.isDestroyed()) return false;
        pa.runOnUiThread(() -> pa.applyRemoteControl(op, posMs, deltaMs));
        return true;
    }
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final Pattern RE_LIVE_CLEAN_TAG = Pattern.compile("(?i)(\\[[^\\]]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^\\]]*\\]|\\([^)]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^)]*\\)|\\b(4k|uhd|fhd|full\\s*hd|hd|sd|h265|hevc|1080p|720p)\\b)");
    private static final Pattern RE_LIVE_SPACES = Pattern.compile("\\s+");
    private static final Pattern RE_LIVE_HD = Pattern.compile("\\bHD\\b");
    private static final Pattern RE_LIVE_SD = Pattern.compile("\\bSD\\b");
    private static final String DRAWER_GRP_FAV = "__SURUBIM_FAV__";
    private static final String DRAWER_GRP_REC = "__SURUBIM_REC__";

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView tvTitle, tvTime, tvTimeRemaining;
    private View pauseScrim;
    private LinearLayout bannerArea, btnRow;
    private ImageView ivTitleLogo, ivPausedLogo;
    private TextView tvBannerFallback, tvBannerMeta;
    private boolean pauseSpotlightActive = false;
    private boolean hasTransparentBanner = false;
    private int logoLoadGen = 0;
    private long pendingResumeMs = 0L;
    private final Runnable autoSaveTask = new Runnable() {
        @Override
        public void run() {
            if (player != null && currentType != 0 && !isFinishing() && !isDestroyed()) {
                savePos();
                handler.postDelayed(this, 10000);
            }
        }
    };
    private ProgressBar pbBuffering;

    // Barra inferior limpa estilo Netflix (ícones acima da barra + barra fina + tempos embaixo)
    private LinearLayout bottomHud, seekRow, timeRow;
    private SeekBar seekBar;
    private Drawable seekThumbDrawable;
    private ValueAnimator thumbAlphaAnim;
    private int currentThumbAlpha = 255;
    private LinearLayout nextEpCard;
    private TextView tvNextEpCardName;
    private TextView btnNextEpCardGo;
    private ImageButton btnPlayPause, btnRestart, btnNextEp;
    private TextView btnChannels, btnPrevCh;
    private ImageButton btnSleep, btnAspect;
    private int sleepMode = 0; // 0=off, 1=30m, 2=60m, 3=90m, 4=fim do episodio
    private final Runnable sleepFinishTask = () -> {
        Toast.makeText(this, "Sleep Timer encerrado. Boa noite!", Toast.LENGTH_LONG).show();
        finish();
    };
    private boolean hudVisible = false;
    private boolean playbackStarted = false;
    private boolean userSeeking = false;
    private long pendingDpadSeekMs = -1L;
    private final Runnable dpadSeekCommit = () -> {
        if (player != null && pendingDpadSeekMs >= 0L) {
            player.seekTo(pendingDpadSeekMs);
            pendingDpadSeekMs = -1L;
        }
        this.handler.postDelayed(() -> this.userSeeking = false, 450);
    };

    // Scrubbing progressivo estilo Netflix + marcador editorial minimalista (sem quadrado genérico)
    private FrameLayout scrubTrackHost;
    private LinearLayout scrubCapsule;
    private View scrubStem, scrubDot;
    private TextView tvScrubTime, tvScrubDelta;
    private TextView tvActionLabel;
    private boolean scrubMode = false;
    private long scrubOriginMs = 0L;
    private long scrubTargetMs = 0L;
    private boolean wasPlayingBeforeScrub = false;
    private int scrubDir = 0;
    private long scrubHoldStartMs = 0L;
    private long scrubLastKeyMs = 0L;

    // Gaveta Broadcast 2 colunas + Mini Zapping OSD (somente Ao Vivo)
    private LinearLayout channelDrawer;
    private TextView tvDrawerTitle, tvDrawerCount;
    private RecyclerView rvDrawerGroups, rvDrawer;
    private DrawerGroupAdapter drawerGroupAdapter;
    private DrawerAdapter drawerAdapter;
    private final List<String> drawerGroups = new ArrayList<>();
    private List<CatalogDb.Item> drawerChannels = new ArrayList<>();
    private String selectedDrawerGroup = "";
    private int selectedDrawerGroupIdx = 0;
    private Runnable pendingDrawerGroupLoad = null;
    private int drawerLoadEpoch = 0;

    private LinearLayout zapOsd;
    private ImageView ivZapLogo;
    private TextView tvZapMono, tvZapIndex, tvZapTitle, tvZapQual, tvZapEpg;
    private final Runnable hideZapOsdTask = () -> {
        if (zapOsd != null && zapOsd.getVisibility() == View.VISIBLE) {
            zapOsd.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                if (zapOsd != null) zapOsd.setVisibility(View.GONE);
            }).start();
        }
    };

    private String currentUrl, currentTitle, currentGroup, currentLogo, seriesName;
    private String prevLiveUrl, prevLiveTitle, prevLiveLogo, prevLiveGroup;
    private int currentType;
    private int resizeModeIndex = 0; // 0=Ajustar, 1=Preencher, 2=Zoom
    private List<CatalogDb.Item> liveChannels;
    private int liveIndex = -1;
    private List<CatalogDb.Item> seriesEpisodes;
    private int epIndex = -1;
    private int retryCount = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideHudTask = this::hideHud;
    private final Runnable pauseSpotlightTask = this::enterPauseSpotlight;
    private final Runnable hideTitleTask = () -> {
        if (!hudVisible && tvTitle != null) tvTitle.setVisibility(View.GONE);
    };
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (hudVisible && player != null && currentType != 0 && !userSeeking) {
                long pos = Math.max(0, player.getCurrentPosition());
                long dur = Math.max(0, player.getDuration());
                if (dur > 0) {
                    seekBar.setMax((int) Math.min(Integer.MAX_VALUE, dur / 1000L));
                    seekBar.setProgress((int) Math.min(Integer.MAX_VALUE, pos / 1000L));
                    tvTime.setText(fmtTime(pos));
                    if (tvTimeRemaining != null) tvTimeRemaining.setText("-" + fmtTime(Math.max(0L, dur - pos)));
                }
            }
            if (player != null) {
                CloudSyncHelper.reportTvStatusAsync(PlayerActivity.this, true, !player.isPlaying(),
                        currentTitle, Math.max(0L, player.getCurrentPosition()), Math.max(0L, player.getDuration()), currentType, false);
            }
            if (player != null && currentType == 2 && nextEpCard != null) {
                long pos2 = Math.max(0L, player.getCurrentPosition());
                long dur2 = Math.max(0L, player.getDuration());
                boolean hasNext2 = seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size();
                boolean nearEnd = hasNext2 && dur2 > 60000L && (dur2 - pos2) <= 25000L && (dur2 - pos2) > 500L && !hudVisible;
                if (nearEnd) {
                    if (nextEpCard.getVisibility() != View.VISIBLE) {
                        CatalogDb.Item nxt2 = seriesEpisodes.get(epIndex + 1);
                        String nm2 = (nxt2.season > 0 && nxt2.episode > 0)
                                ? String.format(Locale.US, "T%02d · E%02d — %s", nxt2.season, nxt2.episode, nxt2.name)
                                : nxt2.name;
                        tvNextEpCardName.setText(nm2);
                        nextEpCard.setVisibility(View.VISIBLE);
                        btnNextEpCardGo.requestFocus();
                    }
                } else if (nextEpCard.getVisibility() == View.VISIBLE) {
                    nextEpCard.setVisibility(View.GONE);
                }
            }
            if (hudVisible || (currentType == 2 && player != null)) handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CatalogDb.setPlaybackActive(true);
        activeInstance = this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        currentTitle = getIntent().getStringExtra("title");
        currentUrl = getIntent().getStringExtra("url");
        currentType = getIntent().getIntExtra("type", 1);
        currentGroup = getIntent().getStringExtra("group");
        currentLogo = getIntent().getStringExtra("logo");
        seriesName = getIntent().getStringExtra("series_name");

        if (currentType == 0) {
            SharedPreferences sp = ApiClient.prefs(this);
            String lastU = sp.getString("last_live_url", "");
            if (!lastU.isEmpty() && !lastU.equals(currentUrl)) {
                prevLiveUrl = lastU;
                prevLiveTitle = sp.getString("last_live_title", "");
                prevLiveLogo = sp.getString("last_live_logo", "");
                prevLiveGroup = sp.getString("last_live_group", currentGroup);
            }
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // PlayerView SEM os controles gigantes no meio da tela!
        playerView = new PlayerView(this);
        playerView.setKeepScreenOn(true);
        playerView.setUseController(false);
        playerView.setControllerAutoShow(false);
        root.addView(playerView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        pbBuffering = new ProgressBar(this);
        root.addView(pbBuffering, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Título discreto no canto superior esquerdo (some sozinho após 3,5s)
        tvTitle = new TextView(this);
        tvTitle.setTextColor(Color.parseColor("#F4F6FA"));
        tvTitle.setBackground(null);
        tvTitle.setTextSize(16);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setShadowLayer(6f, 0f, 2f, Color.parseColor("#CC000000"));
        tvTitle.setPadding(dp(4), dp(4), dp(4), dp(4));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        tlp.setMargins(dp(24), dp(20), dp(24), dp(20));
        tvTitle.setVisibility(View.GONE);
        root.addView(tvTitle, tlp);

        // Véu sutil de foco ao pausar (estilo Netflix: reduz levemente a opacidade do fundo para destacar o banner)
        pauseScrim = new View(this);
        pauseScrim.setBackgroundColor(Color.parseColor("#7804060B"));
        pauseScrim.setAlpha(0f);
        pauseScrim.setVisibility(View.GONE);
        root.addView(pauseScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Barra inferior limpa com banner de logo transparente estilo Netflix com respiro cinematográfico
        bottomHud = new LinearLayout(this);
        bottomHud.setOrientation(LinearLayout.VERTICAL);
        bottomHud.setClipChildren(false);
        bottomHud.setClipToPadding(false);
        bottomHud.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.parseColor("#AE07090E"), Color.parseColor("#EE07090E")}));
        bottomHud.setPadding(dp(76), dp(44), dp(76), dp(48));
        bottomHud.setAlpha(0f);
        bottomHud.setVisibility(View.GONE);

        // Banner minimalista do conteúdo (padrão Netflix: afastado das bordas e elevado sobre a barra)
        bannerArea = new LinearLayout(this);
        bannerArea.setOrientation(LinearLayout.VERTICAL);
        bannerArea.setGravity(Gravity.START);
        LinearLayout.LayoutParams balp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        balp.bottomMargin = dp(12);

        ivTitleLogo = new ImageView(this);
        ivTitleLogo.setAdjustViewBounds(true);
        ivTitleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        ivTitleLogo.setMaxWidth(dp(380));
        ivTitleLogo.setMaxHeight(dp(96));
        ivTitleLogo.setVisibility(View.GONE);
        bannerArea.addView(ivTitleLogo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        tvBannerFallback = new TextView(this);
        tvBannerFallback.setVisibility(View.GONE);

        LinearLayout metaLine = new LinearLayout(this);
        metaLine.setOrientation(LinearLayout.HORIZONTAL);
        metaLine.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mllp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mllp.topMargin = dp(6);

        ivPausedLogo = new ImageView(this);
        ivPausedLogo.setImageResource(R.drawable.ic_brand_s_gold);
        ivPausedLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivPausedLogo.setAlpha(0.72f);
        ivPausedLogo.setVisibility(View.GONE);
        LinearLayout.LayoutParams pplp = new LinearLayout.LayoutParams(dp(15), dp(15));
        pplp.rightMargin = dp(8);
        metaLine.addView(ivPausedLogo, pplp);

        tvBannerMeta = new TextView(this);
        tvBannerMeta.setTextColor(Color.parseColor("#D4DCEB"));
        tvBannerMeta.setTextSize(13.5f);
        tvBannerMeta.setLetterSpacing(0.03f);
        tvBannerMeta.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvBannerMeta.setShadowLayer(6f, 0f, 2f, Color.parseColor("#CC000000"));
        metaLine.addView(tvBannerMeta);

        bannerArea.addView(metaLine, mllp);
        bannerArea.setVisibility(View.GONE);
        bottomHud.addView(bannerArea, balp);

        // Linha de ações minimalista estilo Netflix (acima da barra, ícones finos + rótulo contextual abaixo do foco)
        btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.bottomMargin = dp(4);

        resizeModeIndex = ApiClient.prefs(this).getInt("pref_aspect", 0);
        if (resizeModeIndex == 1) { playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL); }
        else if (resizeModeIndex == 2) { playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM); }
        else { playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT); }

        if (currentType != 0) {
            btnRestart = makeMinimalIconBtn(R.drawable.ic_tv_restart, 40, 8, false);
            btnRestart.setContentDescription("Do início");
            btnRestart.setOnClickListener(v -> {
                if (player != null) {
                    pendingResumeMs = 0L;
                    player.seekTo(0L);
                    player.play();
                    pulseSeekBarState(false);
                    if (currentUrl != null) {
                        final String uClr = currentUrl;
                        final android.content.Context appCtx = getApplicationContext();
                        AppExecutors.io(() -> {
                            CatalogDb.get(appCtx).clearProgress(uClr);
                            CloudSyncHelper.pushAsync(appCtx);
                        });
                    }
                }
                if (seekBar != null) seekBar.requestFocus();
                resetHudTimer();
            });
            btnRow.addView(btnRestart, new LinearLayout.LayoutParams(dp(40), dp(40)));

            btnNextEp = makeMinimalIconBtn(R.drawable.ic_tv_next_ep, 40, 8, false);
            btnNextEp.setContentDescription("Próximo episódio");
            btnNextEp.setVisibility(View.GONE);
            btnNextEp.setOnClickListener(v -> playNextEpisode());
            LinearLayout.LayoutParams nxtLp = new LinearLayout.LayoutParams(dp(40), dp(40));
            nxtLp.leftMargin = dp(16);
            btnRow.addView(btnNextEp, nxtLp);
        } else {
            btnPlayPause = makeMinimalIconBtn(R.drawable.ic_tv_pause, 42, 8, true);
            btnPlayPause.setContentDescription("Pausar ou continuar");
            btnPlayPause.setOnClickListener(v -> {
                if (player != null) {
                    if (player.isPlaying()) player.pause(); else player.play();
                    updatePlayPauseLabel();
                    updateFocusedActionLabel();
                }
                resetHudTimer();
            });
            btnRow.addView(btnPlayPause);

            btnChannels = makeHudBtn("Canais", 1);
            btnChannels.setOnClickListener(v -> openChannelDrawer());
            addWithMargin(btnRow, btnChannels);

            btnPrevCh = makeHudBtn("Anterior", 1);
            btnPrevCh.setVisibility(View.GONE);
            btnPrevCh.setOnClickListener(v -> { switchToPreviousChannel(); resetHudTimer(); });
            addWithMargin(btnRow, btnPrevCh);
        }

        bottomHud.addView(btnRow, brLp);

        // Rótulo contextual discreto que aparece exatamente abaixo do ícone focado (Pausar / Continuar / Do início / Ajustar tela)
        tvActionLabel = new TextView(this);
        tvActionLabel.setText("");
        tvActionLabel.setTextColor(Color.parseColor("#E8BC66"));
        tvActionLabel.setTextSize(11.5f);
        tvActionLabel.setLetterSpacing(0.04f);
        tvActionLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvActionLabel.setShadowLayer(6f, 0f, 2f, Color.parseColor("#CC000000"));
        tvActionLabel.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams alLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alLp.bottomMargin = dp(8);
        bottomHud.addView(tvActionLabel, alLp);

        // Marcador editorial minimalista na linha do tempo (sem quadrado genérico: horário limpo + agulha dourada)
        scrubTrackHost = new FrameLayout(this);
        scrubTrackHost.setClipChildren(false);
        scrubTrackHost.setClipToPadding(false);
        scrubTrackHost.setVisibility(View.GONE);
        scrubTrackHost.setAlpha(0f);

        scrubCapsule = new LinearLayout(this);
        scrubCapsule.setOrientation(LinearLayout.HORIZONTAL);
        scrubCapsule.setGravity(Gravity.CENTER_VERTICAL);
        scrubCapsule.setPadding(dp(4), 0, dp(4), 0);

        tvScrubTime = new TextView(this);
        tvScrubTime.setText("00:00");
        tvScrubTime.setTextColor(Color.parseColor("#FFFFFF"));
        tvScrubTime.setTextSize(15f);
        tvScrubTime.setLetterSpacing(0.04f);
        tvScrubTime.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvScrubTime.setShadowLayer(8f, 0f, 2f, Color.parseColor("#EE000000"));
        scrubCapsule.addView(tvScrubTime);

        tvScrubDelta = new TextView(this);
        tvScrubDelta.setText("");
        tvScrubDelta.setTextColor(Color.parseColor("#E8BC66"));
        tvScrubDelta.setTextSize(12f);
        tvScrubDelta.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvScrubDelta.setShadowLayer(6f, 0f, 2f, Color.parseColor("#EE000000"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = dp(6);
        scrubCapsule.addView(tvScrubDelta, dlp);

        FrameLayout.LayoutParams capLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        capLp.bottomMargin = dp(16);
        scrubTrackHost.addView(scrubCapsule, capLp);

        // Ponto luminoso + haste fina marcando exatamente o ponto na barra
        scrubDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#F5D78A"));
        scrubDot.setBackground(dotBg);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(5), dp(5), Gravity.BOTTOM | Gravity.START);
        dotLp.bottomMargin = dp(9);
        scrubTrackHost.addView(scrubDot, dotLp);

        scrubStem = new View(this);
        GradientDrawable stemBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#E8BC66"), Color.parseColor("#22E8BC66")});
        stemBg.setCornerRadius(dp(1));
        scrubStem.setBackground(stemBg);
        FrameLayout.LayoutParams stemLp = new FrameLayout.LayoutParams(dp(2), dp(9), Gravity.BOTTOM | Gravity.START);
        scrubTrackHost.addView(scrubStem, stemLp);

        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hostLp.bottomMargin = dp(2);
        bottomHud.addView(scrubTrackHost, hostLp);

        // Barra de progresso fina e encurtada (identidade dourada limpa, sem legendas)
        seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        seekRow.setPadding(0, 0, 0, dp(4));

        seekBar = new SeekBar(this);
        seekBar.setFocusable(true);
        seekBar.setBackground(null);
        seekBar.setProgressDrawable(getResources().getDrawable(R.drawable.bg_seekbar_netflix));
        seekThumbDrawable = getResources().getDrawable(R.drawable.thumb_seekbar_gold).mutate();
        seekBar.setThumb(seekThumbDrawable);
        seekBar.setPadding(dp(7), dp(4), dp(7), dp(4));
        if (Build.VERSION.SDK_INT >= 26) seekBar.setDefaultFocusHighlightEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            seekBar.setSplitTrack(false);
        }
        seekBar.setKeyProgressIncrement(10);
        seekBar.setOnFocusChangeListener((v, has) -> {
            if (currentType == 0) return;
            boolean active = has || scrubMode;
            applySeekBarFocusVisual(active);
            if (has) hideActionLabel();
        });
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && !scrubMode && player != null) {
                    userSeeking = true;
                    long dur = Math.max(0, player.getDuration());
                    pendingDpadSeekMs = Math.min(dur > 0 ? dur : Long.MAX_VALUE, progress * 1000L);
                    tvTime.setText(fmtTime(pendingDpadSeekMs));
                    if (tvTimeRemaining != null) tvTimeRemaining.setText("-" + fmtTime(Math.max(0L, dur - pendingDpadSeekMs)));
                    handler.removeCallbacks(dpadSeekCommit);
                    handler.postDelayed(dpadSeekCommit, 550);
                    resetHudTimer();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; handler.removeCallbacks(dpadSeekCommit); resetHudTimer(); }
            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                handler.removeCallbacks(dpadSeekCommit);
                pendingDpadSeekMs = sb.getProgress() * 1000L;
                dpadSeekCommit.run();
                resetHudTimer();
            }
        });
        seekRow.addView(seekBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (currentType == 0) seekRow.setVisibility(View.GONE);
        bottomHud.addView(seekRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Linha inferior de temporizadores (somente os horários nas pontas, zero legendas)
        timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        timeRow.setPadding(dp(4), 0, dp(4), 0);

        tvTime = new TextView(this);
        tvTime.setText("00:00");
        tvTime.setTextColor(Color.parseColor("#E6ECF8"));
        tvTime.setTextSize(11.5f);
        tvTime.setTypeface(Typeface.MONOSPACE);
        timeRow.addView(tvTime);

        View timeSpacer = new View(this);
        timeRow.addView(timeSpacer, new LinearLayout.LayoutParams(0, 1, 1f));

        tvTimeRemaining = new TextView(this);
        tvTimeRemaining.setText("-00:00");
        tvTimeRemaining.setTextColor(Color.parseColor("#B8C4D8"));
        tvTimeRemaining.setTextSize(11.5f);
        tvTimeRemaining.setTypeface(Typeface.MONOSPACE);
        timeRow.addView(tvTimeRemaining);

        if (currentType == 0) timeRow.setVisibility(View.GONE);
        bottomHud.addView(timeRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(bottomHud, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Cartão flutuante elegante "Próximo episódio" (aparece nos últimos 25s quando o HUD está fechado)
        nextEpCard = new LinearLayout(this);
        nextEpCard.setOrientation(LinearLayout.VERTICAL);
        nextEpCard.setPadding(dp(18), dp(14), dp(18), dp(14));
        nextEpCard.setVisibility(View.GONE);
        GradientDrawable nbg = new GradientDrawable();
        nbg.setColor(Color.parseColor("#EB0B101B"));
        nbg.setCornerRadius(dp(16));
        nbg.setStroke(dp(1), Color.parseColor("#66D9A441"));
        nextEpCard.setBackground(nbg);

        TextView nEy = new TextView(this);
        nEy.setText("PRÓXIMO EPISÓDIO");
        nEy.setTextColor(Color.parseColor("#D9A441"));
        nEy.setTextSize(11f);
        nEy.setLetterSpacing(0.16f);
        nEy.setTypeface(Typeface.DEFAULT_BOLD);
        nextEpCard.addView(nEy);

        tvNextEpCardName = new TextView(this);
        tvNextEpCardName.setTextColor(Color.parseColor("#F4F6FA"));
        tvNextEpCardName.setTextSize(14f);
        tvNextEpCardName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvNextEpCardName.setMaxLines(1);
        tvNextEpCardName.setPadding(0, dp(3), 0, dp(10));
        nextEpCard.addView(tvNextEpCardName);

        btnNextEpCardGo = makeHudBtn("Assistir próximo ›", 2);
        btnNextEpCardGo.setOnClickListener(v -> {
            nextEpCard.setVisibility(View.GONE);
            playNextEpisode();
        });
        nextEpCard.addView(btnNextEpCardGo);

        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(dp(270), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        nlp.setMargins(0, 0, dp(36), dp(36));
        root.addView(nextEpCard, nlp);

        // Gaveta Broadcast 2 colunas (Categorias + Canais) + Mini Zapping OSD (Ao Vivo)
        if (currentType == 0) {
            channelDrawer = new LinearLayout(this);
            channelDrawer.setOrientation(LinearLayout.HORIZONTAL);
            GradientDrawable drawerBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xF2060912, 0xE60B1120});
            channelDrawer.setBackground(drawerBg);
            channelDrawer.setVisibility(View.GONE);

            // Coluna Esquerda: Categorias (Favoritos, Recentes + Grupos Ao Vivo)
            LinearLayout leftPane = new LinearLayout(this);
            leftPane.setOrientation(LinearLayout.VERTICAL);
            leftPane.setPadding(dp(14), dp(20), dp(10), dp(16));

            TextView tvCatEy = new TextView(this);
            tvCatEy.setText("CATEGORIAS");
            tvCatEy.setTextColor(0xFFD9A441);
            tvCatEy.setTextSize(11f);
            tvCatEy.setLetterSpacing(0.16f);
            tvCatEy.setTypeface(Typeface.DEFAULT_BOLD);
            tvCatEy.setPadding(dp(8), 0, dp(8), dp(10));
            leftPane.addView(tvCatEy);

            rvDrawerGroups = new RecyclerView(this);
            rvDrawerGroups.setLayoutManager(new LinearLayoutManager(this));
            rvDrawerGroups.setOverScrollMode(View.OVER_SCROLL_NEVER);
            drawerGroupAdapter = new DrawerGroupAdapter();
            rvDrawerGroups.setAdapter(drawerGroupAdapter);
            leftPane.addView(rvDrawerGroups, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            channelDrawer.addView(leftPane, new LinearLayout.LayoutParams(dp(196), ViewGroup.LayoutParams.MATCH_PARENT));

            View vSep = new View(this);
            vSep.setBackgroundColor(0x1EFFFFFF);
            channelDrawer.addView(vSep, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));

            // Coluna Direita: Canais da Categoria Selecionada
            LinearLayout rightPane = new LinearLayout(this);
            rightPane.setOrientation(LinearLayout.VERTICAL);
            rightPane.setPadding(dp(14), dp(20), dp(14), dp(16));

            LinearLayout rHdr = new LinearLayout(this);
            rHdr.setOrientation(LinearLayout.HORIZONTAL);
            rHdr.setGravity(Gravity.CENTER_VERTICAL);

            tvDrawerTitle = new TextView(this);
            tvDrawerTitle.setText(cleanGroupLabel(currentGroup));
            tvDrawerTitle.setTextColor(Color.WHITE);
            tvDrawerTitle.setTextSize(15.5f);
            tvDrawerTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvDrawerTitle.setSingleLine(true);
            tvDrawerTitle.setEllipsize(TextUtils.TruncateAt.END);
            rHdr.addView(tvDrawerTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            tvDrawerCount = new TextView(this);
            tvDrawerCount.setText("");
            tvDrawerCount.setTextColor(0xFFF6D98E);
            tvDrawerCount.setTextSize(11f);
            tvDrawerCount.setTypeface(Typeface.DEFAULT_BOLD);
            rHdr.addView(tvDrawerCount);
            rightPane.addView(rHdr);

            TextView tvHint = new TextView(this);
            tvHint.setText("◀ Categorias  ·  OK Assistir  ·  ▶ Fechar");
            tvHint.setTextColor(0xFF7D879A);
            tvHint.setTextSize(11f);
            tvHint.setPadding(0, dp(2), 0, dp(10));
            rightPane.addView(tvHint);

            rvDrawer = new RecyclerView(this);
            rvDrawer.setLayoutManager(new LinearLayoutManager(this));
            rvDrawer.setOverScrollMode(View.OVER_SCROLL_NEVER);
            drawerAdapter = new DrawerAdapter();
            rvDrawer.setAdapter(drawerAdapter);
            rightPane.addView(rvDrawer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            channelDrawer.addView(rightPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

            View rEdge = new View(this);
            rEdge.setBackgroundColor(0x33D9A441);
            channelDrawer.addView(rEdge, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));

            root.addView(channelDrawer, new FrameLayout.LayoutParams(
                    dp(560), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START));

            // Mini Zapping OSD flutuante na base (nao rouba foco)
            zapOsd = new LinearLayout(this);
            zapOsd.setOrientation(LinearLayout.HORIZONTAL);
            zapOsd.setGravity(Gravity.CENTER_VERTICAL);
            zapOsd.setPadding(dp(16), dp(12), dp(18), dp(12));
            zapOsd.setFocusable(false);
            zapOsd.setVisibility(View.GONE);
            GradientDrawable zBg = new GradientDrawable();
            zBg.setColor(0xE80A101E);
            zBg.setCornerRadius(dp(16));
            zBg.setStroke(dp(1), 0x4CD9A441);
            zapOsd.setBackground(zBg);

            FrameLayout zLogoWrap = new FrameLayout(this);
            GradientDrawable zlBg = new GradientDrawable();
            zlBg.setColor(0xFF141D30);
            zlBg.setCornerRadius(dp(10));
            zlBg.setStroke(dp(1), 0x24FFFFFF);
            zLogoWrap.setBackground(zlBg);

            tvZapMono = new TextView(this);
            tvZapMono.setText("TV");
            tvZapMono.setTextColor(0xFFF6D98E);
            tvZapMono.setTextSize(11f);
            tvZapMono.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvZapMono.setGravity(Gravity.CENTER);
            zLogoWrap.addView(tvZapMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ivZapLogo = new ImageView(this);
            ivZapLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ivZapLogo.setPadding(dp(4), dp(4), dp(4), dp(4));
            zLogoWrap.addView(ivZapLogo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams zllp = new LinearLayout.LayoutParams(dp(48), dp(36));
            zllp.rightMargin = dp(14);
            zapOsd.addView(zLogoWrap, zllp);

            LinearLayout zInfo = new LinearLayout(this);
            zInfo.setOrientation(LinearLayout.VERTICAL);

            LinearLayout zTop = new LinearLayout(this);
            zTop.setOrientation(LinearLayout.HORIZONTAL);
            zTop.setGravity(Gravity.CENTER_VERTICAL);

            tvZapIndex = new TextView(this);
            tvZapIndex.setTextColor(0xFFD9A441);
            tvZapIndex.setTextSize(12f);
            tvZapIndex.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams zilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            zilp.rightMargin = dp(8);
            zTop.addView(tvZapIndex, zilp);

            tvZapTitle = new TextView(this);
            tvZapTitle.setTextColor(Color.WHITE);
            tvZapTitle.setTextSize(15.5f);
            tvZapTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvZapTitle.setSingleLine(true);
            tvZapTitle.setEllipsize(TextUtils.TruncateAt.END);
            zTop.addView(tvZapTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            tvZapQual = new TextView(this);
            tvZapQual.setTextSize(11f);
            tvZapQual.setTypeface(Typeface.DEFAULT_BOLD);
            tvZapQual.setPadding(dp(7), dp(2), dp(7), dp(2));
            GradientDrawable zqBg = new GradientDrawable();
            zqBg.setColor(0xFF162036);
            zqBg.setCornerRadius(dp(7));
            zqBg.setStroke(dp(1), 0x26FFFFFF);
            tvZapQual.setBackground(zqBg);
            LinearLayout.LayoutParams zqlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            zqlp.leftMargin = dp(8);
            zTop.addView(tvZapQual, zqlp);

            TextView tvZapLive = new TextView(this);
            tvZapLive.setText("● AO VIVO");
            tvZapLive.setTextColor(0xFF34D399);
            tvZapLive.setTextSize(11f);
            tvZapLive.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams zlvlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            zlvlp.leftMargin = dp(10);
            zTop.addView(tvZapLive, zlvlp);
            zInfo.addView(zTop);

            tvZapEpg = new TextView(this);
            tvZapEpg.setTextColor(0xFFB8C4D8);
            tvZapEpg.setTextSize(11.5f);
            tvZapEpg.setSingleLine(true);
            tvZapEpg.setEllipsize(TextUtils.TruncateAt.END);
            tvZapEpg.setPadding(0, dp(3), 0, 0);
            zInfo.addView(tvZapEpg);

            zapOsd.addView(zInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout.LayoutParams zlp = new FrameLayout.LayoutParams(dp(580), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            zlp.bottomMargin = dp(26);
            root.addView(zapOsd, zlp);
        }

        setContentView(root);
        initPlayer();
        playUrl(currentTitle, currentUrl, currentLogo, currentGroup);

        if (currentType == 0) {
            AppExecutors.io(() -> {
                CatalogDb db = CatalogDb.get(this);
                liveChannels = db.getChannelsInGroup(currentGroup, 500);
                for (int i = 0; i < liveChannels.size(); i++) {
                    if (currentUrl != null && currentUrl.equals(liveChannels.get(i).url)) {
                        liveIndex = i;
                        break;
                    }
                }
                List<String> rawGroups = db.getGroups(0);
                boolean hideAdult = AdultContentFilter.isEnabled(this) || ProfileManager.isKidsMode(this);
                List<String> builtGroups = new ArrayList<>();
                builtGroups.add(DRAWER_GRP_FAV);
                builtGroups.add(DRAWER_GRP_REC);
                if (rawGroups != null) {
                    for (String g : rawGroups) {
                        if (g == null || g.trim().isEmpty()) continue;
                        if (hideAdult && AdultContentFilter.isAdultGroup(g)) continue;
                        builtGroups.add(g);
                    }
                }
                int initGrpIdx = 0;
                if (currentGroup != null && !currentGroup.isEmpty()) {
                    for (int i = 0; i < builtGroups.size(); i++) {
                        if (currentGroup.equals(builtGroups.get(i))) { initGrpIdx = i; break; }
                    }
                }
                final int finalGrpIdx = initGrpIdx;
                final List<CatalogDb.Item> initCh = new ArrayList<>(liveChannels);
                runOnUiThread(() -> {
                    drawerGroups.clear();
                    drawerGroups.addAll(builtGroups);
                    selectedDrawerGroupIdx = finalGrpIdx;
                    selectedDrawerGroup = (finalGrpIdx < drawerGroups.size()) ? drawerGroups.get(finalGrpIdx) : (currentGroup != null ? currentGroup : "");
                    drawerChannels = initCh;
                    if (tvDrawerTitle != null) tvDrawerTitle.setText(drawerGroupDisplayName(selectedDrawerGroup));
                    if (tvDrawerCount != null) tvDrawerCount.setText(drawerChannels.size() + " canais");
                    if (drawerGroupAdapter != null) drawerGroupAdapter.notifyDataSetChanged();
                    if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
                    updateHudButtons();
                    if (zapOsd != null && zapOsd.getVisibility() == View.VISIBLE && tvZapIndex != null && liveIndex >= 0) {
                        tvZapIndex.setText(String.format(Locale.ROOT, "#%02d", liveIndex + 1));
                    }
                });
            });
        } else if (currentType == 2) {
            AppExecutors.io(() -> {
                String sKey = (seriesName != null) ? seriesName.trim() : "";
                if (sKey.isEmpty() && currentTitle != null) {
                    sKey = currentTitle
                            .replaceAll("(?i)^T\\d+\\s*[·\\-]?\\s*E\\d+\\s*[—\\-:]?\\s*", "")
                            .replaceAll("(?i)\\s*[\\-—]?\\s*S\\d+\\s*E\\d+.*$", "")
                            .replaceAll("(?i)\\s*[\\-—]?\\s*T\\d+\\s*E\\d+.*$", "")
                            .trim();
                }
                if (!sKey.isEmpty()) {
                    seriesEpisodes = CatalogDb.get(this).getEpisodes(sKey);
                    epIndex = -1;
                    for (int i = 0; i < seriesEpisodes.size(); i++) {
                        if (currentUrl != null && currentUrl.equals(seriesEpisodes.get(i).url)) {
                            epIndex = i;
                            break;
                        }
                    }
                }
                runOnUiThread(this::updateHudButtons);
            });
        }
    }

    private void addWithMargin(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        lp.leftMargin = dp(8);
        row.addView(v, lp);
    }

    private ImageButton makeMinimalIconBtn(int resId, int sizeDp, int padDp, boolean primary) {
        final ImageButton b = new ImageButton(this);
        b.setImageResource(resId);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setFocusable(true);
        b.setClickable(true);
        b.setStateListAnimator(null);
        if (Build.VERSION.SDK_INT >= 26) b.setDefaultFocusHighlightEnabled(false);
        int sz = dp(sizeDp);
        int p = dp(padDp);
        b.setPadding(p, p, p, p);
        b.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        b.setBackgroundColor(Color.TRANSPARENT);
        final int idleColor = primary ? Color.parseColor("#FFFFFF") : Color.parseColor("#D8E0EE");
        final int focusColor = Color.parseColor("#E8BC66");
        b.setColorFilter(idleColor, PorterDuff.Mode.SRC_IN);

        // Foco minimalista limpo: sem listra embaixo e sem bolha — apenas cor dourada + escala suave
        b.setOnFocusChangeListener((v, has) -> {
            int baseColor = (b == btnSleep && sleepMode > 0) ? Color.parseColor("#D9A441") : idleColor;
            b.setColorFilter(has ? focusColor : baseColor, PorterDuff.Mode.SRC_IN);
            b.setBackground(null);
            v.animate().cancel();
            v.animate().scaleX(has ? 1.16f : 1f).scaleY(has ? 1.16f : 1f).setDuration(110).start();
            if (has) {
                showActionLabelFor(b);
            } else {
                handler.post(() -> {
                    View cf = getCurrentFocus();
                    if (cf != btnPlayPause && cf != btnRestart && cf != btnNextEp && cf != btnAspect) {
                        hideActionLabel();
                    }
                });
            }
        });
        return b;
    }


    private TextView makeHudBtn(String text, int tier) {
        // tier: 2 = Primário Dourado, 1 = Secundário Vidro Obsidian, 0 = Utilitário Discreto
        final TextView b = new TextView(this);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setFocusable(true);
        b.setClickable(true);
        b.setStateListAnimator(null);
        b.setTypeface(Typeface.create("sans-serif-medium", tier == 2 ? Typeface.BOLD : Typeface.NORMAL));
        b.setTextSize(tier == 0 ? 12f : 13f);
        b.setTextColor(tier == 2 ? Color.parseColor("#120E08") : (tier == 1 ? Color.parseColor("#F1F5FA") : Color.parseColor("#B8C4D8")));
        int h = dp(tier == 0 ? 38 : 42);
        int padH = dp(tier == 2 ? 20 : (tier == 1 ? 16 : 14));
        b.setPadding(padH, 0, padH, 0);
        b.setMinHeight(h);
        b.setMinimumHeight(h);
        b.setMinWidth(0);
        b.setMinimumWidth(0);

        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(21));
        if (tier == 2) {
            bg.setColor(Color.parseColor("#D9A441"));
            bg.setStroke(0, Color.TRANSPARENT);
        } else if (tier == 1) {
            bg.setColor(Color.parseColor("#D9141C2E"));
            bg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        } else {
            bg.setColor(Color.parseColor("#A60B101C"));
            bg.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
        }
        b.setBackground(bg);

        b.setOnFocusChangeListener((v, has) -> {
            if (tier == 2) {
                bg.setColor(Color.parseColor(has ? "#F3C767" : "#D9A441"));
                bg.setStroke(has ? dp(2) : 0, Color.WHITE);
            } else if (tier == 1) {
                bg.setColor(Color.parseColor(has ? "#F21E2A45" : "#D9141C2E"));
                bg.setStroke(dp(has ? 2 : 1), Color.parseColor(has ? "#E8BE68" : "#33FFFFFF"));
            } else {
                bg.setColor(Color.parseColor(has ? "#E6182236" : "#A60B101C"));
                bg.setStroke(dp(has ? 2 : 1), Color.parseColor(has ? "#D9A441" : "#22FFFFFF"));
                b.setTextColor(Color.parseColor(has ? "#F8FAFC" : "#B8C4D8"));
            }
            v.animate().cancel();
            v.animate().scaleX(has ? 1.045f : 1f).scaleY(has ? 1.045f : 1f).setDuration(120).start();
        });
        return b;
    }

    private boolean isPausedState() {
        if (player == null || currentType == 0) return false;
        int state = player.getPlaybackState();
        return !player.getPlayWhenReady()
                && state != Player.STATE_BUFFERING
                && state != Player.STATE_ENDED;
    }

    private void showHud() {
        if (!playbackStarted) return;
        hideZapOsdImmediate();
        boolean drawerOpen = channelDrawer != null && channelDrawer.getVisibility() == View.VISIBLE;
        if (drawerOpen) return;
        boolean wasHidden = !hudVisible || bottomHud.getVisibility() != View.VISIBLE;
        hudVisible = true;
        exitPauseSpotlight();
        bottomHud.animate().cancel();
        if (wasHidden) {
            bottomHud.setAlpha(0f);
            bottomHud.setTranslationY(dp(14));
            bottomHud.setVisibility(View.VISIBLE);
            bottomHud.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .start();
        } else {
            bottomHud.setVisibility(View.VISIBLE);
            bottomHud.animate().alpha(1f).translationY(0f).setDuration(160).start();
        }
        if (nextEpCard != null) nextEpCard.setVisibility(View.GONE);
        // Em Filmes/Séries o banner elegante inferior substitui o título simples do topo
        tvTitle.setVisibility(currentType == 0 ? View.VISIBLE : View.GONE);
        updatePlayPauseLabel();
        updateHudButtons();
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(dpadSeekCommit);
        handler.post(progressTick);
        resetHudTimer();
        if (currentType != 0 && seekBar != null) {
            seekBar.requestFocus();
            applySeekBarFocusVisual(true);
        } else if (btnPlayPause != null) {
            btnPlayPause.requestFocus();
        }
    }

    private void hideHud() {
        if (scrubMode) cancelScrub(false);
        if (isPausedState()) {
            // Enquanto pausado, a interface nunca some — entra no Modo Foco no Banner (estilo Netflix)
            enterPauseSpotlight();
            return;
        }
        hudVisible = false;
        exitPauseSpotlight();
        bottomHud.animate().cancel();
        if (bottomHud.getVisibility() == View.VISIBLE) {
            bottomHud.animate()
                    .alpha(0f)
                    .translationY(dp(10))
                    .setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .withEndAction(() -> {
                        if (!hudVisible && bottomHud != null) {
                            bottomHud.setVisibility(View.GONE);
                            bottomHud.setTranslationY(0f);
                        }
                    })
                    .start();
        } else {
            bottomHud.setVisibility(View.GONE);
        }
        tvTitle.setVisibility(View.GONE);
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(pauseSpotlightTask);
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(dpadSeekCommit);
    }

    private void resetHudTimer() {
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(pauseSpotlightTask);
        if (scrubMode) return;
        if (pauseSpotlightActive) exitPauseSpotlight();
        if (isPausedState()) {
            // Pausado: após 5,5 segundos sem mexer, escurece levemente o fundo e foca só no banner
            handler.postDelayed(pauseSpotlightTask, 5500);
        } else {
            handler.postDelayed(hideHudTask, 4500);
        }
    }

    private void enterPauseSpotlight() {
        if (scrubMode || !hasTransparentBanner || !isPausedState() || isFinishing() || isDestroyed()) return;
        pauseSpotlightActive = true;
        hudVisible = true;
        bottomHud.setVisibility(View.VISIBLE);
        tvTitle.setVisibility(View.GONE);
        if (ivPausedLogo != null) ivPausedLogo.setVisibility(View.VISIBLE);
        // Remove foco da barra antes de ocultar para eliminar qualquer aura branca residual do Fire OS
        if (seekBar != null) {
            if (seekBar.hasFocus()) seekBar.clearFocus();
            seekBar.setScaleY(1f);
        }
        hideActionLabel();
        if (btnPlayPause != null && btnPlayPause.hasFocus()) btnPlayPause.clearFocus();
        if (pauseScrim != null) {
            pauseScrim.animate().cancel();
            pauseScrim.setVisibility(View.VISIBLE);
            pauseScrim.animate().alpha(1f).setDuration(460).start();
        }
        if (seekRow != null) {
            seekRow.animate().cancel();
            seekRow.animate().alpha(0f).setDuration(320).withEndAction(() -> {
                if (pauseSpotlightActive && seekRow != null) seekRow.setVisibility(View.INVISIBLE);
            }).start();
        }
        if (timeRow != null) {
            timeRow.animate().cancel();
            timeRow.animate().alpha(0f).setDuration(320).withEndAction(() -> {
                if (pauseSpotlightActive && timeRow != null) timeRow.setVisibility(View.INVISIBLE);
            }).start();
        }
        if (btnRow != null) {
            btnRow.animate().cancel();
            btnRow.animate().alpha(0f).setDuration(320).withEndAction(() -> {
                if (pauseSpotlightActive && btnRow != null) btnRow.setVisibility(View.INVISIBLE);
            }).start();
        }
        if (bannerArea != null) {
            bannerArea.animate().cancel();
            bannerArea.setPivotX(0f);
            bannerArea.setPivotY(0f);
            bannerArea.animate().translationY(-dp(36)).scaleX(1.04f).scaleY(1.04f).setDuration(420).start();
        }
    }

    private void exitPauseSpotlight() {
        boolean wasActive = pauseSpotlightActive;
        pauseSpotlightActive = false;
        handler.removeCallbacks(pauseSpotlightTask);
        if (ivPausedLogo != null) {
            ivPausedLogo.setVisibility(isPausedState() ? View.VISIBLE : View.GONE);
        }
        if (pauseScrim != null && (wasActive || pauseScrim.getVisibility() == View.VISIBLE)) {
            pauseScrim.animate().cancel();
            pauseScrim.animate().alpha(0f).setDuration(240).withEndAction(() -> {
                if (!pauseSpotlightActive && pauseScrim != null) pauseScrim.setVisibility(View.GONE);
            }).start();
        }
        if (seekRow != null) {
            seekRow.animate().cancel();
            seekRow.setVisibility(currentType == 0 ? View.GONE : View.VISIBLE);
            seekRow.animate().alpha(1f).setDuration(220).start();
        }
        if (timeRow != null) {
            timeRow.animate().cancel();
            timeRow.setVisibility(currentType == 0 ? View.GONE : View.VISIBLE);
            timeRow.animate().alpha(1f).setDuration(220).start();
        }
        if (btnRow != null) {
            btnRow.animate().cancel();
            btnRow.setVisibility(View.VISIBLE);
            btnRow.animate().alpha(1f).setDuration(220).start();
        }
        if (bannerArea != null) {
            bannerArea.animate().cancel();
            bannerArea.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(240).start();
        }
    }

    private void updatePlayPauseLabel() {
        if (btnPlayPause != null && player != null) {
            btnPlayPause.setImageResource(player.getPlayWhenReady() ? R.drawable.ic_tv_pause : R.drawable.ic_tv_play);
        }
        if (btnPlayPause != null && btnPlayPause.hasFocus()) {
            showActionLabelFor(btnPlayPause);
        }
    }

    private void applySeekBarFocusVisual(boolean onBar) {
        if (currentType == 0 || seekBar == null) return;
        // Na barra: mais encorpada + marcador visível + horários visíveis.
        // Fora da barra (nos botões acima): mais fina + sem marcador + horários somem suavemente.
        seekBar.animate().cancel();
        seekBar.animate()
                .scaleY(onBar ? 1.42f : 0.72f)
                .alpha(onBar ? 1f : 0.68f)
                .setDuration(200)
                .start();
        if (seekThumbDrawable != null) {
            if (thumbAlphaAnim != null) thumbAlphaAnim.cancel();
            int targetA = onBar ? 255 : 0;
            thumbAlphaAnim = ValueAnimator.ofInt(currentThumbAlpha, targetA);
            thumbAlphaAnim.setDuration(190);
            thumbAlphaAnim.addUpdateListener(anim -> {
                currentThumbAlpha = (Integer) anim.getAnimatedValue();
                if (seekThumbDrawable != null) seekThumbDrawable.setAlpha(currentThumbAlpha);
                if (seekBar != null) seekBar.invalidate();
            });
            thumbAlphaAnim.start();
        }
        if (timeRow != null && !pauseSpotlightActive) {
            timeRow.animate().cancel();
            timeRow.animate().alpha(onBar ? 1f : 0f).setDuration(190).start();
        }
        if (tvTime != null) tvTime.setTextColor(Color.parseColor(onBar ? "#E8BC66" : "#E6ECF8"));
        if (tvTimeRemaining != null) tvTimeRemaining.setTextColor(Color.parseColor(onBar ? "#E8BC66" : "#B8C4D8"));
    }

    private void pulseSeekBarState(boolean paused) {
        if (currentType == 0 || seekBar == null) return;
        final float targetScale = (seekBar.hasFocus() || paused) ? 1.45f : 1f;
        seekBar.animate().cancel();
        seekBar.setAlpha(paused ? 0.62f : 0.80f);
        seekBar.animate()
                .alpha(1f)
                .scaleY(paused ? 1.68f : 1.24f)
                .setDuration(140)
                .withEndAction(() -> {
                    if (seekBar != null) {
                        seekBar.animate().scaleY(targetScale).setDuration(190).start();
                    }
                })
                .start();
        int timeColor = Color.parseColor((paused || seekBar.hasFocus()) ? "#E8BC66" : "#E6ECF8");
        int remColor = Color.parseColor((paused || seekBar.hasFocus()) ? "#E8BC66" : "#B8C4D8");
        if (tvTime != null) tvTime.setTextColor(timeColor);
        if (tvTimeRemaining != null) tvTimeRemaining.setTextColor(remColor);
    }

    private String getAspectLabel() {
        if (resizeModeIndex == 1) return "Tela: Preencher";
        if (resizeModeIndex == 2) return "Tela: Zoom";
        return "Tela: Ajustar";
    }

    private void showActionLabelFor(final View target) {
        if (tvActionLabel == null || target == null) return;
        String label = "";
        if (target == btnPlayPause) {
            boolean playing = (player != null && player.isPlaying());
            label = playing ? "Pausar" : "Continuar";
        } else if (target == btnRestart) {
            label = "Do início";
        } else if (target == btnNextEp) {
            label = "Próximo episódio";
        } else if (target == btnAspect) {
            label = getAspectLabel();
        }
        if (label.isEmpty()) {
            hideActionLabel();
            return;
        }
        tvActionLabel.setText(label);
        tvActionLabel.setVisibility(View.VISIBLE);
        tvActionLabel.animate().alpha(1f).setDuration(110).start();
        tvActionLabel.post(() -> {
            if (tvActionLabel == null || btnRow == null) return;
            float btnCenter = target.getLeft() + (target.getWidth() / 2f);
            float lblW = tvActionLabel.getWidth();
            float maxW = Math.max(1f, btnRow.getWidth() - lblW);
            float tx = Math.max(0f, Math.min(maxW, btnCenter - (lblW / 2f)));
            tvActionLabel.setTranslationX(tx);
        });
    }

    private void updateFocusedActionLabel() {
        View cf = getCurrentFocus();
        if (cf == btnPlayPause || cf == btnRestart || cf == btnNextEp || cf == btnAspect) {
            showActionLabelFor(cf);
        }
    }

    private void hideActionLabel() {
        if (tvActionLabel != null) {
            tvActionLabel.setVisibility(View.INVISIBLE);
            tvActionLabel.setAlpha(0f);
        }
    }

    private void updateHudButtons() {
        if (btnPrevCh != null) {
            boolean hasPrev = prevLiveUrl != null && !prevLiveUrl.isEmpty() && !prevLiveUrl.equals(currentUrl);
            btnPrevCh.setVisibility(hasPrev ? View.VISIBLE : View.GONE);
        }
        boolean hasNext = seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size();
        if (btnNextEp != null) {
            btnNextEp.setVisibility(hasNext ? View.VISIBLE : View.GONE);
        }
    }

    private void seekRelative(long deltaMs) {
        if (player == null || currentType == 0) return;
        long target = Math.max(0, player.getCurrentPosition() + deltaMs);
        long dur = player.getDuration();
        if (dur > 0 && target > dur) target = dur;
        player.seekTo(target);
    }

    private void stepScrub(int dir, int repeatCount) {
        if (!playbackStarted || player == null || currentType == 0) return;
        long dur = Math.max(0L, player.getDuration());
        if (dur <= 0L) return;

        if (!scrubMode) {
            scrubMode = true;
            userSeeking = true;
            scrubOriginMs = Math.max(0L, player.getCurrentPosition());
            scrubTargetMs = scrubOriginMs;
            wasPlayingBeforeScrub = player.isPlaying();
            if (wasPlayingBeforeScrub) {
                player.pause();
            }
            if (!hudVisible) {
                hudVisible = true;
                bottomHud.animate().cancel();
                bottomHud.setAlpha(0f);
                bottomHud.setTranslationY(dp(14));
                bottomHud.setVisibility(View.VISIBLE);
                bottomHud.animate().alpha(1f).translationY(0f).setDuration(200)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                if (nextEpCard != null) nextEpCard.setVisibility(View.GONE);
                tvTitle.setVisibility(View.GONE);
                updateHudButtons();
                handler.removeCallbacks(progressTick);
                handler.post(progressTick);
            }
            exitPauseSpotlight();
            updatePlayPauseLabel();
            handler.removeCallbacks(hideHudTask);
            handler.removeCallbacks(pauseSpotlightTask);
            handler.removeCallbacks(dpadSeekCommit);
            if (ivPausedLogo != null) ivPausedLogo.setVisibility(View.GONE);
            if (scrubTrackHost != null) {
                scrubTrackHost.setVisibility(View.VISIBLE);
                scrubTrackHost.animate().alpha(1f).setDuration(140).start();
            }
            hideActionLabel();
            if (bannerArea != null) bannerArea.animate().alpha(0.36f).setDuration(160).start();
            if (btnRow != null) btnRow.animate().alpha(0.30f).setDuration(160).start();
            if (seekBar != null) seekBar.requestFocus();
        }

        long now = SystemClock.uptimeMillis();
        if (repeatCount == 0 || dir != scrubDir || (now - scrubLastKeyMs) > 420L) {
            scrubDir = dir;
            scrubHoldStartMs = now;
        }
        scrubLastKeyMs = now;

        long heldMs = Math.max(0L, now - scrubHoldStartMs);
        long stepMs;
        String tierLabel;
        if (heldMs < 1000L) {
            stepMs = 10_000L;
            tierLabel = dir > 0 ? "›" : "‹";
        } else if (heldMs < 2200L) {
            stepMs = 30_000L;
            tierLabel = dir > 0 ? "»" : "«";
        } else if (heldMs < 3600L) {
            stepMs = 60_000L;
            tierLabel = dir > 0 ? "»»" : "««";
        } else {
            stepMs = 120_000L;
            tierLabel = dir > 0 ? "»»»" : "«««";
        }

        scrubTargetMs = Math.max(0L, Math.min(dur, scrubTargetMs + dir * stepMs));

        seekBar.setMax((int) Math.min(Integer.MAX_VALUE, dur / 1000L));
        seekBar.setProgress((int) Math.min(Integer.MAX_VALUE, scrubTargetMs / 1000L));
        tvTime.setText(fmtTime(scrubTargetMs));
        if (tvTimeRemaining != null) {
            tvTimeRemaining.setText("-" + fmtTime(Math.max(0L, dur - scrubTargetMs)));
        }
        if (tvScrubTime != null) {
            tvScrubTime.setText(fmtTime(scrubTargetMs));
        }
        if (tvScrubDelta != null) {
            tvScrubDelta.setText(tierLabel);
        }
        updateScrubCapsulePosition();
    }

    private void updateScrubCapsulePosition() {
        if (scrubTrackHost == null || scrubCapsule == null || seekBar == null || player == null) return;
        long dur = Math.max(1L, player.getDuration());
        float ratio = Math.max(0f, Math.min(1f, (float) scrubTargetMs / (float) dur));
        int hostW = scrubTrackHost.getWidth();
        int capW = scrubCapsule.getWidth();
        int sbW = seekBar.getWidth();
        if (hostW <= 0 || capW <= 0 || sbW <= 0) {
            scrubCapsule.post(this::updateScrubCapsulePosition);
            return;
        }
        float trackLeft = seekBar.getLeft() + seekBar.getPaddingLeft();
        float trackW = Math.max(1f, sbW - seekBar.getPaddingLeft() - seekBar.getPaddingRight());
        float thumbCenterX = trackLeft + ratio * trackW;
        float capX = Math.max(0f, Math.min(hostW - capW, thumbCenterX - (capW / 2f)));
        scrubCapsule.setTranslationX(capX);
        if (scrubStem != null) {
            float stemX = Math.max(dp(10), Math.min(hostW - dp(12), thumbCenterX - dp(1)));
            scrubStem.setTranslationX(stemX);
        }
        if (scrubDot != null) {
            float dotX = Math.max(dp(8), Math.min(hostW - dp(14), thumbCenterX - dp(2)));
            scrubDot.setTranslationX(dotX);
        }
    }

    private void exitScrubVisuals() {
        if (scrubTrackHost != null) {
            scrubTrackHost.animate().alpha(0f).setDuration(130).withEndAction(() -> {
                if (!scrubMode && scrubTrackHost != null) scrubTrackHost.setVisibility(View.GONE);
            }).start();
        }
        boolean sbFocused = (seekBar != null && seekBar.hasFocus());
        if (seekBar != null) {
            applySeekBarFocusVisual(sbFocused);
        }
        if (bannerArea != null) bannerArea.animate().alpha(1f).setDuration(160).start();
        if (btnRow != null) btnRow.animate().alpha(1f).setDuration(160).start();
    }

    private void commitScrub() {
        if (!scrubMode) return;
        long target = scrubTargetMs;
        scrubMode = false;
        scrubDir = 0;
        exitScrubVisuals();
        if (player != null) {
            pendingResumeMs = 0L;
            player.seekTo(target);
            player.play();
            updatePlayPauseLabel();
            if (currentType != 0 && currentUrl != null && target >= 5000L) {
                final String uSave = currentUrl;
                final long dSave = Math.max(0L, player.getDuration());
                final android.content.Context appCtx = getApplicationContext();
                AppExecutors.io(() -> CatalogDb.get(appCtx).saveProgress(uSave, target, dSave));
            }
        }
        handler.postDelayed(() -> userSeeking = false, 450);
        if (currentType != 0 && seekBar != null) {
            seekBar.requestFocus();
            pulseSeekBarState(false);
        } else if (btnPlayPause != null) {
            btnPlayPause.requestFocus();
        }
        resetHudTimer();
    }

    private void cancelScrub(boolean focusControls) {
        if (!scrubMode) return;
        long orig = scrubOriginMs;
        boolean resume = wasPlayingBeforeScrub;
        scrubMode = false;
        scrubDir = 0;
        userSeeking = false;
        exitScrubVisuals();
        if (player != null) {
            long dur = Math.max(0L, player.getDuration());
            if (dur > 0L) {
                seekBar.setProgress((int) Math.min(Integer.MAX_VALUE, orig / 1000L));
                tvTime.setText(fmtTime(orig));
                if (tvTimeRemaining != null) tvTimeRemaining.setText("-" + fmtTime(Math.max(0L, dur - orig)));
            }
            if (resume) player.play();
            updatePlayPauseLabel();
        }
        if (focusControls) {
            if (currentType != 0 && btnRestart != null) btnRestart.requestFocus();
            else if (btnPlayPause != null) btnPlayPause.requestFocus();
        } else if (currentType != 0 && seekBar != null) {
            seekBar.requestFocus();
        }
        resetHudTimer();
    }

    private static String fmtTime(long ms) {
        long totalSec = Math.max(0, ms / 1000L);
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                     : String.format(Locale.US, "%02d:%02d", m, s);
    }

    private static String cleanGroupLabel(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "Canais";
        String cleaned = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        return cleaned.isEmpty() ? raw.trim() : cleaned;
    }

    private static String drawerGroupDisplayName(String grpKey) {
        if (DRAWER_GRP_FAV.equals(grpKey)) return "★  Favoritos";
        if (DRAWER_GRP_REC.equals(grpKey)) return "⏱  Recentes";
        return cleanGroupLabel(grpKey);
    }

    private static String extractLiveQuality(String rawName) {
        if (rawName == null) return "";
        String up = rawName.toUpperCase(Locale.ROOT);
        if (up.contains("4K") || up.contains("UHD")) return "4K";
        if (up.contains("FHD") || up.contains("1080P") || up.contains("FULL HD")) return "FHD";
        if (up.contains("H265") || up.contains("HEVC")) return "H265";
        if (RE_LIVE_HD.matcher(up).find() || up.contains("720P")) return "HD";
        if (RE_LIVE_SD.matcher(up).find()) return "SD";
        return "";
    }

    private static String cleanLiveChannelName(String rawName) {
        if (rawName == null) return "";
        String cleaned = RE_LIVE_CLEAN_TAG.matcher(rawName).replaceAll(" ");
        cleaned = RE_LIVE_SPACES.matcher(cleaned).replaceAll(" ").trim();
        while (cleaned.endsWith("-") || cleaned.endsWith("|") || cleaned.endsWith(":")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        return cleaned.isEmpty() ? rawName.trim() : cleaned;
    }

    private void hideZapOsdImmediate() {
        handler.removeCallbacks(hideZapOsdTask);
        if (zapOsd != null) {
            zapOsd.animate().cancel();
            zapOsd.setVisibility(View.GONE);
        }
    }

    private void showZapOsd(final String title, final String logo, final String grp) {
        if (currentType != 0 || zapOsd == null || hudVisible) return;
        if (channelDrawer != null && channelDrawer.getVisibility() == View.VISIBLE) return;
        handler.removeCallbacks(hideZapOsdTask);
        zapOsd.animate().cancel();
        if (tvZapIndex != null) {
            tvZapIndex.setText(liveIndex >= 0 ? String.format(Locale.ROOT, "#%02d", liveIndex + 1) : "AO VIVO");
        }
        if (tvZapTitle != null) tvZapTitle.setText(cleanLiveChannelName(title));
        String qual = extractLiveQuality(title);
        if (tvZapQual != null) {
            if (qual.isEmpty()) {
                tvZapQual.setVisibility(View.GONE);
            } else {
                tvZapQual.setVisibility(View.VISIBLE);
                tvZapQual.setText(qual);
                int qc = "4K".equals(qual) ? 0xFFF6D98E
                        : ("FHD".equals(qual) || "H265".equals(qual)) ? 0xFF38BDF8
                        : ("HD".equals(qual) ? 0xFF34D399 : 0xFF94A3B8);
                tvZapQual.setTextColor(qc);
            }
        }
        if (ivZapLogo != null && tvZapMono != null) {
            if (logo != null && logo.startsWith("http")) {
                tvZapMono.setVisibility(View.GONE);
                ivZapLogo.setVisibility(View.VISIBLE);
                ImageLoader.get(this).load(logo, ivZapLogo);
            } else {
                ivZapLogo.setVisibility(View.GONE);
                tvZapMono.setVisibility(View.VISIBLE);
            }
        }
        String nowProg = TvEpgHelper.getNow(title);
        String hint = (prevLiveUrl != null && !prevLiveUrl.isEmpty())
                ? "▲▼ Trocar · ◀ Guia · ▶ Anterior"
                : "▲▼ Trocar · ◀ Guia de Canais";
        if (tvZapEpg != null) {
            if (nowProg != null && !nowProg.isEmpty()) {
                tvZapEpg.setText("Agora: " + nowProg + "   ·   " + hint);
                tvZapEpg.setTextColor(0xFFE5CFA0);
            } else {
                tvZapEpg.setText(cleanGroupLabel(grp) + "   ·   " + hint);
                tvZapEpg.setTextColor(0xFFB8C4D8);
            }
        }
        zapOsd.setAlpha(0f);
        zapOsd.setVisibility(View.VISIBLE);
        zapOsd.animate().alpha(1f).setDuration(150).start();
        handler.postDelayed(hideZapOsdTask, 3600L);
    }

    private void loadDrawerGroup(final int grpIdx, final boolean immediate) {
        if (grpIdx < 0 || grpIdx >= drawerGroups.size()) return;
        selectedDrawerGroupIdx = grpIdx;
        final String grpKey = drawerGroups.get(grpIdx);
        selectedDrawerGroup = grpKey;
        if (tvDrawerTitle != null) tvDrawerTitle.setText(drawerGroupDisplayName(grpKey));
        if (drawerGroupAdapter != null) drawerGroupAdapter.notifyDataSetChanged();

        if (pendingDrawerGroupLoad != null) handler.removeCallbacks(pendingDrawerGroupLoad);
        final int epoch = ++drawerLoadEpoch;
        pendingDrawerGroupLoad = () -> AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<CatalogDb.Item> items;
            if (DRAWER_GRP_FAV.equals(grpKey)) {
                items = db.getFavoritesByType(0);
            } else if (DRAWER_GRP_REC.equals(grpKey)) {
                items = db.getLiveRecent(40);
            } else {
                items = db.getChannelsInGroup(grpKey, 500);
            }
            final List<CatalogDb.Item> res = (items != null) ? items : new ArrayList<>();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || epoch != drawerLoadEpoch) return;
                drawerChannels = res;
                if (tvDrawerCount != null) {
                    tvDrawerCount.setText(res.size() == 1 ? "1 canal" : (res.size() + " canais"));
                }
                if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
                if (rvDrawer != null) rvDrawer.scrollToPosition(0);
            });
        });
        if (immediate) {
            pendingDrawerGroupLoad.run();
        } else {
            handler.postDelayed(pendingDrawerGroupLoad, 110L);
        }
    }

    private void openChannelDrawer() {
        if (channelDrawer == null || (drawerGroups.isEmpty() && (liveChannels == null || liveChannels.isEmpty()))) {
            Toast.makeText(this, "Lista de canais carregando...", Toast.LENGTH_SHORT).show();
            return;
        }
        hideHud();
        hideZapOsdImmediate();
        channelDrawer.setVisibility(View.VISIBLE);
        if (drawerGroupAdapter != null) drawerGroupAdapter.notifyDataSetChanged();
        if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
        int activePos = 0;
        if (drawerChannels != null && currentUrl != null) {
            for (int i = 0; i < drawerChannels.size(); i++) {
                if (currentUrl.equals(drawerChannels.get(i).url)) { activePos = i; break; }
            }
        }
        final int target = activePos;
        if (rvDrawerGroups != null) rvDrawerGroups.scrollToPosition(Math.max(0, selectedDrawerGroupIdx));
        if (drawerChannels != null && !drawerChannels.isEmpty()) {
            rvDrawer.scrollToPosition(target);
            rvDrawer.post(() -> {
                RecyclerView.ViewHolder vh = rvDrawer.findViewHolderForAdapterPosition(target);
                if (vh != null) vh.itemView.requestFocus();
                else if (rvDrawer.getChildAt(0) != null) rvDrawer.getChildAt(0).requestFocus();
            });
        } else if (rvDrawerGroups != null) {
            rvDrawerGroups.post(() -> {
                if (rvDrawerGroups.getChildAt(0) != null) rvDrawerGroups.getChildAt(0).requestFocus();
            });
        }
    }

    private void closeChannelDrawer() {
        if (pendingDrawerGroupLoad != null) handler.removeCallbacks(pendingDrawerGroupLoad);
        if (channelDrawer != null && channelDrawer.getVisibility() == View.VISIBLE) {
            channelDrawer.setVisibility(View.GONE);
            playerView.requestFocus();
        }
    }

    private void switchLiveTo(String title, String url, String logo, String grp, int newIdx) {
        if (url == null || url.equals(currentUrl)) return;
        if (currentUrl != null && !currentUrl.isEmpty()) {
            prevLiveUrl = currentUrl;
            prevLiveTitle = currentTitle;
            prevLiveLogo = currentLogo;
            prevLiveGroup = currentGroup;
        }
        if (newIdx >= 0) liveIndex = newIdx;
        else if (liveChannels != null) {
            for (int i = 0; i < liveChannels.size(); i++) {
                if (url.equals(liveChannels.get(i).url)) { liveIndex = i; break; }
            }
        }
        playUrl(title, url, logo, grp != null ? grp : currentGroup);
        updateHudButtons();
    }

    private void switchToPreviousChannel() {
        if (prevLiveUrl == null || prevLiveUrl.isEmpty() || prevLiveUrl.equals(currentUrl)) return;
        String t = prevLiveTitle, u = prevLiveUrl, l = prevLiveLogo, g = prevLiveGroup;
        switchLiveTo(t, u, l, g, -1);
    }

    private void cycleAspectRatio() {
        resizeModeIndex = (resizeModeIndex + 1) % 3;
        ApiClient.prefs(this).edit().putInt("pref_aspect", resizeModeIndex).apply();
        if (resizeModeIndex == 0) {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            Toast.makeText(this, "Tela: Ajustar", Toast.LENGTH_SHORT).show();
        } else if (resizeModeIndex == 1) {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL);
            Toast.makeText(this, "Tela: Preencher", Toast.LENGTH_SHORT).show();
        } else {
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
            Toast.makeText(this, "Tela: Zoom", Toast.LENGTH_SHORT).show();
        }
    }

    private void playNextEpisode() {
        if (seriesEpisodes == null || epIndex < 0 || epIndex + 1 >= seriesEpisodes.size()) return;
        savePos();
        epIndex++;
        CatalogDb.Item next = seriesEpisodes.get(epIndex);
        String prefix = (next.season > 0 && next.episode > 0)
                ? String.format("T%02d · E%02d  —  ", next.season, next.episode) : "";
        Toast.makeText(this, "Próximo: " + formatCleanPlayerTitle(prefix + next.name), Toast.LENGTH_SHORT).show();
        playUrl(prefix + next.name, next.url, next.logo, next.grp);
        updateHudButtons();
        hideActionLabel();
        if (hudVisible && seekBar != null) seekBar.requestFocus();
    }

    private void initPlayer() {
        int bufProf = ApiClient.prefs(this).getInt("pref_buffer", 0);
        boolean isLive = (currentType == 0);
        int minB, maxB, playB, rebufB, bufBytes;
        if (isLive) {
            minB = bufProf == 2 ? 20000 : (bufProf == 1 ? 15000 : 12000);
            maxB = bufProf == 2 ? 40000 : (bufProf == 1 ? 30000 : 25000);
            playB = bufProf == 2 ? 2500 : 2000;
            rebufB = bufProf == 2 ? 4500 : 3500;
            bufBytes = (AppExecutors.isLowMemoryDevice() ? 14 : (bufProf == 2 ? 24 : 16)) * 1024 * 1024;
        } else {
            // Filmes e Séries: inicia rápido (2s) e pré-carrega 25s-50s com teto seguro de 32-40 MB (zero OOM na Fire TV!)
            minB = bufProf == 2 ? 35000 : (bufProf == 1 ? 30000 : 25000);
            maxB = bufProf == 2 ? 70000 : (bufProf == 1 ? 60000 : 50000);
            playB = 2000;
            rebufB = 3500;
            bufBytes = (AppExecutors.isLowMemoryDevice() ? (bufProf == 2 ? 24 : 20) : (bufProf == 2 ? 40 : 32)) * 1024 * 1024;
        }
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(minB, maxB, playB, rebufB)
                .setTargetBufferBytes(bufBytes)
                .setBackBuffer(isLive ? 0 : 8000, false)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(15000)
                .setUserAgent("Mozilla/5.0 (Linux; Android TV) SurubimTV/2.5");

        androidx.media3.exoplayer.DefaultRenderersFactory renderersFactory =
                new androidx.media3.exoplayer.DefaultRenderersFactory(this).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderersFactory)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpFactory))
                .setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(), true)
                .build();

        playerView.setPlayer(player);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    pbBuffering.setVisibility(View.VISIBLE);
                    handler.removeCallbacks(pauseSpotlightTask);
                    if (pauseSpotlightActive) exitPauseSpotlight();
                } else if (state == Player.STATE_READY) {
                    pbBuffering.setVisibility(View.GONE);
                    retryCount = 0;
                    playbackStarted = true;
                    if (currentType != 0 && pendingResumeMs >= 5000L && player != null) {
                        long curPos = Math.max(0L, player.getCurrentPosition());
                        long dur = Math.max(0L, player.getDuration());
                        long target = (dur > 30000L) ? Math.min(pendingResumeMs, dur - 15000L) : pendingResumeMs;
                        if (target >= 5000L && curPos < target - 3000L) {
                            player.seekTo(target);
                        }
                        pendingResumeMs = 0L;
                    }
                    updatePlayPauseLabel();
                    handler.removeCallbacks(hideTitleTask);
                    handler.postDelayed(hideTitleTask, 3500);
                } else if (state == Player.STATE_ENDED) {
                    pbBuffering.setVisibility(View.GONE);
                    if (currentType != 0 && currentUrl != null) {
                        final String uEnd = currentUrl;
                        final android.content.Context appCtx = getApplicationContext();
                        AppExecutors.io(() -> {
                            CatalogDb.get(appCtx).clearProgress(uEnd);
                            CloudSyncHelper.pushAsync(appCtx);
                        });
                    }
                    if (sleepMode == 4) {
                        sleepFinishTask.run();
                        return;
                    }
                    boolean autoNext = ApiClient.prefs(PlayerActivity.this).getBoolean("pref_auto_next", true);
                    if (autoNext && currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex + 1 < seriesEpisodes.size()) {
                        playNextEpisode();
                    }
                }
            }
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying) { retryCount = 0; playbackStarted = true; }
                updatePlayPauseLabel();
                if (currentType != 0 && !scrubMode) {
                    if (!isPlaying && player != null && !player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_READY) {
                        savePos();
                        if (!hudVisible) showHud(); else resetHudTimer();
                    } else if (isPlaying) {
                        exitPauseSpotlight();
                        if (hudVisible) resetHudTimer();
                    }
                }
                if (player != null) {
                    CloudSyncHelper.reportTvStatusAsync(PlayerActivity.this, true, !player.getPlayWhenReady(),
                            currentTitle, Math.max(0L, player.getCurrentPosition()), Math.max(0L, player.getDuration()), currentType, true);
                }
            }
            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                int maxRetries = (currentType == 0) ? 4 : 2;
                if (retryCount < maxRetries) {
                    retryCount++;
                    long delayMs = (currentType == 0) ? (retryCount * 2000L) : 1800L;
                    pbBuffering.setVisibility(View.VISIBLE);
                    if (currentType != 0) {
                        Toast.makeText(PlayerActivity.this, "Reconectando (" + retryCount + "/" + maxRetries + ")...", Toast.LENGTH_SHORT).show();
                    }
                    handler.postDelayed(() -> {
                        if (player != null && !isFinishing() && !isDestroyed()) {
                            if (currentType == 0 && currentUrl != null && !currentUrl.isEmpty()) {
                                player.stop();
                                player.setMediaItem(MediaItem.fromUri(ProfileManager.rewriteUrl(PlayerActivity.this, currentUrl)));
                            }
                            player.prepare();
                            player.play();
                        }
                    }, delayMs);
                } else {
                    pbBuffering.setVisibility(View.GONE);
                    Toast.makeText(PlayerActivity.this, "Não foi possível reproduzir este canal/vídeo.", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private String formatCleanPlayerTitle(String rawTitle) {
        String raw = rawTitle != null ? rawTitle.trim() : "";
        if (currentType != 2) return raw;

        int s = 0, e = 0;
        if (seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size()) {
            CatalogDb.Item cur = seriesEpisodes.get(epIndex);
            if (cur != null) { s = cur.season; e = cur.episode; }
        }
        if (s <= 0 || e <= 0) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?i)(?:T|S)(\\d{1,2})\\s*[·.\\-xX]?\\s*E(\\d{1,3})")
                    .matcher(raw);
            if (m.find()) {
                try {
                    s = Integer.parseInt(m.group(1));
                    e = Integer.parseInt(m.group(2));
                } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            }
        }

        String sName = (seriesName != null && !seriesName.trim().isEmpty()) ? seriesName.trim() : raw;
        sName = sName
                .replaceAll("(?i)^\\s*(?:T|S)\\d{1,2}\\s*[·.\\-xX]?\\s*E\\d{1,3}\\s*[—\\-·|:/]*\\s*", "")
                .replaceAll("(?i)\\s*[—\\-·|:/]*\\s*(?:T|S)\\d{1,2}\\s*[·.\\-xX]?\\s*E\\d{1,3}\\b.*$", "")
                .replaceAll("\\s{2,}", " ")
                .trim();
        if (sName.isEmpty()) sName = "Série";

        if (s > 0 && e > 0) {
            return String.format(Locale.US, "T%02d · E%02d — %s", s, e, sName);
        }
        return sName;
    }

    private void playUrl(String title, String url, String logo, String grp) {
        if (player == null || url == null) return;
        currentTitle = title;
        currentUrl = url;
        currentLogo = logo;
        if (grp != null && !grp.isEmpty()) currentGroup = grp;
        retryCount = 0;
        playbackStarted = false;
        if (hudVisible) hideHud();
        if (scrubMode) {
            scrubMode = false;
            scrubDir = 0;
            userSeeking = false;
            exitScrubVisuals();
        }
        tvTitle.setText(formatCleanPlayerTitle(title));
        if (currentType == 0) {
            tvTitle.setVisibility(View.GONE);
            handler.removeCallbacks(hideTitleTask);
            showZapOsd(title, logo, currentGroup);
        } else {
            tvTitle.setVisibility(View.GONE);
            handler.removeCallbacks(hideTitleTask);
        }
        updateBannerMetadataAndLogo(title);
        pbBuffering.setVisibility(View.VISIBLE);

        if (currentType == 0) {
            final String u = url, t = title, l = logo, g = currentGroup;
            ApiClient.prefs(this).edit()
                    .putString("last_live_url", u)
                    .putString("last_live_title", t != null ? t : "")
                    .putString("last_live_logo", l != null ? l : "")
                    .putString("last_live_group", g != null ? g : "")
                    .apply();
            AppExecutors.io(() -> CatalogDb.get(this).recordLiveRecent(u, t, l, g));
        }

        pendingResumeMs = 0L;
        long startPosMs = 0L;
        if (currentType != 0) {
            long forcedStart = getIntent().getLongExtra("start_ms", 0L);
            if (forcedStart > 0L) {
                startPosMs = forcedStart;
                getIntent().removeExtra("start_ms");
            } else {
                long savedPos = CatalogDb.get(this).getProgress(url);
                if (savedPos >= 5000L) startPosMs = savedPos;
            }
            pendingResumeMs = startPosMs;
        }
        MediaItem mediaItem = MediaItem.fromUri(ProfileManager.rewriteUrl(PlayerActivity.this, url));
        if (startPosMs >= 5000L) {
            player.setMediaItem(mediaItem, startPosMs);
        } else {
            player.setMediaItem(mediaItem);
        }
        player.prepare();
        player.play();
        if (currentType != 0) {
            handler.removeCallbacks(autoSaveTask);
        handler.removeCallbacks(hideZapOsdTask);
            handler.postDelayed(autoSaveTask, 10000);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        // Enquanto o vídeo ainda não começou a rodar, nenhuma tecla abre o layout (somente Voltar funciona!)
        if (!playbackStarted) {
            if (code == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            return true;
        }
        // Teclas dedicadas de midia do controle funcionam SEMPRE (com HUD aberto ou fechado!)
        boolean isMediaToggle = (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || code == KeyEvent.KEYCODE_MEDIA_PLAY
                || code == KeyEvent.KEYCODE_MEDIA_PAUSE);
        if (isMediaToggle) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                if (scrubMode && currentType != 0) {
                    commitScrub();
                    return true;
                }
                if (player != null) {
                    if (code == KeyEvent.KEYCODE_MEDIA_PLAY) player.play();
                    else if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) player.pause();
                    else {
                        if (player.isPlaying()) player.pause(); else player.play();
                    }
                    updatePlayPauseLabel();
                    if (currentType != 0) pulseSeekBarState(!player.isPlaying());
                }
                if (hudVisible) resetHudTimer(); else showHud();
            }
            return true;
        }
        // Soltar seta durante o scrubbing zera a aceleração para o próximo toque voltar a 10s
        if (event.getAction() == KeyEvent.ACTION_UP && scrubMode && currentType != 0) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_MEDIA_REWIND || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                scrubDir = 0;
                return true;
            }
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            boolean drawerOpen = channelDrawer != null && channelDrawer.getVisibility() == View.VISIBLE;
            if (drawerOpen) {
                View cf = getCurrentFocus();
                boolean inGroups = (rvDrawerGroups != null && cf != null && isDescendantOf(cf, rvDrawerGroups));
                boolean inChannels = (rvDrawer != null && cf != null && isDescendantOf(cf, rvDrawer));
                if (code == KeyEvent.KEYCODE_BACK) {
                    closeChannelDrawer();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (inChannels && rvDrawerGroups != null) {
                        int gPos = Math.max(0, selectedDrawerGroupIdx);
                        rvDrawerGroups.scrollToPosition(gPos);
                        rvDrawerGroups.post(() -> {
                            RecyclerView.ViewHolder vh = rvDrawerGroups.findViewHolderForAdapterPosition(gPos);
                            if (vh != null) vh.itemView.requestFocus();
                            else if (rvDrawerGroups.getChildAt(0) != null) rvDrawerGroups.getChildAt(0).requestFocus();
                        });
                        return true;
                    }
                    if (inGroups) {
                        closeChannelDrawer();
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (inGroups && rvDrawer != null && drawerChannels != null && !drawerChannels.isEmpty()) {
                        rvDrawer.post(() -> {
                            RecyclerView.ViewHolder vh = rvDrawer.findViewHolderForAdapterPosition(0);
                            if (vh != null) vh.itemView.requestFocus();
                            else if (rvDrawer.getChildAt(0) != null) rvDrawer.getChildAt(0).requestFocus();
                        });
                        return true;
                    }
                    closeChannelDrawer();
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
            // Modo scrubbing ativo (Filmes e Séries): setas aceleram, OK confirma, Voltar cancela, Baixo desce aos botões
            if (scrubMode && currentType != 0) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_MEDIA_REWIND) {
                    stepScrub(-1, event.getRepeatCount());
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                    stepScrub(1, event.getRepeatCount());
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                    if (event.getRepeatCount() == 0) commitScrub();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_BACK) {
                    if (event.getRepeatCount() == 0) cancelScrub(false);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_UP) {
                    if (event.getRepeatCount() == 0) cancelScrub(true);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    return true;
                }
            }
            if (code == KeyEvent.KEYCODE_MEDIA_REWIND && currentType != 0) {
                stepScrub(-1, event.getRepeatCount());
                return true;
            }
            if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD && currentType != 0) {
                stepScrub(1, event.getRepeatCount());
                return true;
            }
            if (hudVisible) {
                if (code == KeyEvent.KEYCODE_BACK) {
                    if (isPausedState()) {
                        // Enquanto pausado, Voltar sai direto do conteúdo (sem ficar preso no Modo Pausa)
                        finish();
                        return true;
                    }
                    hideHud();
                    return true;
                }
                if (pauseSpotlightActive && currentType != 0) {
                    if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                        stepScrub(-1, event.getRepeatCount());
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        stepScrub(1, event.getRepeatCount());
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                        if (event.getRepeatCount() == 0 && player != null) {
                            player.play();
                            exitPauseSpotlight();
                            if (seekBar != null) seekBar.requestFocus();
                            pulseSeekBarState(false);
                            resetHudTimer();
                        }
                        return true;
                    }
                    exitPauseSpotlight();
                    resetHudTimer();
                    if (code == KeyEvent.KEYCODE_DPAD_UP && btnRestart != null) {
                        btnRestart.requestFocus();
                    } else if (seekBar != null) {
                        seekBar.requestFocus();
                    }
                    return true;
                }
                if (currentType != 0 && seekBar != null && seekBar.hasFocus()) {
                    if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                        if (event.getRepeatCount() == 0 && player != null) {
                            if (player.isPlaying()) {
                                player.pause();
                                pulseSeekBarState(true);
                            } else {
                                player.play();
                                pulseSeekBarState(false);
                            }
                            resetHudTimer();
                        }
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                        stepScrub(-1, event.getRepeatCount());
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        stepScrub(1, event.getRepeatCount());
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_UP && btnRestart != null) {
                        btnRestart.requestFocus();
                        resetHudTimer();
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                        resetHudTimer();
                        return true;
                    }
                }
                if (currentType != 0 && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && event.getRepeatCount() == 0) {
                    View cf = getCurrentFocus();
                    if (cf != btnRestart && cf != btnNextEp && player != null) {
                        if (seekBar != null) seekBar.requestFocus();
                        if (player.isPlaying()) {
                            player.pause();
                            pulseSeekBarState(true);
                        } else {
                            player.play();
                            pulseSeekBarState(false);
                        }
                        resetHudTimer();
                        return true;
                    }
                }
                if (currentType != 0 && code == KeyEvent.KEYCODE_DPAD_DOWN && seekBar != null) {
                    seekBar.requestFocus();
                    hideActionLabel();
                    resetHudTimer();
                    return true;
                }
                resetHudTimer();
                return super.dispatchKeyEvent(event);
            }
            // HUD oculto — atalhos limpos de TV
            if (currentType == 0) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    openChannelDrawer();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (prevLiveUrl != null && !prevLiveUrl.isEmpty() && !prevLiveUrl.equals(currentUrl)) {
                        switchToPreviousChannel();
                    } else {
                        openChannelDrawer();
                    }
                    return true;
                }
                if (liveChannels != null && liveChannels.size() > 1) {
                    if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_DPAD_UP) {
                        int nextIdx = (liveIndex + 1) % liveChannels.size();
                        CatalogDb.Item next = liveChannels.get(nextIdx);
                        switchLiveTo(next.name, next.url, next.logo, next.grp, nextIdx);
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                        int prevIdx = (liveIndex - 1 + liveChannels.size()) % liveChannels.size();
                        CatalogDb.Item prev = liveChannels.get(prevIdx);
                        switchLiveTo(prev.name, prev.url, prev.logo, prev.grp, prevIdx);
                        return true;
                    }
                }
            } else {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    stepScrub(-1, event.getRepeatCount());
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    stepScrub(1, event.getRepeatCount());
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_UP) {
                    showHud();
                    return true;
                }
            }
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                if (player != null) {
                    if (player.isPlaying()) player.pause(); else player.play();
                }
                showHud();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                if (currentType != 0 && player != null && event.getRepeatCount() == 0) {
                    boolean willPause = player.isPlaying();
                    if (willPause) player.pause(); else player.play();
                    showHud();
                    pulseSeekBarState(willPause);
                    return true;
                }
                showHud();
                return true;
            }
            if (code == KeyEvent.KEYCODE_MENU) {
                showHud();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private static boolean isDescendantOf(View child, View parent) {
        if (child == null || parent == null) return false;
        android.view.ViewParent p = child.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }

    private class DrawerGroupAdapter extends RecyclerView.Adapter<DrawerGroupAdapter.GVH> {
        class GVH extends RecyclerView.ViewHolder {
            final LinearLayout row;
            final View bar;
            final TextView tv;
            final GradientDrawable bg;
            GVH(LinearLayout r, View b, TextView t, GradientDrawable g) {
                super(r); row = r; bar = b; tv = t; bg = g;
            }
        }
        @NonNull @Override
        public GVH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            LinearLayout row = new LinearLayout(p.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(9), dp(10), dp(9));
            row.setFocusable(true);
            row.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            row.setBackground(bg);

            View bar = new View(p.getContext());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(3), dp(18));
            blp.rightMargin = dp(8);
            row.addView(bar, blp);

            TextView tv = new TextView(p.getContext());
            tv.setTextSize(12.5f);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            row.setLayoutParams(lp);
            return new GVH(row, bar, tv, bg);
        }
        @Override
        public void onBindViewHolder(@NonNull GVH h, int pos) {
            final String grpKey = drawerGroups.get(pos);
            final boolean selected = (pos == selectedDrawerGroupIdx);
            final boolean isSpecial = DRAWER_GRP_FAV.equals(grpKey) || DRAWER_GRP_REC.equals(grpKey);
            h.tv.setText(drawerGroupDisplayName(grpKey));
            h.bar.setBackgroundColor(selected ? 0xFFF6D98E : Color.TRANSPARENT);
            h.tv.setTextColor(selected ? 0xFFF6D98E : (isSpecial ? 0xFFE2E8F0 : 0xFFB8C4D8));
            h.tv.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            h.bg.setColor(selected ? 0xFF141E34 : Color.TRANSPARENT);
            h.bg.setStroke(dp(1), selected ? 0x44D9A441 : Color.TRANSPARENT);

            h.row.setOnFocusChangeListener((v, has) -> {
                if (has) {
                    h.bg.setColor(0xFF1B2946);
                    h.bg.setStroke(dp(2), 0xFFF6D98E);
                    h.tv.setTextColor(Color.WHITE);
                    if (selectedDrawerGroupIdx != pos) {
                        loadDrawerGroup(pos, false);
                    }
                } else {
                    boolean isSel = (pos == selectedDrawerGroupIdx);
                    h.bg.setColor(isSel ? 0xFF141E34 : Color.TRANSPARENT);
                    h.bg.setStroke(dp(1), isSel ? 0x44D9A441 : Color.TRANSPARENT);
                    h.tv.setTextColor(isSel ? 0xFFF6D98E : (isSpecial ? 0xFFE2E8F0 : 0xFFB8C4D8));
                }
            });
            h.row.setOnClickListener(v -> {
                loadDrawerGroup(pos, true);
                if (rvDrawer != null) {
                    rvDrawer.post(() -> {
                        if (rvDrawer.getChildAt(0) != null) rvDrawer.getChildAt(0).requestFocus();
                    });
                }
            });
        }
        @Override
        public int getItemCount() { return drawerGroups.size(); }
    }

    private class DrawerAdapter extends RecyclerView.Adapter<DrawerAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final LinearLayout row;
            final ImageView ivLogo;
            final TextView tvMono, tvName, tvEpg, tvQual, tvActiveDot;
            final GradientDrawable bg;
            VH(LinearLayout r, ImageView logo, TextView mono, TextView name, TextView epg, TextView qual, TextView dot, GradientDrawable g) {
                super(r);
                row = r; ivLogo = logo; tvMono = mono; tvName = name; tvEpg = epg; tvQual = qual; tvActiveDot = dot; bg = g;
            }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            LinearLayout row = new LinearLayout(p.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.setFocusable(true);
            row.setClickable(true);
            if (Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(12));
            row.setBackground(bg);

            FrameLayout logoBox = new FrameLayout(p.getContext());
            GradientDrawable lb = new GradientDrawable();
            lb.setColor(0xFF131B2E);
            lb.setCornerRadius(dp(8));
            lb.setStroke(dp(1), 0x20FFFFFF);
            logoBox.setBackground(lb);

            TextView tvMono = new TextView(p.getContext());
            tvMono.setText("TV");
            tvMono.setTextColor(0xFFF6D98E);
            tvMono.setTextSize(11f);
            tvMono.setTypeface(Typeface.DEFAULT_BOLD);
            tvMono.setGravity(Gravity.CENTER);
            logoBox.addView(tvMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView ivLogo = new ImageView(p.getContext());
            ivLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ivLogo.setPadding(dp(3), dp(3), dp(3), dp(3));
            logoBox.addView(ivLogo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(dp(40), dp(30));
            lbp.rightMargin = dp(10);
            row.addView(logoBox, lbp);

            LinearLayout col = new LinearLayout(p.getContext());
            col.setOrientation(LinearLayout.VERTICAL);

            TextView tvName = new TextView(p.getContext());
            tvName.setTextSize(13f);
            tvName.setSingleLine(true);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(tvName);

            TextView tvEpg = new TextView(p.getContext());
            tvEpg.setTextSize(11f);
            tvEpg.setSingleLine(true);
            tvEpg.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(tvEpg);

            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvQual = new TextView(p.getContext());
            tvQual.setTextSize(11f);
            tvQual.setTypeface(Typeface.DEFAULT_BOLD);
            tvQual.setPadding(dp(6), dp(2), dp(6), dp(2));
            GradientDrawable qb = new GradientDrawable();
            qb.setColor(0xFF151E32);
            qb.setCornerRadius(dp(6));
            qb.setStroke(dp(1), 0x22FFFFFF);
            tvQual.setBackground(qb);
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qlp.leftMargin = dp(6);
            row.addView(tvQual, qlp);

            TextView tvDot = new TextView(p.getContext());
            tvDot.setText("●");
            tvDot.setTextColor(0xFF34D399);
            tvDot.setTextSize(11f);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = dp(6);
            row.addView(tvDot, dlp);

            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(5);
            row.setLayoutParams(lp);
            return new VH(row, ivLogo, tvMono, tvName, tvEpg, tvQual, tvDot, bg);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            final CatalogDb.Item it = drawerChannels.get(pos);
            final boolean active = (currentUrl != null && currentUrl.equals(it.url));
            h.tvName.setText(cleanLiveChannelName(it.name));
            h.tvName.setTextColor(active ? 0xFFF6D98E : 0xFFE6ECF6);
            h.tvName.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            h.tvActiveDot.setVisibility(active ? View.VISIBLE : View.GONE);

            String nowProg = TvEpgHelper.getNow(it.name);
            if (nowProg != null && !nowProg.isEmpty()) {
                h.tvEpg.setText("Agora: " + nowProg);
                h.tvEpg.setTextColor(0xFFD9B86C);
            } else {
                h.tvEpg.setText(cleanGroupLabel(it.grp));
                h.tvEpg.setTextColor(0xFF7D879C);
            }

            String qual = extractLiveQuality(it.name);
            if (qual.isEmpty()) {
                h.tvQual.setVisibility(View.GONE);
            } else {
                h.tvQual.setVisibility(View.VISIBLE);
                h.tvQual.setText(qual);
                int qc = "4K".equals(qual) ? 0xFFF6D98E
                        : ("FHD".equals(qual) || "H265".equals(qual)) ? 0xFF38BDF8
                        : ("HD".equals(qual) ? 0xFF34D399 : 0xFF94A3B8);
                h.tvQual.setTextColor(qc);
            }

            if (it.logo != null && it.logo.startsWith("http")) {
                h.tvMono.setVisibility(View.GONE);
                h.ivLogo.setVisibility(View.VISIBLE);
                ImageLoader.get(PlayerActivity.this).load(it.logo, h.ivLogo);
            } else {
                h.ivLogo.setVisibility(View.GONE);
                h.tvMono.setVisibility(View.VISIBLE);
            }

            h.bg.setColor(active ? 0xFF132234 : 0xFF0C1220);
            h.bg.setStroke(dp(1), active ? 0x5534D399 : 0x16FFFFFF);

            h.row.setOnFocusChangeListener((v, has) -> {
                if (has) {
                    h.bg.setColor(0xFF1B2946);
                    h.bg.setStroke(dp(2), 0xFFF6D98E);
                } else {
                    boolean isAct = (currentUrl != null && currentUrl.equals(it.url));
                    h.bg.setColor(isAct ? 0xFF132234 : 0xFF0C1220);
                    h.bg.setStroke(dp(1), isAct ? 0x5534D399 : 0x16FFFFFF);
                }
            });
            h.row.setOnClickListener(v -> {
                if (drawerChannels != null && !drawerChannels.isEmpty()) {
                    liveChannels = new ArrayList<>(drawerChannels);
                }
                closeChannelDrawer();
                switchLiveTo(it.name, it.url, it.logo, it.grp, pos);
            });
        }
        @Override
        public int getItemCount() { return drawerChannels != null ? drawerChannels.size() : 0; }
    }

    private void savePos() {
        if (player != null && currentType != 0 && currentUrl != null) {
            final long pos = Math.max(0L, player.getCurrentPosition());
            final long dur = Math.max(0L, player.getDuration());
            if (pos >= 5000L) {
                final String uSave = currentUrl;
                final android.content.Context appCtx = getApplicationContext();
                AppExecutors.io(() -> CatalogDb.get(appCtx).saveProgress(uSave, pos, dur));
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        CatalogDb.setPlaybackActive(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CatalogDb.setPlaybackActive(false);
        handler.removeCallbacks(autoSaveTask);
        savePos();
        if (currentType != 0) CloudSyncHelper.pushAsync(this);
        if (player != null) player.pause();
    }


    private void applyRemoteControl(String op, long posMs, long deltaMs) {
        if (player == null) return;
        if ("stop".equals(op)) {
            Toast.makeText(this, "Reprodução encerrada pelo celular", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if ("toggle_pause".equals(op)) {
            if (player.isPlaying()) player.pause(); else player.play();
            showHud();
        } else if ("seek".equals(op) && currentType != 0) {
            long dur = Math.max(0L, player.getDuration());
            long target = dur > 0 ? Math.min(dur, Math.max(0L, posMs)) : Math.max(0L, posMs);
            player.seekTo(target);
            Toast.makeText(this, "Indo para " + fmtTime(target), Toast.LENGTH_SHORT).show();
            showHud();
        } else if ("seek_rel".equals(op) && currentType != 0) {
            long dur = Math.max(0L, player.getDuration());
            long target = Math.max(0L, player.getCurrentPosition() + deltaMs);
            if (dur > 0) target = Math.min(dur, target);
            player.seekTo(target);
            showHud();
        }
        CloudSyncHelper.reportTvStatusAsync(this, true, !player.isPlaying(),
                currentTitle, Math.max(0L, player.getCurrentPosition()), Math.max(0L, player.getDuration()), currentType, true);
    }

    private void cycleSleepTimer() {
        handler.removeCallbacks(sleepFinishTask);
        int maxMode = (currentType == 2) ? 4 : 3;
        sleepMode = (sleepMode + 1) % (maxMode + 1);
        if (btnSleep != null) {
            int c = (btnSleep.hasFocus() || sleepMode > 0) ? Color.parseColor("#E8BC66") : Color.parseColor("#D8E0EE");
            btnSleep.setColorFilter(c, PorterDuff.Mode.SRC_IN);
        }
        if (sleepMode == 0) {
            Toast.makeText(this, "Timer desativado", Toast.LENGTH_SHORT).show();
        } else if (sleepMode == 1) {
            handler.postDelayed(sleepFinishTask, 30L * 60L * 1000L);
            Toast.makeText(this, "Timer: desligar em 30 minutos", Toast.LENGTH_SHORT).show();
        } else if (sleepMode == 2) {
            handler.postDelayed(sleepFinishTask, 60L * 60L * 1000L);
            Toast.makeText(this, "Timer: desligar em 60 minutos", Toast.LENGTH_SHORT).show();
        } else if (sleepMode == 3) {
            handler.postDelayed(sleepFinishTask, 90L * 60L * 1000L);
            Toast.makeText(this, "Timer: desligar em 90 minutos", Toast.LENGTH_SHORT).show();
        } else if (sleepMode == 4) {
            Toast.makeText(this, "Timer: desligar ao fim deste episódio", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        CatalogDb.setPlaybackActive(false);
        if (activeInstance == this) activeInstance = null;
        CloudSyncHelper.reportTvStatusAsync(this, false, true, "", 0L, 0L, currentType, true);
        handler.removeCallbacksAndMessages(null);
        savePos();
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }


    private void updateBannerMetadataAndLogo(String rawTitle) {
        if (tvBannerMeta == null || ivTitleLogo == null || bannerArea == null) return;
        final int gen = ++logoLoadGen;
        hasTransparentBanner = false;
        ivTitleLogo.setImageDrawable(null);
        ivTitleLogo.setVisibility(View.GONE);
        bannerArea.setVisibility(View.GONE);

        String baseTitle = rawTitle != null ? rawTitle.trim() : "";
        String metaText = "";
        if (currentType == 2) {
            int s = 0, e = 0;
            if (seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size()) {
                CatalogDb.Item cur = seriesEpisodes.get(epIndex);
                if (cur != null) { s = cur.season; e = cur.episode; }
            }
            if (s <= 0 || e <= 0) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("(?i)(?:T|S)(\\d{1,2})\\s*[·.\\-xX]?\\s*E(\\d{1,3})")
                        .matcher(baseTitle);
                if (m.find()) {
                    try { s = Integer.parseInt(m.group(1)); e = Integer.parseInt(m.group(2)); } catch (Exception ignored) {}
                }
            }
            String sName = (seriesName != null && !seriesName.trim().isEmpty()) ? seriesName.trim() : baseTitle;
            sName = sName
                    .replaceAll("(?i)^\\s*(?:T|S)\\d{1,2}\\s*[·.\\-xX]?\\s*E\\d{1,3}\\s*[—\\-·|:/]*\\s*", "")
                    .replaceAll("(?i)\\s*[—\\-·|:/]*\\s*(?:T|S)\\d{1,2}\\s*[·.\\-xX]?\\s*E\\d{1,3}\\b.*$", "")
                    .replaceAll("\\s{2,}", " ").trim();
            if (sName.isEmpty()) sName = "Série";
            baseTitle = sName;
            metaText = (s > 0 && e > 0)
                    ? String.format(Locale.US, "T%d: Episódio %d", s, e)
                    : "Série";
        } else if (currentType == 1) {
            String grpClean = currentGroup != null ? currentGroup.replaceAll("(?i)^filmes\\s*[|:\\-]?\\s*", "").trim() : "";
            metaText = grpClean.isEmpty() ? "Filme" : ("Filme  ·  " + grpClean);
        } else {
            metaText = (currentGroup != null && !currentGroup.isEmpty()) ? ("Ao Vivo  ·  " + currentGroup) : "Ao Vivo";
        }

        tvBannerFallback.setText(baseTitle);
        tvBannerMeta.setText(metaText);
        if (ivPausedLogo != null) ivPausedLogo.setVisibility(View.GONE);

        if (currentType == 1 || currentType == 2) {
            final String queryTitle = baseTitle;
            String grpHint = currentGroup != null ? currentGroup : "";
            android.graphics.Bitmap cachedBmp = TmdbClient.getCachedTitleLogo(currentType, queryTitle, grpHint);
            if (cachedBmp != null && !cachedBmp.isRecycled()) {
                hasTransparentBanner = true;
                ivTitleLogo.setImageBitmap(cachedBmp);
                ivTitleLogo.setVisibility(View.VISIBLE);
                bannerArea.setVisibility(View.VISIBLE);
                return;
            }
            TmdbClient.fetchTitleLogoAsync(this, currentType, queryTitle, grpHint, bmp -> {
                if (gen != logoLoadGen || isFinishing() || isDestroyed()) return;
                if (bmp != null && !bmp.isRecycled()) {
                    hasTransparentBanner = true;
                    ivTitleLogo.setImageBitmap(bmp);
                    ivTitleLogo.setVisibility(View.VISIBLE);
                    bannerArea.setVisibility(View.VISIBLE);
                }
            });
        }
    }

}
