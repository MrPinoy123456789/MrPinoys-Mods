package foundry.core;

import java.util.Map;

/**
 * Which Incendium items become which of ours (the nether arsenal, 2026-11-07, and the loot fix, 2026-11-08). Incendium
 * marks its items with {@code custom_data} {@code {incendium:{item:'<name>'}}}; a stack whose name is listed here
 * changes the next time its holder's own inventory changes, or when they join. Items not listed are left alone.
 *
 * <p>Two kinds of target. A {@code kingdoms:} id is one of our items, reforged from the old one. A {@code minecraft:}
 * id is the plain vanilla item: what an Incendium item becomes when its power died with Incendium's scripts and we have
 * no version of it, so a chest no longer hands out a named item that does nothing (or, for the Voltaic Trident, one
 * above the race weapon yardstick). Pure, so it can be tested; the Minecraft side is foundry.mc.IncendiumSwap.
 */
public final class NetherSwap {
    private NetherSwap() {}

    /** Incendium item name to our item id, or to the plain vanilla item. */
    public static final Map<String, Ident> TABLE = Map.ofEntries(
            // the first batch (2026-11-07)
            Map.entry("radiation_shield", Ident.parse("kingdoms:blight_ward")),
            Map.entry("necrotic_shield", Ident.parse("kingdoms:grave_ward")),
            Map.entry("prismatic_shield", Ident.parse("kingdoms:glimmer_ward")),
            Map.entry("trailblazer", Ident.parse("kingdoms:emberfall_bow")),
            Map.entry("firestorm", Ident.parse("kingdoms:stormlatch")),
            Map.entry("chilling_blade", Ident.parse("kingdoms:rimeedge")),
            Map.entry("warping_witherblade", Ident.parse("kingdoms:gravewarden")),
            Map.entry("sentrys_wrath", Ident.parse("kingdoms:sunburst_arbalest")),
            Map.entry("holy_wrath", Ident.parse("kingdoms:sunburst_arbalest")),
            // the second batch (2026-11-08)
            Map.entry("scarlet_dagger", Ident.parse("kingdoms:bloodthorn_knife")),
            Map.entry("greatsword_of_sacrifice", Ident.parse("kingdoms:martyrs_cleaver")),
            Map.entry("blazing_hatchet", Ident.parse("kingdoms:forgeburst_axe")),
            Map.entry("scouts_battle_helm", Ident.parse("kingdoms:last_stand_helm")),
            // a lightning bow whose storm is gone: our lightning crossbow
            Map.entry("ragnarok", Ident.parse("kingdoms:stormlatch")),
            // dead powers with no version of ours: the plain item underneath
            Map.entry("voltaic_trident", Ident.parse("minecraft:trident")),
            Map.entry("hefty_pickaxe", Ident.parse("minecraft:netherite_pickaxe")),
            Map.entry("withersbane", Ident.parse("minecraft:golden_sword")),
            Map.entry("unstable_powder", Ident.parse("minecraft:glowstone_dust")),
            Map.entry("restless_nature", Ident.parse("minecraft:snowball")),
            Map.entry("torch_of_lunacy", Ident.parse("minecraft:soul_torch")),
            Map.entry("cake_batter", Ident.parse("minecraft:cake")),
            // Incendium makes the feather from a jigsaw block, an operator block: a plain feather instead
            Map.entry("infernal_feather", Ident.parse("minecraft:feather")));

    /** Our item (or the plain vanilla one) for an Incendium item name, or null when it has none (or the name is empty). */
    public static Ident target(String incendiumName) {
        if (incendiumName == null || incendiumName.isEmpty()) return null;
        return TABLE.get(incendiumName);
    }

    /** True when the target is a plain vanilla item rather than one of ours. */
    public static boolean plain(Ident target) {
        return target != null && target.namespace().equals("minecraft");
    }
}
