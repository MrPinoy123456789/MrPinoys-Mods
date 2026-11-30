package foundry.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The Nether Warden fight (owner spec and picks 2026-11-27, docs/2026-11-27-nether-warden.md), the parts that need no
 * Minecraft: when a summon is refused, the boss's stats and health, its two phases, which attack it picks from the
 * fighters' distances, the minions and the loot. Pure, so it can be tested; the fight itself is foundry.mc.NetherWarden.
 */
public final class NetherWardenPlan {
    private NetherWardenPlan() {}

    public static final String NAME = "Nether Warden";

    /** Arena: a circle this wide around the summon spot, from this far below to this far above. */
    public static final double ARENA_RADIUS = 24;
    public static final double ARENA_BELOW = 8;
    public static final double ARENA_ABOVE = 20;
    /** The boss walks back when it is pulled this far from the spot, and is put back when it gets this far. */
    public static final double LEASH_WALK = 18;
    public static final double LEASH_SNAP = 28;
    /** Outside the leash this long (ten seconds), it is put back at the centre. */
    public static final int LEASH_STUCK_TICKS = 200;
    /** While walking back, a new path at most once a second (unless the last one is done). */
    public static final int LEASH_REPATH_TICKS = 20;

    /** Ticks from the key going in to the boss rising, so players can step back. */
    public static final int START_DELAY = 100;
    /** A fight ends as lost after fifteen minutes. */
    public static final int MAX_TICKS = 18_000;
    /** A fight ends as lost when nobody has been in the arena for ten seconds. */
    public static final int WIPE_TICKS = 200;
    /** Most minions alive at once. */
    public static final int MAX_ADDS = 6;

    /**
     * Raid boss stats (owner 2026-11-28: "it needs to be much harder than the vanilla warden with mechanics", the raid
     * boss version, for 3 to 5 geared players). Melee is set so a hit lands as about 30 on Hard (Hard is 1.5 times).
     */
    public static final double BASE_HEALTH = 1500;
    public static final double MELEE = 20;
    public static final double MELEE_ON_HARD = 30;
    public static final double KNOCKBACK = 1.5;
    public static final double SPEED = 0.25;
    /** Its speed once enraged (phase 3). */
    public static final double ENRAGED_SPEED = 0.33;
    public static final double FOLLOW_RANGE = 32;
    public static final double ATTACK_RANGE = 5;
    public static final double ARMOUR = 10;
    public static final double SCALE = 2.2;
    /** A wither skeleton's size at scale 1: the boss needs this times {@link #SCALE} clear above the spot. */
    public static final double BASE_WIDTH = 0.7;
    public static final double BASE_HEIGHT = 2.4;

    /**
     * Why a summon was refused. Anywhere in the Nether (owner 2026-11-30: "make it spawnable anywhere in the nether"),
     * any number at once and no cooldown, like summoning a wither (owner 2026-11-28).
     */
    public enum Refusal {
        NOT_NETHER("The key only turns in the Nether."),
        NO_ROOM("Not enough room. Find open ground."),
        KINGDOM_LAND("Kingdom land. The Warden will not wake here.");

        public final String message;

        Refusal(String message) {
            this.message = message;
        }
    }

    /** The first reason to refuse a summon, or null when it may start. */
    public static Refusal refusal(boolean inNether, boolean room, boolean landHeld) {
        if (!inNether) return Refusal.NOT_NETHER;
        if (!room) return Refusal.NO_ROOM;
        if (landHeld) return Refusal.KINGDOM_LAND;
        return null;
    }

    /** The game's own cap on max health: no mob can have more than this. */
    public static final double HEALTH_CAP = 1024;

    /**
     * The health it is given: 1,024, the game's cap, however many come (owner 2026-11-28: 1,500, fixed). Every hit it
     * takes is scaled by {@link #damageScale()}, so it takes as many hits as 1,500 would.
     */
    public static double maxHealth() {
        return Math.min(BASE_HEALTH, HEALTH_CAP);
    }

    /** What each hit on it is multiplied by, so 1,024 health lasts as long as 1,500. */
    public static double damageScale() {
        return maxHealth() / BASE_HEALTH;
    }

    /** Where the phases begin: phase 2 (the soul shield) at two thirds, phase 3 (enrage) at one third. */
    public static final double SHIELD_AT = 2.0 / 3;
    public static final double ENRAGE_AT = 1.0 / 3;

    /**
     * The phase for a health fraction: 1 above two thirds, 2 down to a third, 3 below. The shield must have been raised
     * and broken before phase 3 counts, so one big hit can never skip the anchors.
     */
    public static int phase(double healthFraction, boolean shieldBroken) {
        // once the shield has been raised it never goes back to phase 1, even healed above two thirds
        if (healthFraction > SHIELD_AT) return shieldBroken ? 2 : 1;
        if (healthFraction > ENRAGE_AT || !shieldBroken) return 2;
        return 3;
    }

