package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.Shop;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Command listings in a real server: the real dispatcher, the refund, the config file round trip. */
public final class ShopCommandGameTest {

    private static final String RAN_TAG = "gametest_shop_ran";

    private static Services services(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        return s;
    }

    private static ShopEntry listing(Services s, String key, String command, long valor, int perDay) {
        Currency currency = s.currencies.byId("valor").orElseThrow();
        return ShopEntry.command(key, Map.of(currency, valor), "Test", true,
                new ShopEntry.Details(command, "A test listing.", null, null, perDay, 0));
    }

    @GameTest(maxTicks = 200)
    public void aListingRunsItsCommandAndChargesOnce(GameTestHelper helper) {
        Services s = services(helper);
        Currency valor = s.currencies.byId("valor").orElseThrow();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        s.economy.deposit(player.getUUID(), valor, 30);

        ShopEntry entry = listing(s, "gametest_harmless", "tag %uuid% add " + RAN_TAG, 20, 1);
        Shop.PurchaseResult result = ShopPurchase.attempt(s.economy, s.log, player, entry, true);

        helper.assertTrue(result.ok(), "The purchase failed: " + result.status());
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 10, "The price was not charged exactly");
        helper.assertTrue(player.entityTags().contains(RAN_TAG), "The command did not run as the server");

