package charter.gametest;

/**
 * Counters for the two stand-in explosion hooks (EarlierExplosionHookMixin, LaterExplosionHookMixin), which copy
 * Wild Dungeons' hook on calculateExplodedPositions from either side of Charter's.
 */
public final class ExplosionHooks {
    private ExplosionHooks() {}

    /** While on, the earlier hook always sets the return value, as Wild Dungeons does in the dungeon dimension. */
    public static boolean earlierSets;
    public static int earlierRan;
    public static int laterRan;
}
