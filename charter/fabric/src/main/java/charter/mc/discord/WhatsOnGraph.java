package charter.mc.discord;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * The What's On card's graph: players online over the last 24 hours, one bar per 10 minutes, as a PNG. Drawn into a
 * plain pixel array and written by a small PNG encoder, so it needs nothing from java.desktop (no AWT, no fonts) and
 * runs on any headless server. A 10 minute slot with no sample (server down) is left empty.
 */
final class WhatsOnGraph {

    static final long SLOT_MILLIS = 10 * 60_000L;
    static final int SLOTS = 144;
    static final int WIDTH = 640;
    static final int HEIGHT = 200;

    private static final int LEFT = 40;
    private static final int RIGHT = 16;
    private static final int TOP = 14;
    private static final int BOTTOM = 26;
    private static final int BACK = 0x2B2D31;
    private static final int GRID = 0x3F4147;
    private static final int LABEL = 0xB5BAC1;
    private static final int BAR = 0x3BA55D;
    private static final int BAR_TOP = 0x57F287;

    private WhatsOnGraph() {
    }

    /** The slot a moment falls in. */
    static long slot(long epochMillis) {
        return Math.floorDiv(epochMillis, SLOT_MILLIS);
    }

    /** The top of the scale: the peak rounded up to a step of 5, at least 5. */
    static int scale(int peak) {
        return Math.max(5, ((peak + 4) / 5) * 5);
    }

    /** The PNG for the 144 slots that end with the one {@code nowMillis} is in. {@code samples} maps slot to players. */
    static byte[] png(Map<Long, Integer> samples, long nowMillis) {
        int[] px = new int[WIDTH * HEIGHT];
        java.util.Arrays.fill(px, BACK);
        long last = slot(nowMillis);
        long first = last - SLOTS + 1;
        int peak = 0;
        for (var e : samples.entrySet()) if (e.getKey() >= first && e.getKey() <= last) peak = Math.max(peak, e.getValue());
        int top = scale(peak);
        int plotW = WIDTH - LEFT - RIGHT;
        int plotH = HEIGHT - TOP - BOTTOM;
        int base = TOP + plotH;
        // Grid at 0, half and the top, labelled on the left.
        for (int step = 0; step <= 2; step++) {
            int value = top * step / 2;
            int y = base - plotH * step / 2;
            line(px, LEFT, WIDTH - RIGHT, y, GRID);
            String text = Integer.toString(value);
            word(px, LEFT - 6 - textWidth(text), y - 5, text, LABEL);
        }
        double per = plotW / (double) SLOTS;
        for (int i = 0; i < SLOTS; i++) {
            Integer n = samples.get(first + i);
            if (n == null || n <= 0) continue;
            int x0 = LEFT + (int) Math.round(i * per);
            int x1 = LEFT + (int) Math.round((i + 1) * per);
            int h = (int) Math.round(plotH * Math.min(n, top) / (double) top);
            int y0 = base - h;
            for (int x = x0; x < x1; x++) {
                for (int y = y0; y < base; y++) put(px, x, y, y < y0 + 2 ? BAR_TOP : BAR);
            }
        }
        int labelY = base + 8;
        word(px, LEFT, labelY, "-24H", LABEL);
        String mid = "-12H";
        word(px, LEFT + plotW / 2 - textWidth(mid) / 2, labelY, mid, LABEL);
        word(px, WIDTH - RIGHT - textWidth("NOW"), labelY, "NOW", LABEL);
        return encode(px, WIDTH, HEIGHT);
    }

    // ---- drawing ----

    private static void put(int[] px, int x, int y, int rgb) {
        if (x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT) px[y * WIDTH + x] = rgb;
    }

    private static void line(int[] px, int x0, int x1, int y, int rgb) {
        for (int x = x0; x < x1; x++) put(px, x, y, rgb);
    }

    /** A 3 by 5 pixel font, drawn at twice the size: digits and the few letters the labels use. */
    private static final Map<Character, String> FONT = Map.ofEntries(
            Map.entry('0', "111101101101111"), Map.entry('1', "010110010010111"), Map.entry('2', "111001111100111"),
            Map.entry('3', "111001111001111"), Map.entry('4', "101101111001001"), Map.entry('5', "111100111001111"),
            Map.entry('6', "111100111101111"), Map.entry('7', "111001001001001"), Map.entry('8', "111101111101111"),
            Map.entry('9', "111101111001111"), Map.entry('-', "000000111000000"), Map.entry('H', "101101111101101"),
            Map.entry('N', "101111111111101"), Map.entry('O', "111101101101111"), Map.entry('W', "101101111111101"));
    private static final int DOT = 2;

    static int textWidth(String s) {
        return s.isEmpty() ? 0 : s.length() * 4 * DOT - DOT;
    }

    private static void word(int[] px, int x, int y, String s, int rgb) {
        for (int c = 0; c < s.length(); c++) {
            String glyph = FONT.get(s.charAt(c));
            if (glyph == null) continue;
            for (int i = 0; i < 15; i++) {
                if (glyph.charAt(i) != '1') continue;
                int gx = x + c * 4 * DOT + (i % 3) * DOT;
                int gy = y + (i / 3) * DOT;
                for (int dx = 0; dx < DOT; dx++) for (int dy = 0; dy < DOT; dy++) put(px, gx + dx, gy + dy, rgb);
            }
        }
    }

    // ---- PNG ----

    static byte[] encode(int[] px, int w, int h) {
        byte[] raw = new byte[h * (1 + w * 3)];
        int o = 0;
        for (int y = 0; y < h; y++) {
            raw[o++] = 0; // filter: none
            for (int x = 0; x < w; x++) {
                int c = px[y * w + x];
                raw[o++] = (byte) (c >> 16);
                raw[o++] = (byte) (c >> 8);
                raw[o++] = (byte) c;
            }
        }
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (!d.finished()) z.write(buf, 0, d.deflate(buf));
        d.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        byte[] ihdr = new byte[13];
        int32(ihdr, 0, w);
        int32(ihdr, 4, h);
        ihdr[8] = 8;  // bit depth
        ihdr[9] = 2;  // truecolour
        chunk(out, "IHDR", ihdr);
        chunk(out, "IDAT", z.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] len = new byte[4];
        int32(len, 0, data.length);
        out.writeBytes(len);
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(t);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        byte[] c = new byte[4];
        int32(c, 0, (int) crc.getValue());
        out.writeBytes(c);
    }

    private static void int32(byte[] b, int at, int v) {
        b[at] = (byte) (v >>> 24);
        b[at + 1] = (byte) (v >>> 16);
        b[at + 2] = (byte) (v >>> 8);
        b[at + 3] = (byte) v;
    }
}
