package foundry.core;

import java.util.List;
import java.util.Random;

/**
 * The Cinder Warden fight (2026-11-08, design in docs/2026-11-07-cinder-warden-boss-design.md), the parts that need no
 * Minecraft: when a summon is refused, the boss's health, its phases and pace, which attacks a phase may use, and the
 * loot. Pure, so it can be tested; the fight itself is foundry.mc.CinderWarden.
 */
public final class WardenPlan {
    private WardenPlan() {}

    /** Arena: a circle this wide around the shrine, from this far below to this far above. */
    public static final double ARENA_RADIUS = 20;
    public static final double ARENA_BELOW = 6;
    public static final double ARENA_ABOVE = 16;

    /** Ticks from the star going in to the boss appearing, so players can step back. */
    public static final int START_DELAY = 100;
    /** A fight ends as lost after this long: ten minutes. */
    public static final int MAX_TICKS = 12_000;
    /** A fight ends as lost when nobody has been in the arena for this long. */
    public static final int WIPE_TICKS = 200;
    /** Ticks before the same shrine wakes again: thirty minutes. */
    public static final long SHRINE_COOLDOWN = 36_000;
    /** Most Kindling alive at once. */
    public static final int MAX_ADDS = 4;

    /** Why a summon was refused. */
    public enum Refusal {
        NOT_NETHER("The shrine only wakes in the Nether."),
        RUNNING("Another shrine is already burning. Wait for that fight to end."),
        KINGDOM_LAND("Kingdom land. The shrine will not wake here."),
        COOLING("The shrine is still cooling down.");

        public final String message;

        Refusal(String message) {
            this.message = message;
        }
    }

    /** The first reason to refuse a summon, or null when it may start. */
    public static Refusal refusal(boolean inNether, boolean fightRunning, boolean landHeld, long cooldownLeft) {
        if (!inNether) return Refusal.NOT_NETHER;
        if (fightRunning) return Refusal.RUNNING;
        if (landHeld) return Refusal.KINGDOM_LAND;
        if (cooldownLeft > 0) return Refusal.COOLING;
        return null;
    }

    /** Health: 300 and 100 for each fighter at the start, 700 at most, 400 for a lone summoner. */
    public static double maxHealth(int fighters) {
        return Math.min(700, 300 + 100 * Math.max(1, fighters));
    }

    /** Phase 1 above two thirds of its health, 2 down to a third, 3 below. */
    public static int phase(double healthFraction) {
        if (healthFraction > 2.0 / 3) return 1;
        if (healthFraction > 1.0 / 3) return 2;
        return 3;
    }

    /** Ticks between attacks in a phase. */
    public static int interval(int phase) {
        return switch (phase) {
            case 1 -> 80;
            case 2 -> 60;
            default -> 50;
        };
    }

    public enum Attack {
        /** Up to 3 lines toward fighters; a hit where each ends. */
        EMBER_VOLLEY(20, 6, 1.5),
        /** A ring grows at its feet; everything within 6 blocks is hit and thrown out. */
        CINDER_RING(30, 8, 6),
        /** Dark circles under up to 4 fighters; a hit in each. */
        ASH_FALL(24, 7, 1.5),
        /** Two Kindling join the fight. */
        KINDLING_CALL(20, 0, 0);

        /** Ticks of warning before it lands. */
        public final int telegraph;
        public final float damage;
        public final double radius;

        Attack(int telegraph, float damage, double radius) {
            this.telegraph = telegraph;
            this.damage = damage;
            this.radius = radius;
        }
    }

    /** The attacks a phase may use. */
    public static List<Attack> attacks(int phase) {
        return phase == 1 ? List.of(Attack.EMBER_VOLLEY, Attack.ASH_FALL)
                : List.of(Attack.EMBER_VOLLEY, Attack.ASH_FALL, Attack.CINDER_RING, Attack.KINDLING_CALL);
    }

    /** Picks the next attack: never the same twice in a row when there is a choice. */
    public static Attack next(int phase, Attack last, Random random) {
        List<Attack> list = attacks(phase);
        Attack a = list.get(random.nextInt(list.size()));
        if (a == last && list.size() > 1) a = list.get((list.indexOf(a) + 1 + random.nextInt(list.size() - 1)) % list.size());
        return a;
    }

    /** The loot: one roll for each fighter. The Wards and the Sunburst are common; the bow, the Stormlatch and Gravewarden rare. */
    public record Prize(String item, int weight) {}

    public static final List<Prize> LOOT = List.of(
            new Prize("kingdoms:blight_ward", 3), new Prize("kingdoms:grave_ward", 3), new Prize("kingdoms:glimmer_ward", 3),
            new Prize("kingdoms:sunburst_arbalest", 3), new Prize("kingdoms:emberfall_bow", 1), new Prize("kingdoms:stormlatch", 1),
            // the Witherblade's old source (a boosted Wither) is gone with Incendium's scripts: the boss is its only source now
            new Prize("kingdoms:gravewarden", 1));

    public static String roll(Random random) {
        int total = LOOT.stream().mapToInt(Prize::weight).sum();
        int n = random.nextInt(total);
        for (Prize p : LOOT) {
            n -= p.weight();
            if (n < 0) return p.item();
        }
        return LOOT.get(0).item();
    }

    /** Whether a spot counts as inside the arena around {@code (cx, cy, cz)}. */
    public static boolean inArena(double cx, double cy, double cz, double x, double y, double z) {
        double dx = x - cx, dz = z - cz;
        return dx * dx + dz * dz <= ARENA_RADIUS * ARENA_RADIUS && y >= cy - ARENA_BELOW && y <= cy + ARENA_ABOVE;
    }
}
