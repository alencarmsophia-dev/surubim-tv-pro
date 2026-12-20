package app.surubim.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Tela nativa dedicada de Edição de Perfil para Android TV / Fire TV (100% D-Pad determinístico).
 * Painel esquerdo: preview quadrado arredondado, nome, cor, status de sincronização e Salvar/Cancelar.
 * Painel direito: prateleiras de avatares (Originais SURUBIM + Séries TMDB + Animações Kids).
 */
public class ProfileEditActivity extends AppCompatActivity {

    public static final String EXTRA_PROFILE_ID = "profile_id";
    private static Runnable pendingOnSaved;

    public static void launch(Activity from, String profileId, Runnable onSaved) {
        if (from == null) return;
        pendingOnSaved = onSaved;
        Intent it = new Intent(from, ProfileEditActivity.class);
        if (profileId != null && !profileId.isEmpty()) {
            it.putExtra(EXTRA_PROFILE_ID, profileId);
        }
        from.startActivity(it);
    }

    private ProfileManager.Profile targetProfile;
    private String selectedAvatar;
    private String selectedColor;
    private EditText etName;
    private ProfilePickerHelper.AvatarCrestView previewAvatar;
    private TextView tvAvatarCaption;
    private TextView btnSave;
    private TextView btnCancel;
    private final List<AvatarTile> allTiles = new ArrayList<>();
    private final List<ColorDot> colorDots = new ArrayList<>();
    private boolean saving = false;

    private static class AvatarTile {
        final String id;
        final FrameLayout frame;
        final ProfilePickerHelper.AvatarCrestView crest;
        final TextView label;
        final View checkBadge;
        AvatarTile(String id, FrameLayout frame, ProfilePickerHelper.AvatarCrestView crest, TextView label, View checkBadge) {
            this.id = id;
            this.frame = frame;
            this.crest = crest;
            this.label = label;
            this.checkBadge = checkBadge;
        }
    }