    /** Whether the soul shield goes up now: it has not been raised yet and health is at two thirds or below. */
    public static boolean raiseShield(double healthFraction, boolean raisedBefore) {
        return !raisedBefore && healthFraction <= SHIELD_AT;
    }

    /** Ticks between special attacks in a phase (its sword swings come on top, from its own melee). */
    public static int interval(int phase) {
        return switch (phase) {
            case 1 -> 100;
            case 2 -> 80;
            default -> 50;
        };
    }

    /** Soul Shield (phase 2): this many Soul Anchors, this strong, this far from the arena centre. */
    public static final int ANCHORS = 4;
    public static final double ANCHOR_HEALTH = 60;
    public static final double ANCHOR_RADIUS = 12;
    /** Every 30 s the shield is up, each anchor still standing heals the boss 5 percent. */
    public static final int ANCHOR_PULSE_TICKS = 600;
    public static final double ANCHOR_HEAL = 0.05;

    /** The share of its health the anchors heal at a pulse. */
    public static double anchorHeal(int anchorsAlive) {
        return Math.max(0, anchorsAlive) * ANCHOR_HEAL;
    }

    /** When the next anchor pulse is due, given the last one (or the moment the shield went up). */
    public static long nextAnchorPulse(long last) {
        return last + ANCHOR_PULSE_TICKS;
    }

    /** Soul Boom: every 15 to 20 s in every phase, a 1.5 s warning, then a beam that ignores armour. */
    public static final int BOOM_MIN = 300;
    public static final int BOOM_MAX = 400;

    /** Phase 3: Darkness for 5 s every 20 s (a heartbeat 1 s before), and soul fire rings every 8 s. */
    public static final int DARKNESS_EVERY = 400;
    public static final int DARKNESS_TICKS = 100;
    public static final int DARKNESS_WARNING = 20;
    public static final int RINGS_EVERY = 160;
    public static final int RING_BURN_SECONDS = 1;

    /** Anti kite: a fighter more than 16 blocks away for 5 s is marked, and pulled to it 1 s later. */
    public static final double KITE_RANGE = 16;
    public static final int KITE_TICKS = 100;
    public static final int KITE_WARNING = 20;
    public static final double KITE_PULL = 2.2;

    /** The pull's lift, and how far short of the boss it aims to land them. */
    public static final double PULL_LIFT = 0.45;
    public static final double PULL_SHORT = 3;
    /** Blocks a push of 1 carries a player across the ground in a pull's hop (air drag 0.91 a tick, about 12 ticks up). */
    public static final double PULL_CARRY = 7.3;

    /**
     * The pull's speed for a fighter this far from the boss across the ground: enough to land them about 3 blocks short
     * of it, never more than {@link #KITE_PULL}; 0 (no pull) within a block, where there is no direction to pull.
     */
    public static double pullSpeed(double horizontal) {
        if (horizontal < 1) return 0;
        return Math.min(KITE_PULL, Math.max(0, horizontal - PULL_SHORT) / PULL_CARRY);
    }

    /** Whether a fighter far since {@code farSince} (or -1 when near) is pulled now. */
    public static boolean kiteDue(long farSince, long now) {
        return farSince >= 0 && now - farSince >= KITE_TICKS;
    }

    /** Untouched for 10 s, it heals 2 percent a second until hit. */
    public static final int REGEN_AFTER = 200;
    public static final double REGEN_PER_SECOND = 0.02;

    /** Whether it heals this tick: untouched long enough, on a whole second since then. */
    public static boolean regenDue(long lastHurt, long now) {
        long quiet = now - lastHurt;
        return quiet >= REGEN_AFTER && (quiet - REGEN_AFTER) % 20 == 0;
    }

    /** Ticks between Rending Roars once phase 2 has begun (the first comes the moment it does). */
    public static final int ROAR_EVERY = 900;

    public enum Attack {
        /** A wave of soul energy along a line to the target, up to 24 blocks: a hit and Wither II for 3 s on each in its path. */
        SOUL_CONDUIT(20, 8, 1.6, 24),
        /** It leaps and slams: soul fire bursts out 7 blocks, a hit, thrown back, burning 4 s. */
        NETHERQUAKE(30, 10, 7, 0),
        /** Race mobs climb out of the ground at the arena's edge. */
        SOUL_SUMMON(30, 0, 0, 0),
        /** Phase 2 and 3: Strength for 20 s, a tenth of its health back, a ring of soul flames 5 blocks out, and more race mobs. */
        RENDING_ROAR(40, 6, 5, 0),
        /** On its own clock: a beam along a line to a fighter, 1.5 s of warning, 12 that ignores armour on each in its path. */
        SOUL_BOOM(30, 12, 1.5, 32),
        /** Phase 3, on its own clock: a soul fire ring under each fighter, 1.5 s of warning, 5 and a second of burning inside. */
        SOUL_RINGS(30, 5, 3, 0);

