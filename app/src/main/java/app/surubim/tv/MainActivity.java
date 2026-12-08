package app.surubim.tv;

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
    private final ExecutorService dbExec = Executors.newSingleThreadExecutor();
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger searchSeq = new AtomicInteger(0);
    private Runnable pendingSearch;

    private RecyclerView rvGroups, rvGrid;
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
        final Runnable paintBack = () -> {
            boolean f = btnBack.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(99));
            g.setColor(Color.parseColor(f ? "#38FFFFFF" : "#16FFFFFF"));
            g.setStroke(dp(1), Color.parseColor(f ? "#F1F5F9" : "#26FFFFFF"));
            btnBack.setBackground(g);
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
        rvGroups.setItemViewCacheSize(16);
        rvGroups.setLayoutManager(new LinearLayoutManager(this) {
            @Override
            public View onInterceptFocusSearch(@NonNull View focused, int direction) {
                int pos = getPosition(focused);
                int cnt = getItemCount();
                if (pos == RecyclerView.NO_POSITION || cnt <= 0) return super.onInterceptFocusSearch(focused, direction);
                if (direction == View.FOCUS_DOWN) {
                    if (pos >= cnt - 1) return focused;
                    View next = findViewByPosition(pos + 1);
                    if (next != null) return next;
                    scrollToPosition(pos + 1);
                    return focused;
                }
                if (direction == View.FOCUS_UP && pos > 0) {
                    View prev = findViewByPosition(pos - 1);
                    if (prev != null) return prev;
                    scrollToPosition(pos - 1);
                    return focused;
                }
                if (direction == View.FOCUS_LEFT) return focused;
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
                            View lastV = findViewByPosition(cnt - 1);
                            if (lastV != null) return lastV;
                            scrollToPosition(cnt - 1);
                        }
                        return focused;
                    }
                    View next = findViewByPosition(nextPos);
                    if (next != null) return next;
                    scrollToPosition(nextPos);
                    return focused;
                }
                if (direction == View.FOCUS_UP) {
                    if (pos >= span) {
                        int prevPos = pos - span;
                        View prev = findViewByPosition(prevPos);
                        if (prev != null) return prev;
                        scrollToPosition(prevPos);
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
        bodySplit.addView(rvGrid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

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
            final android.content.Context appCtx = getApplicationContext();
            final int catType = categoryType;
            AppExecutors.io(() -> {
                final boolean hasItems = CatalogDb.get(appCtx).countByType(catType) > 0;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (hasItems) {
                        loadGroupsAndFirstPage();
                    } else {
                        startCategoryImport(sp, tok);
                    }
                });
            });
            return;
        }
        startCategoryImport(sp, tok);
    }

    private void startCategoryImport(final SharedPreferences sp, final String tok) {
        final String label = categoryLabel();
        bodySplit.setVisibility(View.GONE);
        searchControlsBox.setVisibility(View.INVISIBLE);
        syncBox.setVisibility(View.VISIBLE);
        pbSync.setProgress(5);
        tvSyncStage.setText("Preparando " + label);
        if (tvSyncPct != null) tvSyncPct.setText("5%");

        AppExecutors.io(() -> {
            try {
                ApiClient.ApiResult res = ApiClient.getSignedUrls(this, tok);
                if (res.code == 401 || res.code == 403) {
                    runOnUiThread(() -> {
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
                            int pShow = Math.max(8, pct);
                            pbSync.setProgress(pShow);
                            if (tvSyncPct != null) tvSyncPct.setText(pShow + "%");
                        })
                );
                sp.edit().putBoolean("loaded_" + categoryType, true)
                        .putInt("version", res.json.optInt("version", sp.getInt("version", 1))).apply();
                runOnUiThread(() -> {
                    syncBox.setVisibility(View.GONE);
                    searchControlsBox.setVisibility(View.VISIBLE);
                    bodySplit.setVisibility(View.VISIBLE);
                    if (imported == 0) Toast.makeText(this, "Nenhum item em " + label + ".", Toast.LENGTH_SHORT).show();
                    loadGroupsAndFirstPage();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    syncBox.setVisibility(View.GONE);
                    searchControlsBox.setVisibility(View.VISIBLE);
                    bodySplit.setVisibility(View.VISIBLE);
                    Toast.makeText(this, "Falha ao carregar " + label + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void loadGroupsAndFirstPage() {
        final boolean hideAdult = ApiClient.prefs(this).getBoolean("pref_hide_adult", false);
        loadingPage = true;
        AppExecutors.io(() -> {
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
                loadingPage = false;
                if (isFinishing() || isDestroyed()) return;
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
                List<CatalogDb.Item> cont = CatalogDb.get(this).getContinueByType(categoryType, 40);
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
        if (fetchLimit <= 0) { loadingPage = false; hasMore = false; return; }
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
        AppExecutors.io(() -> {
            CatalogDb db = CatalogDb.get(this);
            // Camada 1: busca local fuzzy (acentos, pontuacao, romanos e erros de digitacao)
            List<CatalogDb.Item> found = filterAdultItems(SmartSearchHelper.searchByType(db, categoryType, q, 80));
            final boolean wantTmdb = (categoryType != 0) && (q.length() >= 3) && found.isEmpty();

            runOnUiThread(() -> {
                if (seq != searchSeq.get()) return;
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
                        if (seq != searchSeq.get()) return;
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
                        if (seq != searchSeq.get()) return;
                        if (tvCount != null) { tvCount.setText("Nenhum resultado"); tvCount.setVisibility(View.VISIBLE); }
                        if (focusResults) {
                            Toast.makeText(this, "Nenhum resultado para \"" + q + "\".", Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        });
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
        }
    }

    private class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final TextView tv;
            VH(TextView t) { super(t); tv = t; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            TextView tv = new TextView(p.getContext());
            tv.setTextColor(Color.parseColor("#DCE2EE"));
            tv.setTextSize(13);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setPadding(dp(14), dp(10), dp(12), dp(10));
            tv.setBackgroundResource(R.drawable.bg_nav);
            tv.setFocusable(true);
            if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            tv.setLayoutParams(lp);
            return new VH(tv);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            String g = groups.get(pos);
            String label = SPECIAL_FAV.equals(g) ? "Favoritos"
                    : SPECIAL_RECENT.equals(g) ? "Recentes"
                    : SPECIAL_CONT.equals(g) ? "Continuar assistindo"
                    : cleanGroupLabel(g);
            h.tv.setText(label);
            final boolean sel = g.equals(currentGroup) && activeSearchQuery.isEmpty();
            h.tv.setSelected(sel);
            h.tv.setTypeface(Typeface.create("sans-serif-medium", (SPECIAL_FAV.equals(g) || SPECIAL_RECENT.equals(g) || SPECIAL_CONT.equals(g) || sel) ? Typeface.BOLD : Typeface.NORMAL));
            final Runnable paintGrp = () -> {
                boolean f = h.tv.hasFocus();
                GradientDrawable gd = new GradientDrawable();
                gd.setCornerRadius(dp(10));
                if (f) {
                    gd.setColor(Color.parseColor("#FFFFFF"));
                    h.tv.setTextColor(Color.parseColor("#05070C"));
                } else if (sel) {
                    gd.setColor(Color.parseColor("#24FFFFFF"));
                    gd.setStroke(dp(1), Color.parseColor("#66FFFFFF"));
                    h.tv.setTextColor(Color.parseColor("#FFFFFF"));
                } else {
                    gd.setColor(Color.parseColor("#0F1522"));
                    h.tv.setTextColor(Color.parseColor("#B8C4D4"));
                }
                h.tv.setBackground(gd);
            };
            paintGrp.run();
            h.tv.setOnFocusChangeListener((v, has) -> paintGrp.run());
            h.tv.setOnClickListener(v -> {
                int oldIdx = groups.indexOf(currentGroup);
                int newIdx = h.getBindingAdapterPosition();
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
        @Override public int getItemCount() { return groups.size(); }
    }

    private class GridAdapter extends RecyclerView.Adapter<GridAdapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final FrameLayout box;
            final ImageView img;
            final ProgressBar loader;
            final TextView title;
            final TextView epg;
            VH(FrameLayout b, ImageView i, ProgressBar l, TextView t, TextView e) { super(b); box = b; img = i; loader = l; title = t; epg = e; }
        }
        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
            if (categoryType == 0) {
                final FrameLayout box = new FrameLayout(p.getContext());
                box.setFocusable(true);
                box.setClickable(true);
                if (Build.VERSION.SDK_INT >= 26) box.setDefaultFocusHighlightEnabled(false);

                final Runnable paintLiveCard = () -> {
                    boolean f = box.hasFocus();
                    GradientDrawable g = new GradientDrawable();
                    g.setCornerRadius(dp(12));
                    g.setColor(Color.parseColor(f ? "#24FFFFFF" : "#101624"));
                    g.setStroke(dp(f ? 2 : 1), Color.parseColor(f ? "#F1F5F9" : "#1CFFFFFF"));
                    box.setBackground(g);
                };
                paintLiveCard.run();
                box.setOnFocusChangeListener((v, has) -> {
                    paintLiveCard.run();
                    v.animate().scaleX(has ? 1.02f : 1f).scaleY(has ? 1.02f : 1f).setDuration(160L).start();
                    if (Build.VERSION.SDK_INT >= 21) v.setZ(has ? 6f : 1f);
                });

                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84));
                lp.setMargins(dp(7), dp(6), dp(7), dp(6));
                box.setLayoutParams(lp);

                LinearLayout row = new LinearLayout(p.getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(14), dp(10));

                FrameLayout logoWrap = new FrameLayout(p.getContext());
                GradientDrawable lwBg = new GradientDrawable();
                lwBg.setCornerRadius(dp(10));
                lwBg.setColor(Color.parseColor("#0A0E17"));
                logoWrap.setBackground(lwBg);
                logoWrap.setPadding(dp(8), dp(6), dp(8), dp(6));

                ImageView iv = new ImageView(p.getContext());
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                logoWrap.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams lwp = new LinearLayout.LayoutParams(dp(82), dp(58));
                lwp.rightMargin = dp(14);
                row.addView(logoWrap, lwp);

                LinearLayout txtCol = new LinearLayout(p.getContext());
                txtCol.setOrientation(LinearLayout.VERTICAL);

                TextView tv = new TextView(p.getContext());
                tv.setTextColor(Color.parseColor("#F8FAFC"));
                tv.setTextSize(14.5f);
                tv.setMaxLines(1);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                txtCol.addView(tv);

                TextView tvEpg = new TextView(p.getContext());
                tvEpg.setTextColor(Color.parseColor("#94A3B8"));
                tvEpg.setTextSize(11.5f);
                tvEpg.setMaxLines(1);
                tvEpg.setEllipsize(TextUtils.TruncateAt.END);
                tvEpg.setPadding(0, dp(4), 0, 0);
                txtCol.addView(tvEpg);

                row.addView(txtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                box.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                ProgressBar pb = new ProgressBar(p.getContext(), null, android.R.attr.progressBarStyleSmall);
                pb.setVisibility(View.GONE);
                box.addView(pb, new FrameLayout.LayoutParams(dp(1), dp(1)));
                return new VH(box, iv, pb, tv, tvEpg);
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
            return new VH(box, iv, pb, tv, tvEpg);
        }
        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            CatalogDb.Item it = items.get(pos);
            h.title.setText(it.name);
            if (categoryType == 0) {
                h.loader.setVisibility(View.GONE);
                ImageLoader.get(MainActivity.this).load(it.logo, h.img);
                TvEpgHelper.ensureLoaded(() -> { if (gridAdapter != null) gridAdapter.notifyDataSetChanged(); });
                String nowEpg = TvEpgHelper.getNow(it.name);
                if (!nowEpg.isEmpty()) {
                    h.epg.setText("● AO VIVO  ·  " + nowEpg);
                    h.epg.setTextColor(Color.parseColor("#CBD5E1"));
                    h.epg.setVisibility(View.VISIBLE);
                } else {
                    h.epg.setText("● AO VIVO" + (it.grp != null && !it.grp.isEmpty() ? ("  ·  " + cleanGroupLabel(it.grp)) : ""));
                    h.epg.setTextColor(Color.parseColor("#94A3B8"));
                    h.epg.setVisibility(View.VISIBLE);
                }
            } else {
                h.epg.setVisibility(View.GONE);
                String tmdbTitle = (it.type == 2 && it.seriesName != null && !it.seriesName.isEmpty()) ? it.seriesName : it.name;
                TmdbClient.loadProPoster(MainActivity.this, it.type, tmdbTitle, it.grp, it.logo, h.img);
                h.loader.setVisibility(View.GONE);
            }
            h.box.setOnClickListener(v -> openItem(it));
            h.box.setOnLongClickListener(v -> {
                boolean fav = CatalogDb.get(MainActivity.this).toggleFavorite(it);
                CloudSyncHelper.pushAsync(MainActivity.this);
                Toast.makeText(MainActivity.this, fav ? "Salvo em Favoritos" : "Removido dos Favoritos", Toast.LENGTH_SHORT).show();
                if (SPECIAL_FAV.equals(currentGroup)) loadCurrentSelection();
                return true;
            });
        }
        @Override public int getItemCount() { return items.size(); }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
