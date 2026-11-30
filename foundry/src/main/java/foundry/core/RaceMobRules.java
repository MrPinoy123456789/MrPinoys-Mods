package foundry.core;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Hostile mobs of the races (owner 2026-11-27: "zombie fairies or skeletal dwarves", then "not necessarily undead, but
 * hostile mobs"): vanilla hostiles wearing a race look, each with one small trait from its race. Owner picks the same
 * day: one per race, themed wild spawns, never on kingdom land, vanilla drops plus a Soul Shard. They are also the Nether
 * Warden's Soul Summon. Pure, so the table can be tested; foundry.mc.RaceMobs stamps them.
 *
 * <p>A head look sits in the head slot (every Java client draws the race's worn model there), except on a witch, whose
 * model has no head slot layer, where it rides as a display; back looks ride as displays. Nothing they wear ever drops:
 * the looks are sold for Valor.
 */
public final class RaceMobRules {
    private RaceMobRules() {}

    /** Tag on every race mob, so a later load leaves it alone. */
    public static final String TAG = "foundry.race_mob";
    /** Tag the world puts on a mob it spawned on its own (foundry.mixin.NaturalSpawnMark); read and removed on load. */
    public static final String NATURAL = "foundry.natural_spawn";

    /** What its race gives it in a fight. */
    public enum Trait {
        /** Hard to knock back (Dwarf toughness). */
        STURDY,
        /** Its hit drags you a step toward it (the Goblin snaghook). */
        PULL,
        /** Its arrows slow you for 3 s (Fae magic). */
        SLOW,
        /** Its hit sets you alight for 3 s (Drakari fire). */
        IGNITE,
        /** Hits hard and throws you back (the Skarn reaver). */
        HEAVY,
        /** Falls slowly, like a Fairy gliding. */
        GLIDE,
        /** Swims like a Merfolk (Dolphin's Grace). */
        SWIM,
        /** Its hit weakens you for 4 s (a Shel'dorian hex). */
        HEX
    }

    /**
     * One kind: the vanilla mob it is made from (for the Warden's summons), name, size, looks, weapon, extra health and
     * trait. The weapon is its race's own Foundry weapon (owner 2026-11-30: "we should give them their race weapons and
     * attack with those ... Don't drop race weapons"), named without its tier ({@link #weaponFor} adds it), or null for
     * a mob that cannot fight with one (a witch only throws potions).
     */
    public record Kind(String id, String race, String base, String name, double scale, String head, String back,
                       String weapon, double bonusHealth, Trait trait) {
        /** Whether a player's kill can drop a Soul Shard: every kind but the Drakari Wight (wither skeleton farms). */
        public boolean dropsShard() {
            return !base.equals("minecraft:wither_skeleton");
        }
    }

    public static final List<Kind> KINDS = List.of(
            new Kind("skeletal_dwarf", "azrak", "minecraft:skeleton", "Skeletal Dwarf", 0.8, "kingdoms:dwarf_beard", null,
                    "kingdoms:azrak_pick", 4, Trait.STURDY),
            new Kind("goblin_raider", "goblin", "minecraft:zombie", "Goblin Raider", 0.75, "kingdoms:goblin_ears",
                    "kingdoms:goblin_sack", "kingdoms:goblin_snaghook", 0, Trait.PULL),
            new Kind("drowned_merfolk", "azurius", "minecraft:drowned", "Drowned Merfolk", 1.0, "kingdoms:merfolk_fins",
                    "kingdoms:dorsal_fin", "kingdoms:azurius_trident", 0, Trait.SWIM),
            new Kind("zombie_fairy", "everdelle", "minecraft:zombie", "Zombie Fairy", 0.75, null, "kingdoms:fairy_wings",
                    "kingdoms:everdelle_wand", 0, Trait.GLIDE),
            new Kind("rogue_fae", "faeloria", "minecraft:skeleton", "Rogue Fae", 0.9, "kingdoms:antler_circlet",
                    "kingdoms:fae_wings", "kingdoms:faeloria_staff", 0, Trait.SLOW),
            new Kind("drakari_wight", "drakari", "minecraft:wither_skeleton", "Drakari Wight", 1.0, "kingdoms:drakari_crest", null,
                    "kingdoms:drakari_claws", 6, Trait.IGNITE),
            new Kind("skarn_reaver", "skarn", "minecraft:zombie", "Skarn Reaver", 1.1, "kingdoms:skarn_helm", null,
                    "kingdoms:skarn_harpoon", 6, Trait.HEAVY),
            new Kind("sheldorian_hexer", "shel_dorian", "minecraft:witch", "Shel'dorian Hexer", 1.0, "kingdoms:sheldorian_hat",
                    "kingdoms:sheldorian_wings", null, 0, Trait.HEX));

    /** The race weapon's tier a wild race mob holds, and the tier the Nether Warden's minions hold. */
    public static final int WILD_WEAPON_TIER = 1;
    public static final int MINION_WEAPON_TIER = 2;

    /** The race weapon item a race mob of this kind holds (a Warden minion a tier better), or null for none. */
    public static String weaponFor(Kind kind, boolean minion) {
        return kind.weapon() == null ? null : kind.weapon() + "_" + (minion ? MINION_WEAPON_TIER : WILD_WEAPON_TIER);
    }

    /** The kinds the Nether Warden calls up: ones that can stand in the Nether. */
    public static final List<String> WARDEN_KINDS = List.of("skeletal_dwarf", "goblin_raider", "zombie_fairy",
            "drakari_wight", "skarn_reaver");

    /** A wild swap: a base mob in a place with this theme may become this kind. */
    public record Swap(String base, String theme, String kind) {}

    /** Themes the server reads from the spawn spot (foundry.mc.RaceMobs): biome tags, a few biome names, and depth. */
    public static final List<String> THEMES = List.of("forest", "mountain", "deep", "water", "plains", "badlands", "desert",
            "nether", "swamp", "coast", "any");

    /** Which wild mob becomes which race mob, and where (owner pick: themed). The first matching line wins. */
    public static final List<Swap> SWAPS = List.of(
            new Swap("minecraft:skeleton", "deep", "skeletal_dwarf"),
            new Swap("minecraft:skeleton", "mountain", "skeletal_dwarf"),
            new Swap("minecraft:skeleton", "forest", "rogue_fae"),
            new Swap("minecraft:stray", "any", "rogue_fae"),
            new Swap("minecraft:zombie", "forest", "zombie_fairy"),
            new Swap("minecraft:zombie", "coast", "skarn_reaver"),
            new Swap("minecraft:zombie", "mountain", "skarn_reaver"),
            new Swap("minecraft:zombie", "plains", "goblin_raider"),
            new Swap("minecraft:zombie", "badlands", "goblin_raider"),
            new Swap("minecraft:husk", "any", "goblin_raider"),
            new Swap("minecraft:drowned", "water", "drowned_merfolk"),
            new Swap("minecraft:wither_skeleton", "nether", "drakari_wight"),
            new Swap("minecraft:witch", "any", "sheldorian_hexer"));

    /** Every vanilla type that can become a race mob (only these are marked when the world spawns them). */
    public static final Set<String> BASES = Set.copyOf(SWAPS.stream().map(Swap::base).toList());

    /** Chance a naturally spawned mob of a matching type and place becomes a race mob: 3 in 100. */
    public static final double WILD_CHANCE = 0.03;
    /** Chance a race mob killed by a player drops a Soul Shard (the first way into a Nether Warden Key). */
    public static final double SHARD_CHANCE = 0.05;

    /** Trait numbers. */
    public static final double STURDY_KNOCKBACK_RESIST = 0.6;
    public static final double PULL_STRENGTH = 0.45;
    public static final int SLOW_TICKS = 60;
    public static final int IGNITE_SECONDS = 3;
    public static final double HEAVY_DAMAGE = 3;
    public static final double HEAVY_KNOCKBACK = 1.0;
    public static final int HEX_TICKS = 80;

    public static Optional<Kind> byId(String id) {
        return KINDS.stream().filter(k -> k.id().equals(id)).findFirst();
    }

    /** The kind a wild mob of this type becomes in a place with these themes, if any. */
    public static Optional<Kind> forSpawn(String entityType, Set<String> themes) {
        for (Swap s : SWAPS) {
            if (!s.base().equals(entityType)) continue;
            if (s.theme().equals("any") || themes.contains(s.theme())) return byId(s.kind());
        }
        return Optional.empty();
    }

    /**
     * Whether a freshly spawned mob becomes a race mob: the world spawned it on its own, it has no other tags or a name of
     * its own, it is not on kingdom land, and the roll falls under the chance.
     */
    public static boolean wildSwap(boolean natural, boolean hasOwnTagsOrName, boolean kingdomLand, double roll) {
        return natural && !hasOwnTagsOrName && !kingdomLand && roll < WILD_CHANCE;
    }
}
