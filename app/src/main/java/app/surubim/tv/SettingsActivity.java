package app.surubim.tv;

import android.content.Context;
import android.view.inputmethod.EditorInfo;
import java.lang.ref.WeakReference;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Configurações Ultra-Minimalistas (OLED #0A0B0E — 2 painéis sem rolagem):
 * - Esquerda: 5 categorias limpas com foco em pílula branca invertida (#F2F4F8 / texto #0A0B0E)
 * - Direita: ilustração vetorial exclusiva de traço fino + grupos compactos de 1 linha + dica discreta no rodapé
 * - Zero rolagem dupla, zero poluição visual, 60 fps em Fire TV e TVs de 1 GB de RAM.
 */
public class SettingsActivity extends AppCompatActivity {
    private static final String[] ASPECT_LABELS = {"Ajustar (padrão)", "Preencher tela", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido (Baixa RAM)", "Equilibrado", "Alto (Mais estável)"};

    private static final int C_BG_OLED       = 0xFF0A0B0E;
    private static final int C_DIVIDER       = 0x16FFFFFF;
    private static final int C_ROW_IDLE      = 0xFF16181E;
    private static final int C_ROW_SELECTED  = 0xFF1B1E26;
    private static final int C_FOCUS_FILL    = 0xFFF2F4F8;
    private static final int C_FOCUS_TEXT    = 0xFF0A0B0E;
    private static final int C_TEXT_PRIMARY  = 0xFFE6EAF2;
    private static final int C_TEXT_IDLE     = 0xFF8C94A3;
    private static final int C_TEXT_VALUE    = 0xFF7D8696;
    private static final int C_MICRO_HDR     = 0xFF626A78;
    private static final int C_DANGER_IDLE   = 0xFF211316;
    private static final int C_DANGER_FOCUS  = 0xFFDC2626;
    private static final int C_DANGER_TEXT   = 0xFFFCA5A5;

    private static final Typeface TF_BOLD = Typeface.create("sans-serif-medium", Typeface.BOLD);
    private static final Typeface TF_MED  = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private TextView valAspect, valBuffer, valAutoNext, valHideAdult, valPin;
    private TextView tvSectionHint;
    private volatile boolean netDiagBusy = false;

    private final List<TextView> navItems = new ArrayList<>();
    private final List<GradientDrawable> navBgs = new ArrayList<>();
    private final List<View> sectionPanels = new ArrayList<>();
    private final List<View> sectionFirstFocus = new ArrayList<>();
    private final List<String> sectionDefaultHints = new ArrayList<>();
    private int activeSection = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    public void finish() {
        super.finish();
        try {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onBackPressed() {
        // Se o foco estiver no painel direito, BACK devolve suavemente para a categoria na esquerda
        View focused = getCurrentFocus();
        if (focused != null && activeSection >= 0 && activeSection < navItems.size()) {
            boolean inNav = false;
            for (TextView tv : navItems) {
                if (tv == focused) { inNav = true; break; }
            }
            if (!inNav) {
                navItems.get(activeSection).requestFocus();
                return;
            }
        }
        super.onBackPressed();
    }

    private int accentColor() {
        return ProfileManager.isKidsMode(this) ? Color.parseColor("#38BDF8") : Color.parseColor("#E8BC66");
    }

    private int accentSoftColor() {
        return ProfileManager.isKidsMode(this) ? Color.parseColor("#1838BDF8") : Color.parseColor("#1CE8BC66");
    }

    private int accentTextColor() {
        return ProfileManager.isKidsMode(this) ? Color.parseColor("#7DD3FC") : Color.parseColor("#F5D380");
    }

    private void buildUi() {
        final boolean isBeta = getPackageName() != null && getPackageName().endsWith(".beta");
        final SharedPreferences sp = ApiClient.prefs(this);

        navItems.clear();
        navBgs.clear();
        sectionPanels.clear();
        sectionFirstFocus.clear();
        sectionDefaultHints.clear();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(C_BG_OLED);

        // ==================== PAINEL ESQUERDO (CATEGORIAS) ====================
        LinearLayout leftPane = new LinearLayout(this);
        leftPane.setOrientation(LinearLayout.VERTICAL);
        leftPane.setPadding(dp(52), dp(46), dp(34), dp(36));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Configurações");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(23.5f);
        tvTitle.setTypeface(TF_BOLD);
        leftPane.addView(tvTitle);

        TextView tvSubBrand = new TextView(this);
        tvSubBrand.setText((isBeta ? "SURUBIM BETA" : "SURUBIM TV PRO") + "  ·  v" + AppUpdater.installedVersionName(this));
        tvSubBrand.setTextColor(C_MICRO_HDR);
        tvSubBrand.setTextSize(10.5f);
        tvSubBrand.setLetterSpacing(0.12f);
        tvSubBrand.setTypeface(TF_MED);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(4);
        sbLp.bottomMargin = dp(28);
        leftPane.addView(tvSubBrand, sbLp);

        final LinearLayout navList = new LinearLayout(this);
        navList.setOrientation(LinearLayout.VERTICAL);
        leftPane.addView(navList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView tvNavTip = new TextView(this);
        tvNavTip.setText("→ Ajustar   ·   Voltar fecha");
        tvNavTip.setTextColor(0xFF4A515E);
        tvNavTip.setTextSize(10.5f);
        tvNavTip.setTypeface(TF_MED);
        leftPane.addView(tvNavTip);

        root.addView(leftPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.35f));

        // Linha divisória vertical ultra-discreta
        View vDiv = new View(this);
        vDiv.setBackgroundColor(C_DIVIDER);
        root.addView(vDiv, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));

        // ==================== PAINEL DIREITO (CONTEÚDO DA SEÇÃO) ====================
        LinearLayout rightOuter = new LinearLayout(this);
        rightOuter.setOrientation(LinearLayout.VERTICAL);
        rightOuter.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        rightOuter.setPadding(dp(44), dp(30), dp(52), dp(26));

        FrameLayout sectionHost = new FrameLayout(this);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT);
        rightOuter.addView(sectionHost, shLp);

        tvSectionHint = new TextView(this);
        tvSectionHint.setTextColor(C_TEXT_VALUE);
        tvSectionHint.setTextSize(11.5f);
        tvSectionHint.setGravity(Gravity.CENTER);
        tvSectionHint.setMaxLines(2);
        tvSectionHint.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT);
        htLp.topMargin = dp(20);
        rightOuter.addView(tvSectionHint, htLp);

        root.addView(rightOuter, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.65f));

        // ==================== CONSTRUÇÃO DAS 5 SEÇÕES ====================
        // 0. Conta e Perfil
        LinearLayout secAccount = createSectionCanvas(R.drawable.ic_set_art_account);
        ProfileManager.Profile activeProf = ProfileManager.getActiveDisplayProfile(this);
        LinearLayout profStrip = new LinearLayout(this);
        profStrip.setOrientation(LinearLayout.HORIZONTAL);
        profStrip.setGravity(Gravity.CENTER_VERTICAL);
        profStrip.setPadding(dp(14), dp(10), dp(16), dp(10));
        GradientDrawable psBg = new GradientDrawable();
        psBg.setColor(0xFF121419);
        psBg.setCornerRadius(dp(10));
        profStrip.setBackground(psBg);

        if (activeProf != null) {
            ProfilePickerHelper.AvatarCrestView av = new ProfilePickerHelper.AvatarCrestView(
                    this, activeProf.color, activeProf.name, activeProf.avatar);
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(38), dp(38));
            avLp.rightMargin = dp(12);
            profStrip.addView(av, avLp);
        }
        LinearLayout pTxt = new LinearLayout(this);
        pTxt.setOrientation(LinearLayout.VERTICAL);
        TextView tvPName = new TextView(this);
        tvPName.setText(activeProf != null
                ? (activeProf.name + (activeProf.isKids ? " · KIDS" : ""))
                : sp.getString("username", "Conta"));
        tvPName.setTextColor(Color.WHITE);
        tvPName.setTextSize(14f);
        tvPName.setTypeface(TF_BOLD);
        pTxt.addView(tvPName);

        TextView tvPUser = new TextView(this);
        tvPUser.setText(sp.getString("username", "-"));
        tvPUser.setTextColor(C_TEXT_VALUE);
        tvPUser.setTextSize(11f);
        pTxt.addView(tvPUser);
        profStrip.addView(pTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvExp = new TextView(this);
        tvExp.setText("Validade " + formatExpiry(sp.getString("expires_at", "")));
        tvExp.setTextColor(C_TEXT_IDLE);
        tvExp.setTextSize(11.5f);
        tvExp.setTypeface(TF_MED);
        profStrip.addView(tvExp);

        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.bottomMargin = dp(16);
        secAccount.addView(profStrip, psLp);

        final boolean kidsMode = ProfileManager.isKidsMode(this);
        addMicroHeader(secAccount, "PERFIL", true);
        View accFirst = null;
        if (!kidsMode) {
            accFirst = addMinimalRow(secAccount, "Editar perfil", "Avatar e nome",
                    "Altere o nome, o ícone ou as preferências do perfil ativo.", false, v -> {
                        ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(this);
                        ProfileEditActivity.launch(this, ap != null ? ap.id : "p1", this::recreate);
                    });
        }
        if (ProfileManager.hasDualProfiles(this)) {
            View rSwap = addMinimalRow(secAccount, "Trocar perfil", "Alternar",
                    "Abre a seleção rápida de perfis sem sair da conta.", false,
                    v -> ProfilePickerHelper.showPickerDialog(this, this::recreate));
            if (accFirst == null) accFirst = rSwap;
        }
        if (!kidsMode) {
            addMicroHeader(secAccount, "CONTA", false);
            View rOut = addMinimalRow(secAccount, "Sair da conta", "Desconectar",
                    "Encerra a sessão neste aparelho e limpa o catálogo local.", true,
                    v -> confirmLogout());
            if (accFirst == null) accFirst = rOut;
        } else {
            addMicroHeader(secAccount, "MODO KIDS", false);
            addInfoPillRow(secAccount, "Proteção infantil", "Ativa · troque para o perfil adulto para gerenciar a conta");
        }
        registerSection(navList, sectionHost, "Conta e Perfil", secAccount, accFirst,
                "Gerencie seu perfil, validade da assinatura e acesso nesta TV.");

        // 1. Reprodutor
        LinearLayout secPlayer = createSectionCanvas(R.drawable.ic_set_art_player);
        addMicroHeader(secPlayer, "VÍDEO", true);
        View rAspect = addMinimalRow(secPlayer, "Proporção da tela", "",
                "Define o formato inicial da imagem ao abrir canais, filmes e séries.", false, v -> {
                    int next = (sp.getInt("pref_aspect", 0) + 1) % 3;
                    sp.edit().putInt("pref_aspect", next).apply();
                    refreshValues();
                });
        valAspect = (TextView) rAspect.getTag();

        View rBuf = addMinimalRow(secPlayer, "Perfil de buffer", "",
                "Ajuste o pré-carregamento conforme a estabilidade do seu Wi-Fi e memória da TV.", false, v -> {
                    int next = (sp.getInt("pref_buffer", 0) + 1) % 3;
                    sp.edit().putInt("pref_buffer", next).apply();
                    refreshValues();
                });
        valBuffer = (TextView) rBuf.getTag();

        addMicroHeader(secPlayer, "REPRODUÇÃO", false);
        View rAuto = addMinimalRow(secPlayer, "Próximo episódio automático", "",
                "Inicia automaticamente o episódio seguinte ao finalizar o atual.", false, v -> {
                    boolean next = !sp.getBoolean("pref_auto_next", true);
                    sp.edit().putBoolean("pref_auto_next", next).apply();
                    refreshValues();
                });
        valAutoNext = (TextView) rAuto.getTag();
        registerSection(navList, sectionHost, "Reprodutor", secPlayer, rAspect,
                "Ajuste proporção de tela, buffer anti-travamento e reprodução contínua.");

        // 2. Controle Parental (oculto para alteração direta no Modo Kids)
        if (!kidsMode) {
            LinearLayout secParental = createSectionCanvas(R.drawable.ic_set_art_parental);
            addMicroHeader(secParental, "PROTEÇÃO", true);
            View rAdult = addMinimalRow(secParental, "Bloqueio Adulto (+18)", "",
                    "Oculta categorias e títulos +18/nudez; exige PIN de 4 dígitos para liberar.", false,
                    v -> handleToggleAdult());
            valHideAdult = (TextView) rAdult.getTag();

            View rPin = addMinimalRow(secParental, "PIN de 4 dígitos", "",
                    "Defina, altere ou remova a senha numérica do Controle Parental.", false,
                    v -> handleManagePin());
            valPin = (TextView) rPin.getTag();
            registerSection(navList, sectionHost, "Controle Parental", secParental, rAdult,
                    "Proteja categorias sensíveis com PIN de 4 dígitos.");
        }

        // 3. Catálogo e Rede
        LinearLayout secNet = createSectionCanvas(R.drawable.ic_set_art_network);
        addMicroHeader(secNet, "CATÁLOGO", true);
        View rCat = addMinimalRow(secNet, "Atualizar catálogo", "Sincronizar",
                "Atualiza canais, filmes e séries em segundo plano ou recarrega do zero.", false, v -> {
                    ProCinemaDialog.showConfirm(
                            this,
                            "CATÁLOGO",
                            "Como deseja atualizar?",
                            "Em segundo plano: continua assistindo enquanto sincroniza.\n\nAtualizar agora: recarrega a lista inteira do zero mantendo seus favoritos.",
                            "Em segundo plano",
                            () -> ProCinemaHomeHelper.startSilentCatalogUpdate(this, true),
                            "Atualizar agora",
                            () -> ProCinemaHomeHelper.forceFullCatalogReload(this, "Recarregando catálogo completo…")
                    );
                });
        addMinimalRow(secNet, "Limpar cache de capas", "Limpar",
                "Libera armazenamento interno removendo miniaturas e imagens temporárias.", false, v -> {
                    clearImageCache();
                    Toast.makeText(this, "Cache de imagens limpo.", Toast.LENGTH_SHORT).show();
                });

        addMicroHeader(secNet, "CONEXÃO", false);
        final View[] diagRowRef = new View[1];
        diagRowRef[0] = addMinimalRow(secNet, "Testar conexão", "Testar",
                "Mede estabilidade do Wi-Fi e tempo de resposta DNS direto nesta TV.", false,
                v -> runLocalConnectionDiagnostic(diagRowRef[0]));

        if (!kidsMode) {
            addMinimalRow(secNet, "Controle pelo celular", "Abrir QR Wi-Fi",
                    "Exibe o QR Code para parear e enviar conteúdo na mesma rede Wi-Fi.", false, v -> {
                        HomeActivity.requestOpenPairOnResume = true;
                        finish();
                    });
        }
        final int catalogSecIdx = navItems.size();
        registerSection(navList, sectionHost, "Catálogo e Rede", secNet, rCat,
                "Sincronize o catálogo, limpe cache ou verifique sua rede Wi-Fi.");

        // 4. Sistema
        final boolean openCatalogSec = getIntent() != null && getIntent().getBooleanExtra("open_section_catalog", false);
        if (openCatalogSec && getIntent() != null) {
            getIntent().removeExtra("open_section_catalog");
        }
        final boolean autoUpdReady = getIntent() != null && getIntent().getBooleanExtra("auto_update_ready", false);
        if (autoUpdReady && getIntent() != null) {
            getIntent().removeExtra("auto_update_ready");
        }
        final boolean openSystemSec = autoUpdReady || (getIntent() != null && getIntent().getBooleanExtra("open_section_system", false));
        final long pendingUpdCode = getIntent() != null ? getIntent().getLongExtra("upd_code", 0L) : 0L;
        final String pendingUpdName = getIntent() != null && getIntent().getStringExtra("upd_name") != null
                ? getIntent().getStringExtra("upd_name") : "";
        final String pendingUpdUrl = getIntent() != null && getIntent().getStringExtra("upd_url") != null
                ? getIntent().getStringExtra("upd_url") : "";
        final String pendingUpdNotes = getIntent() != null && getIntent().getStringExtra("upd_notes") != null
                ? getIntent().getStringExtra("upd_notes") : "";

        LinearLayout secSys = createSectionCanvas(R.drawable.ic_set_art_system);
        addMicroHeader(secSys, "APLICATIVO", true);
        View rUpd;
        if (autoUpdReady && !pendingUpdUrl.isEmpty()) {
            rUpd = addMinimalRow(secSys, "Instalar atualização", "Pronta para baixar",
                    "Toque para confirmar e baixar " + (pendingUpdName.isEmpty() ? "a nova versão" : pendingUpdName) + " sem precisar verificar novamente.", false,
                    v -> ProUpdaterHelper.showReadyUpdateInSettings(this, pendingUpdCode, pendingUpdName, pendingUpdUrl, pendingUpdNotes));
        } else {
            rUpd = addMinimalRow(secSys, "Verificar atualização", "v" + AppUpdater.installedVersionName(this),
                    "Procura novas versões oficiais disponíveis para instalar direto na TV.", false,
                    v -> ProUpdaterHelper.checkManual(this));
        }
        addMinimalRow(secSys, "Novidades da versão", "Ver resumo",
                "Mostra o que mudou na atualização instalada atualmente.", false,
                v -> ProUpdaterHelper.showWhatsNewNow(this));

        addMicroHeader(secSys, "SOBRE", false);
        addMinimalRow(secSys, "Sobre o Surubim", "QR oficial",
                "Conheça nossa história, canais oficiais e informações do projeto.", false,
                v -> showAboutDialog());
        addInfoPillRow(secSys, "Dispositivo", ApiClient.deviceName());
        addInfoPillRow(secSys, "Build", "v" + AppUpdater.installedVersionName(this) + " · #" + AppUpdater.installedVersionCode(this));
        registerSection(navList, sectionHost, "Sistema", secSys, rUpd,
                "Atualizações, novidades da versão e detalhes deste aparelho.");

        // Trava foco superior/inferior na lista esquerda
        for (int i = 0; i < navItems.size(); i++) {
            final int idx = i;
            TextView tv = navItems.get(i);
            tv.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return true;
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && idx == 0) return true;
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && idx == navItems.size() - 1) return true;
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    View target = sectionFirstFocus.get(idx);
                    if (target != null) {
                        target.requestFocus();
                        return true;
                    }
                }
                return false;
            });
        }

        setContentView(root);
        refreshValues();
        if (openCatalogSec && catalogSecIdx >= 0 && catalogSecIdx < navItems.size()) {
            selectSection(catalogSecIdx, false);
            final View focusCat = rCat;
            root.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                focusCat.requestFocus();
            });
        } else if (openSystemSec && !navItems.isEmpty()) {
            int sysIdx = navItems.size() - 1;
            selectSection(sysIdx, false);
            final View focusUpd = rUpd;
            root.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                focusUpd.requestFocus();
                if (autoUpdReady && !pendingUpdUrl.isEmpty()) {
                    root.postDelayed(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        ProUpdaterHelper.showReadyUpdateInSettings(
                                SettingsActivity.this, pendingUpdCode, pendingUpdName, pendingUpdUrl, pendingUpdNotes);
                    }, 160L);
                }
            });
        } else {
            selectSection(0, false);
            if (!navItems.isEmpty()) navItems.get(0).requestFocus();
        }
    }

    private LinearLayout createSectionCanvas(int artResId) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);

        ImageView art = new ImageView(this);
        art.setImageResource(artResId);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(dp(92), dp(72));
        aLp.gravity = Gravity.CENTER_HORIZONTAL;
        aLp.bottomMargin = dp(24);
        panel.addView(art, aLp);
        return panel;
    }

    private void addMicroHeader(LinearLayout parent, String text, boolean first) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(C_MICRO_HDR);
        tv.setTextSize(10f);
        tv.setLetterSpacing(0.14f);
        tv.setTypeface(TF_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(4);
        lp.topMargin = dp(first ? 0 : 16);
        lp.bottomMargin = dp(7);
        parent.addView(tv, lp);
    }

    private View addMinimalRow(LinearLayout parent, String label, String valueText,
                               final String hintText, final boolean destructive,
                               View.OnClickListener click) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setFocusable(true);
        row.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(destructive ? C_DANGER_IDLE : C_ROW_IDLE);
        row.setBackground(bg);

        final TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(destructive ? C_DANGER_TEXT : C_TEXT_PRIMARY);
        tvLabel.setTextSize(13.5f);
        tvLabel.setTypeface(TF_MED);
        tvLabel.setMaxLines(1);
        tvLabel.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tvLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView tvVal = new TextView(this);
        tvVal.setText(valueText);
        tvVal.setTextColor(destructive ? C_DANGER_TEXT : C_TEXT_VALUE);
        tvVal.setTextSize(12.5f);
        tvVal.setTypeface(TF_MED);
        tvVal.setMaxLines(1);
        tvVal.setPadding(dp(12), 0, 0, 0);
        row.addView(tvVal);
        row.setTag(tvVal);

        row.setOnFocusChangeListener((v, has) -> {
            if (destructive) {
                bg.setColor(has ? C_DANGER_FOCUS : C_DANGER_IDLE);
                tvLabel.setTextColor(has ? Color.WHITE : C_DANGER_TEXT);
                tvVal.setTextColor(has ? Color.WHITE : C_DANGER_TEXT);
            } else {
                bg.setColor(has ? C_FOCUS_FILL : C_ROW_IDLE);
                tvLabel.setTextColor(has ? C_FOCUS_TEXT : C_TEXT_PRIMARY);
                tvVal.setTextColor(has ? C_FOCUS_TEXT : C_TEXT_VALUE);
            }
            if (has) {
                if (tvSectionHint != null && hintText != null) tvSectionHint.setText(hintText);
                if (activeSection >= 0 && activeSection < navItems.size() && navItems.get(activeSection).getCurrentTextColor() == C_FOCUS_TEXT) {
                    refreshNavVisuals();
                }
            }
        });

        row.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (activeSection >= 0 && activeSection < navItems.size()) {
                    navItems.get(activeSection).requestFocus();
                    return true;
                }
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                int dir = (keyCode == KeyEvent.KEYCODE_DPAD_UP) ? View.FOCUS_UP : View.FOCUS_DOWN;
                View next = android.view.FocusFinder.getInstance().findNextFocus(parent, v, dir);
                if (next == null) return true;
            }
            return false;
        });

        row.setOnClickListener(click);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(43));
        lp.bottomMargin = dp(6);
        parent.addView(row, lp);
        return row;
    }

    private void addInfoPillRow(LinearLayout parent, String label, String valueText) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setFocusable(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(0xFF111318);
        row.setBackground(bg);

        TextView tvL = new TextView(this);
        tvL.setText(label);
        tvL.setTextColor(C_TEXT_VALUE);
        tvL.setTextSize(12.5f);
        tvL.setTypeface(TF_MED);
        row.addView(tvL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvV = new TextView(this);
        tvV.setText(valueText);
        tvV.setTextColor(C_TEXT_IDLE);
        tvV.setTextSize(12f);
        tvV.setMaxLines(1);
        tvV.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tvV);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        lp.bottomMargin = dp(6);
        parent.addView(row, lp);
    }

    private void registerSection(LinearLayout navList, FrameLayout host, String title,
                                 LinearLayout panel, View firstFocus, String defaultHint) {
        final int idx = navItems.size();
        final TextView nav = new TextView(this);
        nav.setText(title);
        nav.setTextSize(14f);
        nav.setTypeface(TF_MED);
        nav.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        nav.setPadding(dp(16), 0, dp(16), 0);
        nav.setFocusable(true);
        nav.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) nav.setDefaultFocusHighlightEnabled(false);

        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(Color.TRANSPARENT);
        nav.setBackground(bg);

        nav.setOnFocusChangeListener((v, has) -> {
            if (has) {
                selectSection(idx, true);
                if (tvSectionHint != null) tvSectionHint.setText(defaultHint);
            }
            refreshNavVisuals();
        });
        nav.setOnClickListener(v -> {
            selectSection(idx, true);
            if (firstFocus != null) firstFocus.requestFocus();
        });

        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        nlp.bottomMargin = dp(4);
        navList.addView(nav, nlp);

        host.addView(panel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        navItems.add(nav);
        navBgs.add(bg);
        sectionPanels.add(panel);
        sectionFirstFocus.add(firstFocus);
        sectionDefaultHints.add(defaultHint);
    }

    private void selectSection(int idx, boolean animate) {
        if (idx < 0 || idx >= sectionPanels.size()) return;
        boolean changed = (activeSection != idx);
        activeSection = idx;
        for (int i = 0; i < sectionPanels.size(); i++) {
            View p = sectionPanels.get(i);
            if (i == idx) {
                p.setVisibility(View.VISIBLE);
                if (animate && changed) {
                    p.animate().cancel();
                    p.setAlpha(0f);
                    p.animate().alpha(1f).setDuration(130L).start();
                } else {
                    p.setAlpha(1f);
                }
            } else {
                p.animate().cancel();
                p.setVisibility(View.GONE);
            }
        }
        if (tvSectionHint != null && idx < sectionDefaultHints.size()) {
            tvSectionHint.setText(sectionDefaultHints.get(idx));
        }
        refreshNavVisuals();
    }

    private void refreshNavVisuals() {
        for (int i = 0; i < navItems.size(); i++) {
            TextView tv = navItems.get(i);
            GradientDrawable bg = navBgs.get(i);
            boolean focused = tv.hasFocus();
            boolean selected = (i == activeSection);
            if (focused) {
                bg.setColor(C_FOCUS_FILL);
                tv.setTextColor(C_FOCUS_TEXT);
            } else if (selected) {
                bg.setColor(C_ROW_SELECTED);
                tv.setTextColor(Color.WHITE);
            } else {
                bg.setColor(Color.TRANSPARENT);
                tv.setTextColor(C_TEXT_IDLE);
            }
        }
    }

    private TextView makeRightButton(String label, final boolean primary) {
        return makeRightButton(label, primary ? 2 : 1);
    }

    // Mantido para showAboutDialog() e diálogos auxiliares
    private TextView makeRightButton(String label, final int style) {
        final TextView btn = new TextView(this);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(13f);
        btn.setTypeface(TF_BOLD);
        btn.setFocusable(true);
        btn.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);
        final GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(8));
        final Runnable paintBtn = () -> {
            boolean f = btn.hasFocus();
            if (style == 0) {
                g.setColor(f ? C_DANGER_FOCUS : C_DANGER_IDLE);
                btn.setTextColor(f ? Color.WHITE : C_DANGER_TEXT);
            } else {
                g.setColor(f ? C_FOCUS_FILL : C_ROW_IDLE);
                btn.setTextColor(f ? C_FOCUS_TEXT : C_TEXT_PRIMARY);
            }
            btn.setBackground(g);
        };
        paintBtn.run();
        btn.setOnFocusChangeListener((v, has) -> paintBtn.run());
        return btn;
    }

    private void refreshValues() {
        SharedPreferences sp = ApiClient.prefs(this);
        int asp = Math.max(0, Math.min(2, sp.getInt("pref_aspect", 0)));
        int buf = Math.max(0, Math.min(2, sp.getInt("pref_buffer", 0)));
        boolean autoNext = sp.getBoolean("pref_auto_next", true);
        boolean hideAdult = sp.getBoolean("pref_hide_adult", false);

        if (valAspect != null) valAspect.setText(ASPECT_LABELS[asp]);
        if (valBuffer != null) valBuffer.setText(BUFFER_LABELS[buf]);
        if (valAutoNext != null) valAutoNext.setText(autoNext ? "Ativado" : "Desativado");
        if (valHideAdult != null) valHideAdult.setText(hideAdult ? "Ativado" : "Desativado");
        String pin = sp.getString("pref_parental_pin", "");
        if (valPin != null) valPin.setText(pin.length() == 4 ? "Configurado" : "Não definido");
    }

    private void handleToggleAdult() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final boolean current = sp.getBoolean("pref_hide_adult", false);
        final String pin = sp.getString("pref_parental_pin", "");
        if (!current) {
            if (pin.length() != 4) {
                promptSetPin("Criar PIN de 4 dígitos", "Defina um PIN para proteger o bloqueio +18:", () -> {
                    sp.edit().putBoolean("pref_hide_adult", true).apply();
                    refreshValues();
                    Toast.makeText(this, "Controle parental ativado com PIN.", Toast.LENGTH_SHORT).show();
                });
            } else {
                sp.edit().putBoolean("pref_hide_adult", true).apply();
                refreshValues();
            }
        } else {
            if (pin.length() == 4) {
                promptVerifyPin("Desativar bloqueio +18", () -> {
                    sp.edit().putBoolean("pref_hide_adult", false).apply();
                    refreshValues();
                    Toast.makeText(this, "Categorias adultas liberadas.", Toast.LENGTH_SHORT).show();
                });
            } else {
                sp.edit().putBoolean("pref_hide_adult", false).apply();
                refreshValues();
            }
        }
    }

    private void handleManagePin() {
        final SharedPreferences sp = ApiClient.prefs(this);
        final String pin = sp.getString("pref_parental_pin", "");
        if (pin.length() != 4) {
            promptSetPin("Definir PIN parental", "Digite um novo PIN de 4 números:", () -> {
                refreshValues();
                Toast.makeText(this, "PIN salvo com sucesso.", Toast.LENGTH_SHORT).show();
            });
        } else {
            promptVerifyPin("Informe o PIN atual", () -> {
                ProCinemaDialog.showConfirm(
                        this,
                        "CONTROLE PARENTAL",
                        "PIN do Controle Parental",
                        "Escolha se deseja alterar o código atual ou remover a proteção por PIN.",
                        "Alterar PIN",
                        () -> promptSetPin("Novo PIN parental", "Digite o novo PIN de 4 números:", () -> {
                            refreshValues();
                            Toast.makeText(this, "PIN alterado.", Toast.LENGTH_SHORT).show();
                        }),
                        "Remover PIN",
                        () -> {
                            sp.edit().remove("pref_parental_pin").apply();
                            refreshValues();
                            Toast.makeText(this, "PIN removido.", Toast.LENGTH_SHORT).show();
                        }
                );
            });
        }
    }

    private EditText makePinInput() {
        EditText et = new EditText(this);
        et.setHint("0000");
        et.setHintTextColor(Color.parseColor("#667085"));
        et.setTextColor(Color.WHITE);
        et.setTextSize(22f);
        et.setGravity(Gravity.CENTER);
        et.setSingleLine(true);
        et.setPadding(dp(16), dp(12), dp(16), dp(12));
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111827"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        et.setBackground(bg);
        return et;
    }

    private interface PinConfirmCallback { void onConfirm(String pin); }

    private void showCinemaPinModal(String title, String message, String confirmLabel, final PinConfirmCallback onConfirm) {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.parseColor("#CC05070C")));
            dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }
        FrameLayout root = new FrameLayout(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(30), dp(26), dp(30), dp(24));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.parseColor("#F50C1220"));
        cbg.setCornerRadius(dp(20));
        cbg.setStroke(dp(1), Color.parseColor("#2AFFFFFF"));
        card.setBackground(cbg);

        TextView ey = new TextView(this);
        ey.setText("CONTROLE PARENTAL");
        ey.setTextColor(Color.parseColor("#E8BC66"));
        ey.setTextSize(11f);
        ey.setLetterSpacing(0.18f);
        ey.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(ey);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(Color.parseColor("#F8FAFC"));
        tvT.setTextSize(21f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvT.setPadding(0, dp(6), 0, dp(6));
        card.addView(tvT);

        TextView tvM = new TextView(this);
        tvM.setText(message);
        tvM.setTextColor(Color.parseColor("#94A3B8"));
        tvM.setTextSize(13.5f);
        tvM.setPadding(0, 0, 0, dp(16));
        card.addView(tvM);

        final EditText et = makePinInput();
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        elp.bottomMargin = dp(18);
        card.addView(et, elp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView bOk = makeRightButton(confirmLabel, true);
        bOk.setId(View.generateViewId());
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setNextFocusDownId(bOk.getId());
        et.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                bOk.performClick();
                return true;
            }
            return false;
        });
        bOk.setOnClickListener(v -> {
            String val = et.getText().toString().trim();
            try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {}
            if (onConfirm != null) onConfirm.onConfirm(val);
        });
        btns.addView(bOk, new LinearLayout.LayoutParams(0, dp(42), 1f));

        TextView bCancel = makeRightButton("Cancelar", false);
        bCancel.setOnClickListener(v -> { try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {} });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        clp.leftMargin = dp(10);
        btns.addView(bCancel, clp);
        card.addView(btns);

        root.addView(card, new FrameLayout.LayoutParams(dp(420), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dlg.setContentView(root);
        if (isFinishing() || isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) { return; }
        et.requestFocus();
    }

    private void promptSetPin(String title, String message, final Runnable onDone) {
        showCinemaPinModal(title, message, "Salvar", val -> {
            if (val.length() != 4 || !val.matches("\\d{4}")) {
                Toast.makeText(this, "Digite exatamente 4 números.", Toast.LENGTH_SHORT).show();
                return;
            }
            ApiClient.prefs(this).edit().putString("pref_parental_pin", val).apply();
            if (onDone != null) onDone.run();
        });
    }

    private void promptVerifyPin(String title, final Runnable onSuccess) {
        showCinemaPinModal(title, "Digite seu PIN de 4 dígitos:", "Confirmar", val -> {
            String saved = ApiClient.prefs(this).getString("pref_parental_pin", "");
            if (val.equals(saved)) {
                if (onSuccess != null) onSuccess.run();
            } else {
                Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void runLocalConnectionDiagnostic(final View row) {
        if (netDiagBusy || row == null) return;
        netDiagBusy = true;
        final WeakReference<SettingsActivity> actRef = new WeakReference<>(this);
        final WeakReference<TextView> valRef = new WeakReference<>((row.getTag() instanceof TextView) ? (TextView) row.getTag() : null);
        final WeakReference<TextView> subRef = new WeakReference<>(tvSectionHint);
        TextView tvVal0 = valRef.get();
        TextView tvSub0 = subRef.get();
        if (tvVal0 != null) tvVal0.setText("Testando…");
        if (tvSub0 != null) tvSub0.setText("Medindo resposta da internet e DNS direto na TV…");

        AppExecutors.io(() -> {
            int okCount = 0;
            long totalMs = 0L;
            final String[] targets = new String[] {
                    "https://clients3.google.com/generate_204",
                    "https://1.1.1.1/cdn-cgi/trace",
                    "https://www.gstatic.com/generate_204"
            };
            try {
                for (String target : targets) {
                    long t0 = android.os.SystemClock.elapsedRealtime();
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(target).openConnection();
                        conn.setRequestMethod("GET");
                        conn.setConnectTimeout(3000);
                        conn.setReadTimeout(3000);
                        conn.setUseCaches(false);
                        conn.setInstanceFollowRedirects(true);
                        int code = conn.getResponseCode();
                        try (java.io.InputStream is = (code >= 400 ? conn.getErrorStream() : conn.getInputStream())) {
                            if (is != null) { byte[] b = new byte[512]; while (is.read(b) > 0) {} }
                        } catch (Exception ignored) {}
                        if (code >= 200 && code < 400) {
                            okCount++;
                            totalMs += Math.max(1L, android.os.SystemClock.elapsedRealtime() - t0);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        if (conn != null) { try { conn.disconnect(); } catch (Exception ignored) {} }
                    }
                }
            } finally {
                netDiagBusy = false;
            }
            final int fOk = okCount;
            final int avgMs = okCount > 0 ? (int) Math.round(totalMs / (double) okCount) : 0;
            SettingsActivity act = actRef.get();
            if (act == null || act.isFinishing() || act.isDestroyed()) return;
            act.runOnUiThread(() -> {
                SettingsActivity a = actRef.get();
                if (a == null || a.isFinishing() || a.isDestroyed()) return;
                TextView tvVal = valRef.get();
                TextView tvSub = subRef.get();
                if (fOk == 0) {
                    if (tvVal != null) tvVal.setText("Sem sinal");
                    if (tvSub != null) tvSub.setText("❌ Sem acesso à internet ou DNS travado — reinicie o roteador.");
                    Toast.makeText(a, "Sem acesso à internet na TV. Reinicie o roteador.", Toast.LENGTH_LONG).show();
                } else if (fOk < targets.length || avgMs > 380) {
                    if (tvVal != null) tvVal.setText(avgMs + " ms");
                    if (tvSub != null) tvSub.setText("⚠️ Wi-Fi oscilando (" + avgMs + " ms · " + fOk + "/3) — aproxime o roteador ou use cabo.");
                    Toast.makeText(a, "Wi-Fi oscilando (" + avgMs + " ms).", Toast.LENGTH_LONG).show();
                } else {
                    if (tvVal != null) tvVal.setText(avgMs + " ms");
                    if (tvSub != null) tvSub.setText("✅ Internet ótima (" + avgMs + " ms) — se algum canal travar, avise o suporte.");
                    Toast.makeText(a, "Conexão ótima (" + avgMs + " ms) ✓", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void clearImageCache() {
        final Context appCtx = getApplicationContext();
        AppExecutors.io(() -> {
            try {
                ProCinemaHomeHelper.clearHdCache(appCtx);
                TmdbClient.clearLogoCache(appCtx);
                File dir = new File(appCtx.getCacheDir(), "img_cache");
                if (dir.exists() && dir.isDirectory()) {
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (File f : files) f.delete();
                    }
                }
            } catch (Exception ignored) {}
        });
    }

    private void confirmLogout() {
        ProCinemaDialog.showConfirm(
                this,
                "CONTA",
                "Sair da conta?",
                "Deseja desconectar este aparelho e limpar o catálogo local?",
                "Cancelar",
                null,
                "Sair da conta",
                () -> {
                    Toast.makeText(this, "Saindo da conta…", Toast.LENGTH_SHORT).show();
                    ApiClient.prefs(this).edit()
                            .remove("token")
                            .remove("username")
                            .remove("user_note")
                            .remove("expires_at")
                            .remove("pkg_name")
                            .remove("package_id")
                            .remove("tmdb_keys")
                            .remove("omdb_keys")
                            .remove("dual_profiles_json")
                            .remove("active_profile_id")
                            .remove("prof_snap_p1")
                            .remove("prof_snap_p2")
                            .remove("prof_live_p1")
                            .remove("prof_live_p2")
                            .remove("prof_avatar_p1")
                            .remove("prof_avatar_p2")
                            .remove("single_profile_name")
                            .remove("single_profile_color")
                            .putBoolean("loaded_0", false)
                            .putBoolean("loaded_1", false)
                            .putBoolean("loaded_2", false)
                            .apply();
                    HomeActivity.resetSessionFlags();
                    TmdbClient.cancelPendingCategory();
                    CatalogDb.get(this).clearAllAsync(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Intent i = new Intent(this, LoginActivity.class);
                        i.putExtra("force_login", true);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        startActivity(i);
                        finish();
                    });
                }
        );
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void showAboutDialog() {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.parseColor("#E605070C")));
        }

        FrameLayout root = new FrameLayout(this);
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(34), dp(30), dp(34), dp(30));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.parseColor("#0D1320"));
        cbg.setCornerRadius(dp(20));
        cbg.setStroke(dp(1), Color.parseColor("#38E8BC66"));
        card.setBackground(cbg);

        // Esquerda: texto editorial
        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView eye = new TextView(this);
        eye.setText("SOBRE O SISTEMA SURUBIM");
        eye.setTextColor(Color.parseColor("#E8BC66"));
        eye.setTextSize(11f);
        eye.setTypeface(Typeface.DEFAULT_BOLD);
        eye.setLetterSpacing(0.14f);
        infoCol.addView(eye);

        TextView title = new TextView(this);
        title.setText("Conheça quem faz o seu cinema");
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(21f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(8), 0, dp(10));
        infoCol.addView(title);

        TextView desc = new TextView(this);
        desc.setText("Aponte a câmera do celular para o código ao lado para conhecer nossa história, novidades e canais oficiais.");
        desc.setTextColor(Color.parseColor("#94A3B8"));
        desc.setTextSize(13.5f);
        desc.setLineSpacing(dp(3), 1f);
        infoCol.addView(desc);

        TextView ver = new TextView(this);
        ver.setText((ProUpdaterHelper.isBetaApp(this) ? "SURUBIM TV Pro Beta · v" : "SURUBIM TV Pro · v") + AppUpdater.installedVersionName(this));
        ver.setTextColor(Color.parseColor("#CBD5E1"));
        ver.setTextSize(11.5f);
        ver.setTypeface(Typeface.DEFAULT_BOLD);
        ver.setPadding(0, dp(14), 0, dp(18));
        infoCol.addView(ver);

        TextView btnClose = makeRightButton("Fechar", true);
        btnClose.setOnClickListener(v -> { try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) {} });
        infoCol.addView(btnClose, new LinearLayout.LayoutParams(dp(148), dp(40)));

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.rightMargin = dp(28);
        card.addView(infoCol, ilp);

        // Direita: mini QR Code estilizado com moldura dourada
        LinearLayout qrCol = new LinearLayout(this);
        qrCol.setOrientation(LinearLayout.VERTICAL);
        qrCol.setGravity(Gravity.CENTER_HORIZONTAL);
        qrCol.setPadding(dp(14), dp(14), dp(14), dp(12));
        GradientDrawable qbg = new GradientDrawable();
        qbg.setColor(Color.parseColor("#14E8BC66"));
        qbg.setCornerRadius(dp(16));
        qbg.setStroke(dp(1), Color.parseColor("#44E8BC66"));
        qrCol.setBackground(qbg);

        ImageView qrImg = new ImageView(this);
        qrImg.setImageResource(R.drawable.qr_sobre_surubim);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrCol.addView(qrImg, new LinearLayout.LayoutParams(dp(156), dp(156)));

        TextView qrCap = new TextView(this);
        qrCap.setText("Aponte a câmera");
        qrCap.setTextColor(Color.parseColor("#F6DA93"));
        qrCap.setTextSize(11.5f);
        qrCap.setTypeface(Typeface.DEFAULT_BOLD);
        qrCap.setGravity(Gravity.CENTER);
        qrCap.setPadding(0, dp(9), 0, 0);
        qrCol.addView(qrCap);

        TextView qrUrl = new TextView(this);
        qrUrl.setText("surubim-online.vercel.app");
        qrUrl.setTextColor(Color.parseColor("#7C8BA1"));
        qrUrl.setTextSize(11f);
        qrUrl.setGravity(Gravity.CENTER);
        qrUrl.setPadding(0, dp(2), 0, 0);
        qrCol.addView(qrUrl);

        card.addView(qrCol, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(card, new FrameLayout.LayoutParams(dp(610), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dlg.setContentView(root);
        if (isFinishing() || isDestroyed()) return;
        try { dlg.show(); } catch (Throwable ignored) { return; }
        btnClose.requestFocus();
    }


    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            ImageLoader.trimMemoryIfInitialized();
            ProCinemaHomeHelper.trimMemoryCaches();
            TmdbClient.trimMemoryCaches();
            AvatarCatalog.trimMemoryCaches();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.trimMemoryIfInitialized();
        ProCinemaHomeHelper.trimMemoryCaches();
        TmdbClient.trimMemoryCaches();
        AvatarCatalog.trimMemoryCaches();
    }
}
