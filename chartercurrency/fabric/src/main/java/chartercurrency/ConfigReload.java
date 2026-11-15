package chartercurrency;

import chartercurrency.core.Rounds;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.SpawnBuyer;
import chartercurrency.core.Treasury;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads every Currency settings file again while the server runs (owner, 2026-11-15: "knobs that allow us to tweak
 * the server live"). Each file is checked first and applied on its own: a refused file keeps its old settings and the
 * others still apply. State files (balances, Renown, treasuries, sites) are never read back, because what is in memory
 * is newer. currencies.json and logging.transactionFile need a restart.
 */
final class ConfigReload {

    /** One file's outcome. {@code detail} is what changed, or why it was refused. */
    record Line(String file, boolean ok, boolean changed, String detail) {
        String text() {
            if (!ok) return file + " refused, old settings kept: " + detail;
            return file + (changed ? ": " + detail : ": no change");
        }
    }

    private final Services s;
    private final Path dir;
    private final ShopConfig shopConfig;
    private final ShopCatalog catalog;

    ConfigReload(Services services, Path configDir, ShopConfig shopConfig, ShopCatalog catalog) {
        this.s = services;
        this.dir = configDir;
        this.shopConfig = shopConfig;
        this.catalog = catalog;
    }

    /** Every settings file, in the order they matter to money. */
    List<Line> all(MinecraftServer server) {
        List<Line> out = new ArrayList<>();
        out.add(guard("settings.json", this::settings));
        out.add(guard("earn.json", this::earn));
        out.add(guard("renown_catalog.json", this::renownCatalog));
        out.add(guard("shop.json", () -> shop(shopConfig, catalog, server.registryAccess())));
        if (s.orders != null) out.add(guard("orders.json", this::orders));
        if (s.turnIns != null) out.add(guard("buyer.json", () -> buyer(server)));
        if (s.rounds != null) out.add(guard("rounds.json", this::rounds));
        return out;
    }

    private interface Step {
        Line run() throws Exception;
    }

    private static Line guard(String file, Step step) {
        try {
            return step.run();
        } catch (Exception e) {
            CharterCurrencyMod.LOG.error("{} not reloaded, the old settings stay", file, e);
            return new Line(file, false, false, reason(e));
        }
    }

    private static String reason(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String m = root.getMessage();
        return m == null || m.isBlank() ? root.getClass().getSimpleName() : m;
    }

    // ---- settings.json ----

    private Line settings() {
        EconomySettings fresh = EconomySettings.read(dir);
        JsonObject before = s.settings.toJson();
        JsonObject after = fresh.toJson();
        List<String> changed = new ArrayList<>();
        for (String key : after.keySet()) {
            if (!Objects.equals(before.get(key), after.get(key))) changed.add(key);
        }
        s.settings.takeLive(fresh);
        CoinStacks.models = fresh.coinModels;
        if (s.analytics != null) s.analytics.setEnabled(fresh.analyticsEnabled);
        s.mint.setRules(fresh.mint);
        if (changed.isEmpty()) return new Line("settings.json", true, false, "");
        String detail = String.join(", ", changed) + " changed";
        if (changed.contains("logging")) detail += " (logging needs a restart)";
        return new Line("settings.json", true, true, detail);
    }

    // ---- earn.json and renown_catalog.json (their loaders hand back the old settings when refused) ----

    private Line earn() {
        var before = s.earn.config();
        var fresh = EarnConfigFile.loadEarn(dir, before);
        if (fresh == before) return new Line("earn.json", false, false, "see the server log");
        s.earn.setConfig(fresh);
        return new Line("earn.json", true, !fresh.equals(before), "sources or caps changed");
    }

    private Line renownCatalog() {
        List<Treasury.CatalogEntry> before = s.catalog;
        List<Treasury.CatalogEntry> fresh = EarnConfigFile.loadCatalog(dir, before);
        if (fresh == before) return new Line("renown_catalog.json", false, false, "see the server log");
        s.catalog = fresh;
        return new Line("renown_catalog.json", true, !fresh.equals(before), fresh.size() + " entries");
    }

    // ---- shop.json ----

    /**
     * Reads shop.json into the live catalog. A file that does not read is refused before the shop is touched, so the
     * shop is never left empty and a later shop edit never writes an empty file over the real one.
     */
    static Line shop(ShopConfig shopConfig, ShopCatalog catalog, HolderLookup.Provider registries) {
        String problem = shopConfig.problem();
        if (problem != null) return new Line("shop.json", false, false, problem);
        Map<String, ShopEntry> before = new LinkedHashMap<>();
        for (ShopEntry e : catalog.all()) before.put(e.key(), e);
        ShopCatalog fresh = shopConfig.load(registries);
        catalog.clear();
        for (ShopEntry e : fresh.all()) catalog.put(e);

        List<String> added = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (ShopEntry e : fresh.all()) {
            ShopEntry old = before.remove(e.key());
            if (old == null) added.add(e.key());
            else if (!old.equals(e)) changed.add(e.key());
        }
        List<String> parts = new ArrayList<>();
        if (!changed.isEmpty()) parts.add(names(changed) + " changed");
        if (!added.isEmpty()) parts.add(names(added) + " added");
        if (!before.isEmpty()) parts.add(names(new ArrayList<>(before.keySet())) + " removed");
        int rejected = shopConfig.rejected();
        if (rejected > 0) parts.add(rejected + " listings skipped, see the log");
        String detail = (parts.isEmpty() ? "no change" : String.join(", ", parts)) + " (" + catalog.size() + " listings)";
        return new Line("shop.json", true, !parts.isEmpty(), detail);
    }

    private static String names(List<String> keys) {
        if (keys.size() <= 5) return String.join(", ", keys);
        return String.join(", ", keys.subList(0, 5)) + " and " + (keys.size() - 5) + " more";
    }

    // ---- orders.json, buyer.json, rounds.json ----

    private Line orders() {
        OrdersConfigFile.Loaded fresh = OrdersConfigFile.read(dir);
        boolean changed = s.orders.reload(fresh);
        return new Line("orders.json", true, changed, "Kingdom Orders " + (s.orders.enabled() ? "on" : "off")
                + ", " + fresh.pool().size() + " in the pool");
    }

    private Line buyer(MinecraftServer server) {
        SpawnBuyer.Settings before = s.turnIns.buyer.settings();
        String error = s.turnIns.reload(server);
        if (error != null) return new Line("buyer.json", false, false, error);
        SpawnBuyer.Settings after = s.turnIns.buyer.settings();
        return new Line("buyer.json", true, !after.equals(before), after.items().size() + " items");
    }

    private Line rounds() {
        Rounds.Settings before = s.rounds.rounds.settings();
        Rounds.Settings fresh = ServerRounds.read(dir);
        s.rounds.rounds.configure(fresh);
        return new Line("rounds.json", true, !fresh.equals(before), "rounds or dungeon list changed");
    }
}
