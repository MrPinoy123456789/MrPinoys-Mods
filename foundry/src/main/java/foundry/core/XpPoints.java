package foundry.core;

/**
 * Experience as points, the way vanilla counts it (/xp query points), for the Bottle of Stored XP (owner, 2026-12-02:
 * "Have them store 16 XP each and stack up to 64"). A player's points are every point of the levels they have plus the
 * points into the next one; a bottle takes or gives back exactly {@link #BOTTLE}.
 */
public final class XpPoints {
    /** Points held by one Bottle of Stored XP. */
    public static final int BOTTLE = 16;

    private XpPoints() {}

    /** Points from {@code level} to the next level (vanilla Player.getXpNeededForNextLevel). */
    public static int needed(int level) {
        if (level >= 30) return 112 + (level - 30) * 9;
        if (level >= 15) return 37 + (level - 15) * 5;
        return 7 + level * 2;
    }

    /** Every point a player at {@code level} with {@code progress} (0 to 1) toward the next level holds. */
    public static int total(int level, float progress) {
        int sum = 0;
        for (int l = 0; l < level; l++) sum += needed(l);
        return sum + Math.round(progress * needed(level));
    }

    /** The level that {@code total} points make, and the points left over into the next one. */
    public static int[] split(int total) {
        int level = 0;
        int left = Math.max(0, total);
        while (left >= needed(level)) {
            left -= needed(level);
            level++;
        }
        return new int[] {level, left};
    }

    /** True when a player holding {@code total} points can fill a bottle. */
    public static boolean canFill(int total) {
        return total >= BOTTLE;
    }
}