        /** Ticks of warning before it lands. */
        public final int telegraph;
        public final float damage;
        public final double radius;
        public final double range;

        Attack(int telegraph, float damage, double radius, double range) {
            this.telegraph = telegraph;
            this.damage = damage;
            this.radius = radius;
            this.range = range;
        }
    }

    /** Ticks of Wither the Conduit gives, and its level (II). */
    public static final int CONDUIT_WITHER_TICKS = 60;
    public static final int CONDUIT_WITHER_AMP = 1;
    public static final int QUAKE_BURN_SECONDS = 4;
    public static final int ROAR_STRENGTH_TICKS = 400;
    public static final double ROAR_HEAL = 0.1;

    /**
     * Picks the next special attack. Phase 2 roars first whenever a roar is due. Then by distance: two or more
     * fighters within the quake's reach, or the nearest within 4 blocks, gets a Netherquake; a fighter out of melee reach
     * (or nobody near) gets a Soul Conduit; every third pick calls minions while there is room. Never the same attack
     * twice in a row when there is a choice.
     *
     * @param nearest  blocks from the boss to the nearest fighter
     * @param close    fighters within the Netherquake's radius
     * @param picks    attacks picked so far this fight
     * @param adds     minions alive now
     */
    public static Attack next(int phase, boolean roarDue, double nearest, int close, int picks, int adds, Attack last, Random random) {
        if (phase >= 2 && roarDue) return Attack.RENDING_ROAR;
        List<Attack> options = new ArrayList<>();
        boolean room = adds < MAX_ADDS;
        if (room && picks % 3 == 2) options.add(Attack.SOUL_SUMMON);
        if (close >= 2 || nearest <= 4) options.add(Attack.NETHERQUAKE);
        if (nearest > ATTACK_RANGE || options.isEmpty()) options.add(Attack.SOUL_CONDUIT);
        options.remove(last);
        if (options.isEmpty()) {
            // only the last one fits: take the other damaging attack instead
            return last == Attack.SOUL_CONDUIT ? Attack.NETHERQUAKE : Attack.SOUL_CONDUIT;
        }
        return options.get(random.nextInt(options.size()));
    }

    /** Minions a call brings: two in phase 1, three in phase 2, never past the cap. */
    public static int summonCount(int phase, int alive) {
        return Math.max(0, Math.min(phase == 1 ? 2 : 3, MAX_ADDS - alive));
    }

    /** One prize line: an item and how many. */
    public record Prize(String item, int count) {}

    public static final String SCRAP = "minecraft:netherite_scrap";
    public static final String SOUL_SHARD = "kingdoms:soul_shard";
    public static final String ANCIENT_EMBER = "kingdoms:ancient_ember";
    public static final String TROPHY = "kingdoms:nether_warden_trophy";
    public static final String KEY = "kingdoms:nether_warden_key";
    public static final String WEAPON = "kingdoms:soulrender";

    public static final String INGOT = "minecraft:netherite_ingot";
    public static final String EGAP = "minecraft:enchanted_golden_apple";
    public static final String GAPPLE = "minecraft:golden_apple";
    /** Stands for one random netherite armour piece, trimmed and enchanted when it is given (foundry.mc.NetherWarden). */
    public static final String ARMOUR_PRIZE = "foundry:warden_armour";
    /** The four pieces the armour prize picks from, and the enchanting table level its enchants are rolled at. */
    public static final List<String> ARMOUR_PIECES = List.of("minecraft:netherite_helmet", "minecraft:netherite_chestplate",
            "minecraft:netherite_leggings", "minecraft:netherite_boots");
    public static final int ARMOUR_ENCHANT_LEVEL = 30;

    /** The Trophy's chance in the one set a kill gives, the same however many fought. */
    public static final double TROPHY_CHANCE = 0.25;
    /** Gold Sovereigns a kill pays, shared by damage (owner 2026-11-30: "Big haul"). */
    public static final int COIN = 500;

