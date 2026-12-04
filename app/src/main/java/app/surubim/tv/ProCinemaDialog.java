package app.surubim.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Modal Cinematográfico Original — SURUBIM TV Pro (substitui AlertDialog genérico do Android).
 */
public class ProCinemaDialog {

    public static void showConfirm(final Activity act, String eyebrow, String title, String message,
                                   String primaryLabel, final Runnable onPrimary,
                                   String secondaryLabel, final Runnable onSecondary) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#B805070C")));
        }

        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#B805070C"));

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(act, 36), dp(act, 30), dp(act, 36), dp(act, 28));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#F50B101C"));
        cardBg.setCornerRadius(dp(act, 20));
        cardBg.setStroke(dp(act, 1), Color.parseColor("#30FFFFFF"));
        card.setBackground(cardBg);

        if (eyebrow != null && !eyebrow.isEmpty()) {
            TextView eb = new TextView(act);
            eb.setText(eyebrow);
            eb.setTextColor(Color.parseColor("#E8BC66"));
            eb.setTextSize(11f);
            eb.setLetterSpacing(0.22f);
            eb.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            card.addView(eb);
        }

        TextView tvTitle = new TextView(act);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(22f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(0, dp(act, 8), 0, dp(act, 10));
        card.addView(tvTitle);

        TextView tvMsg = new TextView(act);
        tvMsg.setText(message);
        tvMsg.setTextColor(Color.parseColor("#CBD5E1"));
        tvMsg.setTextSize(14f);
        tvMsg.setLineSpacing(dp(act, 3), 1f);
        tvMsg.setPadding(0, 0, 0, dp(act, 24));
        card.addView(tvMsg);

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        btnRow.setClipChildren(false);
        btnRow.setClipToPadding(false);

        final TextView btnSec = makeBtn(act, secondaryLabel, false);
        btnSec.setOnClickListener(v -> {
            dlg.dismiss();
            if (onSecondary != null) onSecondary.run();
        });
        btnRow.addView(btnSec, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 42)));

        final TextView btnPri = makeBtn(act, primaryLabel, true);
        btnPri.setOnClickListener(v -> {
            dlg.dismiss();
            if (onPrimary != null) onPrimary.run();
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 42));
        plp.leftMargin = dp(act, 12);
        btnRow.addView(btnPri, plp);

        card.addView(btnRow);
        root.addView(card, new FrameLayout.LayoutParams(dp(act, 480), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        dlg.setContentView(root);
        dlg.show();
        btnPri.post(btnPri::requestFocus);
    }


    public static void showInfo(final Activity act, String eyebrow, String title, String message) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (message == null || message.trim().isEmpty()) return;

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.parseColor("#C805070C")));
        }

        FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(Color.parseColor("#C805070C"));

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(act, 38), dp(act, 30), dp(act, 38), dp(act, 26));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#F50B101C"));
        cardBg.setCornerRadius(dp(act, 20));
        cardBg.setStroke(dp(act, 1), Color.parseColor("#30FFFFFF"));
        card.setBackground(cardBg);

        if (eyebrow != null && !eyebrow.isEmpty()) {
            TextView eb = new TextView(act);
            eb.setText(eyebrow);
            eb.setTextColor(Color.parseColor("#E8BC66"));
            eb.setTextSize(11f);
            eb.setLetterSpacing(0.22f);
            eb.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            card.addView(eb);
        }

        TextView tvTitle = new TextView(act);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor("#F8FAFC"));
        tvTitle.setTextSize(22f);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvTitle.setPadding(0, dp(act, 8), 0, dp(act, 14));
        card.addView(tvTitle);

        ScrollView sv = new ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
        TextView tvMsg = new TextView(act);
        tvMsg.setText(message);
        tvMsg.setTextColor(Color.parseColor("#DCE3F0"));
        tvMsg.setTextSize(15f);
        tvMsg.setLineSpacing(dp(act, 4), 1f);
        sv.addView(tvMsg);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(act, 210));
        svLp.bottomMargin = dp(act, 20);
        card.addView(sv, svLp);

        final TextView btnClose = makeBtn(act, "Fechar", true);
        btnClose.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(act, 42));
        clp.gravity = Gravity.END;
        card.addView(btnClose, clp);

        root.addView(card, new FrameLayout.LayoutParams(dp(act, 560), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dlg.setContentView(root);
        dlg.show();
        btnClose.post(btnClose::requestFocus);
    }

    private static TextView makeBtn(final Activity act, String label, final boolean primary) {
        final TextView tv = new TextView(act);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(act, 22), 0, dp(act, 22), 0);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setClickable(true);
        if (Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);

        final DecelerateInterpolator interp = new DecelerateInterpolator(1.8f);
        final Runnable paint = () -> {
            boolean f = tv.hasFocus();
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(act, 10));
            if (f) {
                gd.setColor(Color.parseColor("#FFFFFF"));
                gd.setStroke(dp(act, 2), Color.parseColor("#FFFFFF"));
                tv.setTextColor(Color.parseColor("#05070C"));
            } else if (primary) {
                gd.setColor(Color.parseColor("#263145"));
                gd.setStroke(dp(act, 1), Color.parseColor("#44FFFFFF"));
                tv.setTextColor(Color.parseColor("#F8FAFC"));
            } else {
                gd.setColor(Color.parseColor("#141B29"));
                gd.setStroke(dp(act, 1), Color.parseColor("#26FFFFFF"));
                tv.setTextColor(Color.parseColor("#94A3B8"));
            }
            tv.setBackground(gd);
        };
        paint.run();
        tv.setOnFocusChangeListener((v, has) -> {
            paint.run();
            v.animate().scaleX(has ? 1.04f : 1f).scaleY(has ? 1.04f : 1f)
                    .setDuration(180L).setInterpolator(interp).start();
        });
        return tv;
    }

    private static int dp(Activity act, int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
