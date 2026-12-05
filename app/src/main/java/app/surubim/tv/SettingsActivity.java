package app.surubim.tv;

import android.app.AlertDialog;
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

public class SettingsActivity extends AppCompatActivity {
    private static final String[] ASPECT_LABELS = {"Ajustar (padrão)", "Preencher tela", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido (Baixa RAM)", "Equilibrado", "Alto (Mais estável)"};

    private TextView valAspect, valBuffer, valAutoNext, valHideAdult, valPin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(44), dp(26), dp(44), dp(26));

        // Cabeçalho
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, dp(20));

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
        blp.rightMargin = dp(16);
        top.addView(btnBack, blp);

        TextView title = new TextView(this);
        title.setText("Configurações");
        title.setTextColor(Color.parseColor("#F2F4F8"));
        title.setTextSize(22);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        top.addView(title);
        root.addView(top);

        // Corpo em 2 colunas: Opções de Streaming (esquerda) + Conta & Sistema (direita)
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(cols, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ScrollView leftScroll = new ScrollView(this);
        leftScroll.setVerticalScrollBarEnabled(false);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        leftScroll.addView(left, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.35f);
        llp.rightMargin = dp(24);
        cols.addView(leftScroll, llp);

        // Seção Reprodutor
        left.addView(makeSectionTitle("REPRODUTOR DE VÍDEO"));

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
        left.addView(makeSectionTitle("CONTEÚDO E CONTROLE PARENTAL"));

        View rAdult = addOptionRow(left, "Bloqueio Adulto (+18) com PIN", "Bloqueia categorias, canais, filmes, séries e animes +18/nudez (só libera com PIN)", v -> handleToggleAdult());
        valHideAdult = (TextView) rAdult.getTag();

        View rPin = addOptionRow(left, "PIN do Controle Parental", "Definir, alterar ou remover o PIN de 4 dígitos", v -> handleManagePin());
        valPin = (TextView) rPin.getTag();

        // Seção Catálogo e Cache
        left.addView(makeSectionTitle("CATÁLOGO E ARMAZENAMENTO"));

        final android.widget.TextView[] tvCodeSubRef = new android.widget.TextView[1];
        View tvCodeRow = addActionRow(left, "Vincular celular (código da TV)", "Carregando código de 6 dígitos...", "Novo código", v -> {
            if (tvCodeSubRef[0] != null) tvCodeSubRef[0].setText("Gerando novo código...");
            CloudSyncHelper.fetchTvCodeAsync(this, true, code -> {
                if (tvCodeSubRef[0] != null) {
                    tvCodeSubRef[0].setText(code.isEmpty() ? "Sem conexão com o servidor" : ("Código: " + code + "  ·  Digite no app Android em Perfil → Vincular TV"));
                }
            });
        });
        if (tvCodeRow instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) tvCodeRow;
            if (vg.getChildCount() > 0 && vg.getChildAt(0) instanceof android.view.ViewGroup) {
                android.view.ViewGroup col = (android.view.ViewGroup) vg.getChildAt(0);
                if (col.getChildCount() > 1 && col.getChildAt(1) instanceof android.widget.TextView) {
                    tvCodeSubRef[0] = (android.widget.TextView) col.getChildAt(1);
                }
            }
        }
        CloudSyncHelper.fetchTvCodeAsync(this, false, code -> {
            if (tvCodeSubRef[0] != null) {
                tvCodeSubRef[0].setText(code.isEmpty() ? "Toque em Novo código para gerar" : ("Código: " + code + "  ·  Digite no app Android em Perfil → Vincular TV"));
            }
        });
        addActionRow(left, "Atualizar catálogo", "Atualiza em segundo plano sem interromper o uso", "Atualizar", v -> {
            ProCinemaHomeHelper.startSilentCatalogUpdate(this, true);
        });

        addActionRow(left, "Limpar cache de capas", "Libera espaço em disco removendo imagens em cache", "Limpar", v -> {
            clearImageCache();
            Toast.makeText(this, "Cache de imagens limpo.", Toast.LENGTH_SHORT).show();
        });

        // Coluna direita: Conta & Aplicativo
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rPanelBg = new GradientDrawable(); rPanelBg.setColor(Color.parseColor("#0D1320")); rPanelBg.setCornerRadius(dp(16)); rPanelBg.setStroke(dp(1), Color.parseColor("#20FFFFFF")); right.setBackground(rPanelBg);
        right.setPadding(dp(24), dp(22), dp(24), dp(22));
        cols.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));

        TextView accHead = new TextView(this);
        accHead.setText("CONTA E SISTEMA");
        accHead.setTextColor(Color.parseColor("#E2E8F0"));
        accHead.setTextSize(11);
        accHead.setLetterSpacing(0.15f);
        accHead.setTypeface(Typeface.DEFAULT_BOLD);
        accHead.setPadding(0, 0, 0, dp(12));
        right.addView(accHead);

        SharedPreferences sp = ApiClient.prefs(this);
        ProfileManager.Profile activeProf = ProfileManager.getActiveDisplayProfile(this);
        if (activeProf != null) {
            addInfoLine(right, "Perfil", activeProf.name);
        }
        addInfoLine(right, "Usuário", sp.getString("username", "-"));
        addInfoLine(right, "Validade", formatExpiry(sp.getString("expires_at", "")));
        addInfoLine(right, "Versão do app", "v" + AppUpdater.installedVersionName(this) + " (build " + AppUpdater.installedVersionCode(this) + ")");
        addInfoLine(right, "Dispositivo", ApiClient.deviceName());

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#22293A"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(14);
        dlp.bottomMargin = dp(14);
        right.addView(div, dlp);

        if (!ProfileManager.getDisplayProfiles(this).isEmpty()) {
            String profBtnLabel = ProfileManager.hasDualProfiles(this) ? "Trocar perfil" : "Selecionar / editar perfil";
            TextView btnSwitchProf = makeRightButton(profBtnLabel, false);
            btnSwitchProf.setOnClickListener(v -> ProfilePickerHelper.showPickerDialog(this, this::recreate));
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
            splp.bottomMargin = dp(10);
            right.addView(btnSwitchProf, splp);
        }

        TextView btnAbout = makeRightButton("Sobre nós", false);
        btnAbout.setOnClickListener(v -> showAboutDialog());
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        ablp.bottomMargin = dp(10);
        right.addView(btnAbout, ablp);

        TextView btnUpd = makeRightButton("Verificar atualização do app", true);
        btnUpd.setOnClickListener(v -> ProUpdaterHelper.checkManual(this));
        right.addView(btnUpd, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));

        TextView btnLogout = makeRightButton("Sair da conta", false);
        btnLogout.setOnClickListener(v -> confirmLogout());
        LinearLayout.LayoutParams lolp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        lolp.topMargin = dp(10);
        right.addView(btnLogout, lolp);

        setContentView(root);
        refreshValues();
        firstRow.requestFocus();
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#E2E8F0"));
        tv.setTextSize(11);
        tv.setLetterSpacing(0.15f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(4), dp(14), 0, dp(8));
        return tv;
    }

    private View addOptionRow(LinearLayout parent, String title, String sub, View.OnClickListener click) {
        return addActionRow(parent, title, sub, "", click);
    }

    private View addActionRow(LinearLayout parent, String title, String sub, String rightText, View.OnClickListener click) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));
        row.setFocusable(true);
        row.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);
        final Runnable paintRow = () -> {
            boolean f = row.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(12));
            g.setColor(Color.parseColor(f ? "#24FFFFFF" : "#101624"));
            g.setStroke(dp(f ? 2 : 1), Color.parseColor(f ? "#F1F5F9" : "#1CFFFFFF"));
            row.setBackground(g);
        };
        paintRow.run();
        row.setOnFocusChangeListener((v, has) -> paintRow.run());
        row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(Color.parseColor("#F2F4F8"));
        tvT.setTextSize(14);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(sub);
        tvS.setTextColor(Color.parseColor("#7D879A"));
        tvS.setTextSize(12);
        tvS.setPadding(0, dp(2), 0, 0);
        texts.addView(tvS);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvVal = new TextView(this);
        tvVal.setText(rightText);
        tvVal.setTextColor(Color.parseColor("#E2E8F0"));
        tvVal.setTextSize(13);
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
        row.setPadding(0, dp(4), 0, dp(4));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Color.parseColor("#7D879A"));
        l.setTextSize(13);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Color.parseColor("#E6EAF2"));
        v.setTextSize(13);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));

        parent.addView(row);
    }

    private TextView makeRightButton(String label, final boolean primary) {
        final TextView btn = new TextView(this);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(13.5f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setFocusable(true);
        btn.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btn.setDefaultFocusHighlightEnabled(false);
        final Runnable paintBtn = () -> {
            boolean f = btn.hasFocus();
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(10));
            if (primary) {
                g.setColor(Color.parseColor(f ? "#FFFFFF" : "#263145"));
                g.setStroke(dp(1), Color.parseColor(f ? "#FFFFFF" : "#44FFFFFF"));
                btn.setTextColor(Color.parseColor(f ? "#05070C" : "#F8FAFC"));
            } else {
                g.setColor(Color.parseColor(f ? "#EF4444" : "#18FFFFFF"));
                g.setStroke(dp(1), Color.parseColor(f ? "#FFFFFF" : "#33FCA5A5"));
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

    private void showCinemaPinModal(String title, String message, String confirmLabel, final java.util.function.Consumer<String> onConfirm) {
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
            if (onConfirm != null) onConfirm.accept(val);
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
        dlg.show();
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
                            .remove("dual_profiles_json")
                            .remove("active_profile_id")
                            .remove("prof_snap_p1")
                            .remove("prof_snap_p2")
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
        eye.setTextSize(10.5f);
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
        qrUrl.setTextSize(9.5f);
        qrUrl.setGravity(Gravity.CENTER);
        qrUrl.setPadding(0, dp(2), 0, 0);
        qrCol.addView(qrUrl);

        card.addView(qrCol, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(card, new FrameLayout.LayoutParams(dp(610), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dlg.setContentView(root);
        dlg.show();
        btnClose.requestFocus();
    }

}
