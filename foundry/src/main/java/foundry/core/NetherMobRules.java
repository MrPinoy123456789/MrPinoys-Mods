package foundry.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Our own nether mobs (2026-11-08), in place of what Incendium's switched-off scripts used to do: which mob becomes
 * what, decided once when the mob loads, from its type and either a tag Incendium's structure files already put on it
 * (the pipeline, castle, sanctum, reactor and kitchen mobs carry one) or the biome it loaded in. Pure, so it can be
 * tested; the Minecraft side is foundry.mc.NetherMobs, which also marks a stamped mob so it is never looked at again.
 *
 * <p>Names are ours, not Incendium's. Nothing here breaks or lights a block.
 */
public final class NetherMobRules {
    private NetherMobRules() {}

    /** The tag a stamped mob carries, so a later load leaves it alone. */
    public static final String STAMPED = "foundry.nether";
    /** The extra tag on a Sludger (its touch poisons), and on a Flue Keeper (it has a ray). */
    public static final String SLUDGER = "foundry.sludger";
    public static final String FLUE_KEEPER = "foundry.flue_keeper";

    public static final String TOXIC_HEAP = "incendium:toxic_heap";
    public static final String INFERNAL_DUNES = "incendium:infernal_dunes";

    /** What a rule does beyond its stats: nothing, turn a magma cube into a Sludger, mark a Sludger, or give a ray. */
    public enum Kind { STAMP, SLUDGE_CONVERT, SLUDGER, FLUE_KEEPER }

    /** A piece of gear: an item (vanilla or Foundry) in a slot, with the chance it drops and the chance it is given at all. */
    public record Gear(String slot, String item, float dropChance, double chance) {
        public Gear(String slot, String item, float dropChance) {
            this(slot, item, dropChance, 1);
        }
    }

    /** An item that may drop when a player kills the mob, beyond its loot table. */
    public record Drop(String item, double chance) {}

    /**
     * One mob: its {@code type} (an entity id), matched by a structure tag {@code tag} or a {@code biome} (one of them),
     * with what it becomes. 0 for a stat means unchanged. {@code effect} is a mob effect it keeps for good, or empty.
     */
    public record Rule(String type, String tag, String biome, String name, double scale, double health, double armor,
                       double speed, double follow, String effect, List<Gear> gear, List<Drop> drops, Kind kind) {
        boolean matches(String entityType, Set<String> tags, String biomeId, boolean inFortress) {
            if (!type.equals(entityType)) return false;
            if (tag != null) return tags.contains(tag);
            if (biome == null || !biome.equals(biomeId)) return false;
            // dune blazes are the open sand ones; a fortress keeps its own blazes
            return !(kind == Kind.STAMP && INFERNAL_DUNES.equals(biome) && (inFortress || tags.contains("in.sentry")));
        }
    }

    private static Rule tagged(String type, String tag, String name) {
        return new Rule(type, tag, null, name, 0, 0, 0, 0, 0, "", List.of(), List.of(), Kind.STAMP);
    }

    private static Rule tagged(String type, String tag, String name, double health, double armor, String effect, List<Gear> gear,
                               List<Drop> drops) {
        return new Rule(type, tag, null, name, 0, health, armor, 0, 0, effect, gear, drops, Kind.STAMP);
    }

