package app.surubim.tv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;

public class SettingsActivity extends AppCompatActivity {
    private static final String[] ASPECT_LABELS = {"Ajustar (padrão)", "Preencher tela", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido (Baixa RAM)", "Equilibrado", "Alto (Mais estável)"};

    private TextView valAspect, valBuffer, valAutoNext, valHideAdult, valPin;
    private volatile boolean netDiagBusy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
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
        final boolean isKids = ProfileManager.isKidsMode(this);
        final boolean isBeta = getPackageName() != null && getPackageName().endsWith(".beta");
        final int accent = accentColor();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor(isKids ? "#041524" : "#05070C"));
        root.setPadding(dp(42), dp(22), dp(42), dp(20));

        // Cabeçalho com identidade visual oficial SURUBIM (emblema S dourado + badge de versão)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, dp(16));

        final ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) btnBack.setDefaultFocusHighlightEnabled(false);
        final Runnable paintBack = () -> {
            boolean f = btnBack.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(12));
            g.setColor(f ? accentSoftColor() : Color.parseColor("#101624"));
            g.setStroke(dp(f ? 2 : 1), f ? accent : Color.parseColor("#1E293B"));
            btnBack.setBackground(g);
        };
        paintBack.run();
        btnBack.setOnFocusChangeListener((v, has) -> paintBack.run());
        btnBack.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(40), dp(40));
        blp.rightMargin = dp(14);
        top.addView(btnBack, blp);

        ImageView ivBrand = new ImageView(this);
        ivBrand.setImageResource(R.drawable.ic_brand_s_gold);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(30), dp(30));
        ilp.rightMargin = dp(12);
        top.addView(ivBrand, ilp);

        TextView title = new TextView(this);
        title.setText("Configurações");
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(21f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView brandTag = new TextView(this);
        brandTag.setText((isBeta ? "SURUBIM BETA" : "SURUBIM TV PRO") + "  ·  v" + AppUpdater.installedVersionName(this));
        brandTag.setTextColor(accentTextColor());
        brandTag.setTextSize(11.5f);
        brandTag.setLetterSpacing(0.14f);
        brandTag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandTag.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable tagBg = new GradientDrawable();
        tagBg.setColor(accentSoftColor());
        tagBg.setCornerRadius(dp(99));
        tagBg.setStroke(dp(1), isKids ? Color.parseColor("#4438BDF8") : Color.parseColor("#44E8BC66"));
        brandTag.setBackground(tagBg);
        top.addView(brandTag);

        root.addView(top);

        // Corpo em 2 colunas: Preferências (esquerda) + Conta & Sistema (direita — agora com ScrollView dedicado)
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(cols, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ScrollView leftScroll = new ScrollView(this);
        leftScroll.setFocusable(false);
        leftScroll.setVerticalScrollBarEnabled(false);
        leftScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        leftScroll.setVerticalFadingEdgeEnabled(false);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(0, 0, dp(4), dp(16));
        leftScroll.addView(left, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.32f);
        llp.rightMargin = dp(22);
        cols.addView(leftScroll, llp);

        // Seção Reprodutor
        left.addView(makeSectionTitle("REPRODUTOR DE VÍDEO", true));

        View firstRow = addOptionRow(left, "Proporção padrão da tela", "Formato inicial ao abrir canais, filmes e séries", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            int next = (sp.getInt("pref_aspect", 0) + 1) % 3;
            sp.edit().putInt("pref_aspect", next).apply();
            refreshValues();
        });
        valAspect = (TextView) firstRow.getTag();

        View rBuf = addOptionRow(left, "Perfil de buffer", "Ajuste para internet mais lenta ou TVs com pouca memória", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            int next = (sp.getInt("pref_buffer", 0) + 1) % 3;
            sp.edit().putInt("pref_buffer", next).apply();
            refreshValues();
        });
        valBuffer = (TextView) rBuf.getTag();

        View rNext = addOptionRow(left, "Próximo episódio automático", "Passa para o episódio seguinte ao finalizar o atual", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            boolean next = !sp.getBoolean("pref_auto_next", true);
            sp.edit().putBoolean("pref_auto_next", next).apply();
            refreshValues();
        });
        valAutoNext = (TextView) rNext.getTag();

        // Seção Conteúdo
        left.addView(makeSectionTitle("CONTEÚDO E CONTROLE PARENTAL", false));

        View rAdult = addOptionRow(left, "Bloqueio Adulto (+18) com PIN", "Bloqueia categorias, canais, filmes, séries e animes +18/nudez (só libera com PIN)", v -> handleToggleAdult());
        valHideAdult = (TextView) rAdult.getTag();

        View rPin = addOptionRow(left, "PIN do Controle Parental", "Definir, alterar ou remover o PIN de 4 dígitos", v -> handleManagePin());
        valPin = (TextView) rPin.getTag();

        // Seção Catálogo e Cache
        left.addView(makeSectionTitle("CATÁLOGO E ARMAZENAMENTO", false));

        addActionRow(left, "Controle pelo celular (Wi-Fi)", "Abre o QR Code para enviar vídeos e controlar na mesma rede Wi-Fi", "Abrir QR", v -> {
            HomeActivity.requestOpenPairOnResume = true;
            finish();
        });
        addActionRow(left, "Atualizar catálogo", "Atualize em segundo plano ou recarregue tudo do zero agora", "Atualizar", v -> {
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

        addActionRow(left, "Limpar cache de capas", "Libera espaço em disco removendo imagens em cache", "Limpar", v -> {
            clearImageCache();
            Toast.makeText(this, "Cache de imagens limpo.", Toast.LENGTH_SHORT).show();
        });

        // Seção Rede e Diagnóstico (100% local, peso zero no servidor)
        left.addView(makeSectionTitle("REDE E DIAGNÓSTICO", false));
        final View[] diagRowRef = new View[1];
        diagRowRef[0] = addActionRow(
                left,
                "Testar minha conexão",
                "Verifica Wi-Fi, DNS e estabilidade direto neste aparelho",
                "Testar",
                v -> runLocalConnectionDiagnostic(diagRowRef[0])
        );

        // Coluna direita: Conta & Sistema dentro de ScrollView (nunca corta "Sair da conta" em nenhuma TV!)
        ScrollView rightScroll = new ScrollView(this);
        rightScroll.setFocusable(false);
        rightScroll.setVerticalScrollBarEnabled(false);
        rightScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rightScroll.setVerticalFadingEdgeEnabled(false);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rPanelBg = new GradientDrawable();
        rPanelBg.setColor(Color.parseColor(isKids ? "#071E33" : "#0B101C"));
        rPanelBg.setCornerRadius(dp(16));
        rPanelBg.setStroke(dp(1), Color.parseColor(isKids ? "#2838BDF8" : "#26E8BC66"));
        right.setBackground(rPanelBg);
        right.setPadding(dp(20), dp(16), dp(20), dp(18));

        TextView accHead = new TextView(this);
        accHead.setText("CONTA E SISTEMA");
        accHead.setTextColor(accent);
        accHead.setTextSize(11f);
        accHead.setLetterSpacing(0.16f);
        accHead.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        accHead.setPadding(0, 0, 0, dp(8));
        right.addView(accHead);

        SharedPreferences sp = ApiClient.prefs(this);
        ProfileManager.Profile activeProf = ProfileManager.getActiveDisplayProfile(this);
        if (activeProf != null) {
            LinearLayout profBadge = new LinearLayout(this);
            profBadge.setOrientation(LinearLayout.HORIZONTAL);
            profBadge.setGravity(Gravity.CENTER_VERTICAL);
            profBadge.setPadding(0, dp(2), 0, dp(10));
            ProfilePickerHelper.AvatarCrestView avPreview = new ProfilePickerHelper.AvatarCrestView(
                    this, activeProf.color, activeProf.name, activeProf.avatar);
            LinearLayout.LayoutParams avpLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            avpLp.rightMargin = dp(12);
            profBadge.addView(avPreview, avpLp);
            LinearLayout pMeta = new LinearLayout(this);
            pMeta.setOrientation(LinearLayout.VERTICAL);
            TextView tvPN = new TextView(this);
            tvPN.setText(activeProf.name + (activeProf.isKids ? "  ·  KIDS" : ""));
            tvPN.setTextColor(Color.WHITE);
            tvPN.setTextSize(14.5f);
            tvPN.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pMeta.addView(tvPN);
            TextView tvPA = new TextView(this);
            tvPA.setText(AvatarCatalog.labelFor(activeProf.avatar) + " · Sincronizado na conta");
            tvPA.setTextColor(Color.parseColor("#8A97AD"));
            tvPA.setTextSize(11f);
            pMeta.addView(tvPA);
            profBadge.addView(pMeta);
            right.addView(profBadge);
        }
        addInfoLine(right, "Usuário", sp.getString("username", "-"));
        addInfoLine(right, "Validade", formatExpiry(sp.getString("expires_at", "")));
        addInfoLine(right, "Versão", "v" + AppUpdater.installedVersionName(this) + " · build " + AppUpdater.installedVersionCode(this));
        addInfoLine(right, "Dispositivo", ApiClient.deviceName());

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#1E293B"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(12);
        right.addView(div, dlp);

        TextView btnEditProf = makeRightButton("Editar perfil", 0);
        btnEditProf.setOnClickListener(v -> {
            ProfileManager.Profile ap = ProfileManager.getActiveDisplayProfile(this);
            ProfileEditActivity.launch(this, ap != null ? ap.id : "p1", this::recreate);
        });
        LinearLayout.LayoutParams eplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        eplp.bottomMargin = dp(8);
        right.addView(btnEditProf, eplp);

        if (ProfileManager.hasDualProfiles(this)) {
            TextView btnSwitchProf = makeRightButton("Trocar perfil", 1);
            btnSwitchProf.setOnClickListener(v -> ProfilePickerHelper.showPickerDialog(this, this::recreate));
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
            splp.bottomMargin = dp(8);
            right.addView(btnSwitchProf, splp);
        }

        TextView btnWhatsNew = makeRightButton("Novidades da versão", 1);
        btnWhatsNew.setOnClickListener(v -> ProUpdaterHelper.showWhatsNewNow(this));
        LinearLayout.LayoutParams wnlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        wnlp.bottomMargin = dp(8);
        right.addView(btnWhatsNew, wnlp);

        TextView btnAbout = makeRightButton("Sobre nós", 1);
        btnAbout.setOnClickListener(v -> showAboutDialog());
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        ablp.bottomMargin = dp(8);
        right.addView(btnAbout, ablp);

        TextView btnUpd = makeRightButton("Verificar atualização do app", 2);
        btnUpd.setOnClickListener(v -> ProUpdaterHelper.checkManual(this));
        LinearLayout.LayoutParams uplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        uplp.bottomMargin = dp(8);
        right.addView(btnUpd, uplp);

        TextView btnLogout = makeRightButton("Sair da conta", 0);
        btnLogout.setOnClickListener(v -> confirmLogout());
        right.addView(btnLogout, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        rightScroll.addView(right, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cols.addView(rightScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.92f));

        setContentView(root);
        refreshValues();
        firstRow.requestFocus();
    }

    private TextView makeSectionTitle(String text, boolean first) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(accentColor());
        tv.setTextSize(11f);
        tv.setLetterSpacing(0.16f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(4), dp(first ? 2 : 14), 0, dp(8));
        return tv;
    }

    private View addOptionRow(LinearLayout parent, String title, String sub, View.OnClickListener click) {
        return addActionRow(parent, title, sub, "", click);
    }

    private View addActionRow(LinearLayout parent, String title, String sub, String rightText, View.OnClickListener click) {
        final boolean isKids = ProfileManager.isKidsMode(this);
        final int accent = accentColor();
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(12), dp(18), dp(12));
        row.setFocusable(true);
        row.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);
        final Runnable paintRow = () -> {
            boolean f = row.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(12));
            g.setColor(f
                    ? Color.parseColor(isKids ? "#0E2D4A" : "#1B1810")
                    : Color.parseColor(isKids ? "#071E33" : "#0C121F"));
            g.setStroke(dp(f ? 2 : 1), f ? accent : Color.parseColor("#182235"));
            row.setBackground(g);
        };
        paintRow.run();
        row.setOnFocusChangeListener((v, has) -> paintRow.run());
        row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(Color.parseColor("#F8FAFC"));
        tvT.setTextSize(13.5f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        texts.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(sub);
        tvS.setTextColor(Color.parseColor("#8A96AC"));
        tvS.setTextSize(11.5f);
        tvS.setPadding(0, dp(2), 0, 0);
        texts.addView(tvS);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvVal = new TextView(this);
        tvVal.setText(rightText);
        tvVal.setTextColor(accentTextColor());
        tvVal.setTextSize(12.5f);
        tvVal.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvVal.setPadding(dp(12), 0, 0, 0);
        row.addView(tvVal);
        row.setTag(tvVal);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(row, lp);
        return row;
    }

    private void addInfoLine(LinearLayout parent, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(3), 0, dp(3));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Color.parseColor("#7D879A"));
        l.setTextSize(12.5f);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Color.parseColor("#F1F5F9"));
        v.setTextSize(12.5f);
        v.setSingleLine(true);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f));

        parent.addView(row);
    }

    private TextView makeRightButton(String label, final boolean primary) {
        return makeRightButton(label, primary ? 2 : 1);
    }

    // style: 2 = primary (dourado SURUBIM / azul Kids), 1 = secondary obsidian, 0 = destructive (sair da conta)
    private TextView makeRightButton(String label, final int style) {
        final boolean isKids = ProfileManager.isKidsMode(this);
        final int accent = accentColor();
        final TextView btn = new TextView(this);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setFocusable(true);
        btn.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);
        final Runnable paintBtn = () -> {
            boolean f = btn.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(10));
            if (style == 2) {
                g.setColor(f ? accent : accentSoftColor());
                g.setStroke(dp(f ? 2 : 1), f ? Color.parseColor(isKids ? "#BAE6FD" : "#F7DF98") : accent);
                btn.setTextColor(f ? Color.parseColor("#05070C") : accentTextColor());
            } else if (style == 1) {
                g.setColor(f
                        ? Color.parseColor(isKids ? "#0E2D4A" : "#1B1810")
                        : Color.parseColor(isKids ? "#0A2540" : "#111827"));
                g.setStroke(dp(f ? 2 : 1), f ? accent : Color.parseColor("#1E293B"));
                btn.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#E2E8F0"));
            } else {
                g.setColor(Color.parseColor(f ? "#DC2626" : "#1AEF4444"));
                g.setStroke(dp(f ? 2 : 1), Color.parseColor(f ? "#FCA5A5" : "#44EF4444"));
                btn.setTextColor(Color.parseColor(f ? "#FFFFFF" : "#FCA5A5"));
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

        valAspect.setText(ASPECT_LABELS[asp]);
        valBuffer.setText(BUFFER_LABELS[buf]);
        valAutoNext.setText(autoNext ? "Ativado" : "Desativado");
        valHideAdult.setText(hideAdult ? "Ativado" : "Desativado");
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
        bOk.setOnClickListener(v -> {
            String val = et.getText().toString().trim();
            dlg.dismiss();
            if (onConfirm != null) onConfirm.onConfirm(val);
        });
        btns.addView(bOk, new LinearLayout.LayoutParams(0, dp(42), 1f));

        TextView bCancel = makeRightButton("Cancelar", false);
        bCancel.setOnClickListener(v -> dlg.dismiss());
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
        final TextView tvVal = (row.getTag() instanceof TextView) ? (TextView) row.getTag() : null;
        TextView subFound = null;
        if (row instanceof LinearLayout && ((LinearLayout) row).getChildCount() > 0) {
            View c0 = ((LinearLayout) row).getChildAt(0);
            if (c0 instanceof LinearLayout && ((LinearLayout) c0).getChildCount() > 1) {
                View c1 = ((LinearLayout) c0).getChildAt(1);
                if (c1 instanceof TextView) subFound = (TextView) c1;
            }
        }
        final TextView tvSub = subFound;
        if (tvVal != null) tvVal.setText("Testando…");
        if (tvSub != null) tvSub.setText("Medindo resposta da internet e DNS direto na TV…");

        AppExecutors.io(() -> {
            final String[] targets = new String[] {
                    "https://clients3.google.com/generate_204",
                    "https://1.1.1.1/cdn-cgi/trace",
                    "https://www.gstatic.com/generate_204"
            };
            int okCount = 0;
            long totalMs = 0L;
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
                    if (code >= 200 && code < 400) {
                        okCount++;
                        totalMs += Math.max(1L, android.os.SystemClock.elapsedRealtime() - t0);
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Exception ignored) {}
                    }
                }
            }

            final int fOk = okCount;
            final int avgMs = okCount > 0 ? (int) Math.round(totalMs / (double) okCount) : 0;
            runOnUiThread(() -> {
                netDiagBusy = false;
                if (isFinishing() || isDestroyed()) return;
                if (fOk == 0) {
                    if (tvVal != null) tvVal.setText("Sem sinal");
                    if (tvSub != null) tvSub.setText("❌ Sem acesso à internet ou DNS travado — reinicie o roteador.");
                    Toast.makeText(this, "Sem acesso à internet na TV. Reinicie o roteador.", Toast.LENGTH_LONG).show();
                } else if (fOk < targets.length || avgMs > 380) {
                    if (tvVal != null) tvVal.setText(avgMs + " ms");
                    if (tvSub != null) tvSub.setText("⚠️ Wi-Fi oscilando (" + avgMs + " ms · " + fOk + "/3) — aproxime o roteador ou use cabo.");
                    Toast.makeText(this, "Wi-Fi oscilando (" + avgMs + " ms).", Toast.LENGTH_LONG).show();
                } else {
                    if (tvVal != null) tvVal.setText(avgMs + " ms");
                    if (tvSub != null) tvSub.setText("✅ Internet ótima (" + avgMs + " ms) — se algum canal travar, avise o suporte.");
                    Toast.makeText(this, "Conexão ótima (" + avgMs + " ms) ✓", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void clearImageCache() {
        AppExecutors.io(() -> {
            try {
                ProCinemaHomeHelper.clearHdCache(this);
                TmdbClient.clearLogoCache(this);
                File dir = new File(getCacheDir(), "img_cache");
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
        ver.setText("SURUBIM TV Pro · v" + AppUpdater.installedVersionName(this));
        ver.setTextColor(Color.parseColor("#CBD5E1"));
        ver.setTextSize(11.5f);
        ver.setTypeface(Typeface.DEFAULT_BOLD);
        ver.setPadding(0, dp(14), 0, dp(18));
        infoCol.addView(ver);

        TextView btnClose = makeRightButton("Fechar", true);
        btnClose.setOnClickListener(v -> dlg.dismiss());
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

}
