package org.kioskclock.nav;

import java.nio.charset.StandardCharsets;

/**
 * Minimal QR code encoder (byte mode, error correction M, versions 1–10: up to 213 bytes), so the
 * clock can show its setup addresses as a code to scan instead of a URL to type. Follows ISO/IEC
 * 18004 the way Project Nayuki's reference encoder does; checked against a real decoder in tests.
 * Pure Java, no Android classes.
 */
final class Qr {
    // Per version 1..10, error correction level M.
    private static final int[] EC_PER_BLOCK = {-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] BLOCKS = {-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    private static final int FORMAT_M = 0;   // the two ECL bits for M

    final int size;
    private final boolean[][] dark, function;

    private Qr(int version) {
        size = version * 4 + 17;
        dark = new boolean[size][size];
        function = new boolean[size][size];
    }

    boolean get(int x, int y) { return dark[y][x]; }

    /** Encodes text (UTF-8); null if it is too long for version 10. */
    static Qr encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        for (int v = 1; v <= 10; v++) {
            int capacityBits = dataCodewords(v) * 8;
            int needed = 4 + (v < 10 ? 8 : 16) + data.length * 8;
            if (needed <= capacityBits) return build(v, data);
        }
        return null;
    }

    private static int rawCodewords(int ver) {
        int result = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int align = ver / 7 + 2;
            result -= (25 * align - 10) * align - 55;
            if (ver >= 7) result -= 36;
        }
        return result / 8;
    }

    private static int dataCodewords(int ver) { return rawCodewords(ver) - EC_PER_BLOCK[ver] * BLOCKS[ver]; }

    private static Qr build(int ver, byte[] data) {
        // Bit stream: mode, count, bytes, terminator, padding.
        int cap = dataCodewords(ver);
        Bits bb = new Bits(cap * 8);
        bb.add(0x4, 4);
        bb.add(data.length, ver < 10 ? 8 : 16);
        for (byte b : data) bb.add(b & 0xFF, 8);
        bb.add(0, Math.min(4, cap * 8 - bb.len));
        bb.add(0, (8 - bb.len % 8) % 8);
        for (int pad = 0xEC; bb.len < cap * 8; pad ^= 0xEC ^ 0x11) bb.add(pad, 8);
        byte[] codewords = interleave(ver, bb.bytes());

        Qr q = new Qr(ver);
        q.drawFunctionPatterns(ver);
        q.drawCodewords(codewords);
        int best = 0;
        long bestPenalty = Long.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            q.applyMask(m);
            q.drawFormat(m);
            long p = q.penalty();
            if (p < bestPenalty) { bestPenalty = p; best = m; }
            q.applyMask(m);   // XOR again = undo
        }
        q.applyMask(best);
        q.drawFormat(best);
        return q;
    }

    private static byte[] interleave(int ver, byte[] data) {
        int numBlocks = BLOCKS[ver], ecLen = EC_PER_BLOCK[ver], raw = rawCodewords(ver);
        int numShort = numBlocks - raw % numBlocks, shortLen = raw / numBlocks;
        byte[][] blocks = new byte[numBlocks][];
        byte[][] ecc = new byte[numBlocks][];
        byte[] divisor = rsDivisor(ecLen);
        for (int i = 0, k = 0; i < numBlocks; i++) {
            int len = shortLen - ecLen + (i < numShort ? 0 : 1);
            blocks[i] = java.util.Arrays.copyOfRange(data, k, k + len);
            k += len;
            ecc[i] = rsRemainder(blocks[i], divisor);
        }
        byte[] out = new byte[raw];
        int o = 0;
        for (int i = 0; i <= shortLen - ecLen; i++)
            for (byte[] b : blocks) if (i < b.length) out[o++] = b[i];
        for (int i = 0; i < ecLen; i++)
            for (byte[] e : ecc) out[o++] = e[i];
        return out;
    }

    private static byte[] rsDivisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = mul(root, 0x02);
        }
        return r;
    }

    private static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] r = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= (byte) mul(divisor[i] & 0xFF, factor);
        }
        return r;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    // ---- function patterns --------------------------------------------------------------------

    private void set(int x, int y, boolean d) { dark[y][x] = d; function[y][x] = true; }

    private void drawFunctionPatterns(int ver) {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        if (ver >= 2) {
            int n = ver / 7 + 2;
            int step = (ver * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
            int[] pos = new int[n];
            pos[0] = 6;
            for (int i = n - 1, p = size - 7; i >= 1; i--, p -= step) pos[i] = p;
            for (int i = 0; i < n; i++)
                for (int j = 0; j < n; j++)
                    if (!(i == 0 && j == 0 || i == 0 && j == n - 1 || i == n - 1 && j == 0)) align(pos[i], pos[j]);
        }
        drawFormat(0);   // reserve the format areas (redrawn with the real mask later)
        if (ver >= 7) {
            int rem = ver;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = ver << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean b = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, c = i / 3;
                set(a, c, b);
                set(c, a, b);
            }
        }
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int d = Math.max(Math.abs(dx), Math.abs(dy)), x = cx + dx, y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) set(x, y, d != 2 && d != 4);
            }
    }

    private void align(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++)
            for (int dx = -2; dx <= 2; dx++) set(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
    }

    private void drawFormat(int mask) {
        int data = FORMAT_M << 3 | mask, rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private static boolean bit(int x, int i) { return ((x >>> i) & 1) != 0; }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!function[y][x] && i < data.length * 8) {
                        dark[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
            }
        }
    }

    private void applyMask(int m) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                if (function[y][x]) continue;
                boolean inv;
                switch (m) {
                    case 0: inv = (x + y) % 2 == 0; break;
                    case 1: inv = y % 2 == 0; break;
                    case 2: inv = x % 3 == 0; break;
                    case 3: inv = (x + y) % 3 == 0; break;
                    case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                    case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (inv) dark[y][x] = !dark[y][x];
            }
    }

    /** The standard's four penalty rules (runs, 2x2 blocks, finder look-alikes, dark balance). */
    private long penalty() {
        long p = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < size; a++) {
                int run = 0;
                boolean prev = false;
                int pattern = 0;
                for (int b = 0; b < size; b++) {
                    boolean d = pass == 0 ? dark[a][b] : dark[b][a];
                    if (b > 0 && d == prev) { run++; if (run == 5) p += 3; else if (run > 5) p++; }
                    else run = 1;
                    prev = d;
                    pattern = ((pattern << 1) | (d ? 1 : 0)) & 0x7FF;
                    if (b >= 10 && (pattern == 0x5D0 || pattern == 0x05D)) p += 40;   // 10111010000 / 00001011101
                }
            }
        }
        int darkCount = 0;
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                if (dark[y][x]) darkCount++;
                if (x < size - 1 && y < size - 1) {
                    boolean d = dark[y][x];
                    if (d == dark[y][x + 1] && d == dark[y + 1][x] && d == dark[y + 1][x + 1]) p += 3;
                }
            }
        int total = size * size;
        int k = (Math.abs(darkCount * 20 - total * 10) + total - 1) / total - 1;
        p += Math.max(0, k) * 10L;
        return p;
    }

    private static final class Bits {
        final byte[] buf;
        int len;
        Bits(int capacity) { buf = new byte[(capacity + 7) / 8]; }
        void add(int value, int n) {
            for (int i = n - 1; i >= 0; i--) {
                if (((value >>> i) & 1) != 0) buf[len >>> 3] |= (byte) (0x80 >>> (len & 7));
                len++;
            }
        }
        byte[] bytes() { return buf; }
    }
}
