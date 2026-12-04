package app.surubim.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

public class TvSurubimIntroView extends View {

    private static final String WORD = "SURUBIM";
    private static final float BLACK_HOLD_MS = 450f;
    private static final float S_BUILD_MS = 1650f;
    private static final float WORD_START_MS = 2300f;
    private static final float LETTER_STEP_MS = 175f;
    private static final float LETTER_DUR_MS = 560f;
    private static final float SHEEN_START_MS = 3900f;
    private static final float SHEEN_DUR_MS = 1050f;

    private static final float[][] PIECE_POLYS = {
        // Peça 1 (arco superior — 44 pontos)
        { 0.4824f, 0.0541f, 0.5898f, 0.0557f, 0.7246f, 0.0733f, 0.8320f, 0.0951f, 0.8524f, 0.1035f, 0.8580f, 0.1152f, 0.8496f, 0.1317f, 0.8379f, 0.1412f, 0.7871f, 0.1627f, 0.7246f, 0.1767f, 0.6543f, 0.1830f, 0.6094f, 0.2272f, 0.5781f, 0.2447f, 0.5371f, 0.2584f, 0.5098f, 0.2627f, 0.5000f, 0.2627f, 0.4975f, 0.2598f, 0.5195f, 0.2432f, 0.5430f, 0.2196f, 0.5533f, 0.2031f, 0.5586f, 0.1832f, 0.5156f, 0.1807f, 0.4688f, 0.1865f, 0.4277f, 0.1967f, 0.3965f, 0.2103f, 0.3662f, 0.2324f, 0.3490f, 0.2559f, 0.3412f, 0.2734f, 0.3350f, 0.3066f, 0.3350f, 0.3242f, 0.3412f, 0.3555f, 0.3497f, 0.3770f, 0.3477f, 0.3790f, 0.3273f, 0.3672f, 0.2949f, 0.3348f, 0.2728f, 0.2891f, 0.2666f, 0.2598f, 0.2666f, 0.2344f, 0.2806f, 0.1777f, 0.3057f, 0.1367f, 0.3359f, 0.1065f, 0.3574f, 0.0912f, 0.4160f, 0.0658f, 0.4824f, 0.0541f },
        // Peça 2 (crescente esquerda — 27 pontos)
        { 0.2695f, 0.1147f, 0.2731f, 0.1152f, 0.2721f, 0.1191f, 0.2416f, 0.1699f, 0.2318f, 0.2012f, 0.2275f, 0.2305f, 0.2276f, 0.2617f, 0.2315f, 0.2871f, 0.2455f, 0.3281f, 0.2695f, 0.3661f, 0.3019f, 0.3965f, 0.3522f, 0.4277f, 0.3525f, 0.5918f, 0.3496f, 0.5947f, 0.2988f, 0.5709f, 0.2559f, 0.5436f, 0.2080f, 0.5000f, 0.1791f, 0.4609f, 0.1596f, 0.4238f, 0.1436f, 0.3691f, 0.1416f, 0.3027f, 0.1498f, 0.2637f, 0.1596f, 0.2363f, 0.1771f, 0.2031f, 0.2041f, 0.1680f, 0.2375f, 0.1367f, 0.2695f, 0.1147f },
        // Peça 3 (triângulo Play central — 8 pontos)
        { 0.4082f, 0.3472f, 0.4121f, 0.3471f, 0.5703f, 0.4408f, 0.6611f, 0.4980f, 0.6582f, 0.5026f, 0.4102f, 0.6510f, 0.4072f, 0.6465f, 0.4082f, 0.3472f },
        // Peça 4 (crescente direita — 31 pontos)
        { 0.6152f, 0.4000f, 0.6230f, 0.3998f, 0.6523f, 0.4096f, 0.7051f, 0.4349f, 0.7489f, 0.4648f, 0.7793f, 0.4912f, 0.7988f, 0.5128f, 0.8287f, 0.5566f, 0.8522f, 0.6172f, 0.8584f, 0.6562f, 0.8564f, 0.7031f, 0.8502f, 0.7324f, 0.8346f, 0.7734f, 0.8017f, 0.8242f, 0.7645f, 0.8613f, 0.7266f, 0.8893f, 0.7221f, 0.8867f, 0.7467f, 0.8496f, 0.7623f, 0.8105f, 0.7685f, 0.7734f, 0.7662f, 0.7168f, 0.7525f, 0.6738f, 0.7246f, 0.6300f, 0.6922f, 0.5996f, 0.6523f, 0.5768f, 0.6498f, 0.5723f, 0.7539f, 0.5084f, 0.7623f, 0.5000f, 0.6875f, 0.4467f, 0.6211f, 0.4069f, 0.6152f, 0.4000f },
        // Peça 5 (cauda inferior — 50 pontos)
        { 0.6055f, 0.6010f, 0.6172f, 0.6029f, 0.6484f, 0.6166f, 0.6747f, 0.6348f, 0.6963f, 0.6562f, 0.7213f, 0.6973f, 0.7295f, 0.7285f, 0.7295f, 0.7793f, 0.7174f, 0.8223f, 0.6914f, 0.8641f, 0.6543f, 0.8991f, 0.6133f, 0.9225f, 0.5840f, 0.9342f, 0.5332f, 0.9443f, 0.4824f, 0.9443f, 0.4395f, 0.9381f, 0.3789f, 0.9186f, 0.3086f, 0.8842f, 0.2871f, 0.8780f, 0.2539f, 0.8803f, 0.1895f, 0.9069f, 0.1442f, 0.9141f, 0.1725f, 0.8633f, 0.1822f, 0.8340f, 0.1865f, 0.8086f, 0.1865f, 0.7598f, 0.1822f, 0.7402f, 0.1725f, 0.7109f, 0.1465f, 0.6637f, 0.1660f, 0.6693f, 0.2168f, 0.6983f, 0.2578f, 0.7414f, 0.2871f, 0.7918f, 0.3047f, 0.8053f, 0.3574f, 0.8154f, 0.4062f, 0.8193f, 0.4961f, 0.8154f, 0.5469f, 0.8053f, 0.5918f, 0.7897f, 0.6289f, 0.7641f, 0.6471f, 0.7422f, 0.6572f, 0.7188f, 0.6568f, 0.7129f, 0.6504f, 0.7084f, 0.6055f, 0.7041f, 0.5508f, 0.6940f, 0.5117f, 0.6842f, 0.4877f, 0.6738f, 0.5098f, 0.6576f, 0.6055f, 0.6010f }
    };