        Shop.PurchaseResult again = ShopPurchase.attempt(s.economy, s.log, player, entry, false);
        helper.assertTrue(again.status() == Shop.PurchaseStatus.LIMIT_REACHED, "The daily limit did not hold: " + again.status());
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 10, "A refused purchase changed the balance");

        Path log = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency").resolve("transactions.log");
        helper.succeedWhen(() -> {
            String text;
            try {
                text = Files.exists(log) ? Files.readString(log) : "";
            } catch (java.io.IOException e) {
                text = "";
            }
            helper.assertTrue(text.contains("purchased 1 gametest_harmless for 20 Valor (ran: tag "),
                    "transactions.log has no line for the command listing");
        });
    }

    @GameTest(maxTicks = 200)
    public void aFailingCommandRefundsInFullAndCostsNoLimit(GameTestHelper helper) {
        Services s = services(helper);
        Currency valor = s.currencies.byId("valor").orElseThrow();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        s.economy.deposit(player.getUUID(), valor, 30);

        ShopEntry bad = listing(s, "gametest_failing", "tag %uuid% remove gametest_never_had_this", 20, 1);
        Shop.PurchaseResult result = ShopPurchase.attempt(s.economy, s.log, player, bad, true);
        helper.assertTrue(result.status() == Shop.PurchaseStatus.COMMAND_FAILED, "The bad command was not refused: " + result.status());
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 30, "The refund was not in full");
        helper.assertTrue(s.shopLimits.left(player.getUUID(), bad, s.settings.today()) == 1, "A refund used up the daily limit");

        // A listing that sells an item as well: the item waits for the command, so a refund hands nothing over.
        ShopEntry both = new ShopEntry("gametest_both", "minecraft:cobblestone", 1,
                Map.of(valor, 5L), "Test", true, null, bad.details());
        Shop.PurchaseResult mixed = ShopPurchase.attempt(s.economy, s.log, player, both, false);
        helper.assertTrue(mixed.status() == Shop.PurchaseStatus.COMMAND_FAILED, "The mixed listing was not refused: " + mixed.status());
        helper.assertTrue(ItemBank.count(player, Items.COBBLESTONE) == 0, "An item came with a refund");
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 30, "The mixed refund was not in full");

        // A template the server cannot parse, and a root the server does not have, fail the same way.
        ShopEntry unparsed = listing(s, "gametest_unparsed", "give %uuid% minecraft:no_such_item 1", 20, 0);
        helper.assertTrue(ShopPurchase.attempt(s.economy, s.log, player, unparsed, false).status() == Shop.PurchaseStatus.COMMAND_FAILED,
                "An unparsable command was not refunded");
        ShopEntry missing = listing(s, "gametest_missing", "lp user %uuid% meta setsuffix 10 \" Test\"", 20, 0);
        Shop.PurchaseResult absent = ShopPurchase.attempt(s.economy, s.log, player, missing, false);
        helper.assertTrue(absent.status() == Shop.PurchaseStatus.COMMAND_FAILED, "A missing command root was not refunded: " + absent.status());
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 30, "A missing root kept the money");

        Path log = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency").resolve("transactions.log");
        helper.succeedWhen(() -> {
            String text;
            try {
                text = Files.exists(log) ? Files.readString(log) : "";
            } catch (java.io.IOException e) {
                text = "";
            }
            helper.assertTrue(text.contains("was refunded 20 Valor for gametest_failing"), "The refund was not logged");
            helper.assertTrue(!text.contains("purchased 1 gametest_failing"), "A refunded attempt was logged as a purchase");
        });
    }

    private static int run(GameTestHelper helper, net.minecraft.commands.CommandSourceStack source, String command) {
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    @GameTest
    public void withoutCharterAPledgeIsRefusedAndAListingRefunds(GameTestHelper helper) {
        Services s = services(helper);
        Currency valor = s.valor();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        s.economy.deposit(player.getUUID(), valor, 30);
        helper.assertTrue(s.kingdoms.manualActive(), "This test needs the manual stand-in answering");

        helper.assertTrue(run(helper, player.createCommandSourceStack(), "valor pledge 10") == 0, "A pledge went through with no Charter");
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 30, "A refused pledge took Valor");

        ShopEntry listing = listing(s, "gametest_pledge", "valor admin pledge %uuid% 10", 10, 0);
        Shop.PurchaseResult result = ShopPurchase.attempt(s.economy, s.log, player, listing, false);
        helper.assertTrue(result.status() == Shop.PurchaseStatus.COMMAND_FAILED, "The listing was not refused: " + result.status());
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 30, "The listing kept the Valor");
        helper.succeed();
    }

    /** Runs on the server thread and restores the source before returning, so no other test sees it. */
    @GameTest
    public void aPledgeTurnsValorIntoRenownAndAListingPaysOnce(GameTestHelper helper) {
        Services s = services(helper);
        Currency valor = s.valor();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        java.util.UUID id = player.getUUID();
        String kingdom = "gametest_" + id.toString().substring(0, 8);

        chartercurrency.core.ManualKingdomSource source = new chartercurrency.core.ManualKingdomSource();
        source.create(kingdom, "Gametest");
        source.setMember(id, kingdom);
        s.book.locked(file -> {
            chartercurrency.core.PlayerBook.Player p = new chartercurrency.core.PlayerBook.Player();
            p.kingdom = kingdom;
            file.players.put(id.toString(), p);
            return p;
        });
        s.economy.deposit(id, valor, 700);
        s.kingdoms.use(source, "gametest");
        try {
            // Asks first at the confirm threshold, and the typed confirm goes through.
            helper.assertTrue(run(helper, player.createCommandSourceStack(), "valor pledge 150") == 0, "A large pledge did not ask");
            helper.assertTrue(s.economy.getBalance(id, valor) == 700, "Asking spent Valor");
            helper.assertTrue(run(helper, player.createCommandSourceStack(), "valor pledge 150 confirm") == 1, "A confirmed pledge failed");
            helper.assertTrue(s.economy.getBalance(id, valor) == 550 && s.treasury.renown(kingdom) == 150,
                    "One Valor was not one Renown: " + s.treasury.renown(kingdom));
            helper.assertTrue(s.treasury.renownLifetime(kingdom) == 0, "A pledge counted as earned");

            ShopEntry listing = listing(s, "gametest_pledge_ok", "valor admin pledge %uuid% 100", 100, 0);
            Shop.PurchaseResult bought = ShopPurchase.attempt(s.economy, s.log, player, listing, false);
            helper.assertTrue(bought.ok(), "The listing failed: " + bought.status());
            helper.assertTrue(s.economy.getBalance(id, valor) == 450 && s.treasury.renown(kingdom) == 250,
                    "The listing did not pay exactly once");

            helper.assertTrue(run(helper, player.createCommandSourceStack(), "valor pledge 251 confirm") == 0, "The weekly cap did not hold");
            ShopEntry over = listing(s, "gametest_pledge_over", "valor admin pledge %uuid% 300", 300, 0);
            helper.assertTrue(ShopPurchase.attempt(s.economy, s.log, player, over, false).status() == Shop.PurchaseStatus.COMMAND_FAILED,
                    "A listing past the cap was not refused");
            helper.assertTrue(s.economy.getBalance(id, valor) == 450, "A listing past the cap kept the Valor");
        } finally {
            s.kingdoms.use(null, null);
        }
        helper.succeed();
    }

    @GameTest
    public void shopJsonRefusesAnUnsafeCommandAndKeepsEveryFieldThroughARewrite(GameTestHelper helper) throws Exception {
        Services s = services(helper);
        Path dir = Files.createTempDirectory("shop-command");
        Files.writeString(dir.resolve("shop.json"), """
                {"shop":{
                  "title": {"command": "lp user %uuid% meta setsuffix 10 \\" Delver\\"", "name": "Delver Title",
                            "icon": "minecraft:name_tag", "description": "Shows Delver after your name.",
                            "price": 40, "currency": "valor", "limitPerDay": 1, "limitPerWeek": 3, "enabled": false},
                  "chained": {"command": "lp user %uuid% parent add admin; op %player%", "price": 1, "currency": "valor"},
                  "rooted": {"command": "op %player%", "price": 1, "currency": "valor"},
                  "ice": {"item": "minecraft:ice", "quantity": 64, "price": 640, "currency": "coin"}
                }}""");
        ShopConfig config = new ShopConfig(dir, s.currencies, s.settings);
        ShopCatalog catalog = config.load(helper.getLevel().registryAccess());

        helper.assertTrue(catalog.find("chained").isEmpty(), "A chained command was loaded");
        helper.assertTrue(catalog.find("rooted").isEmpty(), "A command outside the allow list was loaded");
        ShopEntry title = catalog.find("title").orElseThrow();
        helper.assertTrue(title.isValid() && !title.enabled() && title.hasCommand() && !title.hasItem() && title.quantity() == 1,
                "The command listing did not load as written: " + title);
        helper.assertTrue(catalog.available().stream().noneMatch(e -> e.key().equals("title")), "A disabled listing is on sale");
        helper.assertTrue(ShopDisplay.displayName(title).equals("Delver Title"), "The listing's own name is not shown");
        helper.assertTrue(ShopMenu.iconFor(title, helper.getLevel().registryAccess()).is(Items.NAME_TAG), "The listing's icon is not shown");

        // An admin edit rewrites the file from the catalog: the command and the refused entries survive it.
        catalog.put(title.withPrice(Map.of(s.currencies.byId("valor").orElseThrow(), 50L)));
        config.save(catalog);
        ShopCatalog again = new ShopConfig(dir, s.currencies, s.settings).load(helper.getLevel().registryAccess());
        ShopEntry kept = again.find("title").orElseThrow();
        helper.assertTrue(kept.details().equals(title.details()), "A rewrite lost part of the listing: " + kept.details());
        helper.assertTrue(kept.describePrice().equals("50 Valor"), "The new price did not stick: " + kept.describePrice());
        String file = Files.readString(dir.resolve("shop.json"));
        helper.assertTrue(file.contains("\"chained\"") && file.contains("\"rooted\""), "A refused entry was deleted from the file");
        helper.assertTrue(again.find("ice").orElseThrow().hasItem(), "An item listing changed");
        helper.succeed();
    }

    /** Node answers for the gate test, standing in for LuckPerms and Charter. */
    private static final java.util.Set<String> HELD = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static boolean answering;

    private static synchronized void answerNodes() {
        if (answering) return;
        answering = true;
        net.fabricmc.fabric.api.permission.v1.PermissionEvents.ON_REQUEST.register(new net.fabricmc.fabric.api.permission.v1.PermissionEvents.OnRequest() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T handlePermissionRequest(net.fabricmc.fabric.api.permission.v1.PermissionContext context,
                                                 net.fabricmc.fabric.api.permission.v1.PermissionNode<T> node) {
                return HELD.contains(context.uuid() + "|" + node.key()) ? (T) Boolean.TRUE : null;
            }
        });
    }

    @GameTest
    public void aListingAsksThePermissionApiAndChargesNothingWhenItRefuses(GameTestHelper helper) {
        Services s = services(helper);
        answerNodes();
        Currency valor = s.valor();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        s.economy.deposit(player.getUUID(), valor, 30);
        ShopEntry skin = ShopEntry.command("gametest_skin", Map.of(valor, 10L), "Test", true,
                new ShopEntry.Details("tag %uuid% add gametest_skin_ran", "For one race.", null, null, 0, 0,
                        "gametest:owned", "gametest:race"));

        helper.assertTrue(ShopPurchase.attempt(s.economy, s.log, player, skin, true).status() == Shop.PurchaseStatus.NOT_FOR_YOU,
                "A player without the required node was sold it");
        HELD.add(player.getUUID() + "|gametest:race");
        HELD.add(player.getUUID() + "|gametest:owned");
        helper.assertTrue(ShopPurchase.attempt(s.economy, s.log, player, skin, true).status() == Shop.PurchaseStatus.ALREADY_OWNED,
                "A player who holds the node was sold it again");
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 30 && !player.entityTags().contains("gametest_skin_ran"),
                "A refusal charged or ran something");
        helper.assertTrue(PurchaseConfirm.plannedLots(s.economy, player, skin, 1) == 0, "A refused listing would be confirmed");

        HELD.remove(player.getUUID() + "|gametest:owned");
        helper.assertTrue(ShopPurchase.attempt(s.economy, s.log, player, skin, true).ok(), "The open case did not sell");
        helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 20 && player.entityTags().contains("gametest_skin_ran"),
                "The sale did not charge and run");
        helper.succeed();
    }

    @GameTest
    public void aBadNodeIsRefusedAndAGoodOneSurvivesARewrite(GameTestHelper helper) throws Exception {
        Services s = services(helper);
        Path dir = Files.createTempDirectory("shop-nodes");
        Files.writeString(dir.resolve("shop.json"), """
                {"shop":{
                  "good": {"command": "lp user %uuid% permission set skin.dusk", "price": 10, "currency": "valor",
                           "ownedNode": "skin:dusk", "requiresNode": "race:azurius"},
                  "dotted": {"command": "lp user %uuid% permission set skin.dusk", "price": 10, "currency": "valor",
                             "ownedNode": "skin.dusk"}
                }}""");
        ShopConfig config = new ShopConfig(dir, s.currencies, s.settings);
        ShopCatalog catalog = config.load(helper.getLevel().registryAccess());
        helper.assertTrue(catalog.find("dotted").isEmpty(), "A node with no namespace would never match, and was loaded");
        ShopEntry good = catalog.find("good").orElseThrow();
        helper.assertTrue("skin:dusk".equals(good.details().ownedNode()) && "race:azurius".equals(good.details().requiresNode()), "The nodes did not load");
        config.save(catalog);
        ShopEntry again = new ShopConfig(dir, s.currencies, s.settings).load(helper.getLevel().registryAccess()).find("good").orElseThrow();
        helper.assertTrue(again.details().equals(good.details()), "A rewrite lost the nodes");
        helper.succeed();
    }

    @GameTest
    public void anOlderSettingsFileGainsTheCommandRootsAndKeepsItsOwnChoices(GameTestHelper helper) throws Exception {
        Path dir = Files.createTempDirectory("settings-roots");
        Files.writeString(dir.resolve("settings.json"), "{\"shop\":{\"confirmAt\":{\"valor\":7}},\"timezone\":\"UTC\"}");
        EconomySettings first = EconomySettings.load(dir);
        helper.assertTrue(first.shop.confirmAt("valor") == 7, "A choice was overwritten");
        helper.assertTrue(first.shop.commandRoots.contains("lp"), "The default roots are missing");
        String written = Files.readString(dir.resolve("settings.json"));
        helper.assertTrue(written.contains("commandRoots"), "The new key was not written out");

        Files.writeString(dir.resolve("settings.json"), written.replace("\"lp\",", ""));
        helper.assertTrue(!EconomySettings.load(dir).shop.commandRoots.contains("lp"), "An operator's allow list was not honoured");
        helper.succeed();
    }
}
