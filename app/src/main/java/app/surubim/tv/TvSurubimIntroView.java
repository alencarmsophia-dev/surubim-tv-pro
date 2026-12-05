package app.surubim.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.view.View;

/**
 * Entrada Cinematografica Oficial — SURUBIM TV Pro (v1.8.2):
 * 1. Revelacao limpa da marca completa ([S] SURUBIM + linha dourada) sobre obsidiana pura
 * 2. Retracao suave das letras da direita para a esquerda (M->S) enquanto o S oficial desliza para o centro
 * 3. S oficial centralizado + arco dourado minimalista girando enquanto a TMDB/Perfis pre-carregam sem sobrecarga
 * 4. Finale assinatura SURUBIM: cortina vertical dourada/obsidiana + som original sintetizado (R.raw.surubim_intro_cinema)
 */
public class TvSurubimIntroView extends View {

    private static final String WORD = "SURUBIM";

    // Cronograma de fases (ms)
    private static final float REVEAL_START_MS = 180f;
    private static final float REVEAL_DUR_MS = 650f;
    private static final float COLLAPSE_START_MS = 1450f;
    private static final float LETTER_STEP_MS = 95f;
    private static final float LETTER_HIDE_MS = 280f;
    private static final float GLIDE_START_MS = 1620f;
    private static final float GLIDE_DUR_MS = 820f;
    private static final float SPINNER_START_MS = 2500f;
    private static final float FINALE_DUR_MS = 1450f;

    // Poligonos vetoriais oficiais do S-Peixe Play SURUBIM (5 pecas, nitidez infinita em 720p/1080p/4K)
    private static final float[][] PIECE_POLYS = {
        { 0.4824f, 0.0541f, 0.5898f, 0.0557f, 0.7246f, 0.0733f, 0.8320f, 0.0951f, 0.8524f, 0.1035f, 0.8580f, 0.1152f, 0.8496f, 0.1317f, 0.8379f, 0.1412f, 0.7871f, 0.1627f, 0.7246f, 0.1767f, 0.6543f, 0.1830f, 0.6094f, 0.2272f, 0.5781f, 0.2447f, 0.5371f, 0.2584f, 0.5098f, 0.2627f, 0.5000f, 0.2627f, 0.4975f, 0.2598f, 0.5195f, 0.2432f, 0.5430f, 0.2196f, 0.5533f, 0.2031f, 0.5586f, 0.1832f, 0.5156f, 0.1807f, 0.4688f, 0.1865f, 0.4277f, 0.1967f, 0.3965f, 0.2103f, 0.3662f, 0.2324f, 0.3490f, 0.2559f, 0.3412f, 0.2734f, 0.3350f, 0.3066f, 0.3350f, 0.3242f, 0.3412f, 0.3555f, 0.3497f, 0.3770f, 0.3477f, 0.3790f, 0.3273f, 0.3672f, 0.2949f, 0.3348f, 0.2728f, 0.2891f, 0.2666f, 0.2598f, 0.2666f, 0.2344f, 0.2806f, 0.1777f, 0.3057f, 0.1367f, 0.3359f, 0.1065f, 0.3574f, 0.0912f, 0.4160f, 0.0658f, 0.4824f, 0.0541f },
        { 0.2695f, 0.1147f, 0.2731f, 0.1152f, 0.2721f, 0.1191f, 0.2416f, 0.1699f, 0.2318f, 0.2012f, 0.2275f, 0.2305f, 0.2276f, 0.2617f, 0.2315f, 0.2871f, 0.2455f, 0.3281f, 0.2695f, 0.3661f, 0.3019f, 0.3965f, 0.3522f, 0.4277f, 0.3525f, 0.5918f, 0.3496f, 0.5947f, 0.2988f, 0.5709f, 0.2559f, 0.5436f, 0.2080f, 0.5000f, 0.1791f, 0.4609f, 0.1596f, 0.4238f, 0.1436f, 0.3691f, 0.1416f, 0.3027f, 0.1498f, 0.2637f, 0.1596f, 0.2363f, 0.1771f, 0.2031f, 0.2041f, 0.1680f, 0.2375f, 0.1367f, 0.2695f, 0.1147f },
        { 0.4082f, 0.3472f, 0.4121f, 0.3471f, 0.5703f, 0.4408f, 0.6611f, 0.4980f, 0.6582f, 0.5026f, 0.4102f, 0.6510f, 0.4072f, 0.6465f, 0.4082f, 0.3472f },
        { 0.6152f, 0.4000f, 0.6230f, 0.3998f, 0.6523f, 0.4096f, 0.7051f, 0.4349f, 0.7489f, 0.4648f, 0.7793f, 0.4912f, 0.7988f, 0.5128f, 0.8287f, 0.5566f, 0.8522f, 0.6172f, 0.8584f, 0.6562f, 0.8564f, 0.7031f, 0.8502f, 0.7324f, 0.8346f, 0.7734f, 0.8017f, 0.8242f, 0.7645f, 0.8613f, 0.7266f, 0.8893f, 0.7221f, 0.8867f, 0.7467f, 0.8496f, 0.7623f, 0.8105f, 0.7685f, 0.7734f, 0.7662f, 0.7168f, 0.7525f, 0.6738f, 0.7246f, 0.6300f, 0.6922f, 0.5996f, 0.6523f, 0.5768f, 0.6498f, 0.5723f, 0.7539f, 0.5084f, 0.7623f, 0.5000f, 0.6875f, 0.4467f, 0.6211f, 0.4069f, 0.6152f, 0.4000f },
        { 0.6055f, 0.6010f, 0.6172f, 0.6029f, 0.6484f, 0.6166f, 0.6747f, 0.6348f, 0.6963f, 0.6562f, 0.7213f, 0.6973f, 0.7295f, 0.7285f, 0.7295f, 0.7793f, 0.7174f, 0.8223f, 0.6914f, 0.8641f, 0.6543f, 0.8991f, 0.6133f, 0.9225f, 0.5840f, 0.9342f, 0.5332f, 0.9443f, 0.4824f, 0.9443f, 0.4395f, 0.9381f, 0.3789f, 0.9186f, 0.3086f, 0.8842f, 0.2871f, 0.8780f, 0.2539f, 0.8803f, 0.1895f, 0.9069f, 0.1442f, 0.9141f, 0.1725f, 0.8633f, 0.1822f, 0.8340f, 0.1865f, 0.8086f, 0.1865f, 0.7598f, 0.1822f, 0.7402f, 0.1725f, 0.7109f, 0.1465f, 0.6637f, 0.1660f, 0.6693f, 0.2168f, 0.6983f, 0.2578f, 0.7414f, 0.2871f, 0.7918f, 0.3047f, 0.8053f, 0.3574f, 0.8154f, 0.4062f, 0.8193f, 0.4961f, 0.8154f, 0.5469f, 0.8053f, 0.5918f, 0.7897f, 0.6289f, 0.7641f, 0.6471f, 0.7422f, 0.6572f, 0.7188f, 0.6568f, 0.7129f, 0.6504f, 0.7084f, 0.6055f, 0.7041f, 0.5508f, 0.6940f, 0.5117f, 0.6842f, 0.4877f, 0.6738f, 0.5098f, 0.6576f, 0.6055f, 0.6010f }
    };