    /** Every rule, tag rules first. */
    public static final List<Rule> RULES = List.of(
            // the pipeline: big blazes that hold one totem for a second life and fire a ray of light
            new Rule("minecraft:blaze", "in.sentry", null, "Flue Keeper", 1.5, 40, 4, 0, 32, "",
                    List.of(new Gear("mainhand", "minecraft:totem_of_undying", 0)),
                    List.of(new Drop("incendium:artifact/ragnarok_drop", 0.03)), Kind.FLUE_KEEPER),
            // the reactor
            new Rule("minecraft:ghast", "in.ghast_sentry", null, "Smogwing", 0.8, 40, 10, 0, 32, "", List.of(), List.of(), Kind.STAMP),
            tagged("minecraft:wither_skeleton", "in.director", "Core Foreman", 40, 4, "",
                    List.of(new Gear("mainhand", "minecraft:copper_axe", 0), new Gear("offhand", "incendium:artifact/shield/radiation_shield", 0.1f),
                            new Gear("head", "minecraft:copper_helmet", 0.05f)), List.of()),
            tagged("minecraft:bogged", "in.reactor_worker", "Core Hand", 0, 0, "",
                    List.of(new Gear("head", "minecraft:copper_helmet", 0.02f), new Gear("mainhand", "minecraft:copper_sword", 0),
                            new Gear("offhand", "incendium:artifact/shield/radiation_shield", 0.03f, 0.33)), List.of()),
            tagged("minecraft:wither_skeleton", "in.scientist", "Ashen Alchemist", 0, 2, "minecraft:strength", List.of(), List.of()),
            // the quartz kitchen
            tagged("minecraft:skeleton", "in.torte", "Chef Crumb", 0, 0, "minecraft:strength",
                    List.of(new Gear("mainhand", "minecraft:cake", 0.5f)), List.of()),
            tagged("minecraft:skeleton", "in.bro", "Pot Boy"),
            // the sanctum
            tagged("minecraft:ravager", "in.sanctum_ravager", "Shrine Ravager"),
            tagged("minecraft:pillager", "in.sanctum_apostle", "Shrine Zealot"),
            tagged("minecraft:pillager", "in.sanctum_cultist", "Shrine Acolyte"),
            tagged("minecraft:pillager", "in.sanctum_guardian", "Vault Keeper", 0, 4, "minecraft:fire_resistance",
                    List.of(), List.of(new Drop("incendium:artifact/patron/holy_wrath", 0.5))),
            tagged("minecraft:illusioner", "in.sanctum_illusionist", "Shrine Trickster"),
            tagged("minecraft:vindicator", "in.sanctum_inquisitor", "Shrine Judge"),
            tagged("minecraft:vindicator", "in.sanctum_protector", "Shrine Bulwark", 0, 0, "",
                    List.of(new Gear("mainhand", "minecraft:iron_sword", 0), new Gear("offhand", "minecraft:shield", 0.05f)), List.of()),
            tagged("minecraft:evoker", "in.sanctum_ritualist", "Shrine Chanter"),
            // the forbidden castle (its structure files tag each piglin by role)
            tagged("minecraft:piglin", "archer", "Ashbow"),
            tagged("minecraft:piglin", "pyro", "Cinderwick"),
            tagged("minecraft:piglin", "alchemist", "Brewsnout"),
            tagged("minecraft:piglin_brute", "blacksmith", "Anvilback", 50, 0, "",
                    List.of(new Gear("head", "minecraft:iron_helmet", 0), new Gear("chest", "minecraft:netherite_chestplate", 0),
                            new Gear("legs", "minecraft:iron_leggings", 0), new Gear("feet", "minecraft:iron_boots", 0)), List.of()),
            tagged("minecraft:piglin_brute", "knight", "Tusk Knight"),
            tagged("minecraft:piglin", "knight", "Tusk Knight"),
            tagged("minecraft:piglin", "shocker", "Gliderjaw"),
            tagged("minecraft:piglin", "shock_troop", "Gliderjaw"),
            tagged("minecraft:piglin", "scout", "Snoutrunner"),
            // biome rules
            new Rule("minecraft:magma_cube", null, TOXIC_HEAP, "Sludger", 0, 0, 0, 0, 0, "", List.of(), List.of(), Kind.SLUDGE_CONVERT),
            new Rule("minecraft:slime", null, TOXIC_HEAP, "Sludger", 0, 0, 0, 0, 0, "", List.of(), List.of(), Kind.SLUDGER),
            new Rule("minecraft:blaze", null, INFERNAL_DUNES, "Sandspark", 0.7, 0, 0, 0.35, 16, "", List.of(), List.of(), Kind.STAMP));

    /** Entity types any rule names, so the load hook can skip every other mob after one set lookup. */
    public static final Set<String> TYPES = Set.copyOf(RULES.stream().map(Rule::type).toList());

    /** Types whose rules need the biome (the load hook only looks the biome up for these). */
    public static final Set<String> BIOME_TYPES = Set.copyOf(RULES.stream().filter(r -> r.biome() != null).map(Rule::type).toList());

    /** The rule for a mob, or null. {@code biome} may be null when it was not looked up. */
    public static Rule match(String entityType, Set<String> tags, String biome, boolean inFortress) {
        if (!TYPES.contains(entityType) || tags.contains(STAMPED)) return null;
        for (Rule r : RULES) if (r.matches(entityType, tags, biome, inFortress)) return r;
        return null;
    }

    /** Most Sludgers loaded at once; a magma cube over the cap stays a magma cube. */
    public static final int SLUDGER_CAP = 24;

    /** Whether one more Sludger may be made with {@code loaded} already about. */
    public static boolean roomForSludger(int loaded, int cap) {
        return loaded < cap;
    }

    /** The Sludger's touch: Poison II for 3 seconds. */
    public static final int SLUDGE_POISON_TICKS = 60;
    public static final int SLUDGE_POISON_LEVEL = 1;

    /** The Flue Keeper's ray: range, wind up, damage and recharge. */
    public static final double RAY_RANGE = 24;
    public static final int RAY_WINDUP = 20;
    public static final float RAY_DAMAGE = 5;
    public static final int RAY_RECHARGE = 80;

    /** Slot names the rules use, for the Minecraft side to map. */
    public static final Map<String, String> SLOTS = Map.of("mainhand", "MAINHAND", "offhand", "OFFHAND", "head", "HEAD",
            "chest", "CHEST", "legs", "LEGS", "feet", "FEET");
}
