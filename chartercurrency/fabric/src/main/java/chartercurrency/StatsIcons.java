package chartercurrency;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Puts this mod's assets (the stats sidebar icon font, {@code assets/chartercurrency/font/stats.json}) into the
 * Polymer resource pack that Foundry already makes every Java player load. The only class that touches Polymer:
 * it is loaded only when Polymer's pack module is present, so Currency still runs, and tests run, without it.
 */
final class StatsIcons {

    private StatsIcons() {
    }

    /** True when the icons are in the pack. Never throws. */
    static boolean installIfPresent() {
        if (!FabricLoader.getInstance().isModLoaded("polymer-resource-pack")) return false;
        try {
            return Hook.add();
        } catch (Throwable t) {
            CharterCurrencyMod.LOG.warn("Polymer is present but the stats icons could not be added: {}", t.toString());
            return false;
        }
    }

    /** Separate so Polymer's classes load only after the check above. */
    private static final class Hook {
        static boolean add() {
            return PolymerResourcePackUtils.addModAssets(CharterCurrencyMod.MOD_ID);
        }
    }
}
