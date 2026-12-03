package app.surubim.tv;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Gerador local leve de QR Code (Byte mode, ECC Level L, Versões 1..6) sem bibliotecas externas.
 */
public class QrCode {
    private static final int[] SIZES  = {0, 21, 25, 29, 33, 37, 41};
    private static final int[] DCS    = {0, 19, 34, 55, 80, 108, 136};
    private static final int[] ECS    = {0, 7, 10, 15, 20, 26, 18};
    private static final int[] BLOCKS = {0, 1, 1, 1, 1, 1, 2};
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

    private static int gfMul(int a, int b) {
        return (a == 0 || b == 0) ? 0 : EXP[LOG[a] + LOG[b]];
    }

    private static int[] rsGen(int deg) {
        int[] poly = new int[]{1};
        for (int i = 0; i < deg; i++) {
            int[] next = new int[poly.length + 1];
            for (int j = 0; j < poly.length; j++) {
                next[j] ^= poly[j];
                next[j + 1] ^= gfMul(poly[j], EXP[i]);
            }
            poly = next;
        }
        return poly;
    }

    private static int[] rsEncode(int[] msg, int ecLen) {
        int[] gen = rsGen(ecLen);
        int[] res = new int[ecLen];
        for (int b : msg) {
            int f = b ^ res[0];
            System.arraycopy(res, 1, res, 0, ecLen - 1);
            res[ecLen - 1] = 0;
            if (f != 0) {
                for (int i = 0; i < ecLen; i++) res[i] ^= gfMul(gen[i + 1], f);
            }
        }
        return res;
    }

    public static Bitmap renderBitmap(String text, int pixelSize) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        int ver = -1;
        for (int v = 1; v <= 6; v++) {
            if (raw.length <= DCS[v] - 2) { ver = v; break; }
        }
        if (ver < 0) return null;

        int dc = DCS[ver], ec = ECS[ver], blkCnt = BLOCKS[ver], n = SIZES[ver];

        List<Integer> bits = new ArrayList<>(dc * 8);
        pushBits(bits, 0b0100, 4);
        pushBits(bits, raw.length, 8);
        for (byte b : raw) pushBits(bits, b & 0xFF, 8);
        int maxBits = dc * 8;
        pushBits(bits, 0, Math.min(4, maxBits - bits.size()));
        while (bits.size() % 8 != 0) bits.add(0);

        int[] data = new int[dc];
        int di = 0;
        for (int i = 0; i < bits.size(); i += 8) {
            int v = 0;
            for (int j = 0; j < 8; j++) v = (v << 1) | bits.get(i + j);
            data[di++] = v;
        }
        for (int p = 0; di < dc; p++) data[di++] = (p % 2 == 0) ? 0xEC : 0x11;

        int bLen = dc / blkCnt;
        int[][] dBlocks = new int[blkCnt][bLen];
        int[][] eBlocks = new int[blkCnt][ec];
        for (int b = 0; b < blkCnt; b++) {
            System.arraycopy(data, b * bLen, dBlocks[b], 0, bLen);
            eBlocks[b] = rsEncode(dBlocks[b], ec);
        }

        int[] codewords = new int[dc + ec * blkCnt];
        int ci = 0;
        for (int i = 0; i < bLen; i++) for (int b = 0; b < blkCnt; b++) codewords[ci++] = dBlocks[b][i];
        for (int i = 0; i < ec; i++) for (int b = 0; b < blkCnt; b++) codewords[ci++] = eBlocks[b][i];

        byte[][] mat = new byte[n][n];
        boolean[][] fn = new boolean[n][n];

        finder(mat, fn, n, 0, 0);
        finder(mat, fn, n, 0, n - 7);
        finder(mat, fn, n, n - 7, 0);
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

        int totalBits = codewords.length * 8;
        int bi = 0;
        boolean up = true;
        for (int col = n - 1; col > 0; col -= 2) {
            if (col == 6) col--;
            for (int i = 0; i < n; i++) {
                int r = up ? (n - 1 - i) : i;
                for (int d = 0; d < 2; d++) {
                    int c = col - d;
                    if (!fn[r][c]) {
                        int bit = 0;
                        if (bi < totalBits) {
                            bit = (codewords[bi / 8] >> (7 - (bi % 8))) & 1;
                            bi++;
                        }
                        mat[r][c] = (byte) (bit ^ (((r + c) % 2 == 0) ? 1 : 0));
                    }
                }
            }
            up = !up;
        }

        int fmt = 0x77C4; // ECC Level L + Mask 0
        for (int i = 0; i <= 5; i++) mat[8][i] = (byte) ((fmt >> (14 - i)) & 1);
        mat[8][7] = (byte) ((fmt >> 8) & 1);
        mat[8][8] = (byte) ((fmt >> 7) & 1);
        mat[7][8] = (byte) ((fmt >> 6) & 1);
        for (int i = 0; i <= 5; i++) mat[5 - i][8] = (byte) ((fmt >> (5 - i)) & 1);
        for (int i = 0; i < 8; i++) mat[8][n - 1 - i] = (byte) ((fmt >> i) & 1);
        for (int i = 0; i < 7; i++) mat[n - 1 - i][8] = (byte) ((fmt >> (14 - i)) & 1);

        int quiet = 3;
        int modules = n + quiet * 2;
        int scale = Math.max(4, pixelSize / modules);
        int outSz = modules * scale;
        int[] pixels = new int[outSz * outSz];
        int fg = Color.parseColor("#080A0F");
        for (int y = 0; y < outSz; y++) {
            int mr = (y / scale) - quiet;
            for (int x = 0; x < outSz; x++) {
                int mc = (x / scale) - quiet;
                boolean dark = mr >= 0 && mr < n && mc >= 0 && mc < n && mat[mr][mc] == 1;
                pixels[y * outSz + x] = dark ? fg : Color.WHITE;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(outSz, outSz, Bitmap.Config.RGB_565);
        bmp.setPixels(pixels, 0, outSz, 0, 0, outSz, outSz);
        return bmp;
    }

    private static void pushBits(List<Integer> bits, int val, int count) {
        for (int i = count - 1; i >= 0; i--) bits.add((val >> i) & 1);
    }

    private static void setF(byte[][] mat, boolean[][] fn, int n, int r, int c, boolean black) {
        if (r >= 0 && r < n && c >= 0 && c < n) {
            mat[r][c] = (byte) (black ? 1 : 0);
            fn[r][c] = true;
        }
    }

    private static void finder(byte[][] mat, boolean[][] fn, int n, int r0, int c0) {
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                int r = r0 + dr, c = c0 + dc;
                if (r < 0 || r >= n || c < 0 || c >= n) continue;
                boolean inB = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
                boolean black = inB && (dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
                setF(mat, fn, n, r, c, black);
            }
        }
    }
}
