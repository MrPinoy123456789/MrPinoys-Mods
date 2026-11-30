package foundry.core;

import java.util.List;
import java.util.Map;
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

    /** What a race mob does with its race weapon (owner 2026-11-30: "Hooks pull players, Drakari venom, Ranged bolts"). */
    public enum Ability {
        NONE,
        /** Now and then hooks the player it hunts and drags them a few blocks closer (snaghook, harpoon). */
        HOOK,
        /** Its hit poisons (Drakari claws). */
        VENOM,
        /** Shoots its weapon's bolt from range, melee up close (trident, staff, wand). */
        BOLT
    }

    /** The ability of a kind, by its weapon. */
    public static Ability abilityOf(Kind kind) {
        if (kind.weapon() == null) return Ability.NONE;
        return switch (kind.weapon()) {
            case "kingdoms:goblin_snaghook", "kingdoms:skarn_harpoon" -> Ability.HOOK;
            case "kingdoms:drakari_claws" -> Ability.VENOM;
            case "kingdoms:azurius_trident", "kingdoms:faeloria_staff", "kingdoms:everdelle_wand" -> Ability.BOLT;
            default -> Ability.NONE;
        };
    }

    /** The hook: in reach from 3 to 10 blocks, drags at most 3 blocks, once in 8 seconds per mob. */
    public static final double HOOK_MIN = 3.0;
    public static final double HOOK_MAX = 10.0;
    public static final double HOOK_PULL_BLOCKS = 3.0;
    /** The shove per block of pull (blocks a tick), and its small lift so the pull clears a step. */
    public static final double HOOK_SPEED_PER_BLOCK = 0.2;
    public static final double HOOK_LIFT = 0.32;
    public static final int HOOK_COOLDOWN_TICKS = 160;
    /** Drakari venom: Poison I for 3 s in the wild, 5 s for a Warden minion. */
    public static final int VENOM_WILD_TICKS = 60;
    public static final int VENOM_MINION_TICKS = 100;
    /** Bolts: shot from 4.5 to 16 blocks (closer it fights in melee), and they fly 30 ticks at most. */
    public static final double BOLT_MIN = 4.5;
    public static final double BOLT_MAX = 16;
    public static final int BOLT_LIFE_TICKS = 30;

    /** Ticks between a mob's bolts: the heavy trident 5 s, the staff and wand 3 s. */
    public static int boltCooldown(Kind kind) {
        return "kingdoms:azurius_trident".equals(kind.weapon()) ? 100 : 60;
    }

    // ---- loot (owner 2026-11-30: "Upgrade loot table for these mobs"; picks: race crafting parts, rare vanilla treasure,
    // 5% wild and 10% minion, minions roll their commons twice) ----

    /** One common drop: an item, how many, and the chance it comes. */
    public record Drop(String item, int min, int max, double chance) {}

    /** How a rare is made: as it is, enchanted (a book or a tool, at enchanting level {@link #RARE_ENCHANT_LEVEL}), or a potion. */
    public enum Make { PLAIN, ENCHANTED, POTION }

    /** A kind's rare: an item, how many, and how it is made. */
    public record Rare(String item, int min, int max, Make make) {}

    /** One drop rolled: what to make, and how many. */
    public record Rolled(String item, int count, Make make) {}

    /** Every race mob's race crafting parts, on top of its vanilla drops, from a player's kill only. */
    public static final Map<String, List<Drop>> COMMONS = Map.of(
            "skeletal_dwarf", List.of(new Drop("minecraft:coal", 1, 3, 1), new Drop("minecraft:raw_iron", 1, 2, 0.30),
                    new Drop("minecraft:gold_nugget", 1, 3, 0.25)),
            "goblin_raider", List.of(new Drop("minecraft:string", 1, 3, 1), new Drop("minecraft:iron_nugget", 1, 4, 0.30),
                    new Drop("minecraft:leather", 1, 2, 0.20)),
            "drowned_merfolk", List.of(new Drop("minecraft:prismarine_shard", 1, 2, 1), new Drop("minecraft:prismarine_crystals", 1, 2, 0.30),
                    new Drop("minecraft:kelp", 1, 3, 1)),
            "zombie_fairy", List.of(new Drop("minecraft:glow_berries", 1, 3, 1), new Drop("minecraft:glowstone_dust", 1, 2, 0.30)),
            "rogue_fae", List.of(new Drop("minecraft:sweet_berries", 1, 3, 1), new Drop("minecraft:moss_block", 1, 2, 0.30)),
            "drakari_wight", List.of(new Drop("minecraft:spider_eye", 1, 1, 0.40), new Drop("minecraft:slime_ball", 1, 1, 0.25)),
            "skarn_reaver", List.of(new Drop("minecraft:cod", 1, 2, 0.5), new Drop("minecraft:salmon", 1, 2, 0.5),
                    new Drop("minecraft:iron_nugget", 1, 4, 0.30), new Drop("minecraft:snowball", 1, 3, 1)),
            "sheldorian_hexer", List.of(new Drop("minecraft:wheat", 1, 3, 1), new Drop("minecraft:carrot", 1, 2, 0.40),
                    new Drop("minecraft:potato", 1, 2, 0.40), new Drop("minecraft:bone_meal", 1, 3, 0.30)));

    /** Every race mob's rare vanilla treasure (the Hexer's is one random potion of {@link #HEXER_POTIONS}). */
    public static final Map<String, Rare> RARES = Map.of(
            "skeletal_dwarf", new Rare("minecraft:diamond", 1, 1, Make.PLAIN),
            "goblin_raider", new Rare("minecraft:emerald", 1, 2, Make.PLAIN),
            "drowned_merfolk", new Rare("minecraft:nautilus_shell", 1, 1, Make.PLAIN),
            "zombie_fairy", new Rare("minecraft:golden_apple", 1, 1, Make.PLAIN),
            "rogue_fae", new Rare("minecraft:book", 1, 1, Make.ENCHANTED),
            "drakari_wight", new Rare("minecraft:blaze_rod", 1, 1, Make.PLAIN),
            "skarn_reaver", new Rare("minecraft:nautilus_shell", 1, 1, Make.PLAIN),
            "sheldorian_hexer", new Rare("minecraft:potion", 1, 1, Make.POTION));
    public static final List<String> HEXER_POTIONS = List.of("minecraft:healing", "minecraft:swiftness", "minecraft:strength",
            "minecraft:fire_resistance");
    public static final double RARE_WILD = 0.05;
    public static final double RARE_MINION = 0.10;
    public static final int MINION_COMMON_ROLLS = 2;
    public static final int RARE_ENCHANT_LEVEL = 15;

    /**
     * What a race mob drops on a player's kill, beyond its vanilla drops: its commons (rolled twice for a Nether Warden
     * minion) and, at the rare chance, its rare. {@code roll} gives numbers from 0 to 1.
     */
    public static List<Rolled> roll(Kind kind, boolean minion, java.util.function.DoubleSupplier roll) {
        List<Rolled> out = new java.util.ArrayList<>();
        for (int r = 0; r < (minion ? MINION_COMMON_ROLLS : 1); r++) {
            for (Drop d : COMMONS.getOrDefault(kind.id(), List.of())) {
                if (roll.getAsDouble() >= d.chance()) continue;
                out.add(new Rolled(d.item(), d.min() + (int) Math.floor(roll.getAsDouble() * (d.max() - d.min() + 1) * 0.9999), Make.PLAIN));
            }
        }
        Rare rare = RARES.get(kind.id());
        if (rare != null && roll.getAsDouble() < (minion ? RARE_MINION : RARE_WILD)) {
            out.add(new Rolled(rare.item(), rare.min() + (int) Math.floor(roll.getAsDouble() * (rare.max() - rare.min() + 1) * 0.9999),
                    rare.make()));
        }
        return out;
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