    private static class ColorDot {
        final String key;
        final FrameLayout wrap;
        ColorDot(String key, FrameLayout wrap) {
            this.key = key;
            this.wrap = wrap;
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static void noDefaultHighlight(View v) {
        if (Build.VERSION.SDK_INT >= 26) {
            v.setDefaultFocusHighlightEnabled(false);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String reqId = getIntent().getStringExtra(EXTRA_PROFILE_ID);
        List<ProfileManager.Profile> list = ProfileManager.getDisplayProfiles(this);
        if (reqId != null && !reqId.isEmpty()) {
            for (ProfileManager.Profile p : list) {
                if (reqId.equals(p.id)) {
                    targetProfile = p;
                    break;
                }
            }
        }
        if (targetProfile == null) {
            targetProfile = ProfileManager.getActiveDisplayProfile(this);
        }
        if (targetProfile == null) {
            finish();
            return;
        }

        selectedColor = targetProfile.isKids ? "kids" : (targetProfile.color != null ? targetProfile.color : "gold");
        selectedAvatar = (targetProfile.avatar != null && !targetProfile.avatar.isEmpty())
                ? targetProfile.avatar
                : (targetProfile.isKids ? "orig:panda" : ProfileManager.defaultAvatarFor(targetProfile.id));

        buildTvUi();
    }

    private void buildTvUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#05070C"));
        root.setPadding(dp(40), dp(28), dp(36), dp(28));
        root.setClipChildren(false);
        root.setClipToPadding(false);

        // ── COLUNA ESQUERDA (Preview + Nome + Cor + Sync + Salvar) ───────────
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setBackground(makePanelBg());
        leftCol.setPadding(dp(24), dp(22), dp(24), dp(22));
        leftCol.setClipChildren(false);
        leftCol.setClipToPadding(false);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(336), ViewGroup.LayoutParams.MATCH_PARENT);
        leftLp.rightMargin = dp(28);
        leftCol.setLayoutParams(leftLp);

        TextView tvEyebrow = new TextView(this);
        tvEyebrow.setText(targetProfile.isKids ? "PERFIL KIDS BLINDADO" : "PERSONALIZAR PERFIL");
        tvEyebrow.setTextColor(targetProfile.isKids ? Color.parseColor("#7DD3FC") : Color.parseColor("#E5B85C"));
        tvEyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvEyebrow.setLetterSpacing(0.16f);
        tvEyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        leftCol.addView(tvEyebrow);

        TextView tvHeading = new TextView(this);
        tvHeading.setText("Editar perfil");
        tvHeading.setTextColor(Color.WHITE);
        tvHeading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        tvHeading.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdLp.topMargin = dp(2);
        leftCol.addView(tvHeading, hdLp);

        // Preview centralizado
        LinearLayout previewCenter = new LinearLayout(this);
        previewCenter.setOrientation(LinearLayout.VERTICAL);
        previewCenter.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(16);
        previewCenter.setLayoutParams(pcLp);

        previewAvatar = new ProfilePickerHelper.AvatarCrestView(this, selectedColor, targetProfile.name, selectedAvatar);
        previewCenter.addView(previewAvatar, new LinearLayout.LayoutParams(dp(116), dp(116)));

        tvAvatarCaption = new TextView(this);
        tvAvatarCaption.setTextColor(Color.parseColor("#A6B3C8"));
        tvAvatarCaption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvAvatarCaption.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        capLp.topMargin = dp(8);
        previewCenter.addView(tvAvatarCaption, capLp);
        leftCol.addView(previewCenter);

        // Nome
        TextView lblName = new TextView(this);
        lblName.setText("NOME");
        lblName.setTextColor(Color.parseColor("#8A97AD"));
        lblName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        lblName.setLetterSpacing(0.14f);
        lblName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams lnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lnLp.topMargin = dp(16);
        leftCol.addView(lblName, lnLp);

        etName = new EditText(this);
        etName.setId(View.generateViewId());
        etName.setText(targetProfile.name != null ? targetProfile.name : "");
        etName.setSelection(etName.getText().length());
        etName.setHint("Nome do perfil");
        etName.setHintTextColor(Color.parseColor("#5C6A80"));
        etName.setTextColor(Color.WHITE);
        etName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etName.setSingleLine(true);
        etName.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        etName.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        etName.setPadding(dp(14), dp(10), dp(14), dp(10));
        etName.setBackground(makeInputBg(false));
        noDefaultHighlight(etName);
        etName.setOnFocusChangeListener((v, hasFocus) -> etName.setBackground(makeInputBg(hasFocus)));
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(6);
        leftCol.addView(etName, etLp);

        // Cor de destaque (se não for Kids)
        if (!targetProfile.isKids) {
            TextView lblCol = new TextView(this);
            lblCol.setText("COR DE DESTAQUE");
            lblCol.setTextColor(Color.parseColor("#8A97AD"));
            lblCol.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            lblCol.setLetterSpacing(0.14f);
            lblCol.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lcLp.topMargin = dp(14);
            leftCol.addView(lblCol, lcLp);

            LinearLayout cRow = new LinearLayout(this);
            cRow.setOrientation(LinearLayout.HORIZONTAL);
            cRow.setClipChildren(false);
            cRow.setClipToPadding(false);
            LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            crLp.topMargin = dp(8);
            cRow.setLayoutParams(crLp);

            String[] colors = {"gold", "sapphire", "emerald", "ruby", "amethyst"};
            for (final String ck : colors) {
                FrameLayout wrap = new FrameLayout(this);
                wrap.setFocusable(true);
                wrap.setFocusableInTouchMode(true);
                noDefaultHighlight(wrap);
                wrap.setPadding(dp(4), dp(4), dp(4), dp(4));
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(dp(34), dp(34));
                wlp.rightMargin = dp(10);
                wrap.setLayoutParams(wlp);

                View dot = new View(this);
                GradientDrawable db = new GradientDrawable();
                db.setShape(GradientDrawable.OVAL);
                db.setColor(ProfileManager.primaryColor(ck));
                dot.setBackground(db);
                wrap.addView(dot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                colorDots.add(new ColorDot(ck, wrap));
                wrap.setOnFocusChangeListener((v, f) -> updateColorDotStyle(ck, wrap, f));
                wrap.setOnClickListener(v -> {
                    selectedColor = ck;
                    refreshSelections();
                });
                cRow.addView(wrap);
            }
            leftCol.addView(cRow);
        }

        // Espaçador flexível
        View spacer = new View(this);
        leftCol.addView(spacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Badge de sincronização na nuvem
        LinearLayout syncBox = new LinearLayout(this);
        syncBox.setOrientation(LinearLayout.HORIZONTAL);
        syncBox.setGravity(Gravity.CENTER_VERTICAL);
        syncBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable sbBg = new GradientDrawable();
        sbBg.setColor(Color.parseColor("#111726"));
        sbBg.setCornerRadius(dp(12));
        sbBg.setStroke(dp(1), Color.parseColor("#2A10B981"));
        syncBox.setBackground(sbBg);

        View sDot = new View(this);
        GradientDrawable sdBg = new GradientDrawable();
        sdBg.setShape(GradientDrawable.OVAL);
        sdBg.setColor(Color.parseColor("#10B981"));
        sDot.setBackground(sdBg);
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        sdLp.rightMargin = dp(8);
        syncBox.addView(sDot, sdLp);

        TextView tvSync = new TextView(this);
        tvSync.setText("Sincronizado na conta \u00B7 Celular e TV");
        tvSync.setTextColor(Color.parseColor("#B8C7DC"));
        tvSync.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        syncBox.addView(tvSync);

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = dp(14);
        leftCol.addView(syncBox, sbLp);

        // Botões Salvar & Cancelar
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);

        btnSave = new TextView(this);
        btnSave.setId(View.generateViewId());
        btnSave.setText("Salvar");
        btnSave.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnSave.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnSave.setGravity(Gravity.CENTER);
        btnSave.setPadding(dp(18), dp(11), dp(18), dp(11));
        btnSave.setFocusable(true);
        btnSave.setFocusableInTouchMode(true);
        noDefaultHighlight(btnSave);
        styleSaveButton(false);
        btnSave.setOnFocusChangeListener((v, f) -> styleSaveButton(f));
        btnSave.setOnClickListener(v -> saveAndExit());
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        svLp.rightMargin = dp(10);
        btnRow.addView(btnSave, svLp);

        btnCancel = new TextView(this);
        btnCancel.setText("Cancelar");
        btnCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnCancel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setPadding(dp(16), dp(11), dp(16), dp(11));
        btnCancel.setFocusable(true);
        btnCancel.setFocusableInTouchMode(true);
        noDefaultHighlight(btnCancel);
        styleCancelButton(false);
        btnCancel.setOnFocusChangeListener((v, f) -> styleCancelButton(f));
        btnCancel.setOnClickListener(v -> finish());
        btnRow.addView(btnCancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        leftCol.addView(btnRow);
        root.addView(leftCol);

        // ── COLUNA DIREITA (Prateleiras de Avatares) ─────────────────────────
        ScrollView rightScroll = new ScrollView(this);
        rightScroll.setVerticalScrollBarEnabled(false);
        rightScroll.setClipChildren(false);
        rightScroll.setClipToPadding(false);
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rightScroll.setLayoutParams(rsLp);

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(6), dp(4), dp(10), dp(24));
        rightCol.setClipChildren(false);
        rightCol.setClipToPadding(false);

        TextView tvPickHdr = new TextView(this);
        tvPickHdr.setText("ESCOLHA SEU AVATAR");
        tvPickHdr.setTextColor(Color.parseColor("#E8EEF7"));
        tvPickHdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvPickHdr.setLetterSpacing(0.16f);
        tvPickHdr.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        rightCol.addView(tvPickHdr);

        addTvAvatarRow(rightCol, AvatarCatalog.CAT_ORIGINALS, "Exclusivos SURUBIM", false);
        if (!targetProfile.isKids) {
            addTvAvatarRow(rightCol, AvatarCatalog.CAT_SERIES, "Via TMDB", false);
        }
        addTvAvatarRow(rightCol, AvatarCatalog.CAT_KIDS, "Classificação livre", true);

        rightScroll.addView(rightCol);
        root.addView(rightScroll);

        setContentView(root);
        refreshSelections();

        // Foco inicial no avatar atualmente selecionado (ou primeiro da grade)
        root.post(() -> {
            for (AvatarTile t : allTiles) {
                if (t.id.equals(selectedAvatar)) {
                    t.frame.requestFocus();
                    return;
                }
            }
            if (!allTiles.isEmpty()) allTiles.get(0).frame.requestFocus();
            else btnSave.requestFocus();
        });
    }

    private void addTvAvatarRow(LinearLayout parent, String category, String subtitle, boolean kidsOnly) {
        List<AvatarCatalog.AvatarOption> items = AvatarCatalog.getByCategory(category, kidsOnly);
        if (items.isEmpty()) return;

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(18);
        hdr.setLayoutParams(hlp);

        TextView tvCat = new TextView(this);
        tvCat.setText(category);
        tvCat.setTextColor(Color.WHITE);
        tvCat.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvCat.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdr.addView(tvCat);

        TextView tvSub = new TextView(this);
        tvSub.setText("  \u00B7  " + subtitle);
        tvSub.setTextColor(Color.parseColor("#7E8DA6"));
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hdr.addView(tvSub);
        parent.addView(hdr);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(dp(4), dp(12), dp(24), dp(10));

        for (int idx = 0; idx < items.size(); idx++) {
            final AvatarCatalog.AvatarOption opt = items.get(idx);
            final boolean isFirstInRow = (idx == 0);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setClipChildren(false);
            card.setClipToPadding(false);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(dp(98), ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.rightMargin = dp(14);
            card.setLayoutParams(cardLp);

            FrameLayout frame = new FrameLayout(this);
            frame.setFocusable(true);
            frame.setFocusableInTouchMode(true);
            noDefaultHighlight(frame);
            frame.setPadding(dp(4), dp(4), dp(4), dp(4));
            frame.setLayoutParams(new LinearLayout.LayoutParams(dp(94), dp(94)));

            ProfilePickerHelper.AvatarCrestView crest = new ProfilePickerHelper.AvatarCrestView(
                    this, selectedColor, targetProfile.name, opt.id);
            frame.addView(crest, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView chk = new TextView(this);
            chk.setText("\u2713");
            chk.setTextColor(Color.parseColor("#05070C"));
            chk.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            chk.setTypeface(Typeface.DEFAULT_BOLD);
            chk.setGravity(Gravity.CENTER);
            GradientDrawable chkBg = new GradientDrawable();
            chkBg.setShape(GradientDrawable.OVAL);
            chkBg.setColor(targetProfile.isKids ? Color.parseColor("#38BDF8") : Color.parseColor("#F1C970"));
            chk.setBackground(chkBg);
            FrameLayout.LayoutParams chkLp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END);
            chkLp.topMargin = dp(4);
            chkLp.rightMargin = dp(4);
            frame.addView(chk, chkLp);

            card.addView(frame);

            TextView lbl = new TextView(this);
            lbl.setText(opt.label);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            lbl.setGravity(Gravity.CENTER);
            lbl.setMaxLines(1);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lblLp.topMargin = dp(7);
            card.addView(lbl, lblLp);

            final AvatarTile tile = new AvatarTile(opt.id, frame, crest, lbl, chk);
            allTiles.add(tile);

            frame.setOnFocusChangeListener((v, hasFocus) -> {
                updateTileVisual(tile, hasFocus);
                if (hasFocus) {
                    // Garante visibilidade horizontal suave
                    hsv.requestChildRectangleOnScreen(card, new android.graphics.Rect(0, 0, card.getWidth(), card.getHeight()), false);
                }
            });
            frame.setOnClickListener(v -> {
                selectedAvatar = opt.id;
                refreshSelections();
            });
            if (isFirstInRow) {
                frame.setOnKeyListener((v, keyCode, event) -> {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        btnSave.requestFocus();
                        return true;
                    }
                    return false;
                });
            }
            row.addView(card);
        }

        hsv.addView(row);
        parent.addView(hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void updateTileVisual(AvatarTile tile, boolean focused) {
        boolean sel = tile.id.equals(selectedAvatar);
        int accent = targetProfile.isKids ? Color.parseColor("#38BDF8") : Color.parseColor("#F1C970");
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.TRANSPARENT);
        bg.setCornerRadius(dp(19));
        if (focused) {
            bg.setStroke(dp(3), Color.WHITE);
        } else if (sel) {
            bg.setStroke(dp(2), accent);
        } else {
            bg.setStroke(dp(1), Color.parseColor("#18FFFFFF"));
        }
        tile.frame.setBackground(bg);
        tile.checkBadge.setVisibility(sel ? View.VISIBLE : View.GONE);
        tile.label.setTextColor((focused || sel) ? Color.WHITE : Color.parseColor("#8A97AD"));
        tile.label.setTypeface(Typeface.create("sans-serif-medium", (focused || sel) ? Typeface.BOLD : Typeface.NORMAL));
        float sc = focused ? 1.07f : 1.0f;
        tile.frame.animate().scaleX(sc).scaleY(sc).setDuration(130).start();
    }

    private void updateColorDotStyle(String key, FrameLayout wrap, boolean focused) {
        boolean sel = key.equals(selectedColor);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.TRANSPARENT);
        if (focused) {
            bg.setStroke(dp(2), Color.WHITE);
        } else if (sel) {
            bg.setStroke(dp(2), ProfileManager.accentLightColor(key));
        } else {
            bg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
        }
        wrap.setBackground(bg);
        float sc = focused ? 1.16f : (sel ? 1.06f : 1.0f);
        wrap.animate().scaleX(sc).scaleY(sc).setDuration(120).start();
    }

    private void styleSaveButton(boolean focused) {
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                targetProfile.isKids
                        ? new int[]{Color.parseColor("#38BDF8"), Color.parseColor("#2DD4BF")}
                        : new int[]{Color.parseColor("#F6D98E"), Color.parseColor("#D9A441")}
        );
        bg.setCornerRadius(dp(24));
        if (focused) bg.setStroke(dp(2), Color.WHITE);
        btnSave.setBackground(bg);
        btnSave.setTextColor(Color.parseColor("#05070C"));
        btnSave.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f).setDuration(120).start();
    }

