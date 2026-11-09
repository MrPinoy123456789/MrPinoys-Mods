package charter.season;

/**
 * The ring of particles round a grey flag, like a loading wheel: of {@code points} spots round the circle, the first
 * {@link #lit} are filled as the capture runs, from north going clockwise seen from above, and a brighter head sweeps
 * round on its own. Pure maths; the host draws it.
 */
public final class Wheel {

    private Wheel() {
    }

    /** How many of {@code points} are filled at this share of the capture (0 to 1; anything outside is clamped). */
    public static int lit(int points, double share) {
        if (points <= 0 || !(share > 0)) return 0;
        if (share >= 1) return points;
        return Math.min(points, (int) Math.floor(share * points + 1e-9));
    }

    /** Where the sweeping head is on this draw: one point further each time, round and round. */
    public static int head(long draw, int points) {
        return points <= 0 ? 0 : (int) Math.floorMod(draw, (long) points);
    }

    /** East offset of point {@code i} on a ring of this radius (north is the first point). */
    public static double dx(int i, int points, double radius) {
        return Math.sin(angle(i, points)) * radius;
    }

    /** South offset of point {@code i}: negative is north, as in the world. */
    public static double dz(int i, int points, double radius) {
        return -Math.cos(angle(i, points)) * radius;
    }

    private static double angle(int i, int points) {
        return 2 * Math.PI * i / Math.max(1, points);
    }
}
