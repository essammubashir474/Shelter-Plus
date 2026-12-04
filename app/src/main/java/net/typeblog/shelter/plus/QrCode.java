package net.typeblog.shelter.plus;

import android.graphics.Bitmap;

import java.nio.charset.StandardCharsets;

// A small QR code encoder (ISO/IEC 18004), enough to show a set-up code on screen for a friend's
// camera: byte mode, error correction level M (L when the text is long), versions 1 to 40, with
// the mask chosen by the standard's penalty rules. No library needed.
// The steps follow the well-known layout of Project Nayuki's "QR Code generator library"
// (Copyright (c) Project Nayuki, MIT License, https://www.nayuki.io/page/qr-code-generator-library).
// Checked against the standard's format-information table and a published Reed-Solomon example.
public final class QrCode {
    private QrCode() {
    }

    // Error correction codewords per block, and number of blocks, by level (L, M) and version
    private static final int[][] ECC_PER_BLOCK = {
            {-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30},
            {-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28}};
    private static final int[][] NUM_BLOCKS = {
            {-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25},
            {-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49}};
    // The two bits of each level in the format information (L = 01, M = 00)
    private static final int[] FORMAT_BITS = {1, 0};
    private static final int LOW = 0, MEDIUM = 1;

    private static final class Grid {
        final int size;
        final boolean[][] dark, function;

        Grid(int version) {
            size = version * 4 + 17;
            dark = new boolean[size][size];
            function = new boolean[size][size];
        }

        void set(int x, int y, boolean on) {
            dark[y][x] = on;
            function[y][x] = true;
        }
    }