    private void styleCancelButton(boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(focused ? Color.parseColor("#253047") : Color.parseColor("#141B29"));
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(focused ? 2 : 1), focused ? Color.WHITE : Color.parseColor("#24FFFFFF"));
        btnCancel.setBackground(bg);
        btnCancel.setTextColor(Color.WHITE);
        btnCancel.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f).setDuration(120).start();
    }

    private GradientDrawable makePanelBg() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#0C111C"));
        gd.setCornerRadius(dp(20));
        gd.setStroke(dp(1), Color.parseColor("#1AFFFFFF"));
        return gd;
    }

    private GradientDrawable makeInputBg(boolean focused) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#131A29"));
        gd.setCornerRadius(dp(12));
        int strokeCol = focused
                ? Color.WHITE
                : Color.parseColor("#24FFFFFF");
        gd.setStroke(dp(focused ? 2 : 1), strokeCol);
        return gd;
    }

    private void refreshSelections() {
        String currentName = (etName != null && etName.getText().length() > 0)
                ? etName.getText().toString().trim()
                : targetProfile.name;
        if (previewAvatar != null) {
            previewAvatar.update(selectedColor, currentName, selectedAvatar);
        }
        if (tvAvatarCaption != null) {
            String src = (selectedAvatar != null && selectedAvatar.startsWith("tmdb:")) ? "TMDB" : "SURUBIM";
            tvAvatarCaption.setText(AvatarCatalog.labelFor(selectedAvatar) + " \u00B7 " + src);
        }
        for (AvatarTile t : allTiles) {
            if ("mono".equals(t.id)) {
                t.crest.update(selectedColor, currentName, "mono");
            }
            updateTileVisual(t, t.frame.hasFocus());
        }
        for (ColorDot cd : colorDots) {
            updateColorDotStyle(cd.key, cd.wrap, cd.wrap.hasFocus());
        }
    }

    private void saveAndExit() {
        if (saving) return;
        saving = true;
        String nm = etName.getText().toString().trim();
        if (nm.isEmpty()) nm = targetProfile.name;
        final String finalName = nm;
        final String finalColor = targetProfile.isKids ? "kids" : selectedColor;
        final String finalAvatar = selectedAvatar;

        ProfileManager.updateProfileLocal(this, targetProfile.id, finalName, finalColor, finalAvatar);
        btnSave.setText("Salvando...");

        CloudSyncHelper.updateProfileRemoteAsync(this, targetProfile.id, finalName, finalColor, finalAvatar, synced -> {
            if (isFinishing() || isDestroyed()) return;
            Toast.makeText(
                    ProfileEditActivity.this,
                    synced ? "Perfil salvo e sincronizado na conta" : "Perfil salvo localmente",
                    Toast.LENGTH_SHORT
            ).show();
            Runnable cb = pendingOnSaved;
            pendingOnSaved = null;
            if (cb != null) {
                try { cb.run(); } catch (Throwable ignored) {}
            }
            finish();
        });
    }
}
