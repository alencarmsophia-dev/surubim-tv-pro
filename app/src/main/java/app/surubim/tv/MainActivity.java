package app.surubim.tv;

import android.util.LruCache;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import android.os.Build;
import java.util.Set;
import java.util.Locale;
import java.util.HashSet;
import java.text.Normalizer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 60;
    private static final int CATEGORY_TAB_CAP = 60;
    private static final String SPECIAL_FAV = "__FAV__";
    private static final String SPECIAL_CONT = "__CONT__";
    private static final String SPECIAL_RECENT = "__RECENT__";
    private static final Pattern LEAD_DOTS = Pattern.compile("^[\\s•·∙●○▪▫◆◇★☆.\\-|►▸»]+");
    private static final Pattern ADULT_RE = Pattern.compile("(?i)\\b(adult|adulto|adultos|xxx|porn|18\\+|\\+18|erotic|erotico|hot|sexy|playboy|brazzers|xvideos)\\b");
    private static final Pattern RE_LIVE_CLEAN_TAG = Pattern.compile("(?i)(\\[[^\\]]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^\\]]*\\]|\\([^)]*(4k|uhd|fhd|hd|sd|h265|hevc|1080p|720p)[^)]*\\)|\\b(4k|uhd|fhd|full\\s*hd|hd|sd|h265|hevc|1080p|720p)\\b)");
    private static final Pattern RE_LIVE_SPACES = Pattern.compile("\\s+");
    private static final Pattern RE_LIVE_HD = Pattern.compile("\\bHD\\b");
    private static final Pattern RE_LIVE_SD = Pattern.compile("\\bSD\\b");

    private int categoryType = 0; // 0=Ao Vivo, 1=Filmes, 2=Séries
    private String currentGroup = "Todos";
    private String activeSearchQuery = "";
    private int currentOffset = 0;
    private boolean hasMore = false;
    private boolean loadingPage = false;
    private boolean suppressWatcher = false;

    private final List<String> groups = new ArrayList<>();
    private final List<CatalogDb.Item> items = new ArrayList<>();
    private final Set<String> seenGridKeys = new HashSet<>();
    private final AtomicInteger loadGen = new AtomicInteger(0);
    private final ExecutorService dbExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SurubimLiveDB");
        t.setPriority(Thread.NORM_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    // Cache instantaneo em RAM para Canais ao Vivo (evita fila do AppExecutors.io e delay de 15s)
    private static final long LIVE_CACHE_TTL_MS = 5L * 60L * 1000L;
    private static final ExecutorService LIVE_WARM_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(() -> {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            r.run();
        }, "SurubimLiveWarm");
        t.setDaemon(true);
        return t;
    });
    private static volatile LiveSnapshot sLiveCache = null;
    private static volatile boolean sLiveWarmRunning = false;

    private static final class LiveSnapshot {
        final List<String> groups;
        final List<CatalogDb.Item> firstPage;
        final int rawCount;
        final boolean hasMore;
        final int catalogVersion;
        final boolean hideAdult;
        final boolean kidsMode;
        final long createdAtMs;
        LiveSnapshot(List<String> g, List<CatalogDb.Item> fp, int rc, boolean hm, int ver, boolean ha, boolean km) {
            this.groups = g;
            this.firstPage = fp;
            this.rawCount = rc;
            this.hasMore = hm;
            this.catalogVersion = ver;
            this.hideAdult = ha;
            this.kidsMode = km;
            this.createdAtMs = android.os.SystemClock.elapsedRealtime();
        }
    }

    public static void invalidateLiveCache() {
        sLiveCache = null;
    }

    public static void warmLiveCacheAsync(final Context ctx) {
        if (ctx == null || sLiveWarmRunning) return;
        final Context appCtx = ctx.getApplicationContext();
        final SharedPreferences sp = ApiClient.prefs(appCtx);
        if (!sp.getBoolean("loaded_0", false)) return;
        final int ver = sp.getInt("version", 1);
        final boolean hideAdult = AdultContentFilter.isEnabled(appCtx);
        final boolean kidsMode = ProfileManager.isKidsMode(appCtx);
        LiveSnapshot cur = sLiveCache;
        if (cur != null && cur.catalogVersion == ver && cur.hideAdult == hideAdult && cur.kidsMode == kidsMode
                && (android.os.SystemClock.elapsedRealtime() - cur.createdAtMs) < LIVE_CACHE_TTL_MS) {
            return;
        }
        sLiveWarmRunning = true;
        LIVE_WARM_EXEC.execute(() -> {
            try {
                CatalogDb db = CatalogDb.get(appCtx);
                List<String> dbGroups = db.getGroups(0);
                List<String> built = new ArrayList<>();
                built.add(SPECIAL_FAV);
                built.add(SPECIAL_RECENT);
                for (String g : dbGroups) {
                    if (hideAdult && AdultContentFilter.isAdultGroup(g)) continue;
                    if (kidsMode && !KidsContentFilter.isKidsGroupAllowed(g)) continue;
                    built.add(g);
                }
                List<CatalogDb.Item> rawPage = filterStaticItems(appCtx, hideAdult, kidsMode, db.queryPage(0, "Todos", PAGE_SIZE, 0));
                if (rawPage.isEmpty()) return;
                List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(rawPage);
                List<CatalogDb.Item> firstPage = new ArrayList<>(grouped.size());
                for (ChannelGrouper.GroupedChannel gc : grouped) firstPage.add(gc.primary);
                sLiveCache = new LiveSnapshot(built, firstPage, rawPage.size(), rawPage.size() == PAGE_SIZE, ver, hideAdult, kidsMode);
            } catch (Throwable ignored) {
            } finally {
                sLiveWarmRunning = false;
            }
        });
    }

    private static List<CatalogDb.Item> filterStaticItems(Context ctx, boolean hideAdult, boolean kidsMode, List<CatalogDb.Item> src) {
        if (src == null || src.isEmpty()) return new ArrayList<>();
        if (!hideAdult && !kidsMode) return new ArrayList<>(src);
        List<CatalogDb.Item> out = new ArrayList<>(src.size());
        for (CatalogDb.Item it : src) {
            if (it == null) continue;
            if (kidsMode) {
                if (KidsContentFilter.isAllowed(it)) out.add(it);
            } else if (!AdultContentFilter.isAdultItem(it)) {
                out.add(it);
            }
        }
        return out;
    }
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingCtxBar;
    private long lastOpenItemMs = 0L;
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private Runnable pendingSearch;

    private RecyclerView rvGroups, rvGrid;
    private LinearLayout liveContextBar;
    private ImageView ivCtxLogo;
    private TextView tvCtxMono, tvCtxGroup, tvCtxTitle, tvCtxQual, tvCtxEpg;
    private GroupAdapter groupAdapter;
    private GridAdapter gridAdapter;
    private TextView tvHeader, tvCount, tvSyncStage;
    private ProgressBar pbSync;
    private LinearLayout syncBox, bodySplit;
    private EditText etSearch;
    private TextView btnClrSearch;
    private ImageButton btnGoSearch;
    private LinearLayout searchControlsBox;
    private TextView tvSyncPct;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!IntegrityGuard.verify(this)) {
            finishAffinity();
            return;
        }
        categoryType = getIntent().getIntExtra("category_type", 0);
        buildUi();
        ensureCategoryLoaded();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        searchHandler.removeCallbacksAndMessages(null);
        try { dbExec.shutdownNow(); } catch (Throwable ignored) {}
    }

    private String categoryLabel() {
        return categoryType == 0 ? "Canais ao Vivo" : categoryType == 1 ? "Filmes" : "Séries";
    }

    private static String cleanGroupLabel(String raw) {
        if (raw == null) return "";
        String cleaned = LEAD_DOTS.matcher(raw).replaceFirst("").trim();
        return cleaned.isEmpty() ? raw.trim() : cleaned;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(24), dp(18), dp(24), dp(16));

        // Cabeçalho compacto com busca instantânea
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(0, 0, 0, dp(14));

        final ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) btnBack.setDefaultFocusHighlightEnabled(false);
        final GradientDrawable backBg = new GradientDrawable();
        backBg.setCornerRadius(dp(99));
        btnBack.setBackground(backBg);
        final Runnable paintBack = () -> {
            boolean f = btnBack.hasFocus();
            backBg.setColor(f ? 0x38FFFFFF : 0x16FFFFFF);
            backBg.setStroke(dp(1), f ? 0xFFF1F5F9 : 0x26FFFFFF);
        };
        paintBack.run();
        btnBack.setOnFocusChangeListener((v, has) -> paintBack.run());
        btnBack.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(42), dp(42));
        blp.rightMargin = dp(14);
        topRow.addView(btnBack, blp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        tvHeader = new TextView(this);
        tvHeader.setText(categoryLabel());
        tvHeader.setTextColor(Color.WHITE);
        tvHeader.setTextSize(21);
        tvHeader.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleCol.addView(tvHeader);

        tvCount = new TextView(this);
        tvCount.setTextColor(Color.parseColor("#8A95A8"));
        tvCount.setTextSize(11.5f);
        tvCount.setVisibility(View.GONE);
        titleCol.addView(tvCount);
        topRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int searchId = View.generateViewId();
        int goId = View.generateViewId();
        int clrId = View.generateViewId();

        // Cápsula de busca minimalista integrada (vidro obsidian + borda fina dourada no foco)
        searchControlsBox = new LinearLayout(this);
        searchControlsBox.setOrientation(LinearLayout.HORIZONTAL);
        searchControlsBox.setGravity(Gravity.CENTER_VERTICAL);
        searchControlsBox.setPadding(dp(4), dp(2), dp(6), dp(2));
        final GradientDrawable searchPillBg = new GradientDrawable();
        searchPillBg.setColor(Color.parseColor("#CC0D121D"));
        searchPillBg.setCornerRadius(dp(20));
        searchPillBg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
        searchControlsBox.setBackground(searchPillBg);

        etSearch = new EditText(this);
        etSearch.setId(searchId);
        etSearch.setHint("Buscar...");
        etSearch.setHintTextColor(Color.parseColor("#667185"));
        etSearch.setTextColor(Color.parseColor("#F8FAFC"));
        etSearch.setTextSize(13f);
        etSearch.setSingleLine(true);
        etSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        etSearch.setPadding(dp(14), dp(6), dp(8), dp(6));
        etSearch.setBackgroundColor(Color.TRANSPARENT);
        etSearch.setNextFocusRightId(goId);
        etSearch.setNextFocusForwardId(goId);
        etSearch.setOnFocusChangeListener((v, has) -> {
            searchPillBg.setStroke(dp(has ? 2 : 1), Color.parseColor(has ? "#D9A441" : "#24FFFFFF"));
            searchPillBg.setColor(Color.parseColor(has ? "#E6121826" : "#CC0D121D"));
        });
        searchControlsBox.addView(etSearch, new LinearLayout.LayoutParams(dp(220), dp(36)));

        btnGoSearch = new ImageButton(this);
        btnGoSearch.setId(goId);
        btnGoSearch.setImageResource(R.drawable.ic_search);
        btnGoSearch.setBackgroundColor(Color.TRANSPARENT);
        btnGoSearch.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btnGoSearch.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnGoSearch.setColorFilter(Color.parseColor("#9AA6BC"), PorterDuff.Mode.SRC_IN);
        btnGoSearch.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) btnGoSearch.setDefaultFocusHighlightEnabled(false);
        btnGoSearch.setNextFocusLeftId(searchId);
        btnGoSearch.setNextFocusRightId(clrId);
        btnGoSearch.setOnFocusChangeListener((v, has) -> {
            btnGoSearch.setColorFilter(Color.parseColor(has ? "#E8BC66" : "#9AA6BC"), PorterDuff.Mode.SRC_IN);
            searchPillBg.setStroke(dp(has ? 2 : 1), Color.parseColor(has ? "#D9A441" : "#24FFFFFF"));
            v.animate().scaleX(has ? 1.15f : 1f).scaleY(has ? 1.15f : 1f).setDuration(100).start();
        });
        btnGoSearch.setOnClickListener(v -> runSearchImmediate(true));
        searchControlsBox.addView(btnGoSearch, new LinearLayout.LayoutParams(dp(36), dp(36)));

        btnClrSearch = new TextView(this);
        btnClrSearch.setId(clrId);
        btnClrSearch.setText("×");
        btnClrSearch.setGravity(Gravity.CENTER);
        btnClrSearch.setTextColor(Color.parseColor("#8A96AB"));
        btnClrSearch.setTextSize(17f);
        btnClrSearch.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btnClrSearch.setBackgroundColor(Color.TRANSPARENT);
        btnClrSearch.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) btnClrSearch.setDefaultFocusHighlightEnabled(false);
        btnClrSearch.setVisibility(View.GONE);
        btnClrSearch.setNextFocusLeftId(goId);
        btnClrSearch.setOnFocusChangeListener((v, has) -> {
            btnClrSearch.setTextColor(Color.parseColor(has ? "#E8BC66" : "#8A96AB"));
            searchPillBg.setStroke(dp(has ? 2 : 1), Color.parseColor(has ? "#D9A441" : "#24FFFFFF"));
            v.animate().scaleX(has ? 1.18f : 1f).scaleY(has ? 1.18f : 1f).setDuration(100).start();
        });
        btnClrSearch.setOnClickListener(v -> clearSearch());
        searchControlsBox.addView(btnClrSearch, new LinearLayout.LayoutParams(dp(32), dp(36)));

        topRow.addView(searchControlsBox);

        // Pesquisa instantânea enquanto digita (debounce 220ms)
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (btnClrSearch != null) {
                    btnClrSearch.setVisibility((s != null && s.length() > 0) ? View.VISIBLE : View.GONE);
                }
                if (suppressWatcher) return;
                if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
                final String q = s != null ? s.toString().trim() : "";
                if (q.isEmpty()) {
                    if (!activeSearchQuery.isEmpty()) {
                        activeSearchQuery = "";
                        searchSeq.incrementAndGet();
                        if (tvCount != null) tvCount.setVisibility(View.GONE);
                        loadCurrentSelection();
                    }
                    return;
                }
                pendingSearch = () -> executeSearchQuery(q, false);
                searchHandler.postDelayed(pendingSearch, 220);
            }
        });

        // Ao terminar de digitar (OK/Pesquisar/Enter), fecha o teclado e move o foco para a lupa ao lado!
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            boolean isDone = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_UP);
            if (isDone) {
                hideKeyboard(etSearch);
                runSearchImmediate(false);
                btnGoSearch.requestFocus();
                return true;
            }
            return false;
        });

        root.addView(topRow);

        // Tela de carregamento minimalista e centralizada (sem barra de busca visível!)
        syncBox = new LinearLayout(this);
        syncBox.setOrientation(LinearLayout.VERTICAL);
        syncBox.setGravity(Gravity.CENTER);
        syncBox.setVisibility(View.GONE);

        ImageView syncLogo = new ImageView(this);
        syncLogo.setImageResource(R.drawable.ic_brand_mark);
        syncBox.addView(syncLogo, new LinearLayout.LayoutParams(dp(44), dp(44)));

        tvSyncStage = new TextView(this);
        tvSyncStage.setTextColor(Color.parseColor("#F2F4F8"));
        tvSyncStage.setTextSize(20);
        tvSyncStage.setGravity(Gravity.CENTER);
        tvSyncStage.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        tvSyncStage.setPadding(0, dp(16), 0, dp(4));
        syncBox.addView(tvSyncStage);

        tvSyncPct = new TextView(this);
        tvSyncPct.setText("0%");
        tvSyncPct.setTextColor(Color.parseColor("#E2E8F0"));
        tvSyncPct.setTextSize(13);
        tvSyncPct.setGravity(Gravity.CENTER);
        tvSyncPct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        syncBox.addView(tvSyncPct);

        pbSync = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbSync.setMax(100);
        pbSync.getProgressDrawable().setColorFilter(Color.parseColor("#E2E8F0"), android.graphics.PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(dp(320), dp(6));
        pblp.topMargin = dp(14);
        syncBox.addView(pbSync, pblp);

        TextView tvSyncSub = new TextView(this);
        tvSyncSub.setText("Preparando catálogo para esta TV...");
        tvSyncSub.setTextColor(Color.parseColor("#6D778B"));
        tvSyncSub.setTextSize(12);
        tvSyncSub.setGravity(Gravity.CENTER);
        tvSyncSub.setPadding(0, dp(12), 0, 0);
        syncBox.addView(tvSyncSub);

        root.addView(syncBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Split: Grupos à esquerda + Grade à direita
        bodySplit = new LinearLayout(this);
        bodySplit.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(bodySplit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        rvGroups = new RecyclerView(this);
        rvGroups.setItemAnimator(null);
        rvGroups.setHasFixedSize(true);
        rvGroups.setItemViewCacheSize(16);
        rvGroups.setLayoutManager(new LinearLayoutManager(this) {
            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                int pos = getPosition(focused);
                int cnt = getItemCount();
                if (pos == RecyclerView.NO_POSITION || cnt <= 0) return super.onInterceptFocusSearch(focused, direction);
                if (direction == View.FOCUS_DOWN) {
                    if (pos >= cnt - 1) return focused;
                    final int targetPos = pos + 1;
                    View next = findViewByPosition(targetPos);
                    if (next != null) return next;
                    scrollToPosition(targetPos);
                    rvGroups.post(() -> {
                        View v = findViewByPosition(targetPos);
                        if (v != null) v.requestFocus();
                    });
                    return focused;
                }
                if (direction == View.FOCUS_UP && pos > 0) {
                    final int targetPos = pos - 1;
                    View prev = findViewByPosition(targetPos);
                    if (prev != null) return prev;
                    scrollToPosition(targetPos);
                    rvGroups.post(() -> {
                        View v = findViewByPosition(targetPos);
                        if (v != null) v.requestFocus();
                    });
                    return focused;
                }
                if (direction == View.FOCUS_LEFT) return focused;
                if (direction == View.FOCUS_RIGHT && rvGrid != null && rvGrid.getChildCount() > 0) {
                    View firstCard = rvGrid.getChildAt(0);
                    if (firstCard != null) return firstCard;
                }
                return super.onInterceptFocusSearch(focused, direction);
            }
        });
        groupAdapter = new GroupAdapter();
        rvGroups.setItemAnimator(null);
        rvGroups.setAdapter(groupAdapter);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(dp(215), ViewGroup.LayoutParams.MATCH_PARENT);
        gLp.rightMargin = dp(16);
        bodySplit.addView(rvGroups, gLp);

        rvGrid = new RecyclerView(this);
        rvGrid.setItemAnimator(null);
        rvGrid.setHasFixedSize(true);
        rvGrid.setItemViewCacheSize(24);
        int cols = (categoryType == 0) ? 2 : 5;
        GridLayoutManager glm = new GridLayoutManager(this, cols) {
            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                int pos = getPosition(focused);
                int cnt = getItemCount();
                int span = getSpanCount();
                if (pos == RecyclerView.NO_POSITION || cnt <= 0) return super.onInterceptFocusSearch(focused, direction);
                if (direction == View.FOCUS_DOWN) {
                    int nextPos = pos + span;
                    if (nextPos >= cnt) {
                        // Na última linha (ou linha parcial), nunca deixar o foco escapar para o topo!
                        int curRow = pos / span;
                        int lastRow = (cnt - 1) / span;
                        if (curRow < lastRow) {
                            final int lastIdx = cnt - 1;
                            View lastV = findViewByPosition(lastIdx);
                            if (lastV != null) return lastV;
                            scrollToPosition(lastIdx);
                            rvGrid.post(() -> {
                                View v = findViewByPosition(lastIdx);
                                if (v != null) v.requestFocus();
                            });
                        }
                        return focused;
                    }
                    final int targetNext = nextPos;
                    View next = findViewByPosition(targetNext);
                    if (next != null) return next;
                    scrollToPosition(targetNext);
                    rvGrid.post(() -> {
                        View v = findViewByPosition(targetNext);
                        if (v != null) v.requestFocus();
                    });
                    return focused;
                }
                if (direction == View.FOCUS_UP) {
                    if (pos >= span) {
                        final int prevPos = pos - span;
                        View prev = findViewByPosition(prevPos);
                        if (prev != null) return prev;
                        scrollToPosition(prevPos);
                        rvGrid.post(() -> {
                            View v = findViewByPosition(prevPos);
                            if (v != null) v.requestFocus();
                        });
                        return focused;
                    }
                    return super.onInterceptFocusSearch(focused, direction);
                }
                if (direction == View.FOCUS_RIGHT) {
                    if ((pos % span) == (span - 1) || pos >= cnt - 1) return focused;
                    View r = findViewByPosition(pos + 1);
                    return r != null ? r : focused;
                }
                if (direction == View.FOCUS_LEFT) {
                    if ((pos % span) > 0) {
                        View l = findViewByPosition(pos - 1);
                        return l != null ? l : focused;
                    }
                    if (rvGroups != null && groups != null && !groups.isEmpty()) {
                        int selIdx = groups.indexOf(currentGroup);
                        if (selIdx < 0) selIdx = 0;
                        RecyclerView.LayoutManager lmGroups = rvGroups.getLayoutManager();
                        if (lmGroups != null) {
                            View selView = lmGroups.findViewByPosition(selIdx);
                            if (selView != null) return selView;
                            final int targetGroupIdx = selIdx;
                            rvGroups.scrollToPosition(targetGroupIdx);
                            rvGroups.post(() -> {
                                RecyclerView.LayoutManager lm = rvGroups.getLayoutManager();
                                View v = lm != null ? lm.findViewByPosition(targetGroupIdx) : null;
                                if (v != null) v.requestFocus();
                            });
                            return focused;
                        }
                    }
                    return super.onInterceptFocusSearch(focused, direction);
                }
                return super.onInterceptFocusSearch(focused, direction);
            }
        };
        rvGrid.setLayoutManager(glm);
        gridAdapter = new GridAdapter();
        rvGrid.setClipToPadding(false);
        rvGrid.setClipChildren(false);
        rvGrid.setPadding(dp(4), dp(8), dp(8), dp(12));
        rvGrid.setAdapter(gridAdapter);
        rvGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!loadingPage && hasMore && activeSearchQuery.isEmpty()
                        && !SPECIAL_FAV.equals(currentGroup) && !SPECIAL_CONT.equals(currentGroup) && !SPECIAL_RECENT.equals(currentGroup)) {
                    int last = glm.findLastVisibleItemPosition();
                    if (last >= items.size() - 12) loadNextPage();
                }
            }
        });
        if (categoryType == 0) {
            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            rightCol.setClipChildren(false);
            rightCol.setClipToPadding(false);

            liveContextBar = new LinearLayout(this);
            liveContextBar.setOrientation(LinearLayout.HORIZONTAL);
            liveContextBar.setGravity(Gravity.CENTER_VERTICAL);
            liveContextBar.setPadding(dp(16), dp(12), dp(16), dp(12));
            liveContextBar.setFocusable(false);
            GradientDrawable ctxBg = new GradientDrawable();
            ctxBg.setColor(0xFF0D1016);
            ctxBg.setCornerRadius(dp(12));
            ctxBg.setStroke(dp(1), 0x1EFFFFFF);
            liveContextBar.setBackground(ctxBg);

            FrameLayout ctxLogoWrap = new FrameLayout(this);
            ctxLogoWrap.setBackground(null);

            tvCtxMono = new TextView(this);
            tvCtxMono.setText("TV");
            tvCtxMono.setTextColor(0xFFE5B85C);
            tvCtxMono.setTextSize(12f);
            tvCtxMono.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvCtxMono.setGravity(Gravity.CENTER);
            GradientDrawable monoBg = new GradientDrawable();
            monoBg.setColor(0xFF141A26);
            monoBg.setCornerRadius(dp(8));
            tvCtxMono.setBackground(monoBg);
            ctxLogoWrap.addView(tvCtxMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ivCtxLogo = new ImageView(this);
            ivCtxLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ctxLogoWrap.addView(ivCtxLogo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams cllp = new LinearLayout.LayoutParams(dp(56), dp(40));
            cllp.rightMargin = dp(14);
            liveContextBar.addView(ctxLogoWrap, cllp);

            LinearLayout ctxMid = new LinearLayout(this);
            ctxMid.setOrientation(LinearLayout.VERTICAL);

            // Linha 1: Eyebrow da categoria (esq) + Dica curta (dir) - zero colisao!
            LinearLayout ctxMetaRow = new LinearLayout(this);
            ctxMetaRow.setOrientation(LinearLayout.HORIZONTAL);
            ctxMetaRow.setGravity(Gravity.CENTER_VERTICAL);

            tvCtxGroup = new TextView(this);
            tvCtxGroup.setText("●  AO VIVO");
            tvCtxGroup.setTextColor(0xFFE5B85C);
            tvCtxGroup.setTextSize(10f);
            tvCtxGroup.setLetterSpacing(0.10f);
            tvCtxGroup.setTypeface(Typeface.DEFAULT_BOLD);
            tvCtxGroup.setSingleLine(true);
            tvCtxGroup.setEllipsize(TextUtils.TruncateAt.END);
            ctxMetaRow.addView(tvCtxGroup, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvCtxHint = new TextView(this);
            tvCtxHint.setText("OK Assistir  ·  Segurar OK ★");
            tvCtxHint.setTextColor(0xFF7D879C);
            tvCtxHint.setTextSize(10f);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.leftMargin = dp(12);
            ctxMetaRow.addView(tvCtxHint, hlp);
            ctxMid.addView(ctxMetaRow);

            // Linha 2: Titulo com weight 1 (nunca estoura!) + selo de qualidade
            LinearLayout ctxTop = new LinearLayout(this);
            ctxTop.setOrientation(LinearLayout.HORIZONTAL);
            ctxTop.setGravity(Gravity.CENTER_VERTICAL);
            ctxTop.setPadding(0, dp(3), 0, 0);

            tvCtxTitle = new TextView(this);
            tvCtxTitle.setText("Selecione um canal");
            tvCtxTitle.setTextColor(Color.WHITE);
            tvCtxTitle.setTextSize(16f);
            tvCtxTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tvCtxTitle.setSingleLine(true);
            tvCtxTitle.setEllipsize(TextUtils.TruncateAt.END);
            ctxTop.addView(tvCtxTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            tvCtxQual = new TextView(this);
            tvCtxQual.setTextSize(9.5f);
            tvCtxQual.setTypeface(Typeface.DEFAULT_BOLD);
            tvCtxQual.setPadding(dp(7), dp(2), dp(7), dp(2));
            GradientDrawable cqBg = new GradientDrawable();
            cqBg.setColor(0xFF151C2A);
            cqBg.setCornerRadius(dp(6));
            cqBg.setStroke(dp(1), 0x26FFFFFF);
            tvCtxQual.setBackground(cqBg);
            tvCtxQual.setVisibility(View.GONE);
            LinearLayout.LayoutParams cqlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cqlp.leftMargin = dp(10);
            ctxTop.addView(tvCtxQual, cqlp);
            ctxMid.addView(ctxTop);

            // Linha 3: EPG
            tvCtxEpg = new TextView(this);
            tvCtxEpg.setText("Navegue nos canais abaixo e pressione OK para assistir");
            tvCtxEpg.setTextColor(0xFF8B97A8);
            tvCtxEpg.setTextSize(11.5f);
            tvCtxEpg.setSingleLine(true);
            tvCtxEpg.setEllipsize(TextUtils.TruncateAt.END);
            tvCtxEpg.setPadding(0, dp(3), 0, 0);
            ctxMid.addView(tvCtxEpg);

            liveContextBar.addView(ctxMid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cblp.setMargins(dp(7), 0, dp(7), dp(10));
            rightCol.addView(liveContextBar, cblp);
            rightCol.addView(rvGrid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            bodySplit.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            bodySplit.addView(rvGrid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        setContentView(root);
    }

    private void hideKeyboard(View v) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    private void ensureCategoryLoaded() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) { finish(); return; }

        if (sp.getBoolean("loaded_" + categoryType, false)) {
            // Fast-path 0ms: se Canais ao Vivo ja foi pre-aquecido em RAM, abre instantaneamente
            if (categoryType == 0) {
                final int ver = sp.getInt("version", 1);
                final boolean hideAdult = AdultContentFilter.isEnabled(this);
                final boolean kidsMode = ProfileManager.isKidsMode(this);
                LiveSnapshot snap = sLiveCache;
                if (snap != null && snap.catalogVersion == ver && snap.hideAdult == hideAdult && snap.kidsMode == kidsMode
                        && !snap.firstPage.isEmpty()
                        && (android.os.SystemClock.elapsedRealtime() - snap.createdAtMs) < LIVE_CACHE_TTL_MS) {
                    TvEpgHelper.ensureLoaded(() -> {
                        if (!isFinishing() && !isDestroyed() && gridAdapter != null && !items.isEmpty()) {
                            gridAdapter.notifyItemRangeChanged(0, items.size());
                        }
                    });
                    loadingPage = false;
                    tvCount.setVisibility(View.GONE);
                    groups.clear();
                    groups.addAll(snap.groups);
                    currentGroup = "Todos";
                    groupAdapter.notifyDataSetChanged();
                    items.clear();
                    seenGridKeys.clear();
                    items.addAll(snap.firstPage);
                    currentOffset = snap.rawCount;
                    hasMore = snap.hasMore;
                    gridAdapter.notifyDataSetChanged();
                    rvGrid.post(() -> {
                        View first = rvGrid.getChildAt(0);
                        if (first != null && getCurrentFocus() == null) first.requestFocus();
                    });
                    return;
                }
            }
            // Uma unica ida dedicada ao SQLite (fora do AppExecutors.io congestionado)
            loadGroupsAndFirstPageOrImport(sp, tok);
            return;
        }
        startCategoryImport(sp, tok);
    }

    private void loadGroupsAndFirstPageOrImport(final SharedPreferences sp, final String tok) {
        if (categoryType == 0) {
            TvEpgHelper.ensureLoaded(() -> {
                if (!isFinishing() && !isDestroyed() && gridAdapter != null && !items.isEmpty()) {
                    gridAdapter.notifyItemRangeChanged(0, items.size());
                }
            });
        }
        final int gen = loadGen.incrementAndGet();
        final boolean hideAdult = AdultContentFilter.isEnabled(this);
        final boolean kidsMode = ProfileManager.isKidsMode(this);
        final int ver = sp.getInt("version", 1);
        final Context appCtx = getApplicationContext();
        loadingPage = true;
        if (dbExec.isShutdown()) { loadingPage = false; return; }
        dbExec.execute(() -> {
            if (gen != loadGen.get()) return;
            CatalogDb db = CatalogDb.get(appCtx);
            final boolean capAll = (categoryType != 0);
            final int fetchLimit = capAll ? Math.min(PAGE_SIZE, CATEGORY_TAB_CAP) : PAGE_SIZE;
            List<CatalogDb.Item> rawDb = db.queryPage(categoryType, "Todos", fetchLimit, 0);
            if (rawDb.isEmpty() && db.countByType(categoryType) == 0) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || gen != loadGen.get()) return;
                    loadingPage = false;
                    startCategoryImport(sp, tok);
                });
                return;
            }
            List<String> dbGroups = db.getGroups(categoryType);
            List<String> built = new ArrayList<>();
            built.add(SPECIAL_FAV);
            if (categoryType == 0) built.add(SPECIAL_RECENT);
            else built.add(SPECIAL_CONT);
            for (String g : dbGroups) {
                if (hideAdult && AdultContentFilter.isAdultGroup(g)) continue;
                if (kidsMode && !KidsContentFilter.isKidsGroupAllowed(g)) continue;
                built.add(g);
            }
            List<CatalogDb.Item> rawPage = filterAdultItems(rawDb);
            final int rawCount = rawPage.size();
            final List<CatalogDb.Item> firstPage = new ArrayList<>(rawPage.size());
            final Set<String> firstKeys = new HashSet<>();
            if (categoryType == 0) {
                List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(rawPage);
                for (ChannelGrouper.GroupedChannel gc : grouped) firstPage.add(gc.primary);
                sLiveCache = new LiveSnapshot(new ArrayList<>(built), new ArrayList<>(firstPage), rawCount, rawCount == fetchLimit, ver, hideAdult, kidsMode);
            } else {
                for (CatalogDb.Item it : rawPage) {
                    String titleRef = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    String dk = normalizeDedupKey(titleRef);
                    if (dk.length() < 2 || !firstKeys.add(dk)) continue;
                    firstPage.add(it);
                }
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || gen != loadGen.get()) return;
                loadingPage = false;
                tvCount.setVisibility(View.GONE);
                groups.clear();
                groups.addAll(built);
                currentGroup = "Todos";
                groupAdapter.notifyDataSetChanged();
                items.clear();
                seenGridKeys.clear();
                seenGridKeys.addAll(firstKeys);
                items.addAll(firstPage);
                currentOffset = rawCount;
                hasMore = (rawCount == fetchLimit) && (!capAll || currentOffset < CATEGORY_TAB_CAP);
                gridAdapter.notifyDataSetChanged();
                if (!items.isEmpty()) {
                    rvGrid.post(() -> {
                        View first = rvGrid.getChildAt(0);
                        if (first != null && getCurrentFocus() == null) first.requestFocus();
                    });
                }
            });
        });
    }

    private void startCategoryImport(final SharedPreferences sp, final String tok) {
        final String label = categoryLabel();
        bodySplit.setVisibility(View.GONE);
        searchControlsBox.setVisibility(View.INVISIBLE);
        syncBox.setVisibility(View.VISIBLE);
        pbSync.setProgress(5);
        tvSyncStage.setText("Preparando " + label);
        if (tvSyncPct != null) tvSyncPct.setText("5%");

        final Context appCtx = getApplicationContext();
        AppExecutors.io(() -> {
            try {
                ApiClient.ApiResult res = ApiClient.getSignedUrls(appCtx, tok);
                if (res.code == 401 || res.code == 403) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(this, res.error != null ? res.error : "Acesso encerrado.", Toast.LENGTH_LONG).show();
                        finish();
                    });
                    return;
                }
                if (res.code != 200 || res.json == null) {
                    throw new Exception(res.error != null ? res.error : "Erro ao obter catálogo");
                }
                JSONObject cat = res.json.getJSONObject("catalog");
                int imported = CatalogDb.get(this).importOnlyType(
                        cat.getString("url"),
                        categoryType,
                        cat.optLong("size", 0),
                        (n, pct) -> runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            int pShow = Math.max(8, pct);
                            pbSync.setProgress(pShow);
                            if (tvSyncPct != null) tvSyncPct.setText(pShow + "%");
                        })
                );
                sp.edit().putBoolean("loaded_" + categoryType, true)
                        .putInt("version", res.json.optInt("version", sp.getInt("version", 1))).apply();
                if (categoryType == 0) invalidateLiveCache();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    syncBox.setVisibility(View.GONE);
                    searchControlsBox.setVisibility(View.VISIBLE);
                    bodySplit.setVisibility(View.VISIBLE);
                    if (imported == 0) Toast.makeText(this, "Nenhum item em " + label + ".", Toast.LENGTH_SHORT).show();
                    loadGroupsAndFirstPage();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    syncBox.setVisibility(View.GONE);
                    searchControlsBox.setVisibility(View.VISIBLE);
                    bodySplit.setVisibility(View.VISIBLE);
                    Toast.makeText(this, "Falha ao carregar " + label + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void loadGroupsAndFirstPage() {
        if (categoryType == 0) {
            TvEpgHelper.ensureLoaded(() -> {
                if (!isFinishing() && !isDestroyed() && gridAdapter != null && !items.isEmpty()) {
                    gridAdapter.notifyItemRangeChanged(0, items.size());
                }
            });
        }
        final int gen = loadGen.incrementAndGet();
        final boolean hideAdult = ApiClient.prefs(this).getBoolean("pref_hide_adult", false);
        loadingPage = true;
        if (dbExec.isShutdown()) { loadingPage = false; return; }
        dbExec.execute(() -> {
            CatalogDb db = CatalogDb.get(this);
            List<String> dbGroups = db.getGroups(categoryType);
            List<String> built = new ArrayList<>();
            built.add(SPECIAL_FAV);
            if (categoryType == 0) built.add(SPECIAL_RECENT);
            else built.add(SPECIAL_CONT);
            for (String g : dbGroups) {
                if (hideAdult && AdultContentFilter.isAdultGroup(g)) continue;
            if (ProfileManager.isKidsMode(this) && !KidsContentFilter.isKidsGroupAllowed(g)) continue;
                built.add(g);
            }
            final boolean capAll = (categoryType != 0);
            final int fetchLimit = capAll ? Math.min(PAGE_SIZE, CATEGORY_TAB_CAP) : PAGE_SIZE;
            List<CatalogDb.Item> rawPage = filterAdultItems(db.queryPage(categoryType, "Todos", fetchLimit, 0));
            final int rawCount = rawPage.size();
            final List<CatalogDb.Item> firstPage = new ArrayList<>(rawPage.size());
            final Set<String> firstKeys = new HashSet<>();
            if (categoryType == 0) {
                List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(rawPage);
                for (ChannelGrouper.GroupedChannel gc : grouped) firstPage.add(gc.primary);
            } else {
                for (CatalogDb.Item it : rawPage) {
                    String titleRef = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    String dk = normalizeDedupKey(titleRef);
                    if (dk.length() < 2 || !firstKeys.add(dk)) continue;
                    firstPage.add(it);
                }
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || gen != loadGen.get()) return;
                loadingPage = false;
                tvCount.setVisibility(View.GONE);
                groups.clear();
                groups.addAll(built);
                currentGroup = "Todos";
                groupAdapter.notifyDataSetChanged();
                items.clear();
                seenGridKeys.clear();
                seenGridKeys.addAll(firstKeys);
                items.addAll(firstPage);
                currentOffset = rawCount;
                hasMore = (rawCount == fetchLimit) && (!capAll || currentOffset < CATEGORY_TAB_CAP);
                gridAdapter.notifyDataSetChanged();
                if (!items.isEmpty()) {
                    rvGrid.post(() -> {
                        View first = rvGrid.getChildAt(0);
                        if (first != null && getCurrentFocus() == null) first.requestFocus();
                    });
                }
            });
        });
    }

    private void loadCurrentSelection() {
        final int gen = loadGen.incrementAndGet();
        loadingPage = false;
        TmdbClient.cancelPendingCategory();
        currentOffset = 0;
        items.clear();
        seenGridKeys.clear();
        gridAdapter.notifyDataSetChanged();

        if (SPECIAL_FAV.equals(currentGroup)) {
            hasMore = false;
            dbExec.execute(() -> {
                if (gen != loadGen.get()) return;
                List<CatalogDb.Item> favs = filterAdultItems(CatalogDb.get(this).getFavoritesByType(categoryType));
                runOnUiThread(() -> {
                    if (gen != loadGen.get() || isFinishing() || isDestroyed()) return;
                    items.addAll(favs);
                    gridAdapter.notifyDataSetChanged();
                    if (favs.isEmpty()) Toast.makeText(this, "Nenhum favorito em " + categoryLabel() + ".", Toast.LENGTH_SHORT).show();
                });
            });
            return;
        }
        if (SPECIAL_RECENT.equals(currentGroup)) {
            hasMore = false;
            dbExec.execute(() -> {
                if (gen != loadGen.get()) return;
                List<CatalogDb.Item> rec = filterAdultItems(CatalogDb.get(this).getLiveRecent(20));
                runOnUiThread(() -> {
                    if (gen != loadGen.get() || isFinishing() || isDestroyed()) return;
                    items.addAll(rec);
                    gridAdapter.notifyDataSetChanged();
                    if (rec.isEmpty()) Toast.makeText(this, "Nenhum canal assistido recentemente.", Toast.LENGTH_SHORT).show();
                });
            });
            return;
        }
        if (SPECIAL_CONT.equals(currentGroup)) {
            hasMore = false;
            dbExec.execute(() -> {
                if (gen != loadGen.get()) return;
                List<CatalogDb.Item> cont = filterAdultItems(CatalogDb.get(this).getContinueByType(categoryType, 40));
                runOnUiThread(() -> {
                    if (gen != loadGen.get() || isFinishing() || isDestroyed()) return;
                    items.addAll(cont);
                    gridAdapter.notifyDataSetChanged();
                    if (cont.isEmpty()) Toast.makeText(this, "Nada em andamento em " + categoryLabel() + ".", Toast.LENGTH_SHORT).show();
                });
            });
            return;
        }
        hasMore = true;
        loadNextPage();
    }

    private static final Pattern DEDUP_BRACKETS = Pattern.compile("\\[[^\\]]*\\]|\\([^)]*\\)");
    private static final Pattern DEDUP_ACCENTS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern DEDUP_TAGS = Pattern.compile("\\b(4k|8k|uhd|fhd|hd|sd|dublado|dub|legendado|leg|dual|nacional|completo)\\b");
    private static final Pattern DEDUP_NON_ALNUM = Pattern.compile("[^a-z0-9]+");

    private static String normalizeDedupKey(String raw) {
        if (raw == null) return "";
        String s = DEDUP_BRACKETS.matcher(raw).replaceAll(" ");
        s = DEDUP_ACCENTS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        s = s.toLowerCase(Locale.ROOT);
        s = DEDUP_TAGS.matcher(s).replaceAll(" ");
        return DEDUP_NON_ALNUM.matcher(s).replaceAll(" ").trim();
    }

    private void loadNextPage() {
        if (loadingPage || !hasMore) return;
        loadingPage = true;
        final int gen = loadGen.get();
        final String grp = currentGroup;
        final int off = currentOffset;
        final boolean capAll = (categoryType != 0);
        final int fetchLimit = capAll ? Math.min(PAGE_SIZE, Math.max(0, CATEGORY_TAB_CAP - off)) : PAGE_SIZE;
        if (fetchLimit <= 0 || dbExec.isShutdown()) { loadingPage = false; hasMore = false; return; }
        dbExec.execute(() -> {
            if (gen != loadGen.get()) return;
            List<CatalogDb.Item> rawPage = filterAdultItems(CatalogDb.get(this).queryPage(categoryType, grp, fetchLimit, off));
            final int rawCount = rawPage.size();
            final List<CatalogDb.Item> page = new ArrayList<>(rawPage.size());
            final List<String> pageKeys = new ArrayList<>(rawPage.size());
            if (categoryType == 0) {
                List<ChannelGrouper.GroupedChannel> grouped = ChannelGrouper.group(rawPage);
                for (ChannelGrouper.GroupedChannel gc : grouped) { page.add(gc.primary); pageKeys.add(""); }
            } else {
                for (CatalogDb.Item it : rawPage) {
                    String titleRef = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                    String dk = normalizeDedupKey(titleRef);
                    if (dk.length() < 2) continue;
                    page.add(it);
                    pageKeys.add(dk);
                }
            }
            runOnUiThread(() -> {
                if (gen != loadGen.get() || isFinishing() || isDestroyed()) return;
                loadingPage = false;
                if (!grp.equals(currentGroup) || !activeSearchQuery.isEmpty()) return;
                List<CatalogDb.Item> unique = new ArrayList<>(page.size());
                for (int i = 0; i < page.size(); i++) {
                    if (categoryType != 0 && !seenGridKeys.add(pageKeys.get(i))) continue;
                    unique.add(page.get(i));
                }
                int start = items.size();
                items.addAll(unique);
                currentOffset += rawCount;
                hasMore = (rawCount == fetchLimit) && (!capAll || currentOffset < CATEGORY_TAB_CAP);
                if (!unique.isEmpty()) gridAdapter.notifyItemRangeInserted(start, unique.size());
                if (start == 0 && !items.isEmpty()) {
                    rvGrid.post(() -> {
                        View first = rvGrid.getChildAt(0);
                        if (first != null && getCurrentFocus() == null) first.requestFocus();
                    });
                }
            });
        });
    }

    private void runSearchImmediate(boolean focusResults) {
        if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
        String q = etSearch.getText().toString().trim();
        if (q.isEmpty()) {
            clearSearch();
            return;
        }
        hideKeyboard(etSearch);
        executeSearchQuery(q, focusResults);
    }

    private void executeSearchQuery(final String q, final boolean focusResults) {
        activeSearchQuery = q;
        final int seq = searchSeq.incrementAndGet();
        Runnable task = () -> {
            CatalogDb db = CatalogDb.get(this);
            // Camada 1: busca local fuzzy (acentos, pontuacao, romanos e erros de digitacao)
            List<CatalogDb.Item> found = filterAdultItems(SmartSearchHelper.searchByType(db, categoryType, q, 80));
            final boolean wantTmdb = (categoryType != 0) && (q.length() >= 3) && found.isEmpty();

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
                items.clear();
                items.addAll(found);
                hasMore = false;
                gridAdapter.notifyDataSetChanged();
                if (tvCount != null) {
                    if (found.isEmpty() && wantTmdb) {
                        tvCount.setText("Buscando...");
                        tvCount.setVisibility(View.VISIBLE);
                    } else {
                        tvCount.setText(found.size() == 1 ? "1 resultado" : (found.size() + " resultados"));
                        tvCount.setVisibility(View.VISIBLE);
                    }
                }
                if (focusResults && !found.isEmpty()) {
                    rvGrid.post(() -> {
                        View first = rvGrid.getChildAt(0);
                        if (first != null) first.requestFocus();
                    });
                } else if (focusResults && found.isEmpty() && !wantTmdb) {
                    Toast.makeText(this, "Nenhum resultado para \"" + q + "\".", Toast.LENGTH_SHORT).show();
                }
            });

            // Camada 2: traducao/sinonimo sob demanda via TMDB (apenas se Camada 1 achar < 3 VODs)
            if (wantTmdb && seq == searchSeq.get()) {
                List<String> aliases = SmartSearchHelper.fetchTmdbAliasesSync(MainActivity.this, q);
                if (seq != searchSeq.get()) return;
                if (aliases != null && !aliases.isEmpty()) {
                    List<String> allQ = new ArrayList<>();
                    allQ.add(q);
                    allQ.addAll(aliases);
                    List<CatalogDb.Item> found2 = filterAdultItems(SmartSearchHelper.searchByType(db, categoryType, allQ, 80));
                    final boolean added = found2.size() > found.size();
                    final String aliasLabel = aliases.get(0);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
                        items.clear();
                        items.addAll(found2);
                        hasMore = false;
                        gridAdapter.notifyDataSetChanged();
                        if (tvCount != null) {
                            tvCount.setText(found2.size() == 1 ? "1 resultado" : (found2.size() + " resultados"));
                            tvCount.setVisibility(View.VISIBLE);
                        }
                        if (focusResults && !found2.isEmpty()) {
                            rvGrid.post(() -> {
                                View first = rvGrid.getChildAt(0);
                                if (first != null) first.requestFocus();
                            });
                        } else if (focusResults && found2.isEmpty()) {
                            Toast.makeText(this, "Nenhum resultado para \"" + q + "\".", Toast.LENGTH_SHORT).show();
                        }
                    });
                } else if (found.isEmpty()) {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
                        if (tvCount != null) { tvCount.setText("Nenhum resultado"); tvCount.setVisibility(View.VISIBLE); }
                        if (focusResults) {
                            Toast.makeText(this, "Nenhum resultado para \"" + q + "\".", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        };
        if (categoryType == 0) {
            if (!dbExec.isShutdown()) dbExec.execute(task);
        } else {
            AppExecutors.io(task);
        }
    }

    private List<CatalogDb.Item> filterAdultItems(List<CatalogDb.Item> src) {
        if (src == null || src.isEmpty()) return src;
        boolean kids = ProfileManager.isKidsMode(this);
        boolean hideAdult = AdultContentFilter.isEnabled(this);
        if (!kids && !hideAdult) return src;
        List<CatalogDb.Item> out = new ArrayList<>(src.size());
        for (CatalogDb.Item it : src) {
            if (kids) {
                if (KidsContentFilter.isAllowed(it)) out.add(it);
            } else if (!AdultContentFilter.isAdultItem(it)) {
                out.add(it);
            }
        }
        return out;
    }

    @Override
    public void onBackPressed() {
        if (activeSearchQuery != null && !activeSearchQuery.isEmpty()) {
            clearSearch();
            return;
        }
        super.onBackPressed();
    }

    private void clearSearch() {
        if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
        searchSeq.incrementAndGet();
        if (activeSearchQuery.isEmpty() && etSearch.getText().length() == 0) return;
        activeSearchQuery = "";
        suppressWatcher = true;
        etSearch.setText("");
        suppressWatcher = false;
        if (btnClrSearch != null) btnClrSearch.setVisibility(View.GONE);
        if (tvCount != null) tvCount.setVisibility(View.GONE);
        loadCurrentSelection();
    }

    private void openItem(CatalogDb.Item it) {
        long nowMs = android.os.SystemClock.elapsedRealtime();
        if (nowMs - lastOpenItemMs < 550L) return;
        lastOpenItemMs = nowMs;
        if (it.type == 2) {
            Intent i = new Intent(this, SeriesActivity.class);
            i.putExtra("series_name", it.seriesName != null && !it.seriesName.isEmpty() ? it.seriesName : it.name);
            i.putExtra("logo", it.logo);
            startActivity(i);
        } else if (it.type == 1) {
            Intent i = new Intent(this, MovieDetailActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("logo", it.logo);
            i.putExtra("group", it.grp);
            startActivity(i);
        } else {
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("title", it.name);
            i.putExtra("url", it.url);
            i.putExtra("type", it.type);
            i.putExtra("group", it.grp);
            i.putExtra("logo", it.logo);
            if (it.type == 2) i.putExtra("series_name", it.seriesName);
            startActivity(i);
            try { overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out); } catch (Throwable ignored) {}
        }
    }

    private static final Typeface TF_GRP_BOLD = Typeface.create("sans-serif-medium", Typeface.BOLD);
    private static final Typeface TF_GRP_NORM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final TextView tv;
            final GradientDrawable bg;
            String boundGroup;
            boolean boundSel;
            VH(TextView t, GradientDrawable gd) {
                super(t);
                tv = t;
                bg = gd;
                tv.setOnFocusChangeListener((v, has) -> paintState(has));
                tv.setOnClickListener(v -> {
                    String g = boundGroup;
                    if (g == null) return;
                    int oldIdx = groups.indexOf(currentGroup);
                    int newIdx = getBindingAdapterPosition();
                    currentGroup = g;
                    activeSearchQuery = "";
                    searchSeq.incrementAndGet();
                    suppressWatcher = true;
                    etSearch.setText("");
                    suppressWatcher = false;
                    if (oldIdx >= 0 && oldIdx != newIdx) notifyItemChanged(oldIdx);
                    if (newIdx >= 0) notifyItemChanged(newIdx);
                    v.requestFocus();
                    loadCurrentSelection();
                });
            }
            void paintState(boolean f) {
                if (f) {
                    bg.setColor(0xFFFFFFFF);
                    bg.setStroke(0, 0);
                    tv.setTextColor(0xFF05070C);
                } else if (boundSel) {
                    bg.setColor(0x24FFFFFF);
                    bg.setStroke(dp(1), 0x66FFFFFF);
                    tv.setTextColor(0xFFFFFFFF);
                } else {
                    bg.setColor(0xFF0F1522);
                    bg.setStroke(0, 0);
                    tv.setTextColor(0xFFB8C4D4);
                }
            }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            TextView tv = new TextView(p.getContext());
            tv.setTextColor(0xFFDCE2EE);
            tv.setTextSize(13);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(14), dp(10), dp(12), dp(10));
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(10));
            tv.setBackground(gd);
            tv.setFocusable(true);
            if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            tv.setLayoutParams(lp);
            return new VH(tv, gd);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            String g = groups.get(pos);
            String label = SPECIAL_FAV.equals(g) ? "Favoritos"
                    : SPECIAL_RECENT.equals(g) ? "Recentes"
                    : SPECIAL_CONT.equals(g) ? "Continuar assistindo"
                    : cleanGroupLabel(g);
            h.boundGroup = g;
            h.boundSel = g.equals(currentGroup) && activeSearchQuery.isEmpty();
            h.tv.setText(label);
            h.tv.setSelected(h.boundSel);
            h.tv.setTypeface((SPECIAL_FAV.equals(g) || SPECIAL_RECENT.equals(g) || SPECIAL_CONT.equals(g) || h.boundSel) ? TF_GRP_BOLD : TF_GRP_NORM);
            h.paintState(h.tv.hasFocus());
        }
        @Override public int getItemCount() { return groups.size(); }
    }

    private static final LruCache<String, String> LIVE_QUAL_CACHE = new LruCache<>(512);
    private static final LruCache<String, String> LIVE_TITLE_CACHE = new LruCache<>(512);

    private static String extractLiveQuality(String rawName) {
        if (rawName == null) return "";
        String cached = LIVE_QUAL_CACHE.get(rawName);
        if (cached != null) return cached;
        String up = rawName.toUpperCase(Locale.ROOT);
        String res = "";
        if (up.contains("4K") || up.contains("UHD")) res = "4K";
        else if (up.contains("FHD") || up.contains("1080P") || up.contains("FULL HD")) res = "FHD";
        else if (up.contains("H265") || up.contains("HEVC")) res = "H265";
        else if (RE_LIVE_HD.matcher(up).find() || up.contains("720P")) res = "HD";
        else if (RE_LIVE_SD.matcher(up).find()) res = "SD";
        LIVE_QUAL_CACHE.put(rawName, res);
        return res;
    }

    private static String cleanLiveTitle(String rawName) {
        if (rawName == null) return "";
        String cached = LIVE_TITLE_CACHE.get(rawName);
        if (cached != null) return cached;
        String cleaned = RE_LIVE_CLEAN_TAG.matcher(rawName).replaceAll(" ");
        cleaned = RE_LIVE_SPACES.matcher(cleaned).replaceAll(" ").trim();
        while (cleaned.endsWith("-") || cleaned.endsWith("|") || cleaned.endsWith(":")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        String res = cleaned.isEmpty() ? rawName.trim() : cleaned;
        LIVE_TITLE_CACHE.put(rawName, res);
        return res;
    }

    private void updateLiveContextBar(CatalogDb.Item it) {
        if (categoryType != 0 || liveContextBar == null || it == null) return;
        if (tvCtxTitle != null) tvCtxTitle.setText(cleanLiveTitle(it.name));
        String qual = extractLiveQuality(it.name);
        if (tvCtxQual != null) {
            if (qual.isEmpty()) {
                tvCtxQual.setVisibility(View.GONE);
            } else {
                tvCtxQual.setVisibility(View.VISIBLE);
                tvCtxQual.setText(qual);
                int qc = "4K".equals(qual) ? 0xFFF6D98E
                        : ("FHD".equals(qual) || "H265".equals(qual)) ? 0xFF38BDF8
                        : ("HD".equals(qual) ? 0xFF34D399 : 0xFF94A3B8);
                tvCtxQual.setTextColor(qc);
            }
        }
        if (tvCtxGroup != null) {
            String gLbl = (it.grp != null && !it.grp.isEmpty()) ? cleanGroupLabel(it.grp).toUpperCase(Locale.ROOT) : "AO VIVO";
            tvCtxGroup.setText("●  " + gLbl);
        }
        if (ivCtxLogo != null && tvCtxMono != null) {
            if (it.logo != null && it.logo.startsWith("http")) {
                tvCtxMono.setVisibility(View.GONE);
                ivCtxLogo.setVisibility(View.VISIBLE);
                ImageLoader.get(this).load(it.logo, ivCtxLogo);
            } else {
                ivCtxLogo.setVisibility(View.GONE);
                tvCtxMono.setVisibility(View.VISIBLE);
            }
        }
        if (tvCtxEpg != null) {
            String nowEpg = TvEpgHelper.getNow(it.name);
            if (!nowEpg.isEmpty()) {
                tvCtxEpg.setText("Agora: " + nowEpg);
                tvCtxEpg.setTextColor(0xFFE5CFA0);
            } else {
                tvCtxEpg.setText("Transmissão ao vivo  ·  Pressione OK para assistir em tela cheia");
                tvCtxEpg.setTextColor(0xFF9BA5B8);
            }
        }
    }

    private class GridAdapter extends RecyclerView.Adapter<GridAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final FrameLayout box;
            final ImageView img;
            final ProgressBar loader;
            final TextView title;
            final TextView epg;
            final TextView mono;
            final TextView qual;
            final TextView playArrow;
            final GradientDrawable liveBg;
            CatalogDb.Item boundItem;
            VH(FrameLayout b, ImageView i, ProgressBar l, TextView t, TextView e, TextView m, TextView q, TextView pa, GradientDrawable bg) {
                super(b); box = b; img = i; loader = l; title = t; epg = e; mono = m; qual = q; playArrow = pa; liveBg = bg;
            }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            if (categoryType == 0) {
                final int dp1 = dp(1);
                final int dp2 = dp(2);
                final FrameLayout box = new FrameLayout(p.getContext());
                box.setFocusable(true);
                box.setClickable(true);
                if (Build.VERSION.SDK_INT >= 26) box.setDefaultFocusHighlightEnabled(false);

                final GradientDrawable cardBg = new GradientDrawable();
                cardBg.setCornerRadius(dp(13));
                cardBg.setColor(0xFF0D1016);
                cardBg.setStroke(dp1, 0x18FFFFFF);
                box.setBackground(cardBg);

                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(82));
                lp.setMargins(dp(7), dp(5), dp(7), dp(5));
                box.setLayoutParams(lp);

                LinearLayout row = new LinearLayout(p.getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(14), dp(10));

                FrameLayout logoWrap = new FrameLayout(p.getContext());
                GradientDrawable lwBg = new GradientDrawable();
                lwBg.setCornerRadius(dp(10));
                lwBg.setColor(0x00000000);
                lwBg.setStroke(0, 0x00000000);
                logoWrap.setBackground(lwBg);

                TextView tvMono = new TextView(p.getContext());
                tvMono.setText("TV");
                tvMono.setTextColor(0xFFF6D98E);
                tvMono.setTextSize(12f);
                tvMono.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                tvMono.setGravity(Gravity.CENTER);
                logoWrap.addView(tvMono, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                ImageView iv = new ImageView(p.getContext());
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setPadding(dp(2), dp(2), dp(2), dp(2));
                logoWrap.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams lwp = new LinearLayout.LayoutParams(dp(76), dp(54));
                lwp.rightMargin = dp(13);
                row.addView(logoWrap, lwp);

                LinearLayout txtCol = new LinearLayout(p.getContext());
                txtCol.setOrientation(LinearLayout.VERTICAL);

                LinearLayout titleLine = new LinearLayout(p.getContext());
                titleLine.setOrientation(LinearLayout.HORIZONTAL);
                titleLine.setGravity(Gravity.CENTER_VERTICAL);

                TextView tv = new TextView(p.getContext());
                tv.setTextColor(0xFFF8FAFC);
                tv.setTextSize(14.5f);
                tv.setMaxLines(1);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                titleLine.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tvQual = new TextView(p.getContext());
                tvQual.setTextSize(9f);
                tvQual.setTypeface(Typeface.DEFAULT_BOLD);
                tvQual.setPadding(dp(6), dp(2), dp(6), dp(2));
                GradientDrawable qb = new GradientDrawable();
                qb.setColor(0xFF151E32);
                qb.setCornerRadius(dp(6));
                qb.setStroke(dp1, 0x24FFFFFF);
                tvQual.setBackground(qb);
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                qlp.leftMargin = dp(6);
                titleLine.addView(tvQual, qlp);
                txtCol.addView(titleLine);

                TextView tvEpg = new TextView(p.getContext());
                tvEpg.setTextColor(0xFF94A3B8);
                tvEpg.setTextSize(11.5f);
                tvEpg.setMaxLines(1);
                tvEpg.setEllipsize(TextUtils.TruncateAt.END);
                tvEpg.setPadding(0, dp(4), 0, 0);
                txtCol.addView(tvEpg);

                row.addView(txtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tvPlay = new TextView(p.getContext());
                tvPlay.setText("▶");
                tvPlay.setTextColor(0xFF475569);
                tvPlay.setTextSize(11f);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                plp.leftMargin = dp(10);
                row.addView(tvPlay, plp);

                box.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                ProgressBar pb = new ProgressBar(p.getContext(), null, android.R.attr.progressBarStyleSmall);
                pb.setVisibility(View.GONE);
                box.addView(pb, new FrameLayout.LayoutParams(dp(1), dp(1)));
                final VH vh = new VH(box, iv, pb, tv, tvEpg, tvMono, tvQual, tvPlay, cardBg);
                final int dpFocus = Math.max(2, Math.round(1.5f * getResources().getDisplayMetrics().density));
                box.setOnFocusChangeListener((v, has) -> {
                    cardBg.setColor(has ? 0xFF1A2232 : 0xFF0D1016);
                    cardBg.setStroke(has ? dpFocus : dp1, has ? 0xFFFFFFFF : 0x18FFFFFF);
                    tvPlay.setTextColor(has ? 0xFFFFFFFF : 0xFF475569);
                    if (has && vh.boundItem != null) {
                        final CatalogDb.Item snap = vh.boundItem;
                        if (pendingCtxBar != null) searchHandler.removeCallbacks(pendingCtxBar);
                        pendingCtxBar = () -> {
                            if (!isFinishing() && !isDestroyed()) updateLiveContextBar(snap);
                        };
                        searchHandler.postDelayed(pendingCtxBar, 110);
                    }
                });
                box.setOnClickListener(v -> {
                    if (vh.boundItem != null) openItem(vh.boundItem);
                });
                box.setOnLongClickListener(v -> {
                    final CatalogDb.Item snap = vh.boundItem;
                    if (snap == null) return true;
                    AppExecutors.io(() -> {
                        boolean fav = CatalogDb.get(MainActivity.this).toggleFavorite(snap);
                        CloudSyncHelper.pushAsync(MainActivity.this);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            Toast.makeText(MainActivity.this, fav ? "Salvo em Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
                            if (SPECIAL_FAV.equals(currentGroup)) loadCurrentSelection();
                        });
                    });
                    return true;
                });
                return vh;
            }

            int cardH = dp(216);
            FrameLayout box = new FrameLayout(p.getContext());
            box.setBackgroundResource(R.drawable.bg_card);
            box.setPadding(dp(3), dp(3), dp(3), dp(3));
            box.setFocusable(true);
            box.setClipToOutline(true);
            if (Build.VERSION.SDK_INT >= 26) box.setDefaultFocusHighlightEnabled(false);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardH);
            lp.setMargins(dp(6), dp(6), dp(6), dp(6));
            box.setLayoutParams(lp);

            ImageView iv = new ImageView(p.getContext());
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Color.parseColor("#0D111A"));
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(p.getContext());
            scrim.setBackgroundResource(R.drawable.bg_poster_scrim);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72), Gravity.BOTTOM);
            box.addView(scrim, slp);

            TextView tv = new TextView(p.getContext());
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(12);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            ProgressBar pb = new ProgressBar(p.getContext(), null, android.R.attr.progressBarStyleSmall);
            pb.setIndeterminate(true);
            pb.setVisibility(View.GONE);
            box.addView(pb, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));

            LinearLayout txtCol = new LinearLayout(p.getContext());
            txtCol.setOrientation(LinearLayout.VERTICAL);
            txtCol.setPadding(dp(10), dp(4), dp(10), dp(7));
            txtCol.addView(tv);

            TextView tvEpg = new TextView(p.getContext());
            tvEpg.setVisibility(View.GONE);
            txtCol.addView(tvEpg);

            box.addView(txtCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
            final VH vh = new VH(box, iv, pb, tv, tvEpg, null, null, null, null);
            box.setOnClickListener(v -> {
                if (vh.boundItem != null) openItem(vh.boundItem);
            });
            box.setOnLongClickListener(v -> {
                final CatalogDb.Item snap = vh.boundItem;
                if (snap == null) return true;
                AppExecutors.io(() -> {
                    boolean fav = CatalogDb.get(MainActivity.this).toggleFavorite(snap);
                    CloudSyncHelper.pushAsync(MainActivity.this);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(MainActivity.this, fav ? "Salvo em Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
                        if (SPECIAL_FAV.equals(currentGroup)) loadCurrentSelection();
                    });
                });
                return true;
            });
            return vh;
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            final CatalogDb.Item it = items.get(pos);
            h.boundItem = it;
            if (categoryType == 0) {
                if (pos == 0 && liveContextBar != null && tvCtxTitle != null && "Selecione um canal".equals(tvCtxTitle.getText().toString())) {
                    updateLiveContextBar(it);
                }
                h.title.setText(cleanLiveTitle(it.name));
                h.loader.setVisibility(View.GONE);
                if (it.logo != null && it.logo.startsWith("http")) {
                    if (h.mono != null) h.mono.setVisibility(View.GONE);
                    h.img.setVisibility(View.VISIBLE);
                    if (!it.logo.equals(h.img.getTag())) {
                        h.img.setImageDrawable(null);
                        h.img.setTag(it.logo);
                        ImageLoader.get(MainActivity.this).load(it.logo, h.img);
                    }
                } else {
                    h.img.setTag(null);
                    h.img.setImageDrawable(null);
                    h.img.setVisibility(View.GONE);
                    if (h.mono != null) h.mono.setVisibility(View.VISIBLE);
                }
                if (h.qual != null) {
                    String q = extractLiveQuality(it.name);
                    if (q.isEmpty()) {
                        h.qual.setVisibility(View.GONE);
                    } else {
                        h.qual.setVisibility(View.VISIBLE);
                        h.qual.setText(q);
                        int qc = "4K".equals(q) ? 0xFFF6D98E
                                : ("FHD".equals(q) || "H265".equals(q)) ? 0xFF38BDF8
                                : ("HD".equals(q) ? 0xFF34D399 : 0xFF94A3B8);
                        h.qual.setTextColor(qc);
                    }
                }
                String nowEpg = TvEpgHelper.getNow(it.name);
                if (!nowEpg.isEmpty()) {
                    h.epg.setText("●  " + nowEpg);
                    h.epg.setTextColor(0xFFE5CFA0);
                    h.epg.setVisibility(View.VISIBLE);
                } else {
                    h.epg.setText("●  AO VIVO" + (it.grp != null && !it.grp.isEmpty() ? ("  ·  " + cleanGroupLabel(it.grp)) : ""));
                    h.epg.setTextColor(0xFF8A94A6);
                    h.epg.setVisibility(View.VISIBLE);
                }
            } else {
                h.title.setText(it.name);
                h.epg.setVisibility(View.GONE);
                String tmdbTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                TmdbClient.loadProPoster(MainActivity.this, it.type, tmdbTitle, it.grp, it.logo, h.img);
                h.loader.setVisibility(View.GONE);
            }

        }
        @Override public int getItemCount() { return items.size(); }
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
