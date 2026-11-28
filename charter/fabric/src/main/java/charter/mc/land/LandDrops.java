package charter.mc.land;

/**
 * While a break that must drop nothing runs (a raider's, or an outsider's with protection dropped), no item or
 * experience orb enters the world: the block's neighbours that pop with it (a door's other half, torches, rails,
 * carpets, signs, redstone) drop nothing either. Server thread only; {@code ServerLevelDropsMixin} asks it.
 */
public final class LandDrops {

    private static int depth;

    private LandDrops() {
    }

    public static void without(Runnable work) {
        depth++;
        try {
            work.run();
        } finally {
            depth--;
        }
    }

    public static boolean held() {
        return depth > 0;
    }
}
