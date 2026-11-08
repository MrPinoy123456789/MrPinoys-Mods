package foundry.core;

import java.util.Map;

/**
 * Which of our first nether arsenal items (2026-11-07) go back to being the Incendium original. The owner chose on
 * 2026-11-08 that Incendium's items stay exactly as Incendium makes them, with their powers rebuilt to run without its
 * clocks (foundry.mc.incendium). The first batch had already turned some players' Incendium items into ours; each of
 * those is given back as the original, rolled fresh from the original's own loot table, the next time its holder's
 * inventory changes or they join.
 *
 * <p>The Sunburst Arbalest came from either Sentry's Wrath or Holy Wrath and the stack does not say which. Only
 * Sentry's Wrath was held when the first batch shipped (the 2026-11-07 player scan), so it goes back to that.
 * Pure, so it can be tested; the Minecraft side is foundry.mc.IncendiumSwap.
 */
public final class NetherSwap {
    private NetherSwap() {}

    /** One original: the name Incendium stamps in {@code custom_data.incendium.item}, and the loot table that makes it. */
    public record Original(String name, String lootTable) {}

    /** Our first batch item id to the Incendium original it came from. */
    public static final Map<String, Original> TABLE = Map.ofEntries(
            Map.entry("kingdoms:blight_ward", new Original("radiation_shield", "incendium:artifact/shield/radiation_shield")),
            Map.entry("kingdoms:grave_ward", new Original("necrotic_shield", "incendium:artifact/shield/necrotic_shield")),
            Map.entry("kingdoms:glimmer_ward", new Original("prismatic_shield", "incendium:artifact/shield/prismatic_shield")),
            Map.entry("kingdoms:emberfall_bow", new Original("trailblazer", "incendium:artifact/weapon/trailblazer")),
            Map.entry("kingdoms:stormlatch", new Original("firestorm", "incendium:artifact/weapon/firestorm")),
            Map.entry("kingdoms:rimeedge", new Original("chilling_blade", "incendium:artifact/weapon/chilling_blade")),
            Map.entry("kingdoms:gravewarden", new Original("warping_witherblade", "incendium:artifact/patron/warping_witherblade")),
            Map.entry("kingdoms:sunburst_arbalest", new Original("sentrys_wrath", "incendium:artifact/weapon/sentrys_wrath")));

    /** The original for one of our item ids, or null when it is not a first batch nether item. */
    public static Original original(String ourId) {
        if (ourId == null || ourId.isEmpty()) return null;
        return TABLE.get(ourId);
    }
}
