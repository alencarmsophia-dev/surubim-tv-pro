package app.surubim.tv;

import android.content.Context;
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
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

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
    private Button btnNextEpCardGo;
    private ImageButton btnPlayPause, btnRestart, btnNextEp;
    private Button btnChannels, btnPrevCh;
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

    // Lista lateral rápida de canais (somente Ao Vivo)
    private LinearLayout channelDrawer;
    private TextView tvDrawerTitle;
    private RecyclerView rvDrawer;
    private DrawerAdapter drawerAdapter;

    private String currentUrl, currentTitle, currentGroup, currentLogo, seriesName;
    private String prevLiveUrl, prevLiveTitle, prevLiveLogo, prevLiveGroup;
    private int currentType;
    private int currentSeason = 0;
    private int currentEpisode = 0;
    private int resizeModeIndex = 0; // 0=Ajustar, 1=Preencher, 2=Zoom
    private List<CatalogDb.Item> liveChannels;
    private int liveIndex = -1;
    private List<CatalogDb.Item> seriesEpisodes;
    private int epIndex = -1;
    private int retryCount = 0;
    private Runnable retryTask;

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
        activeInstance = this;
        CatalogDb.setPlaybackActive(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        currentTitle = getIntent().getStringExtra("title");
        currentUrl = getIntent().getStringExtra("url");
        currentType = getIntent().getIntExtra("type", 1);
        currentGroup = getIntent().getStringExtra("group");
        currentLogo = getIntent().getStringExtra("logo");
        seriesName = getIntent().getStringExtra("series_name");
        currentSeason = getIntent().getIntExtra("season", 0);
        currentEpisode = getIntent().getIntExtra("episode", 0);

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
                        final Context appCtx = getApplicationContext();
                        final String uClear = currentUrl;
                        AppExecutors.io(() -> CatalogDb.get(appCtx).clearProgress(uClear));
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
            btnPlayPause = null;

            btnChannels = makeHudBtn("Canais", 1);
            btnChannels.setOnClickListener(v -> openChannelDrawer());
            btnRow.addView(btnChannels);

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
        nEy.setTextSize(10f);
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

        // Gaveta lateral translúcida de canais (Ao Vivo)
        if (currentType == 0) {
            channelDrawer = new LinearLayout(this);
            channelDrawer.setOrientation(LinearLayout.VERTICAL);
            channelDrawer.setBackgroundColor(Color.parseColor("#E60B0F17"));
            channelDrawer.setPadding(dp(18), dp(22), dp(14), dp(18));
            channelDrawer.setVisibility(View.GONE);

            tvDrawerTitle = new TextView(this);
            tvDrawerTitle.setText(cleanGroupLabel(currentGroup));
            tvDrawerTitle.setTextColor(Color.parseColor("#D9A441"));
            tvDrawerTitle.setTextSize(15);
            tvDrawerTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvDrawerTitle.setSingleLine(true);
            tvDrawerTitle.setEllipsize(TextUtils.TruncateAt.END);
            channelDrawer.addView(tvDrawerTitle);

            TextView tvHint = new TextView(this);
            tvHint.setText("OK seleciona  ·  Voltar fecha");
            tvHint.setTextColor(Color.parseColor("#7D879A"));
            tvHint.setTextSize(11);
            tvHint.setPadding(0, dp(2), 0, dp(12));
            channelDrawer.addView(tvHint);

            rvDrawer = new RecyclerView(this);
            rvDrawer.setLayoutManager(new LinearLayoutManager(this));
            rvDrawer.setItemAnimator(null);
            rvDrawer.setHasFixedSize(true);
            rvDrawer.setItemViewCacheSize(14);
            rvDrawer.setOverScrollMode(View.OVER_SCROLL_NEVER);
            rvDrawer.setVerticalScrollBarEnabled(false);
            drawerAdapter = new DrawerAdapter();
            rvDrawer.setAdapter(drawerAdapter);
            channelDrawer.addView(rvDrawer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            root.addView(channelDrawer, new FrameLayout.LayoutParams(
                    dp(310), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START));
        }

        setContentView(root);
        initPlayer();
        playUrl(currentTitle, currentUrl, currentLogo, currentGroup);

        if (currentType == 0) {
            final Context appCtx = getApplicationContext();
            final String grpSnap = currentGroup;
            final String urlSnap = currentUrl;
            AppExecutors.io(() -> {
                final List<CatalogDb.Item> loaded = CatalogDb.get(appCtx).getChannelsInGroup(grpSnap, 500);
                int foundIdx = -1;
                for (int i = 0; i < loaded.size(); i++) {
                    if (urlSnap != null && urlSnap.equals(loaded.get(i).url)) {
                        foundIdx = i;
                        break;
                    }
                }
                final int idxFinal = foundIdx;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    liveChannels = loaded;
                    if (idxFinal >= 0) liveIndex = idxFinal;
                    if (drawerAdapter != null) drawerAdapter.notifyDataSetChanged();
                    updateHudButtons();
                });
            });
        } else if (currentType == 2) {
            final Context appCtx = getApplicationContext();
            final String snSnap = seriesName;
            final String titleSnap = currentTitle;
            final String urlSnap = currentUrl;
            AppExecutors.io(() -> {
                String sKey = (snSnap != null) ? snSnap.trim() : "";
                if (sKey.isEmpty() && titleSnap != null) {
                    sKey = titleSnap
                            .replaceAll("(?i)^T\\d+\\s*[·\\-]?\\s*E\\d+\\s*[—\\-:]?\\s*", "")
                            .replaceAll("(?i)\\s*[\\-—]?\\s*S\\d+\\s*E\\d+.*$", "")
                            .replaceAll("(?i)\\s*[\\-—]?\\s*T\\d+\\s*E\\d+.*$", "")
                            .trim();
                }
                final List<CatalogDb.Item> loaded = !sKey.isEmpty() ? CatalogDb.get(appCtx).getEpisodes(sKey) : null;
                int foundIdx = -1;
                if (loaded != null) {
                    for (int i = 0; i < loaded.size(); i++) {
                        if (urlSnap != null && urlSnap.equals(loaded.get(i).url)) {
                            foundIdx = i;
                            break;
                        }
                    }
                }
                final int idxFinal = foundIdx;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (loaded != null) {
                        seriesEpisodes = loaded;
                        epIndex = idxFinal;
                    }
                    updateHudButtons();
                });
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


    private Button makeHudBtn(String text, int tier) {
        // tier: 2 = Primário Dourado, 1 = Secundário Vidro Obsidian, 0 = Utilitário Discreto
        final Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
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
            v.animate().scaleX(has ? 1.045f : 1f).scaleY(has ? 1.045f : 1f).setDuration(120).start();
        });
        return b;
    }

    private boolean isPausedState() {
        return player != null && !player.isPlaying() && currentType != 0;
    }

    private void showHud() {
        if (!playbackStarted) return;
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
        } else if (btnChannels != null) {
            btnChannels.requestFocus();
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
            btnPlayPause.setImageResource(player.isPlaying() ? R.drawable.ic_tv_pause : R.drawable.ic_tv_play);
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
                CatalogDb.Item curEpSc = (currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size())
                        ? seriesEpisodes.get(epIndex) : null;
                final Context appCtx = getApplicationContext();
                final String u = currentUrl, tit = currentTitle, lg = currentLogo, grp = currentGroup;
                final String sn = (seriesName != null && !seriesName.isEmpty()) ? seriesName : (curEpSc != null ? curEpSc.seriesName : "");
                final int tp = currentType, sNum = curEpSc != null ? curEpSc.season : currentSeason, eNum = curEpSc != null ? curEpSc.episode : currentEpisode;
                final long dur = Math.max(0L, player.getDuration());
                AppExecutors.io(() -> CatalogDb.get(appCtx).saveProgressMeta(u, target, dur, tp, tit, sn, sNum, eNum, lg, grp));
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
            else if (btnPlayPause != null) btnPlayPause.requestFocus(); else if (btnChannels != null) btnChannels.requestFocus();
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

    private void openChannelDrawer() {
        if (channelDrawer == null || liveChannels == null || liveChannels.isEmpty()) {
            Toast.makeText(this, "Lista de canais carregando...", Toast.LENGTH_SHORT).show();
            return;
        }
        hideHud();
        channelDrawer.setVisibility(View.VISIBLE);
        if (drawerAdapter != null) drawerAdapter.refreshActiveItem();
        final int target = Math.max(0, liveIndex);
        rvDrawer.scrollToPosition(target);
        rvDrawer.post(() -> {
            RecyclerView.ViewHolder vh = rvDrawer.findViewHolderForAdapterPosition(target);
            if (vh != null) vh.itemView.requestFocus();
            else if (rvDrawer.getChildAt(0) != null) rvDrawer.getChildAt(0).requestFocus();
        });
    }

    private void closeChannelDrawer() {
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
        currentSeason = next.season;
        currentEpisode = next.episode;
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
            // Ao Vivo anti-oscilação: colchão real de 3.2s-4.5s + teto seguro de RAM para TVs de 1 GB
            minB = bufProf == 2 ? 28000 : (bufProf == 1 ? 22000 : 18000);
            maxB = bufProf == 2 ? 50000 : (bufProf == 1 ? 42000 : 35000);
            playB = bufProf == 2 ? 4500 : (bufProf == 1 ? 3800 : 3200);
            rebufB = bufProf == 2 ? 6500 : (bufProf == 1 ? 5500 : 4800);
            bufBytes = (AppExecutors.isLowMemoryDevice() ? 16 : (bufProf == 2 ? 28 : 20)) * 1024 * 1024;
        } else {
            // Filmes e Séries: colchão anti-queda com teto seguro de 20-40 MB (zero OOM em TVs 1 GB!)
            minB = bufProf == 2 ? 40000 : (bufProf == 1 ? 32000 : 28000);
            maxB = bufProf == 2 ? 75000 : (bufProf == 1 ? 65000 : 55000);
            playB = bufProf == 2 ? 3000 : (bufProf == 1 ? 2500 : 2200);
            rebufB = bufProf == 2 ? 5000 : (bufProf == 1 ? 4200 : 3800);
            bufBytes = (AppExecutors.isLowMemoryDevice() ? (bufProf == 2 ? 24 : 20) : (bufProf == 2 ? 40 : 32)) * 1024 * 1024;
        }
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(minB, maxB, playB, rebufB)
                .setTargetBufferBytes(bufBytes)
                .setBackBuffer(isLive ? 0 : 12000, false)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setKeepPostFor302Redirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(18000)
                .setUserAgent("Mozilla/5.0 (Linux; Android TV) SurubimTV/2.5");

        androidx.media3.exoplayer.DefaultRenderersFactory renderersFactory =
                new androidx.media3.exoplayer.DefaultRenderersFactory(this).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderersFactory)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpFactory)
                        .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(8)))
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
                        final Context appCtx = getApplicationContext();
                        final long endDur = player != null ? Math.max(0L, player.getDuration()) : 0L;
                        final String uEnd = currentUrl, titEnd = currentTitle, lgEnd = currentLogo, grpEnd = currentGroup;
                        if (currentType == 2) {
                            CatalogDb.Item curEp = (seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size())
                                    ? seriesEpisodes.get(epIndex) : null;
                            final int sNum = curEp != null ? curEp.season : currentSeason;
                            final int eNum = curEp != null ? curEp.episode : currentEpisode;
                            final String sn = (seriesName != null && !seriesName.isEmpty()) ? seriesName : (curEp != null ? curEp.seriesName : "");
                            AppExecutors.io(() -> {
                                CatalogDb.get(appCtx).markEpisodeCompleted(uEnd, endDur, titEnd, sn, sNum, eNum, lgEnd, grpEnd);
                                CloudSyncHelper.pushAsync(appCtx);
                            });
                        } else {
                            AppExecutors.io(() -> {
                                CatalogDb.get(appCtx).clearProgress(uEnd);
                                CloudSyncHelper.pushAsync(appCtx);
                            });
                        }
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
                    if (!isPlaying && player != null && player.getPlaybackState() == Player.STATE_READY) {
                        savePos();
                        if (!hudVisible) showHud(); else resetHudTimer();
                    } else if (isPlaying) {
                        exitPauseSpotlight();
                        if (hudVisible) resetHudTimer();
                    }
                }
                if (player != null) {
                    CloudSyncHelper.reportTvStatusAsync(PlayerActivity.this, true, !isPlaying,
                            currentTitle, Math.max(0L, player.getCurrentPosition()), Math.max(0L, player.getDuration()), currentType, true);
                }
            }
            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                int maxRetries = (currentType == 0) ? 7 : 4;
                if (retryCount < maxRetries) {
                    retryCount++;
                    long delayMs = (currentType == 0) ? (retryCount * 2000L) : 1800L;
                    pbBuffering.setVisibility(View.VISIBLE);
                    if (currentType != 0) {
                        Toast.makeText(PlayerActivity.this, "Reconectando (" + retryCount + "/" + maxRetries + ")...", Toast.LENGTH_SHORT).show();
                    }
                    if (retryTask != null) handler.removeCallbacks(retryTask);
                    retryTask = () -> {
                        if (player != null && !isFinishing() && !isDestroyed()) {
                            if (currentType == 0 && currentUrl != null && !currentUrl.isEmpty()) {
                                player.stop();
                                player.setMediaItem(buildCinemaMediaItem(currentUrl));
                            }
                            player.prepare();
                            player.play();
                        }
                    };
                    handler.postDelayed(retryTask, delayMs);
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
        if (retryTask != null) { handler.removeCallbacks(retryTask); retryTask = null; }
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
            tvTitle.setVisibility(View.VISIBLE);
            handler.removeCallbacks(hideTitleTask);
            handler.postDelayed(hideTitleTask, 3500);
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
            final Context liveAppCtx = getApplicationContext();
            AppExecutors.io(() -> CatalogDb.get(liveAppCtx).recordLiveRecent(u, t, l, g));
        }

        pendingResumeMs = 0L;
        long forcedStart = (currentType != 0) ? getIntent().getLongExtra("start_ms", 0L) : 0L;
        if (forcedStart > 0L) getIntent().removeExtra("start_ms");
        if (currentType == 0 || forcedStart > 0L) {
            long startPosMs = (currentType != 0) ? forcedStart : 0L;
            pendingResumeMs = startPosMs;
            MediaItem mediaItem = buildCinemaMediaItem(url);
            if (startPosMs >= 5000L) player.setMediaItem(mediaItem, startPosMs);
            else player.setMediaItem(mediaItem);
            player.prepare();
            player.play();
            if (currentType != 0) {
                handler.removeCallbacks(autoSaveTask);
                handler.postDelayed(autoSaveTask, 10000);
            }
        } else {
            final Context appCtx = getApplicationContext();
            final int tpSnap = currentType;
            final String urlSnap = url;
            final String titleSnap = title;
            AppExecutors.io(() -> {
                long savedPos = 0L;
                try {
                    savedPos = (tpSnap == 1) ? CatalogDb.get(appCtx).getProgressByUrlOrTitle(urlSnap, titleSnap) : CatalogDb.get(appCtx).getProgress(urlSnap);
                } catch (Throwable ignored) {}
                final long startPosMs = savedPos >= 5000L ? savedPos : 0L;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || player == null) return;
                    if (urlSnap != null && !urlSnap.equals(currentUrl)) return;
                    pendingResumeMs = startPosMs;
                    MediaItem mediaItem = buildCinemaMediaItem(urlSnap);
                    if (startPosMs >= 5000L) player.setMediaItem(mediaItem, startPosMs);
                    else player.setMediaItem(mediaItem);
                    player.prepare();
                    player.play();
                    handler.removeCallbacks(autoSaveTask);
                    handler.postDelayed(autoSaveTask, 10000);
                });
            });
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        // Enquanto o vídeo ainda não começou a rodar, protege o layout mas permite zapping em canais ao vivo travados
        if (!playbackStarted) {
            if (code == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            if (currentType == 0 && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_CHANNEL_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT)) {
                // deixa seguir para o zapping/gaveta de canais ao vivo
            } else {
                return true;
            }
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
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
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
                if (currentType == 0) { showHud(); return true; }
                if (player != null) {
                    if (player.isPlaying()) player.pause(); else player.play();
                }
                showHud();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                if (nextEpCard != null && nextEpCard.getVisibility() == View.VISIBLE && btnNextEpCardGo != null && event.getRepeatCount() == 0) {
                    btnNextEpCardGo.performClick();
                    return true;
                }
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

    private class DrawerAdapter extends RecyclerView.Adapter<DrawerAdapter.VH> {
        private int lastHighlightedIdx = -1;
        void refreshActiveItem() {
            int cur = liveIndex;
            if (lastHighlightedIdx == cur) return;
            int prev = lastHighlightedIdx;
            lastHighlightedIdx = cur;
            if (prev >= 0 && prev < getItemCount()) notifyItemChanged(prev);
            if (cur >= 0 && cur < getItemCount()) notifyItemChanged(cur);
        }
        class VH extends RecyclerView.ViewHolder {
            final TextView tv;
            CatalogDb.Item boundItem;
            int boundPos = -1;
            VH(TextView t) { super(t); tv = t; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            TextView tv = new TextView(p.getContext());
            tv.setTextSize(13);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(12), dp(10), dp(12), dp(10));
            tv.setBackgroundResource(R.drawable.bg_nav);
            tv.setFocusable(true);
            if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            tv.setLayoutParams(lp);
            final VH vh = new VH(tv);
            tv.setOnClickListener(v -> {
                if (vh.boundItem != null) {
                    switchLiveTo(vh.boundItem.name, vh.boundItem.url, vh.boundItem.logo, vh.boundItem.grp, vh.boundPos);
                    closeChannelDrawer();
                }
            });
            return vh;
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = liveChannels.get(pos);
            h.boundItem = it;
            h.boundPos = pos;
            boolean active = (pos == liveIndex);
            h.tv.setText(it.name);
            h.tv.setSelected(active);
            h.tv.setTextColor(active ? Color.parseColor("#D9A441") : Color.parseColor("#E6EAF2"));
            h.tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        }
        @Override
        public int getItemCount() { return liveChannels != null ? liveChannels.size() : 0; }
    }

    private void savePos() {
        if (player != null && currentType != 0 && currentUrl != null) {
            long pos = Math.max(0L, player.getCurrentPosition());
            long dur = Math.max(0L, player.getDuration());
            if (pos >= 5000L) {
                CatalogDb.Item curEp = (currentType == 2 && seriesEpisodes != null && epIndex >= 0 && epIndex < seriesEpisodes.size())
                        ? seriesEpisodes.get(epIndex) : null;
                final Context appCtx = getApplicationContext();
                final int sNum = curEp != null ? curEp.season : currentSeason;
                final int eNum = curEp != null ? curEp.episode : currentEpisode;
                final String sn = (seriesName != null && !seriesName.isEmpty()) ? seriesName : (curEp != null ? curEp.seriesName : "");
                final String u = currentUrl, tit = currentTitle, lg = currentLogo, grp = currentGroup;
                final int tp = currentType;
                AppExecutors.io(() -> CatalogDb.get(appCtx).saveProgressMeta(u, pos, dur, tp, tit, sn, sNum, eNum, lg, grp));
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        CatalogDb.setPlaybackActive(true);
        if (hudVisible || (currentType == 2 && player != null)) {
            handler.removeCallbacks(progressTick);
            handler.postDelayed(progressTick, 1000);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        CatalogDb.setPlaybackActive(false);
        handler.removeCallbacks(autoSaveTask);
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(pauseSpotlightTask);
        handler.removeCallbacks(dpadSeekCommit);
        if (retryTask != null) { handler.removeCallbacks(retryTask); retryTask = null; }
        scrubMode = false;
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
        if (thumbAlphaAnim != null) {
            try { thumbAlphaAnim.cancel(); } catch (Throwable ignored) {}
            thumbAlphaAnim = null;
        }
        savePos();
        if (playerView != null) {
            try { playerView.setPlayer(null); } catch (Throwable ignored) {}
        }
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


    private MediaItem buildCinemaMediaItem(String rawUrl) {
        String resolved = ProfileManager.rewriteUrl(PlayerActivity.this, rawUrl);
        MediaItem.Builder mb = new MediaItem.Builder().setUri(resolved);
        if (currentType == 0) {
            mb.setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(6000L)
                    .setMinOffsetMs(3500L)
                    .setMaxOffsetMs(15000L)
                    .setMinPlaybackSpeed(0.97f)
                    .setMaxPlaybackSpeed(1.03f)
                    .build());
        }
        return mb.build();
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
