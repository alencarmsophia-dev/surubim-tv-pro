package app.surubim.tv;

import java.lang.ref.WeakReference;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * TELA 2 (TV Pro Beta) — Editar perfil (estilo nativo Netflix OLED #000000):
 * - Split horizontal 10-foot:
 *   Esquerda: Avatar grande (136dp) + quadradinho branco com lápis preto (abre TELA 3) + Nome (#262626) + Salvar/Cancelar
 *   Direita: Lista vertical de cards nativos (#161618, raio 12dp, foco branco 2dp + #242426):
 *     Ícone do perfil, Sincronização na conta, Cor de destaque (ciclo D-Pad), Modo Kids / Classificação
 * - 100% API 21 safe e D-Pad determinístico sem vazamentos.
 */
public class ProfileEditActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID = "profile_id";
    private static final int REQ_PICK_ICON = 4192;
    private static WeakReference<Runnable> pendingOnSavedRef;

    private static final String[] COLOR_KEYS = { "gold", "sapphire", "emerald", "ruby", "amethyst" };

    public static void launch(Activity from, String profileId, Runnable onSaved) {
        if (from == null || from.isFinishing() || from.isDestroyed()) return;
        pendingOnSavedRef = (onSaved != null) ? new WeakReference<>(onSaved) : null;
        Intent it = new Intent(from, ProfileEditActivity.class);
        it.putExtra(EXTRA_PROFILE_ID, profileId != null ? profileId : "p1");
        from.startActivity(it);
        try {
            from.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable ignored) {}
    }

    private String profileId;
    private ProfileManager.Profile targetProfile;
    private String selectedAvatar;
    private String selectedColor;
    private boolean saving = false;

    private ProfilePickerHelper.AvatarCrestView previewAvatar;
    private EditText etName;
    private TextView tvIconSubtitle;
    private TextView tvSyncSubtitle;
    private TextView tvColorSubtitle;
    private View avatarFocusBox;
    private View firstCardView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        profileId = getIntent() != null ? getIntent().getStringExtra(EXTRA_PROFILE_ID) : null;
        if (profileId == null || profileId.trim().isEmpty()) {
            ProfileManager.Profile active = ProfileManager.getActiveProfile(this);
            profileId = active != null ? active.id : "p1";
        }

        targetProfile = findProfile(profileId);
        if (targetProfile == null) {
            finish();
            return;
        }

        selectedAvatar = targetProfile.avatar != null && !targetProfile.avatar.isEmpty()
                ? targetProfile.avatar
                : (targetProfile.isKids ? "orig:panda" : "orig:leao");
        selectedColor = targetProfile.isKids ? "kids"
                : (targetProfile.color != null && !targetProfile.color.isEmpty() ? targetProfile.color : "gold");

        setContentView(buildUi());
        if (firstCardView != null) firstCardView.requestFocus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) {
            pendingOnSavedRef = null;
        }
    }

    @Override
    public void finish() {
        super.finish();
        try {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_ICON && resultCode == RESULT_OK && data != null) {
            String picked = data.getStringExtra(ProfileIconPickerActivity.EXTRA_SELECTED_AVATAR);
            if (picked != null && !picked.trim().isEmpty()) {
                String clean = picked.trim();
                if (targetProfile != null && targetProfile.isKids && !AvatarCatalog.isKidsSafe(clean)) {
                    clean = "orig:panda";
                }
                selectedAvatar = clean;
                refreshPreview();
            }
        }
    }

    private ProfileManager.Profile findProfile(String id) {
        for (ProfileManager.Profile p : ProfileManager.getDisplayProfiles(this)) {
            if (p.id.equals(id)) return p;
        }
        return ProfileManager.getActiveProfile(this);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#000000"));
        root.setPadding(dp(48), dp(28), dp(48), dp(28));

        // ==================== TOP BAR ====================
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(0, 0, 0, dp(22));

        FrameLayout btnBack = new FrameLayout(this);
        btnBack.setFocusable(true);
        btnBack.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) btnBack.setDefaultFocusHighlightEnabled(false);
        GradientDrawable backBg = new GradientDrawable();
        backBg.setColor(Color.parseColor("#161618"));
        backBg.setCornerRadius(dp(10));
        btnBack.setBackground(backBg);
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
        tvTitle.setText("Editar perfil");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(23f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.leftMargin = dp(16);
        topBar.addView(tvTitle, tLp);

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ==================== SPLIT HORIZONTAL ====================
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);
        split.setGravity(Gravity.TOP);
        split.setClipChildren(false);
        split.setClipToPadding(false);

        // COLUNA ESQUERDA (300dp): Avatar + Quadradinho Branco + Nome + Salvar/Cancelar
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setGravity(Gravity.CENTER_HORIZONTAL);
        leftCol.setClipChildren(false);
        leftCol.setClipToPadding(false);

        final FrameLayout avBox = new FrameLayout(this);
        avBox.setFocusable(true);
        avBox.setClickable(true);
        avBox.setClipChildren(false);
        avBox.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 26) avBox.setDefaultFocusHighlightEnabled(false);
        avatarFocusBox = avBox;

        previewAvatar = new ProfilePickerHelper.AvatarCrestView(this, selectedColor, targetProfile.name, selectedAvatar);
        avBox.addView(previewAvatar, new FrameLayout.LayoutParams(dp(136), dp(136), Gravity.CENTER));

        // Quadradinho branco (#FFFFFF, raio 6dp) com lápis preto no canto inferior direito
        FrameLayout badge = new FrameLayout(this);
        GradientDrawable bGd = new GradientDrawable();
        bGd.setColor(Color.WHITE);
        bGd.setCornerRadius(dp(6));
        badge.setBackground(bGd);
        ImageView ivPen = new ImageView(this);
        ivPen.setImageResource(R.drawable.ic_edit_pencil_24);
        ivPen.setColorFilter(Color.BLACK);
        badge.addView(ivPen, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                dp(32), dp(32), Gravity.BOTTOM | Gravity.END);
        badgeLp.rightMargin = dp(8);
        badgeLp.bottomMargin = dp(8);
        avBox.addView(badge, badgeLp);

        final View avRing = new View(this);
        GradientDrawable avRingGd = new GradientDrawable();
        avRingGd.setColor(Color.TRANSPARENT);
        avRingGd.setCornerRadius(dp(15));
        avRingGd.setStroke(dp(3), Color.WHITE);
        avRing.setBackground(avRingGd);
        avRing.setAlpha(0f);
        avBox.addView(avRing, new FrameLayout.LayoutParams(dp(144), dp(144), Gravity.CENTER));

        avBox.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.06f : 1.0f).scaleY(has ? 1.06f : 1.0f).setDuration(150L).start();
            avRing.animate().alpha(has ? 1f : 0f).setDuration(140L).start();
        });
        avBox.setOnClickListener(v -> openIconPicker());
        leftCol.addView(avBox, new LinearLayout.LayoutParams(dp(146), dp(146)));

        // Caixa de nome (#262626)
        etName = new EditText(this);
        etName.setText(targetProfile.name);
        etName.setHint("Nome do perfil");
        etName.setHintTextColor(Color.parseColor("#8E8E93"));
        etName.setTextColor(Color.WHITE);
        etName.setTextSize(16f);
        etName.setSingleLine(true);
        etName.setGravity(Gravity.CENTER);
        etName.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(18) });
        etName.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (Build.VERSION.SDK_INT >= 26) etName.setDefaultFocusHighlightEnabled(false);
        styleInput(etName, false);
        etName.setOnFocusChangeListener((v, has) -> styleInput(etName, has));
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(dp(260), dp(48));
        etLp.topMargin = dp(18);
        leftCol.addView(etName, etLp);

        // Botões Salvar (Branco quando focado) e Cancelar (#262626)
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(16);

        TextView btnSave = buildTvButton("Salvar", true);
        btnSave.setOnClickListener(v -> saveAndExit());
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        sLp.rightMargin = dp(10);
        btnRow.addView(btnSave, sLp);

        TextView btnCancel = buildTvButton("Cancelar", false);
        btnCancel.setOnClickListener(v -> finish());
        btnRow.addView(btnCancel, new LinearLayout.LayoutParams(0, dp(44), 1f));

        leftCol.addView(btnRow, brLp);

        LinearLayout.LayoutParams lColLp = new LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT);
        lColLp.rightMargin = dp(38);
        split.addView(leftCol, lColLp);

        // COLUNA DIREITA: Cards nativos estilo Netflix (#161618, raio 12dp)
        ScrollView rightScroll = new ScrollView(this);
        rightScroll.setVerticalScrollBarEnabled(false);

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(4), dp(4), dp(4), dp(12));

        boolean cloudAvailable = isCloudAvailable();

        // Card 1: Ícone do perfil -> abre TELA 3
        LinearLayout cardIcon = buildTvSettingCard(
                R.drawable.ic_profile_avatar_24,
                "Ícone do perfil",
                AvatarCatalog.labelFor(selectedAvatar),
                true,
                v -> openIconPicker()
        );
        tvIconSubtitle = (TextView) cardIcon.getTag();
        firstCardView = cardIcon;
        int rightColId = View.generateViewId();
        cardIcon.setId(rightColId);
        avBox.setNextFocusRightId(rightColId);
        etName.setNextFocusRightId(rightColId);
        btnCancel.setNextFocusRightId(rightColId);
        rightCol.addView(cardIcon, cardLp(0));

        // Card 2: Sincronização na conta
        LinearLayout cardSync = buildTvSettingCard(
                R.drawable.ic_cloud_sync_24,
                "Sincronização na conta",
                cloudAvailable ? "Sincronizado na TV e no celular" : "Salvo localmente nesta TV",
                cloudAvailable,
                v -> {
                    if (!cloudAvailable) {
                        Toast.makeText(this, "Entre na sua conta para sincronizar em outros aparelhos", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (tvSyncSubtitle != null) tvSyncSubtitle.setText("Sincronizando...");
                    CloudSyncHelper.updateProfileRemoteAsync(this, targetProfile.id, currentNameText(), targetProfile.isKids ? "kids" : selectedColor, selectedAvatar, ok -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (tvSyncSubtitle != null) {
                            tvSyncSubtitle.setText(ok ? "Sincronizado na TV e no celular" : "Sem conexão · salvo localmente");
                        }
                        Toast.makeText(this, ok ? "Perfil sincronizado na conta" : "Sem conexão no momento · salvo nesta TV", Toast.LENGTH_SHORT).show();
                    });
                }
        );
        tvSyncSubtitle = (TextView) cardSync.getTag();
        rightCol.addView(cardSync, cardLp(10));

        // Card 3: Cor de destaque (cicla entre as 5 cores com 1 clique no OK)
        if (!targetProfile.isKids) {
            LinearLayout cardColor = buildTvSettingCard(
                    R.drawable.ic_palette_24,
                    "Cor de destaque",
                    colorLabel(selectedColor) + " · Pressione OK para alternar",
                    true,
                    v -> {
                        int next = 0;
                        for (int i = 0; i < COLOR_KEYS.length; i++) {
                            if (COLOR_KEYS[i].equals(selectedColor)) {
                                next = (i + 1) % COLOR_KEYS.length;
                                break;
                            }
                        }
                        selectedColor = COLOR_KEYS[next];
                        refreshPreview();
                    }
            );
            tvColorSubtitle = (TextView) cardColor.getTag();
            rightCol.addView(cardColor, cardLp(10));
        }

        // Card 4: Modo Kids / Classificação
        LinearLayout cardKids = buildTvSettingCard(
                R.drawable.ic_kids_shield_24,
                targetProfile.isKids ? "Modo Kids blindado" : "Classificação etária",
                targetProfile.isKids
                        ? "Somente animações e conteúdo livre para crianças"
                        : "Acesso ao catálogo completo da conta",
                false,
                v -> Toast.makeText(this,
                        targetProfile.isKids
                                ? "Este perfil exibe apenas conteúdo infantil seguro"
                                : "Perfil adulto com acesso completo ao catálogo",
                        Toast.LENGTH_SHORT).show()
        );
        rightCol.addView(cardKids, cardLp(10));

        rightScroll.addView(rightCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        split.addView(rightScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        root.addView(split, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void styleInput(EditText et, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(focused ? "#303033" : "#262626"));
        bg.setCornerRadius(dp(8));
        if (focused) bg.setStroke(dp(2), Color.WHITE);
        et.setBackground(bg);
    }

    private TextView buildTvButton(String text, boolean primary) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(14.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        Runnable applyStyle = () -> {
            boolean has = tv.hasFocus();
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(8));
            if (has) {
                bg.setColor(Color.WHITE);
                tv.setTextColor(Color.BLACK);
            } else {
                bg.setColor(Color.parseColor(primary ? "#2C2C2E" : "#1C1C1E"));
                tv.setTextColor(Color.WHITE);
            }
            tv.setBackground(bg);
        };
        applyStyle.run();
        tv.setOnFocusChangeListener((v, has) -> applyStyle.run());
        return tv;
    }

    private LinearLayout.LayoutParams cardLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout buildTvSettingCard(int iconRes, String title, String subtitle, boolean showChevron, View.OnClickListener onClick) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(18), dp(15), dp(16), dp(15));
        card.setFocusable(true);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);

        Runnable styleCard = () -> {
            boolean has = card.hasFocus();
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(has ? "#242426" : "#161618"));
            bg.setCornerRadius(dp(12));
            if (has) bg.setStroke(dp(2), Color.WHITE);
            card.setBackground(bg);
        };
        styleCard.run();

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.WHITE);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        iLp.rightMargin = dp(16);
        card.addView(iv, iLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(Color.WHITE);
        tvT.setTextSize(15.5f);
        tvT.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(subtitle);
        tvS.setTextColor(Color.parseColor("#9E9EA3"));
        tvS.setTextSize(13f);
        tvS.setPadding(0, dp(2), 0, 0);
        texts.addView(tvS);

        card.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.setTag(tvS);

        if (showChevron) {
            ImageView chev = new ImageView(this);
            chev.setImageResource(R.drawable.ic_chevron_right_24);
            chev.setColorFilter(Color.parseColor("#9E9EA3"));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(20), dp(20));
            cLp.leftMargin = dp(8);
            card.addView(chev, cLp);
        }

        card.setOnFocusChangeListener((v, has) -> styleCard.run());
        card.setOnKeyListener((v, keyCode, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT && avatarFocusBox != null) {
                avatarFocusBox.requestFocus();
                return true;
            }
            return false;
        });
        if (onClick != null) card.setOnClickListener(onClick);
        return card;
    }

    private void openIconPicker() {
        Intent it = new Intent(this, ProfileIconPickerActivity.class);
        it.putExtra(ProfileIconPickerActivity.EXTRA_PROFILE_ID, profileId);
        it.putExtra(ProfileIconPickerActivity.EXTRA_CURRENT_AVATAR, selectedAvatar);
        it.putExtra(ProfileIconPickerActivity.EXTRA_CURRENT_COLOR, selectedColor);
        it.putExtra(ProfileIconPickerActivity.EXTRA_PROFILE_NAME, currentNameText());
        it.putExtra(ProfileIconPickerActivity.EXTRA_KIDS_ONLY, targetProfile.isKids);
        startActivityForResult(it, REQ_PICK_ICON);
        try {
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable ignored) {}
    }

    private String currentNameText() {
        String s = etName != null && etName.getText() != null ? etName.getText().toString().trim() : "";
        return s.isEmpty() ? targetProfile.name : s;
    }

    private void refreshPreview() {
        if (previewAvatar != null) {
            previewAvatar.update(selectedColor, currentNameText(), selectedAvatar);
        }
        if (tvIconSubtitle != null) {
            tvIconSubtitle.setText(AvatarCatalog.labelFor(selectedAvatar));
        }
        if (tvColorSubtitle != null) {
            tvColorSubtitle.setText(colorLabel(selectedColor) + " · Pressione OK para alternar");
        }
    }

    private void saveAndExit() {
        if (saving) return;
        String nm = etName != null && etName.getText() != null ? etName.getText().toString().trim() : "";
        if (nm.isEmpty()) nm = targetProfile.name;

        saving = true;
        final String finalColor = targetProfile.isKids ? "kids" : selectedColor;
        if (targetProfile.isKids && !AvatarCatalog.isKidsSafe(selectedAvatar)) selectedAvatar = "orig:panda";
        ProfileManager.updateProfileLocal(this, targetProfile.id, nm, finalColor, selectedAvatar);
        AvatarCatalog.recordHistory(this, targetProfile.id, selectedAvatar);
        if (isCloudAvailable()) {
            CloudSyncHelper.updateProfileRemoteAsync(this, targetProfile.id, nm, finalColor, selectedAvatar, null);
        }

        Runnable cb = pendingOnSavedRef != null ? pendingOnSavedRef.get() : null;
        pendingOnSavedRef = null;
        if (cb != null) {
            try { cb.run(); } catch (Throwable ignored) {}
        }

        Toast.makeText(this,
                isCloudAvailable() ? "Perfil salvo e sincronizado" : "Perfil salvo",
                Toast.LENGTH_SHORT).show();
        finish();
    }

    private static String colorLabel(String key) {
        if ("sapphire".equals(key)) return "Safira";
        if ("emerald".equals(key))  return "Esmeralda";
        if ("ruby".equals(key))     return "Rubi";
        if ("amethyst".equals(key)) return "Ametista";
        if ("kids".equals(key))     return "Kids";
        return "Ouro";
    }

    private boolean isCloudAvailable() {
        try {
            String tok = ApiClient.prefs(this).getString("token", "");
            return tok != null && !tok.trim().isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
