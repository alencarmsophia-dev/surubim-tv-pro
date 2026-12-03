package app.surubim.tv;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Gerador offline de QR Code (ISO 18004, versões 1..6, nível L, máscara 0) em Java puro.
 * Zero dependências externas, gera Bitmap nítido para exibição na TV.
 */
public class QrBitmapHelper {
    private static final int[] SIZES = {0, 21, 25, 29, 33, 37, 41};
    private static final int[] DCS   = {0, 19, 34, 55, 80, 108, 136};
    private static final int[] ECS   = {0, 7, 10, 15, 20, 26, 18};
    private static final int[] BLKS  = {0, 1, 1, 1, 1, 1, 2};
    private static final int[][] ALIGNS = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}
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

    private static int mul(int a, int b) {
        return (a != 0 && b != 0) ? EXP[LOG[a] + LOG[b]] : 0;
    }

    private static int[] rsGen(int deg) {
        int[] p = {1};
        for (int i = 0; i < deg; i++) {
            int[] n = new int[p.length + 1];
            for (int j = 0; j < p.length; j++) {
                n[j] ^= p[j];
                n[j + 1] ^= mul(p[j], EXP[i]);
            }
            p = n;
        }
        return p;
    }

    private static int[] rsEnc(int[] msg, int ec) {
        int[] g = rsGen(ec);
        int[] r = new int[ec];
        for (int b : msg) {
            int f = b ^ r[0];
            System.arraycopy(r, 1, r, 0, ec - 1);
            r[ec - 1] = 0;
            if (f != 0) {
                for (int i = 0; i < ec; i++) r[i] ^= mul(g[i + 1], f);
            }
        }
        return r;
    }

    private static void pushBits(List<Integer> bits, int val, int count) {
        for (int i = count - 1; i >= 0; i--) bits.add((val >> i) & 1);
    }

    public static Bitmap render(String text, int sizePx) {
        if (text == null || text.isEmpty()) return null;
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        int ver = -1;
        for (int v = 1; v <= 6; v++) {
            if (raw.length <= DCS[v] - 2) { ver = v; break; }
        }
        if (ver < 0) return null;

        int dc = DCS[ver], ec = ECS[ver], bc = BLKS[ver], n = SIZES[ver];
        List<Integer> bits = new ArrayList<>(dc * 8);
        pushBits(bits, 4, 4);
        pushBits(bits, raw.length, 8);
        for (byte b : raw) pushBits(bits, b & 0xFF, 8);
        pushBits(bits, 0, Math.min(4, dc * 8 - bits.size()));
        while (bits.size() % 8 != 0) bits.add(0);

        int[] data = new int[dc];
        int dataLen = bits.size() / 8;
        for (int i = 0; i < dataLen; i++) {
            int v = 0;
            for (int j = 0; j < 8; j++) v = (v << 1) | bits.get(i * 8 + j);
            data[i] = v;
        }
        for (int p = 0; dataLen < dc; p++, dataLen++) {
            data[dataLen] = (p % 2 == 1) ? 0x11 : 0xEC;
        }

        int bLen = dc / bc;
        int[][] dB = new int[bc][bLen];
        int[][] eB = new int[bc][ec];
        for (int b = 0; b < bc; b++) {
            System.arraycopy(data, b * bLen, dB[b], 0, bLen);
            eB[b] = rsEnc(dB[b], ec);
        }

        int[] cw = new int[dc + ec * bc];
        int ci = 0;
        for (int i = 0; i < bLen; i++) for (int b = 0; b < bc; b++) cw[ci++] = dB[b][i];
        for (int i = 0; i < ec; i++) for (int b = 0; b < bc; b++) cw[ci++] = eB[b][i];

        boolean[][] mat = new boolean[n][n];
        boolean[][] fn  = new boolean[n][n];
        setFinder(mat, fn, n, 0, 0);
        setFinder(mat, fn, n, 0, n - 7);
        setFinder(mat, fn, n, n - 7, 0);
        for (int i = 8; i < n - 8; i++) {
            setF(mat, fn, n, 6, i, i % 2 == 0);
            setF(mat, fn, n, i, 6, i % 2 == 0);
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

        int bi = 0;
        boolean up = true;
        int tot = cw.length * 8;
        for (int col = n - 1; col > 0; col -= 2) {
            if (col == 6) col--;
            for (int i = 0; i < n; i++) {
                int r = up ? (n - 1 - i) : i;
                for (int d = 0; d < 2; d++) {
                    int c = col - d;
                    if (!fn[r][c]) {
                        int bit = (bi < tot) ? ((cw[bi >> 3] >> (7 - (bi & 7))) & 1) : 0;
                        bi++;
                        mat[r][c] = ((bit ^ (((r + c) % 2 == 0) ? 1 : 0)) == 1);
                    }
                }
            }
            up = !up;
        }

        int fmt = 0x77C4;
        for (int i = 0; i <= 5; i++) mat[8][i] = ((fmt >> (14 - i)) & 1) == 1;
        mat[8][7] = ((fmt >> 8) & 1) == 1;
        mat[8][8] = ((fmt >> 7) & 1) == 1;
        mat[7][8] = ((fmt >> 6) & 1) == 1;
        for (int i = 0; i <= 5; i++) mat[5 - i][8] = ((fmt >> (5 - i)) & 1) == 1;
        for (int i = 0; i < 8; i++) mat[8][n - 1 - i] = ((fmt >> i) & 1) == 1;
        for (int i = 0; i < 7; i++) mat[n - 1 - i][8] = ((fmt >> (14 - i)) & 1) == 1;

        int quiet = 3;
        int totalModules = n + quiet * 2;
        int scale = Math.max(4, sizePx / totalModules);
        int outSize = totalModules * scale;
        int[] pixels = new int[outSize * outSize];
        int dark = Color.parseColor("#080A0F");
        int light = Color.WHITE;
        for (int y = 0; y < outSize; y++) {
            int mr = (y / scale) - quiet;
            int rowOff = y * outSize;
            for (int x = 0; x < outSize; x++) {
                int mc = (x / scale) - quiet;
                boolean on = (mr >= 0 && mr < n && mc >= 0 && mc < n && mat[mr][mc]);
                pixels[rowOff + x] = on ? dark : light;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        bmp.setPixels(pixels, 0, outSize, 0, 0, outSize, outSize);
        return bmp;
    }

    private static void setF(boolean[][] mat, boolean[][] fn, int n, int r, int c, boolean k) {
        if (r >= 0 && r < n && c >= 0 && c < n) {
            mat[r][c] = k;
            fn[r][c] = true;
        }
    }

    private static void setFinder(boolean[][] mat, boolean[][] fn, int n, int r0, int c0) {
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                boolean inB = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
                boolean on = inB && (dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
                setF(mat, fn, n, r0 + dr, c0 + dc, on);
            }
        }
    }
}
