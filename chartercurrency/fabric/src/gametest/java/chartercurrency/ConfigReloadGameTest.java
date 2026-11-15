package chartercurrency;

import chartercurrency.core.Rounds;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.SpawnBuyer;
import chartercurrency.core.Treasury;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * One live reload for every settings file (owner, 2026-11-15). A good edit applies, a broken file is refused and keeps
 * the old settings, and a broken shop.json never empties the shop. Runs on copies of the server's own files in a
 * scratch folder, and puts every live setting back before it ends (the whole test runs inside one tick).
 */
public final class ConfigReloadGameTest {

    private static final String[] FILES = {"settings.json", "earn.json", "renown_catalog.json", "shop.json",
            "orders.json", "rounds.json"};

    private static ConfigReload.Line line(List<ConfigReload.Line> lines, String file) {
        return lines.stream().filter(l -> l.file().equals(file)).findFirst().orElseThrow();
    }

    private static void write(Path dir, String file, String text) throws Exception {
        Files.writeString(dir.resolve(file), text, StandardCharsets.UTF_8);
    }

    @GameTest
    public void reloadAppliesGoodFilesAndRefusesBrokenOnes(GameTestHelper helper) throws Exception {
        Services s = Services.current;
        MinecraftServer server = helper.getLevel().getServer();
        Path live = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency");
        Path dir = Files.createTempDirectory("chartercurrency-reload-test");
        for (String f : FILES) {
            if (Files.exists(live.resolve(f))) Files.copy(live.resolve(f), dir.resolve(f));
        }

        // What is live now, put back at the end.
        EconomySettings settingsBefore = new EconomySettings();
        settingsBefore.takeLive(s.settings);
        boolean modelsBefore = CoinStacks.models;
        var earnBefore = s.earn.config();
        List<Treasury.CatalogEntry> catalogBefore = s.catalog;
        OrdersConfigFile.Loaded ordersBefore = new OrdersConfigFile.Loaded(s.orders.orders.settings(),
                s.orders.orders.pool(), s.orders.timing());
        Rounds.Settings roundsBefore = s.rounds.rounds.settings();
        SpawnBuyer.Settings buyerBefore = s.turnIns.buyer.settings();

        ShopConfig shopConfig = new ShopConfig(dir, s.currencies, s.settings);
        ShopCatalog shop = new ShopCatalog();
        ConfigReload reload = new ConfigReload(s, dir, shopConfig, shop);
        try {
            // The server's own files: every one reads.
            List<ConfigReload.Line> first = reload.all(server);
            for (ConfigReload.Line l : first) helper.assertTrue(l.ok(), "A live file was refused: " + l.text());
            int listings = shop.size();
            helper.assertTrue(listings > 0, "shop.json gave no listings");
            List<ConfigReload.Line> again = reload.all(server);
            for (ConfigReload.Line l : again) {
                helper.assertTrue(l.ok() && !l.changed(), "Reading the same file twice reported a change: " + l.text());
            }

            // A good edit to a block that used to need a restart applies, and the line names it.
            int top = s.settings.loginTopCount;
            String settingsText = Files.readString(dir.resolve("settings.json"), StandardCharsets.UTF_8);
            write(dir, "settings.json", settingsText.replaceFirst("\"loginTopCount\": *\\d+",
                    "\"loginTopCount\": " + (top + 4)));
            ConfigReload.Line edited = line(reload.all(server), "settings.json");
            helper.assertTrue(edited.ok() && edited.changed() && edited.detail().contains("leaderboards")
                            && s.settings.loginTopCount == top + 4,
                    "A leaderboards edit did not apply live: " + edited.text());

            // Broken files are refused one by one and the old settings stay.
            long cap = s.settings.mint.softCapIngots();
            write(dir, "settings.json", "{ \"mint\": ");
            write(dir, "earn.json", "{ \"sources\": [");
            write(dir, "orders.json", "{ \"settings\": ");
            write(dir, "rounds.json", "{ \"rounds\": [ { ");
            write(dir, "shop.json", "{ \"shop\": { \"x\": ");
            var earnNow = s.earn.config();
            var ordersNow = s.orders.orders.settings();
            Rounds.Settings roundsNow = s.rounds.rounds.settings();
            List<ConfigReload.Line> broken = reload.all(server);
            for (String f : new String[]{"settings.json", "earn.json", "orders.json", "rounds.json", "shop.json"}) {
                helper.assertTrue(!line(broken, f).ok(), f + " was not refused: " + line(broken, f).text());
            }
            helper.assertTrue(line(broken, "renown_catalog.json").ok() && line(broken, "buyer.json").ok(),
                    "A good file was held back by a broken one");
            helper.assertTrue(s.settings.mint.softCapIngots() == cap && s.settings.loginTopCount == top + 4,
                    "A broken settings.json changed the live settings");
            helper.assertTrue(s.earn.config() == earnNow, "A broken earn.json changed the live settings");
            helper.assertTrue(s.orders.orders.settings().equals(ordersNow), "A broken orders.json changed Orders");
            helper.assertTrue(s.rounds.rounds.settings().equals(roundsNow)
                            && s.rounds.rounds.settings().kinds().stream().anyMatch(Rounds.Kind::enabled),
                    "A broken rounds.json closed or changed the rounds");
            helper.assertTrue(shop.size() == listings, "A broken shop.json emptied the shop: " + shop.size());
            helper.assertTrue(line(broken, "settings.json").text().contains("refused, old settings kept"),
                    "The refusal line does not say the old settings stay");

            // A shop edit after the refusal saves the real listings, never an empty shop.
            shopConfig.save(shop);
            helper.assertTrue(new ShopConfig(dir, s.currencies, s.settings).load(server.registryAccess()).size()
                    == listings, "Saving after a refused reload lost listings");
        } finally {
            s.settings.takeLive(settingsBefore);
            CoinStacks.models = modelsBefore;
            if (s.analytics != null) s.analytics.setEnabled(settingsBefore.analyticsEnabled);
            s.mint.setRules(settingsBefore.mint);
            s.earn.setConfig(earnBefore);
            s.catalog = catalogBefore;
            s.orders.reload(ordersBefore);
            s.rounds.rounds.configure(roundsBefore);
            s.turnIns.buyer.configure(buyerBefore);
            try (var files = Files.list(dir)) {
                for (Path p : files.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
        }
        helper.succeed();
    }
}