    /**
     * The one set of loot a kill gives (owner 2026-11-28: "Fixed, one set split"; 2026-11-30: "Big haul", since a key is
     * hard to get, then "only drop 1 ancient ember each time" and "a random trimmed piece of netherite armour with random
     * enchants", then "have it also drop an egap and 1-8 gapples"): 2 netherite ingots, 1 Ancient Ember, 2 Soul Shards (owner 2026-11-30: "2 Shards a kill"), one
     * {@link #ARMOUR_PRIZE} piece, 1 enchanted golden apple and 1 to 8 golden apples every kill, the Trophy at 25 percent,
     * and {@link #COIN} Sovereigns paid apart ({@link #coinShares}). No gold ingots or nuggets.
     */
    public static List<Prize> lootSet(Random random) {
        List<Prize> out = new ArrayList<>();
        out.add(new Prize(INGOT, 2));
        out.add(new Prize(ANCIENT_EMBER, 1));
        out.add(new Prize(SOUL_SHARD, 2));
        out.add(new Prize(ARMOUR_PRIZE, 1));
        out.add(new Prize(EGAP, 1));
        out.add(new Prize(GAPPLE, 1 + random.nextInt(8)));
        if (random.nextDouble() < TROPHY_CHANCE) out.add(new Prize(TROPHY, 1));
        return out;
    }

    /**
     * Splits one set among the fighters one item at a time: each single item (one ingot, one ember, one shard, the
     * Trophy) goes whole to one fighter, picked at random weighted by the damage they dealt, and a fighter's items are
     * gathered into one line each. Fighters with no damage get nothing; every item goes to someone when anyone dealt
     * damage, and none is given twice.
     *
     * @param damage damage dealt by each fighter still in the arena, in a stable order
     */
    public static <K> java.util.Map<K, List<Prize>> split(List<Prize> set, java.util.Map<K, Double> damage, Random random) {
        java.util.Map<K, java.util.Map<String, Integer>> counts = new java.util.LinkedHashMap<>();
        double total = 0;
        for (double d : damage.values()) if (d > 0) total += d;
        java.util.Map<K, List<Prize>> out = new java.util.LinkedHashMap<>();
        if (total <= 0) return out;
        for (Prize p : set) {
            for (int i = 0; i < p.count(); i++) {
                double pick = random.nextDouble() * total;
                K winner = null;
                for (var e : damage.entrySet()) {
                    if (e.getValue() <= 0) continue;
                    winner = e.getKey();
                    pick -= e.getValue();
                    if (pick < 0) break;
                }
                counts.computeIfAbsent(winner, k -> new java.util.LinkedHashMap<>()).merge(p.item(), 1, Integer::sum);
            }
        }
        counts.forEach((k, m) -> {
            List<Prize> lines = new ArrayList<>();
            m.forEach((item, n) -> lines.add(new Prize(item, n)));
            out.put(k, lines);
        });
        return out;
    }

    /**
     * Splits {@code total} Sovereigns by damage share: each fighter who dealt damage gets the whole Sovereigns of their
     * share, rounded down, and what is left over goes to the one who dealt the most. The shares always add up to the total.
     */
    public static <K> java.util.Map<K, Integer> coinShares(int total, java.util.Map<K, Double> damage) {
        java.util.Map<K, Integer> out = new java.util.LinkedHashMap<>();
        double sum = 0;
        K top = null;
        for (var e : damage.entrySet()) {
            if (e.getValue() <= 0) continue;
            sum += e.getValue();
            if (top == null || e.getValue() > damage.get(top)) top = e.getKey();
        }
        if (sum <= 0 || total <= 0) return out;
        int given = 0;
        for (var e : damage.entrySet()) {
            if (e.getValue() <= 0) continue;
            int share = (int) Math.floor(total * e.getValue() / sum);
            out.put(e.getKey(), share);
            given += share;
        }
        out.merge(top, total - given, Integer::sum);
        return out;
    }

    /** Whether a spot counts as inside the arena around {@code (cx, cy, cz)}. */
    public static boolean inArena(double cx, double cy, double cz, double x, double y, double z) {
        double dx = x - cx, dz = z - cz;
        return dx * dx + dz * dz <= ARENA_RADIUS * ARENA_RADIUS && y >= cy - ARENA_BELOW && y <= cy + ARENA_ABOVE;
    }

    /** Whether a spot on a line from {@code (ax, az)} to {@code (bx, bz)} passes within {@code r} of {@code (px, pz)}, across the ground. */
    public static boolean nearLine(double ax, double az, double bx, double bz, double px, double pz, double r) {
        double dx = bx - ax, dz = bz - az;
        double len2 = dx * dx + dz * dz;
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (pz - az) * dz) / len2));
        double qx = ax + t * dx - px, qz = az + t * dz - pz;
        return qx * qx + qz * qz <= r * r;
    }
}
