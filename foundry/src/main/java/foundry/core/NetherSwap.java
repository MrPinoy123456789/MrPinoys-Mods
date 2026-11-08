package foundry.core;

import java.util.Map;

/**
 * Which Incendium items become which of ours (the nether arsenal, 2026-11-07). Incendium marks its items with
 * {@code custom_data} {@code {incendium:{item:'<name>'}}}; a stack whose name is listed here turns into our item the
 * next time its holder's own inventory changes, or when they join. Items not listed are left alone. Pure, so it can
 * be tested; the Minecraft side is foundry.mc.IncendiumSwap.
 */
public final class NetherSwap {
    private NetherSwap() {}

    /** Incendium item name to our item id. */
    public static final Map<String, Ident> TABLE = Map.of(
            "radiation_shield", Ident.parse("kingdoms:blight_ward"),
            "necrotic_shield", Ident.parse("kingdoms:grave_ward"),
            "prismatic_shield", Ident.parse("kingdoms:glimmer_ward"),
            "trailblazer", Ident.parse("kingdoms:emberfall_bow"),
            "firestorm", Ident.parse("kingdoms:stormlatch"),
            "chilling_blade", Ident.parse("kingdoms:rimeedge"),
            "warping_witherblade", Ident.parse("kingdoms:gravewarden"),
            "sentrys_wrath", Ident.parse("kingdoms:sunburst_arbalest"),
            "holy_wrath", Ident.parse("kingdoms:sunburst_arbalest"));

    /** Our item for an Incendium item name, or null when it has none (or the name is empty). */
    public static Ident target(String incendiumName) {
        if (incendiumName == null || incendiumName.isEmpty()) return null;
        return TABLE.get(incendiumName);
    }
}
