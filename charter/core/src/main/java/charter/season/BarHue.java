package charter.season;

/**
 * The boss bar colour nearest a kingdom's hex colour. A boss bar has only seven colours, so a capture bar takes the one
 * closest by hue; a colour with almost no saturation (grey, white, black) is white. Pure maths; the host maps the name
 * to its own bar colour.
 */
public final class BarHue {

    /** The bar colours by name, as the game has them, with the hue (degrees) each one reads as. */
    private static final String[] NAMES = {"RED", "YELLOW", "GREEN", "BLUE", "PURPLE", "PINK"};
    private static final double[] HUES = {0, 55, 120, 210, 275, 325};
    public static final String WHITE = "WHITE";

    private BarHue() {
    }

    /** The nearest bar colour's name for this 0xRRGGBB colour: RED, YELLOW, GREEN, BLUE, PURPLE, PINK or WHITE. */
    public static String nearest(int rgb) {
        double r = ((rgb >> 16) & 0xFF) / 255.0;
        double g = ((rgb >> 8) & 0xFF) / 255.0;
        double b = (rgb & 0xFF) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double delta = max - min;
        if (max < 0.15 || delta / max < 0.2) return WHITE;
        double hue;
        if (max == r) hue = 60 * (((g - b) / delta) % 6);
        else if (max == g) hue = 60 * ((b - r) / delta + 2);
        else hue = 60 * ((r - g) / delta + 4);
        if (hue < 0) hue += 360;
        String best = WHITE;
        double bestGap = Double.MAX_VALUE;
        for (int i = 0; i < NAMES.length; i++) {
            double gap = Math.abs(hue - HUES[i]);
            gap = Math.min(gap, 360 - gap);
            if (gap < bestGap) {
                bestGap = gap;
                best = NAMES[i];
            }
        }
        return best;
    }
}
