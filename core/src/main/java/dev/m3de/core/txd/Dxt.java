package dev.m3de.core.txd;

/** Compressão DXT (BC1/BC2/BC3). Pixels RGBA, 4 bytes por pixel. */
final class Dxt {
    private Dxt() {}

    static byte[] decode(byte[] src, int w, int h, int kind) {
        byte[] out = new byte[w * h * 4];
        int blockSize = kind == 1 ? 8 : 16;
        byte[] block = new byte[64];
        int at = 0;
        for (int by = 0; by < h; by += 4) {
            for (int bx = 0; bx < w; bx += 4) {
                if (at + blockSize > src.length) return out;
                decodeColor(src, at + blockSize - 8, block, kind == 1);
                if (kind == 3) {
                    for (int i = 0; i < 16; i++) {
                        int nibble = (src[at + i / 2] >>> (i % 2 * 4)) & 0xF;
                        block[i * 4 + 3] = (byte) (nibble * 17);
                    }
                } else if (kind == 5) {
                    int[] alpha = alphaTable(src[at] & 0xFF, src[at + 1] & 0xFF);
                    long bits = 0;
                    for (int i = 0; i < 6; i++) bits |= (long) (src[at + 2 + i] & 0xFF) << (8 * i);
                    for (int i = 0; i < 16; i++) block[i * 4 + 3] = (byte) alpha[(int) (bits >>> (3 * i)) & 7];
                }
                for (int y = 0; y < 4 && by + y < h; y++)
                    for (int x = 0; x < 4 && bx + x < w; x++)
                        System.arraycopy(block, (y * 4 + x) * 4, out, ((by + y) * w + bx + x) * 4, 4);
                at += blockSize;
            }
        }
        return out;
    }

    private static void decodeColor(byte[] src, int at, byte[] block, boolean dxt1) {
        int c0 = (src[at] & 0xFF) | (src[at + 1] & 0xFF) << 8;
        int c1 = (src[at + 2] & 0xFF) | (src[at + 3] & 0xFF) << 8;
        int[][] p = palette(c0, c1, dxt1);
        for (int i = 0; i < 16; i++) {
            int idx = (src[at + 4 + i / 4] >>> (i % 4 * 2)) & 3;
            for (int k = 0; k < 4; k++) block[i * 4 + k] = (byte) p[idx][k];
        }
    }

    private static int[][] palette(int c0, int c1, boolean dxt1) {
        int[][] p = new int[4][];
        p[0] = rgb565(c0);
        p[1] = rgb565(c1);
        p[2] = new int[]{0, 0, 0, 255};
        p[3] = new int[]{0, 0, 0, 255};
        boolean fourColors = !dxt1 || c0 > c1;
        for (int k = 0; k < 3; k++) {
            if (fourColors) {
                p[2][k] = (2 * p[0][k] + p[1][k]) / 3;
                p[3][k] = (p[0][k] + 2 * p[1][k]) / 3;
            } else {
                p[2][k] = (p[0][k] + p[1][k]) / 2;
            }
        }
        if (!fourColors) p[3][3] = 0;
        return p;
    }

    static int[] rgb565(int c) {
        int r = c >>> 11 & 31, g = c >>> 5 & 63, b = c & 31;
        return new int[]{r << 3 | r >>> 2, g << 2 | g >>> 4, b << 3 | b >>> 2, 255};
    }

    private static int to565(int r, int g, int b) {
        return (r * 31 + 127) / 255 << 11 | (g * 63 + 127) / 255 << 5 | (b * 31 + 127) / 255;
    }

    private static int[] alphaTable(int a0, int a1) {
        int[] t = new int[8];
        t[0] = a0;
        t[1] = a1;
        if (a0 > a1) {
            for (int i = 1; i < 7; i++) t[i + 1] = ((7 - i) * a0 + i * a1) / 7;
        } else {
            for (int i = 1; i < 5; i++) t[i + 1] = ((5 - i) * a0 + i * a1) / 5;
            t[6] = 0;
            t[7] = 255;
        }
        return t;
    }

    /** Codifica DXT1 (opaco) ou DXT5 (com alfa). */
    static byte[] encode(byte[] rgba, int w, int h, boolean withAlpha) {
        int blockSize = withAlpha ? 16 : 8;
        int bw = Math.max(1, (w + 3) / 4), bh = Math.max(1, (h + 3) / 4);
        byte[] out = new byte[bw * bh * blockSize];
        int[][] px = new int[16][4];
        int at = 0;
        for (int by = 0; by < bh; by++) {
            for (int bx = 0; bx < bw; bx++) {
                for (int i = 0; i < 16; i++) {
                    int x = Math.min(bx * 4 + i % 4, w - 1), y = Math.min(by * 4 + i / 4, h - 1);
                    for (int k = 0; k < 4; k++) px[i][k] = rgba[(y * w + x) * 4 + k] & 0xFF;
                }
                if (withAlpha) {
                    encodeAlpha(px, out, at);
                    encodeColor(px, out, at + 8);
                } else {
                    encodeColor(px, out, at);
                }
                at += blockSize;
            }
        }
        return out;
    }

    private static void encodeAlpha(int[][] px, byte[] out, int at) {
        int min = 255, max = 0;
        for (int[] p : px) {
            min = Math.min(min, p[3]);
            max = Math.max(max, p[3]);
        }
        out[at] = (byte) max;
        out[at + 1] = (byte) min;
        int[] table = alphaTable(max, min);
        long bits = 0;
        for (int i = 0; i < 16; i++) {
            int best = 0;
            for (int j = 1; j < 8; j++) {
                if (Math.abs(table[j] - px[i][3]) < Math.abs(table[best] - px[i][3])) best = j;
            }
            bits |= (long) best << (3 * i);
        }
        for (int i = 0; i < 6; i++) out[at + 2 + i] = (byte) (bits >>> (8 * i));
    }

    private static void encodeColor(int[][] px, byte[] out, int at) {
        // extremos: os dois pixels mais distantes entre si
        int a = 0, b = 0, far = -1;
        for (int i = 0; i < 16; i++)
            for (int j = i + 1; j < 16; j++) {
                int d = distance(px[i], px[j]);
                if (d > far) {
                    far = d;
                    a = i;
                    b = j;
                }
            }
        int c0 = to565(px[a][0], px[a][1], px[a][2]);
        int c1 = to565(px[b][0], px[b][1], px[b][2]);
        if (c0 < c1) {
            int t = c0;
            c0 = c1;
            c1 = t;
        }
        int bits = 0;
        if (c0 != c1) {
            int[][] pal = palette(c0, c1, false);
            for (int i = 0; i < 16; i++) {
                int best = 0;
                for (int j = 1; j < 4; j++) if (distance(pal[j], px[i]) < distance(pal[best], px[i])) best = j;
                bits |= best << (2 * i);
            }
        }
        out[at] = (byte) c0;
        out[at + 1] = (byte) (c0 >>> 8);
        out[at + 2] = (byte) c1;
        out[at + 3] = (byte) (c1 >>> 8);
        for (int i = 0; i < 4; i++) out[at + 4 + i] = (byte) (bits >>> (8 * i));
    }

    private static int distance(int[] a, int[] b) {
        int r = a[0] - b[0], g = a[1] - b[1], bl = a[2] - b[2];
        return r * r + g * g + bl * bl;
    }
}