    // Paleta assinatura das faixas de luz verticais do finale SURUBIM (ouro, champanhe, ambar e azul meia-noite)
    private static final int[] CURTAIN_COLORS = {
        0xFFF6DA93, 0xFFD9A441, 0xFF9C6D1E, 0xFF1E3252,
        0xFFE8BC66, 0xFF0E182A, 0xFFFBE6B2, 0xFFC59030,
        0xFF223B60, 0xFFD9A441, 0xFF0B1220, 0xFFF4D586
    };

    private final float dp;
    private final Paint sPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ribbonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path sVectorPath = new Path();
    private final RectF logoRect = new RectF();
    private final RectF spinRect = new RectF();

    private long startNs = 0L;
    private long finaleStartNs = 0L;
    private boolean running = false;
    private boolean finaleTriggered = false;
    private boolean finaleDoneFired = false;
    private Runnable onFinaleDone;
    private static MediaPlayer sActiveAudio;

    public TvSurubimIntroView(Context ctx) {
        super(ctx);
        dp = ctx.getResources().getDisplayMetrics().density;
        sPaint.setStyle(Paint.Style.FILL);
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textPaint.setTextSize(46f * dp);
        textPaint.setTextAlign(Paint.Align.LEFT);
        linePaint.setStyle(Paint.Style.FILL);
        spinPaint.setStyle(Paint.Style.STROKE);
        spinPaint.setStrokeWidth(2.6f * dp);
        spinPaint.setStrokeCap(Paint.Cap.ROUND);
        ribbonPaint.setStyle(Paint.Style.FILL);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void startIntro() {
        startNs = System.nanoTime();
        finaleStartNs = 0L;
        finaleTriggered = false;
        finaleDoneFired = false;
        running = true;
        postInvalidateOnAnimation();
    }

    public void triggerFinale(Runnable onDone) {
        if (finaleTriggered) return;
        finaleTriggered = true;
        finaleStartNs = System.nanoTime();
        onFinaleDone = onDone;
        playSignatureAudio();
        if (running) postInvalidateOnAnimation();
    }

    public void stopIntro() {
        running = false;
        // Nao interrompe o audio: deixa a cauda sonora continuar suavemente dentro do Seletor de Perfis!
    }

    private void playSignatureAudio() {
        try {
            releaseStaticAudio();
            Context ctx = getContext();
            if (ctx == null) return;
            int rawId = ctx.getResources().getIdentifier("surubim_intro_cinema", "raw", ctx.getPackageName());
            if (rawId == 0) return;
            final MediaPlayer mp = MediaPlayer.create(ctx.getApplicationContext(), rawId);
            if (mp != null) {
                sActiveAudio = mp;
                mp.setVolume(0.88f, 0.88f);
                mp.setOnCompletionListener(done -> releaseStaticAudio());
                mp.setOnErrorListener((errMp, what, extra) -> { releaseStaticAudio(); return true; });
                mp.start();
            }
        } catch (Throwable ignored) {
            releaseStaticAudio();
        }
    }

    private static void releaseStaticAudio() {
        if (sActiveAudio != null) {
            try {
                if (sActiveAudio.isPlaying()) sActiveAudio.stop();
                sActiveAudio.release();
            } catch (Throwable ignored) {}
            sActiveAudio = null;
        }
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

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float easeOutCubic(float t) {
        float inv = 1f - clamp01(t);
        return 1f - inv * inv * inv;
    }

    private static float easeInOutCubic(float t) {
        t = clamp01(t);
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    private void buildSVectorPath(RectF r) {
        sVectorPath.reset();
        float x0 = r.left, y0 = r.top, sz = r.width();
        for (float[] coords : PIECE_POLYS) {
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

        if (elapsedMs < REVEAL_START_MS) {
            if (running) postInvalidateOnAnimation();
            return;
        }

        float revealT = easeOutCubic((elapsedMs - REVEAL_START_MS) / REVEAL_DUR_MS);
        float glideT = easeInOutCubic((elapsedMs - GLIDE_START_MS) / GLIDE_DUR_MS);

        float finaleT = 0f;
        if (finaleTriggered && finaleStartNs > 0L) {
            finaleT = clamp01(((nowNs - finaleStartNs) / 1_000_000f) / FINALE_DUR_MS);
            if (finaleT >= 1f && !finaleDoneFired) {
                finaleDoneFired = true;
                running = false;
                if (onFinaleDone != null) post(onFinaleDone);
                return;
            }
        }

        float cy = h * 0.5f;
        float baseLogo = 90f * dp;
        float gap = 22f * dp;
        float letterExtra = 9.5f * dp;

        float[] charW = new float[WORD.length()];
        float wordW = 0f;
        for (int i = 0; i < WORD.length(); i++) {
            charW[i] = textPaint.measureText(WORD, i, i + 1);
            wordW += charW[i] + (i < WORD.length() - 1 ? letterExtra : 0f);
        }
        float totalW = baseLogo + gap + wordW;
        float startX = (w - totalW) * 0.5f;

        // 1. Letras SURUBIM + linha dourada (aparecem limpas e retraem da direita para a esquerda M -> S)
        float wordX = startX + baseLogo + gap;
        float baseline = cy + 12f * dp;
        float lineRetract = easeInOutCubic((elapsedMs - COLLAPSE_START_MS) / 760f);

        float curX = wordX;
        for (int i = 0; i < WORD.length(); i++) {
            int revIdx = (WORD.length() - 1) - i; // M=0, I=1, ..., S=6
            float hideStart = COLLAPSE_START_MS + revIdx * LETTER_STEP_MS;
            float hideT = easeOutCubic((elapsedMs - hideStart) / LETTER_HIDE_MS);
            float alpha = revealT * (1f - hideT);
            if (alpha > 0.01f) {
                textPaint.setColor(Color.argb(Math.round(alpha * 255f), 248, 250, 252));
                float scaleL = 1f - 0.14f * hideT;
                canvas.save();
                canvas.translate(curX + charW[i] * 0.5f, baseline - 14f * dp);
                canvas.scale(scaleL, scaleL);
                canvas.drawText(WORD, i, i + 1, -charW[i] * 0.5f, 14f * dp, textPaint);
                canvas.restore();
            }
            curX += charW[i] + letterExtra;
        }

        // Linha dourada fina abaixo do nome SURUBIM
        float lineAlpha = revealT * (1f - lineRetract);
        if (lineAlpha > 0.01f) {
            float lw = wordW * (1f - lineRetract);
            float ly = baseline + 14f * dp;
            linePaint.setShader(new LinearGradient(
                    wordX, ly, wordX + Math.max(4f, lw), ly,
                    new int[]{ 0x00E8BC66, 0xFFE8BC66, 0xFFF6DA93, 0x00E8BC66 },
                    new float[]{ 0f, 0.2f, 0.8f, 1f },
                    Shader.TileMode.CLAMP
            ));
            linePaint.setAlpha(Math.round(lineAlpha * 230f));
            canvas.drawRect(wordX, ly, wordX + lw, ly + 1.8f * dp, linePaint);
        }

        // 2. Simbolo S oficial desliza para o centro e cresce suavemente
        float logoScale = (0.94f + 0.06f * revealT) * (1f + 0.18f * glideT);
        if (finaleTriggered) {
            logoScale *= (1f + 0.28f * easeOutCubic(finaleT));
        }
        float curLogoSz = baseLogo * logoScale;
        float targetCenterX = (w - curLogoSz) * 0.5f;
        float curLeft = startX + (targetCenterX - startX) * glideT;
        float curTop = cy - curLogoSz * 0.5f - (10f * dp * glideT);

        float sAlpha = revealT;
        if (finaleTriggered) {
            sAlpha *= (1f - easeOutCubic((finaleT - 0.18f) / 0.45f));
        }

        if (sAlpha > 0.01f) {
            logoRect.set(curLeft, curTop, curLeft + curLogoSz, curTop + curLogoSz);
            buildSVectorPath(logoRect);
            sPaint.setShader(new LinearGradient(
                    logoRect.left, logoRect.top, logoRect.right, logoRect.bottom,
                    new int[]{ 0xFFF7E09E, 0xFFD9A441, 0xFFAA7720, 0xFFF2CF7E },
                    new float[]{ 0f, 0.38f, 0.72f, 1f },
                    Shader.TileMode.CLAMP
            ));
            sPaint.setAlpha(Math.round(sAlpha * 255f));
            canvas.drawPath(sVectorPath, sPaint);
        }

        // 3. Arco dourado minimalista abaixo do S enquanto a TMDB/Perfis pre-carregam
        if (elapsedMs >= SPINNER_START_MS) {
            float spIn = easeOutCubic((elapsedMs - SPINNER_START_MS) / 360f);
            float spOut = finaleTriggered ? (1f - easeOutCubic(finaleT / 0.22f)) : 1f;
            float spAlpha = spIn * spOut;
            if (spAlpha > 0.01f) {
                float r = 16f * dp;
                float scx = w * 0.5f;
                float scy = cy + curLogoSz * 0.5f + 32f * dp;
                spinRect.set(scx - r, scy - r, scx + r, scy + r);
                float angle = ((elapsedMs - SPINNER_START_MS) * 0.34f) % 360f;
                canvas.save();
                canvas.rotate(angle, scx, scy);
                spinPaint.setShader(new SweepGradient(scx, scy,
                        new int[]{ 0x00E8BC66, 0x44E8BC66, 0xFFF6DA93 },
                        new float[]{ 0f, 0.55f, 1f }));
                spinPaint.setAlpha(Math.round(spAlpha * 240f));
                canvas.drawArc(spinRect, 20f, 255f, false, spinPaint);
                canvas.restore();
            }
        }

        // 4. Finale assinatura SURUBIM: cortina vertical dourada/obsidiana abrindo para os lados
        if (finaleTriggered && finaleT > 0.08f) {
            float ct = clamp01((finaleT - 0.08f) / 0.88f);
            float spread = easeOutCubic(ct);
            float fade = (ct < 0.35f) ? easeOutCubic(ct / 0.35f) : (1f - easeOutCubic((ct - 0.35f) / 0.65f));
            float centerX = w * 0.5f;
            int count = CURTAIN_COLORS.length;
            for (int i = 0; i < count; i++) {
                float normIdx = (i / (float) (count - 1)) * 2f - 1f; // -1 .. +1
                float rx = centerX + normIdx * (w * 0.54f * spread);
                float rw = (10f + (i % 3) * 14f) * dp * (0.4f + 1.4f * spread);
                int baseCol = CURTAIN_COLORS[i];
                int a = Math.round(fade * ((i % 2 == 0) ? 215f : 155f));
                ribbonPaint.setColor((baseCol & 0x00FFFFFF) | (a << 24));
                canvas.drawRect(rx - rw * 0.5f, 0f, rx + rw * 0.5f, h, ribbonPaint);
            }
        }

        if (running) postInvalidateOnAnimation();
    }
}
