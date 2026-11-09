package foundry.core.mechanics;

import java.util.Optional;

/**
 * Small pure rules behind the PvP weapons of 2026-11-09 (docs/2026-11-09-pvp-survey-and-weapons.md): the Brace Pike's
 * hit from above, the Climbing Hook's recent hurt, the Tide Net's wet reach and the War Drum's kingdom allies. The
 * Minecraft layer reads the world and asks these.
 */
public final class Combat {
    private Combat() {}

    /**
     * Whether a blow came from above for a parry with {@code from_above} {@code height}: the attacker stands at least that
     * many blocks higher than the defender, or has fallen at least that far (a diver about to land). A height of 0 or
     * less asks nothing, so every hit counts.
     */
    public static boolean fromAbove(double rise, double fallDistance, double height) {
        if (height <= 0) return true;
        return rise >= height || fallDistance >= height;
    }

    /** True when a hurt at {@code lastHurt} (a tick, or below 0 for never) is within {@code ticks} of {@code now}. */
    public static boolean hurtWithin(long lastHurt, long now, int ticks) {
        return lastHurt >= 0 && now >= lastHurt && now - lastHurt <= ticks;
    }

    /** The reach of a bolt: its {@code wet_range} when the caster is wet and the bolt has one, its range otherwise. */
    public static double boltRange(double range, double wetRange, boolean wet) {
        return wet && wetRange > 0 ? wetRange : range;
    }

    /** True when two players belong to the same kingdom: both known, and the same. */
    public static boolean sameKingdom(Optional<String> a, Optional<String> b) {
        return a.isPresent() && b.isPresent() && a.get().equals(b.get());
    }
}
