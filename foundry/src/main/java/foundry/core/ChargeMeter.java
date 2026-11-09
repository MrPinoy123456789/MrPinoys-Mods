package foundry.core;

/**
 * The action bar line a hold-to-charge mechanic shows while it charges: its name, then a short bar that fills, "Load
 * ■■■□□", and "Load Ready" once the charge is full. The glyphs are the plain filled and empty squares, which Bedrock's
 * font has as well, so the line reads the same through Geyser.
 */
public final class ChargeMeter {
    /** Cells in the bar. */
    public static final int CELLS = 5;
    static final String FULL = "■";
    static final String EMPTY = "□";

    private ChargeMeter() {}

    /** A bar of {@code cells} cells, filled to {@code fill} (0 to 1). A cell fills only once its share is reached. */
    public static String bar(double fill, int cells) {
        double f = Math.max(0, Math.min(1, fill));
        int full = Math.min(cells, (int) Math.floor(f * cells + 1e-9));
        return FULL.repeat(full) + EMPTY.repeat(cells - full);
    }

    /** True once a charge held for {@code held} ticks of {@code need} is full. */
    public static boolean ready(long held, int need) {
        return held >= need;
    }

    /** The line for a charge of {@code need} ticks held for {@code held}: "Load ■■□□□", or "Load Ready" once full. */
    public static String line(String name, long held, int need) {
        String label = name == null || name.isBlank() ? "Charge" : name;
        if (need <= 0 || ready(held, need)) return label + " Ready";
        return label + " " + bar(held / (double) need, CELLS);
    }
}
