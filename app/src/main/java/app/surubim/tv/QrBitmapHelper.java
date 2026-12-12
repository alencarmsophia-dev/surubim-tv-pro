package app.surubim.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Gerador oficial de QR Code do Sistema SURUBIM (ISO 18004 v1-v8, Nivel H = 30%):
 * - Cartao marfim arredondado (#FCF9F2) com borda dourada (#E8BC66)
 * - Modulos arredondados em obsidiana (#0A0E18) e olhos dourados (#845810)
 * - Simbolo S oficial embutido diretamente no centro (sem circulo ao redor)
 */
public class QrBitmapHelper {

    private static Context sAppCtx;
    private static Bitmap sCachedLogo;

    private static final int[] SIZES = { 0, 21, 25, 29, 33, 37, 41, 45, 49 };
    // [totalDataCW, ecPerBlock, b1Count, b1DataLen, b2Count, b2DataLen]
    private static final int[][] H_SPEC = {
            null,
            { 9, 17, 1, 9, 0, 0 },
            { 16, 28, 1, 16, 0, 0 },
            { 26, 22, 2, 13, 0, 0 },
            { 36, 16, 4, 9, 0, 0 },
            { 46, 22, 2, 11, 2, 12 },
            { 60, 28, 4, 15, 0, 0 },
            { 66, 26, 4, 13, 1, 14 },
            { 86, 26, 4, 14, 2, 15 }
    };
    private static final int[][] ALIGNS = {
            {}, {}, { 6, 18 }, { 6, 22 }, { 6, 26 }, { 6, 30 }, { 6, 34 }, { 6, 22, 38 }, { 6, 24, 42 }
    };
    private static final int[] EXP = new int[512];
    private static final int[] LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = x;
            LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
    }

    public static void init(Context ctx) {
        if (ctx != null) sAppCtx = ctx.getApplicationContext();
    }

    public static Bitmap render(String text, int sizePx) {
        return render(sAppCtx, text, sizePx);
    }

    public static Bitmap render(Context ctx, String text, int sizePx) {
        if (ctx != null) sAppCtx = ctx.getApplicationContext();
        if (text == null || text.isEmpty() || sizePx <= 0) return null;
        try {
            byte[] raw = text.getBytes(StandardCharsets.UTF_8);
            int ver = -1;
            for (int v = 1; v <= 8; v++) {
                if (raw.length <= H_SPEC[v][0] - 2) { ver = v; break; }
            }
            if (ver < 0) return null;

            int[] sp = H_SPEC[ver];
            int dc = sp[0], ec = sp[1], b1c = sp[2], b1l = sp[3], b2c = sp[4], b2l = sp[5];
            int n = SIZES[ver];

            int[] bits = new int[dc * 8 + 16];
            int bitPos = 0;
            bitPos = pushBits(bits, bitPos, 4, 4);
            bitPos = pushBits(bits, bitPos, raw.length, 8);
            for (byte b : raw) bitPos = pushBits(bits, bitPos, b & 0xFF, 8);
            int term = Math.min(4, dc * 8 - bitPos);
            bitPos = pushBits(bits, bitPos, 0, term);
            while ((bitPos & 7) != 0) bits[bitPos++] = 0;

            int[] data = new int[dc];
            int dCount = bitPos / 8;
            for (int i = 0; i < dCount; i++) {
                int v = 0;
                for (int j = 0; j < 8; j++) v = (v << 1) | bits[i * 8 + j];
                data[i] = v;
            }
            for (int p = 0; dCount < dc; p++, dCount++) {
                data[dCount] = ((p & 1) == 1) ? 0x11 : 0xEC;
            }

            int totB = b1c + b2c;
            int[][] dB = new int[totB][];
            int[][] eB = new int[totB][];
            int off = 0, bIdx = 0;
            for (int b = 0; b < b1c; b++) {
                dB[bIdx] = Arrays.copyOfRange(data, off, off + b1l);
                eB[bIdx] = rsEnc(dB[bIdx], ec);
                off += b1l; bIdx++;
            }
            for (int b = 0; b < b2c; b++) {
                dB[bIdx] = Arrays.copyOfRange(data, off, off + b2l);
                eB[bIdx] = rsEnc(dB[bIdx], ec);
                off += b2l; bIdx++;
            }

            int[] cw = new int[dc + totB * ec];
            int cwPos = 0;
            int maxL = Math.max(b1l, b2l);
            for (int i = 0; i < maxL; i++) {
                for (int b = 0; b < totB; b++) {
                    if (i < dB[b].length) cw[cwPos++] = dB[b][i];
                }
            }
            for (int i = 0; i < ec; i++) {
                for (int b = 0; b < totB; b++) cw[cwPos++] = eB[b][i];
            }

            boolean[][] mat = new boolean[n][n];
            boolean[][] fn = new boolean[n][n];
            placeFinder(mat, fn, n, 0, 0);
            placeFinder(mat, fn, n, 0, n - 7);
            placeFinder(mat, fn, n, n - 7, 0);
            for (int i = 8; i < n - 8; i++) {
                setF(mat, fn, n, 6, i, (i & 1) == 0);
                setF(mat, fn, n, i, 6, (i & 1) == 0);
            }
            for (int r0 : ALIGNS[ver]) {
                for (int c0 : ALIGNS[ver]) {
                    if (fn[r0][c0]) continue;
                    for (int dr = -2; dr <= 2; dr++) {
                        for (int dc2 = -2; dc2 <= 2; dc2++) {
                            setF(mat, fn, n, r0 + dr, c0 + dc2, Math.max(Math.abs(dr), Math.abs(dc2)) != 1);
                        }
                    }
                }
            }
            for (int i = 0; i < 9; i++) {
                if (!fn[8][i]) setF(mat, fn, n, 8, i, false);
                if (!fn[i][8]) setF(mat, fn, n, i, 8, false);
            }
            for (int i = 0; i < 8; i++) {
                setF(mat, fn, n, 8, n - 1 - i, false);
                setF(mat, fn, n, n - 1 - i, 8, false);
            }
            setF(mat, fn, n, n - 8, 8, true);

            if (ver == 7 || ver == 8) {
                int vb = (ver == 7) ? 0x07C94 : 0x085BC;
                for (int i = 0; i < 18; i++) {
                    boolean bit = ((vb >> i) & 1) != 0;
                    int a = i / 3, b = n - 11 + (i % 3);
                    setF(mat, fn, n, a, b, bit);
                    setF(mat, fn, n, b, a, bit);
                }
            }

            int bi = 0, tot = cw.length * 8;
            boolean up = true;
            for (int col = n - 1; col > 0; col -= 2) {
                if (col == 6) col--;
                for (int i = 0; i < n; i++) {
                    int r = up ? (n - 1 - i) : i;
                    for (int d = 0; d < 2; d++) {
                        int c = col - d;
                        if (!fn[r][c]) {
                            boolean bit = (bi < tot) && (((cw[bi >> 3] >> (7 - (bi & 7))) & 1) != 0);
                            bi++;
                            mat[r][c] = bit ^ (((r + c) & 1) == 0);
                        }
                    }
                }
                up = !up;
            }

            // Format info Level H (10) + Mask 0 (000) -> 0x1689
            int fmt = 0x1689;
            for (int i = 0; i <= 5; i++) mat[8][i] = ((fmt >> (14 - i)) & 1) != 0;
            mat[8][7] = ((fmt >> 8) & 1) != 0;
            mat[8][8] = ((fmt >> 7) & 1) != 0;
            mat[7][8] = ((fmt >> 6) & 1) != 0;
            for (int i = 0; i <= 5; i++) mat[5 - i][8] = ((fmt >> (5 - i)) & 1) != 0;
            for (int i = 0; i < 7; i++) mat[n - 1 - i][8] = ((fmt >> (14 - i)) & 1) != 0;
            for (int i = 0; i < 8; i++) mat[8][n - 8 + i] = ((fmt >> (7 - i)) & 1) != 0;

            return drawStyledBitmap(mat, n, sizePx);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap drawStyledBitmap(boolean[][] mat, int n, int sizePx) {
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float padOuter = sizePx * 0.008f;
        float radOuter = sizePx * 0.095f;

        // Cartao marfim com borda dourada
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#FCF9F2"));
        RectF card = new RectF(padOuter, padOuter, sizePx - padOuter, sizePx - padOuter);
        cv.drawRoundRect(card, radOuter, radOuter, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, sizePx * 0.01f));
        p.setColor(Color.parseColor("#E8BC66"));
        cv.drawRoundRect(card, radOuter, radOuter, p);

        float quiet = sizePx * 0.058f;
        float cell = (sizePx - quiet * 2f) / n;
        float mid = (n - 1) / 2f;
        float logoSpan = n * 0.24f;
        float exRx = logoSpan * 0.42f;
        float exRy = logoSpan * 0.52f;

        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#0A0E18"));
        RectF rf = new RectF();
        float inset = cell * 0.04f;
        float dotRad = cell * 0.38f;

        for (int r = 0; r < n; r++) {
            for (int c = 0; c < n; c++) {
                if (!mat[r][c] || isFinder(r, c, n)) continue;
                float dx = (c - mid) / exRx;
                float dy = (r - mid) / exRy;
                if (dx * dx + dy * dy < 1.0f) continue;
                float x0 = quiet + c * cell;
                float y0 = quiet + r * cell;
                rf.set(x0 + inset, y0 + inset, x0 + cell - inset, y0 + cell - inset);
                cv.drawRoundRect(rf, dotRad, dotRad, p);
            }
        }

        drawFinderEye(cv, p, quiet, cell, 0, 0);
        drawFinderEye(cv, p, quiet, cell, 0, n - 7);
        drawFinderEye(cv, p, quiet, cell, n - 7, 0);

        Bitmap logo = getLogoBitmap();
        if (logo != null) {
            float target = logoSpan * cell;
            float scale = Math.min(target / logo.getWidth(), target / logo.getHeight());
            float lw = logo.getWidth() * scale;
            float lh = logo.getHeight() * scale;
            RectF dst = new RectF((sizePx - lw) / 2f, (sizePx - lh) / 2f, (sizePx + lw) / 2f, (sizePx + lh) / 2f);
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            cv.drawBitmap(logo, null, dst, bp);
        }
        return bmp;
    }

    private static Bitmap getLogoBitmap() {
        if (sCachedLogo != null && !sCachedLogo.isRecycled()) return sCachedLogo;
        if (sAppCtx == null) {
            try {
                Object app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
                if (app instanceof Context) sAppCtx = ((Context) app).getApplicationContext();
            } catch (Throwable ignored) {}
        }
        if (sAppCtx == null) return null;
        try {
            int resId = sAppCtx.getResources().getIdentifier("surubim_s_qr_mark", "drawable", sAppCtx.getPackageName());
            if (resId != 0) {
                sCachedLogo = BitmapFactory.decodeResource(sAppCtx.getResources(), resId);
            }
        } catch (Throwable ignored) {}
        return sCachedLogo;
    }

    private static void drawFinderEye(Canvas cv, Paint p, float quiet, float cell, int r0, int c0) {
        float x0 = quiet + c0 * cell;
        float y0 = quiet + r0 * cell;
        float w = 7f * cell;
        p.setColor(Color.parseColor("#0A0E18"));
        cv.drawRoundRect(new RectF(x0, y0, x0 + w, y0 + w), cell * 1.15f, cell * 1.15f, p);
        p.setColor(Color.parseColor("#FCF9F2"));
        cv.drawRoundRect(new RectF(x0 + cell, y0 + cell, x0 + w - cell, y0 + w - cell), cell * 0.5f, cell * 0.5f, p);
        p.setColor(Color.parseColor("#845810"));
        cv.drawRoundRect(new RectF(x0 + 2f * cell, y0 + 2f * cell, x0 + w - 2f * cell, y0 + w - 2f * cell), cell * 0.5f, cell * 0.5f, p);
    }

    private static boolean isFinder(int r, int c, int n) {
        return (r < 7 && c < 7) || (r < 7 && c >= n - 7) || (r >= n - 7 && c < 7);
    }

    private static void setF(boolean[][] mat, boolean[][] fn, int n, int r, int c, boolean k) {
        if (r >= 0 && r < n && c >= 0 && c < n) {
            mat[r][c] = k;
            fn[r][c] = true;
        }
    }

    private static void placeFinder(boolean[][] mat, boolean[][] fn, int n, int r0, int c0) {
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                boolean inB = (dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6);
                boolean dark = inB && (dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
                setF(mat, fn, n, r0 + dr, c0 + dc, dark);
            }
        }
    }

    private static int pushBits(int[] bits, int pos, int val, int cnt) {
        for (int i = cnt - 1; i >= 0; i--) bits[pos++] = (val >> i) & 1;
        return pos;
    }

    private static int gfMul(int a, int b) {
        return (a != 0 && b != 0) ? EXP[LOG[a] + LOG[b]] : 0;
    }

    private static int[] rsEnc(int[] msg, int ec) {
        int[] g = { 1 };
        for (int i = 0; i < ec; i++) {
            int[] nxt = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) {
                nxt[j] ^= g[j];
                nxt[j + 1] ^= gfMul(g[j], EXP[i]);
            }
            g = nxt;
        }
        int[] rem = new int[ec];
        for (int b : msg) {
            int f = b ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ec - 1);
            rem[ec - 1] = 0;
            if (f != 0) {
                for (int i = 0; i < ec; i++) rem[i] ^= gfMul(g[i + 1], f);
            }
        }
        return rem;
    }
}
