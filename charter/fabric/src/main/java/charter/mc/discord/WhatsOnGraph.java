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

    private static final int LEFT = 72;
    private static final int RIGHT = 20;
    private static final int TOP = 20;
    private static final int BOTTOM = 40;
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

    /** The top of the scale: the peak rounded up to a step of 10, at least 10, so the middle mark is whole too. */
    static int scale(int peak) {
        return Math.max(10, ((peak + 9) / 10) * 10);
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
            word(px, LEFT - 10 - textWidth(text), y - 5 * DOT / 2, text, LABEL);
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
        int labelY = base + 10;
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

    /**
     * A pixel font five rows high, drawn at four times the size so the labels still read when a phone shows the image
     * at half width. Most glyphs are 3 wide; N is 4 and W is 5 so "NOW" never reads "WOW". Rows run top to bottom.
     */
    private static final Map<Character, String[]> FONT = Map.ofEntries(
            Map.entry('0', rows("111", "101", "101", "101", "111")), Map.entry('1', rows("010", "110", "010", "010", "111")),
            Map.entry('2', rows("111", "001", "111", "100", "111")), Map.entry('3', rows("111", "001", "111", "001", "111")),
            Map.entry('4', rows("101", "101", "111", "001", "001")), Map.entry('5', rows("111", "100", "111", "001", "111")),
            Map.entry('6', rows("111", "100", "111", "101", "111")), Map.entry('7', rows("111", "001", "001", "001", "001")),
            Map.entry('8', rows("111", "101", "111", "101", "111")), Map.entry('9', rows("111", "101", "111", "001", "111")),
            Map.entry('-', rows("000", "000", "111", "000", "000")), Map.entry('H', rows("101", "101", "111", "101", "101")),
            Map.entry('N', rows("1001", "1101", "1011", "1001", "1001")), Map.entry('O', rows("111", "101", "101", "101", "111")),
            Map.entry('W', rows("10001", "10001", "10101", "10101", "01010")));
    static final int DOT = 4;

    private static String[] rows(String... r) {
        return r;
    }

    /** The glyph for a character, or null when the font has none. */
    static String[] glyph(char c) {
        return FONT.get(c);
    }

    static int textWidth(String s) {
        int w = 0;
        for (int c = 0; c < s.length(); c++) {
            String[] g = FONT.get(s.charAt(c));
            w += ((g == null ? 3 : g[0].length()) + 1) * DOT;
        }
        return s.isEmpty() ? 0 : w - DOT;
    }

    private static void word(int[] px, int x, int y, String s, int rgb) {
        int cx = x;
        for (int c = 0; c < s.length(); c++) {
            String[] g = FONT.get(s.charAt(c));
            int width = g == null ? 3 : g[0].length();
            if (g != null) {
                for (int row = 0; row < g.length; row++) {
                    for (int col = 0; col < width; col++) {
                        if (g[row].charAt(col) != '1') continue;
                        int gx = cx + col * DOT;
                        int gy = y + row * DOT;
                        for (int dx = 0; dx < DOT; dx++) for (int dy = 0; dy < DOT; dy++) put(px, gx + dx, gy + dy, rgb);
                    }
                }
            }
            cx += (width + 1) * DOT;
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