    private final float dp;
    private final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final Path sVectorPath = new Path();
    private final RectF logoRect = new RectF();
    private final RectF totalRect = new RectF();

    private long startNs = 0L;
    private boolean running = false;

    public TvSurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        sPaint.setStyle(Paint.Style.FILL);
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        textPaint.setTextSize(46f * dp);
        textPaint.setTextAlign(Paint.Align.LEFT);
        sheenPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void startIntro() {
        startNs = System.nanoTime();
        running = true;
        postInvalidateOnAnimation();
    }

    public void stopIntro() {
        running = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startIntro();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopIntro();
        super.onDetachedFromWindow();
    }

    private float easeOutCubic(float t) {
        float inv = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - inv * inv * inv;
    }

    private float easeInOutCubic(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    private float cachedPathX = -1f, cachedPathY = -1f, cachedPathW = -1f;

    private void buildSVectorPath(RectF r) {
        if (Math.abs(r.left - cachedPathX) < 0.5f && Math.abs(r.top - cachedPathY) < 0.5f && Math.abs(r.width() - cachedPathW) < 0.5f) {
            return;
        }
        cachedPathX = r.left; cachedPathY = r.top; cachedPathW = r.width();
        sVectorPath.reset();
        float x0 = r.left;
        float y0 = r.top;
        float sz = r.width();
        for (int i = 0; i < PIECE_POLYS.length; i++) {
            float[] coords = PIECE_POLYS[i];
            if (coords.length >= 4) {
                sVectorPath.moveTo(x0 + coords[0] * sz, y0 + coords[1] * sz);
                for (int k = 2; k < coords.length; k += 2) {
                    sVectorPath.lineTo(x0 + coords[k] * sz, y0 + coords[k + 1] * sz);
                }
                sVectorPath.close();
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.drawColor(Color.parseColor("#05070C"));

        long nowNs = System.nanoTime();
        if (startNs == 0L) startNs = nowNs;
        float elapsedMs = (nowNs - startNs) / 1_000_000f;

        if (elapsedMs < BLACK_HOLD_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        float animMs = elapsedMs - BLACK_HOLD_MS;
        float cy = h * 0.5f;
        float logoSize = 96f * dp;
        float gap = 22f * dp;
        float letterExtra = 9f * dp;

        float wordW = 0f;
        float[] charW = new float[WORD.length()];
        for (int i = 0; i < WORD.length(); i++) {
            charW[i] = textPaint.measureText(WORD, i, i + 1);
            wordW += charW[i] + (i < WORD.length() - 1 ? letterExtra : 0f);
        }
        float totalW = logoSize + gap + wordW;
        float startX = (w - totalW) * 0.5f;

        float shiftT = easeInOutCubic((elapsedMs - 1400f) / 620f);
        float sCenterStart = w * 0.5f - logoSize * 0.5f;
        float sLeft = sCenterStart + (startX - sCenterStart) * shiftT;

        logoRect.set(sLeft, cy - logoSize * 0.5f, sLeft + logoSize, cy + logoSize * 0.5f);
        totalRect.set(startX - 16f * dp, cy - logoSize * 0.7f, startX + totalW + 16f * dp, cy + logoSize * 0.7f);

        int save = canvas.saveLayer(totalRect, null);

        float sT = easeInOutCubic(animMs / S_BUILD_MS);
        float sAlpha = Math.min(1f, animMs / 260f);

        buildSVectorPath(logoRect);
        sPaint.setShader(new LinearGradient(
                logoRect.left, logoRect.bottom,
                logoRect.right, logoRect.top,
                new int[]{
                        Color.rgb(185, 130, 41),
                        Color.rgb(232, 190, 102),
                        Color.rgb(247, 224, 154),
                        Color.rgb(204, 152, 62)
                },
                new float[]{ 0.0f, 0.38f, 0.68f, 1.0f },
                Shader.TileMode.CLAMP
        ));
        sPaint.setAlpha((int) (255 * sAlpha));

        if (sT < 0.999f) {
            float tilt = logoSize * 0.20f;
            float revealY = logoRect.bottom - (logoRect.height() + tilt) * sT;
            clipPath.reset();
            clipPath.moveTo(logoRect.left - 6f * dp, logoRect.bottom + 6f * dp);
            clipPath.lineTo(logoRect.right + 6f * dp, logoRect.bottom + 6f * dp);
            clipPath.lineTo(logoRect.right + 6f * dp, revealY + tilt);
            clipPath.lineTo(logoRect.left - 6f * dp, revealY);
            clipPath.close();
            canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawPath(sVectorPath, sPaint);
            canvas.restore();

            float beamAlpha = (float) Math.sin(sT * Math.PI);
            if (beamAlpha > 0.04f) {
                beamPaint.setShader(new LinearGradient(
                        logoRect.left, revealY, logoRect.right, revealY + tilt,
                        new int[]{ Color.TRANSPARENT, Color.argb((int) (180 * beamAlpha), 245, 218, 150), Color.TRANSPARENT },
                        new float[]{ 0f, 0.5f, 1f },
                        Shader.TileMode.CLAMP
                ));
                beamPaint.setStrokeWidth(2.0f * dp);
                canvas.drawLine(logoRect.left + 6f * dp, revealY, logoRect.right - 6f * dp, revealY + tilt, beamPaint);
            }
        } else {
            canvas.drawPath(sVectorPath, sPaint);
        }

        float textX = startX + logoSize + gap;
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseY = cy - (fm.ascent + fm.descent) * 0.5f;

        float cursorX = textX;
        for (int i = 0; i < WORD.length(); i++) {
            float lt = easeOutCubic((elapsedMs - (WORD_START_MS + i * LETTER_STEP_MS)) / LETTER_DUR_MS);
            if (lt > 0.01f) {
                float dx = (1f - lt) * 14f * dp;
                int alpha = (int) (255 * lt);
                textPaint.setColor(Color.argb(alpha, 244, 246, 250));
                canvas.drawText(WORD, i, i + 1, cursorX + dx, baseY, textPaint);
            }
            cursorX += charW[i] + (i < WORD.length() - 1 ? letterExtra : 0f);
        }

        float lineT = easeOutCubic((elapsedMs - (WORD_START_MS + 220f)) / 900f);
        if (lineT > 0.01f) {
            float ly = baseY + 13f * dp;
            float lw = wordW * lineT;
            linePaint.setShader(new LinearGradient(
                    textX, ly, textX + wordW, ly,
                    new int[]{ Color.parseColor("#E8BC66"), Color.parseColor("#D9A441"), Color.TRANSPARENT },
                    new float[]{ 0f, 0.72f, 1f },
                    Shader.TileMode.CLAMP
            ));
            linePaint.setStrokeWidth(2f * dp);
            canvas.drawLine(textX, ly, textX + lw, ly, linePaint);
        }

        if (elapsedMs >= SHEEN_START_MS && elapsedMs <= SHEEN_START_MS + SHEEN_DUR_MS) {
            float st = easeInOutCubic((elapsedMs - SHEEN_START_MS) / SHEEN_DUR_MS);
            float sx0 = totalRect.left - 80f * dp + (totalRect.width() + 160f * dp) * st;
            sheenPaint.setShader(new LinearGradient(
                    sx0 - 55f * dp, totalRect.top,
                    sx0 + 55f * dp, totalRect.bottom,
                    new int[]{ Color.TRANSPARENT, Color.argb(125, 255, 246, 218), Color.TRANSPARENT },
                    new float[]{ 0f, 0.5f, 1f },
                    Shader.TileMode.CLAMP
            ));
            canvas.drawRect(totalRect, sheenPaint);
        }

        canvas.restoreToCount(save);

        if (running && elapsedMs < 4600f) {
            postInvalidateOnAnimation();
        }
    }
}