    // The modules of the QR code for the text ([y][x], true = dark), or null if it is too long
    public static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        for (int level : new int[]{MEDIUM, LOW}) {
            for (int version = 1; version <= 40; version++) {
                int countBits = version <= 9 ? 8 : 16;
                int needed = 4 + countBits + data.length * 8;
                if (needed <= dataCodewords(version, level) * 8) return build(data, version, level);
            }
        }
        return null;
    }

    private static int rawModules(int version) {
        int result = (16 * version + 128) * version + 64;
        if (version >= 2) {
            int numAlign = version / 7 + 2;
            result -= (25 * numAlign - 10) * numAlign - 55;
            if (version >= 7) result -= 36;
        }
        return result;
    }

    private static int dataCodewords(int version, int level) {
        return rawModules(version) / 8 - ECC_PER_BLOCK[level][version] * NUM_BLOCKS[level][version];
    }

    private static boolean[][] build(byte[] data, int version, int level) {
        // ---- the bits: mode, length, data, terminator, padding ----
        int capacity = dataCodewords(version, level);
        byte[] codewords = new byte[capacity];
        int[] pos = {0};
        appendBits(codewords, pos, 0x4, 4);
        appendBits(codewords, pos, data.length, version <= 9 ? 8 : 16);
        for (byte b : data) appendBits(codewords, pos, b & 0xFF, 8);
        appendBits(codewords, pos, 0, Math.min(4, capacity * 8 - pos[0]));
        appendBits(codewords, pos, 0, (8 - pos[0] % 8) % 8);
        for (int pad = 0xEC; pos[0] < capacity * 8; pad ^= 0xEC ^ 0x11) appendBits(codewords, pos, pad, 8);

        byte[] all = addEccAndInterleave(codewords, version, level);

        // ---- the picture ----
        Grid g = new Grid(version);
        drawFunctionPatterns(g, version, level);
        drawCodewords(g, all);
        int best = 0;
        long bestPenalty = Long.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            applyMask(g, mask);
            drawFormatBits(g, level, mask);
            long p = penalty(g);
            if (p < bestPenalty) {
                best = mask;
                bestPenalty = p;
            }
            applyMask(g, mask); // undo
        }
        applyMask(g, best);
        drawFormatBits(g, level, best);
        return g.dark;
    }

    private static void appendBits(byte[] out, int[] pos, int value, int length) {
        for (int i = length - 1; i >= 0; i--) {
            if (((value >>> i) & 1) != 0) out[pos[0] >>> 3] |= (byte) (0x80 >>> (pos[0] & 7));
            pos[0]++;
        }
    }

    // ---- error correction ----

    private static byte[] addEccAndInterleave(byte[] data, int version, int level) {
        int numBlocks = NUM_BLOCKS[level][version];
        int eccLen = ECC_PER_BLOCK[level][version];
        int raw = rawModules(version) / 8;
        int numShort = numBlocks - raw % numBlocks;
        int shortLen = raw / numBlocks;
        byte[][] blocks = new byte[numBlocks][];
        byte[] divisor = rsDivisor(eccLen);
        for (int i = 0, k = 0; i < numBlocks; i++) {
            int datLen = shortLen - eccLen + (i < numShort ? 0 : 1);
            byte[] dat = java.util.Arrays.copyOfRange(data, k, k + datLen);
            k += datLen;
            byte[] block = java.util.Arrays.copyOf(dat, shortLen + 1);
            byte[] ecc = rsRemainder(dat, divisor);
            System.arraycopy(ecc, 0, block, block.length - eccLen, ecc.length);
            blocks[i] = block;
        }
        byte[] result = new byte[raw];
        for (int i = 0, k = 0; i < blocks[0].length; i++) {
            for (int j = 0; j < blocks.length; j++) {
                // Short blocks have no byte at this place
                if (i != shortLen - eccLen || j >= numShort) result[k++] = blocks[j][i];
            }
        }
        return result;
    }

    private static byte[] rsDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) rsMultiply(result[j] & 0xFF, root);
                if (j + 1 < result.length) result[j] ^= result[j + 1];
            }
            root = rsMultiply(root, 0x02);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) result[i] ^= (byte) rsMultiply(divisor[i] & 0xFF, factor);
        }
        return result;
    }

    // Multiplication in GF(2^8) modulo x^8 + x^4 + x^3 + x^2 + 1
    private static int rsMultiply(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    // ---- fixed patterns ----

    private static void drawFunctionPatterns(Grid g, int version, int level) {
        int size = g.size;
        for (int i = 0; i < size; i++) {
            g.set(6, i, i % 2 == 0);
            g.set(i, 6, i % 2 == 0);
        }
        drawFinder(g, 3, 3);
        drawFinder(g, size - 4, 3);
        drawFinder(g, 3, size - 4);
        int[] align = alignmentPositions(version);
        int n = align.length;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                // Not over the three finder patterns
                if ((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        g.set(align[i] + dx, align[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
                    }
                }
            }
        }
        drawFormatBits(g, level, 0); // reserves the places; drawn again after masking
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean bit = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, b = i / 3;
                g.set(a, b, bit);
                g.set(b, a, bit);
            }
        }
    }

    private static void drawFinder(Grid g, int x, int y) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                int xx = x + dx, yy = y + dy;
                if (xx >= 0 && xx < g.size && yy >= 0 && yy < g.size) g.set(xx, yy, dist != 2 && dist != 4);
            }
        }
    }

    private static int[] alignmentPositions(int version) {
        if (version == 1) return new int[0];
        int numAlign = version / 7 + 2;
        int step = (version * 8 + numAlign * 3 + 5) / (numAlign * 4 - 4) * 2;
        int[] result = new int[numAlign];
        result[0] = 6;
        for (int i = numAlign - 1, p = version * 4 + 10; i >= 1; i--, p -= step) result[i] = p;
        return result;
    }

    private static void drawFormatBits(Grid g, int level, int mask) {
        int data = FORMAT_BITS[level] << 3 | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        int size = g.size;
        for (int i = 0; i <= 5; i++) g.set(8, i, bit(bits, i));
        g.set(8, 7, bit(bits, 6));
        g.set(8, 8, bit(bits, 7));
        g.set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) g.set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) g.set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) g.set(8, size - 15 + i, bit(bits, i));
        g.set(8, size - 8, true); // always dark
    }

    private static boolean bit(int x, int i) {
        return ((x >>> i) & 1) != 0;
    }

    // ---- data ----

    private static void drawCodewords(Grid g, byte[] data) {
        int size = g.size;
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5; // the vertical timing pattern
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!g.function[y][x] && i < data.length * 8) {
                        g.dark[y][x] = ((data[i >>> 3] >>> (7 - (i & 7))) & 1) != 0;
                        i++;
                    }
                }
            }
        }
    }

    private static void applyMask(Grid g, int mask) {
        for (int y = 0; y < g.size; y++) {
            for (int x = 0; x < g.size; x++) {
                if (g.function[y][x]) continue;
                boolean invert;
                switch (mask) {
                    case 0: invert = (x + y) % 2 == 0; break;
                    case 1: invert = y % 2 == 0; break;
                    case 2: invert = x % 3 == 0; break;
                    case 3: invert = (x + y) % 3 == 0; break;
                    case 4: invert = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: invert = x * y % 2 + x * y % 3 == 0; break;
                    case 6: invert = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: invert = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (invert) g.dark[y][x] = !g.dark[y][x];
            }
        }
    }

    // The standard's penalty: long runs, 2x2 blocks, finder-like patterns, dark/light balance
    private static long penalty(Grid g) {
        int size = g.size;
        long result = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < size; a++) {
                int run = 1;
                for (int b = 1; b <= size; b++) {
                    boolean same = b < size && at(g, pass, a, b) == at(g, pass, a, b - 1);
                    if (same) {
                        run++;
                    } else {
                        if (run >= 5) result += 3 + (run - 5);
                        run = 1;
                    }
                }
                // 1:1:3:1:1 with four light modules on one side
                for (int b = -4; b < size; b++) {
                    if (pattern(g, pass, a, b, true) || pattern(g, pass, a, b, false)) result += 40;
                }
            }
        }
        int darkCount = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (g.dark[y][x]) darkCount++;
                if (x + 1 < size && y + 1 < size) {
                    boolean c = g.dark[y][x];
                    if (c == g.dark[y][x + 1] && c == g.dark[y + 1][x] && c == g.dark[y + 1][x + 1]) result += 3;
                }
            }
        }
        int total = size * size;
        int k = (Math.abs(darkCount * 20 - total * 10) + total - 1) / total - 1;
        result += Math.max(0, k) * 10L;
        return result;
    }

    // Module b of row a (pass 0) or column a (pass 1); outside the code is light
    private static boolean at(Grid g, int pass, int a, int b) {
        if (b < 0 || b >= g.size) return false;
        return pass == 0 ? g.dark[a][b] : g.dark[b][a];
    }

    private static final boolean[] FINDER_LIKE = {true, false, true, true, true, false, true};

    private static boolean pattern(Grid g, int pass, int a, int start, boolean lightBefore) {
        int from = lightBefore ? start + 4 : start;
        for (int i = 0; i < 7; i++) if (at(g, pass, a, from + i) != FINDER_LIKE[i]) return false;
        int lightFrom = lightBefore ? start : start + 7;
        for (int i = 0; i < 4; i++) if (at(g, pass, a, lightFrom + i)) return false;
        return true;
    }

    // ---- picture ----

    // The code as a black-on-white picture with the quiet zone around it, about px wide
    public static Bitmap bitmap(boolean[][] modules, int px) {
        int n = modules.length + 8;
        int scale = Math.max(1, px / n);
        int side = n * scale;
        int[] pixels = new int[side * side];
        for (int y = 0; y < side; y++) {
            int my = y / scale - 4;
            for (int x = 0; x < side; x++) {
                int mx = x / scale - 4;
                boolean on = my >= 0 && my < modules.length && mx >= 0 && mx < modules.length && modules[my][mx];
                pixels[y * side + x] = on ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888);
    }
}
