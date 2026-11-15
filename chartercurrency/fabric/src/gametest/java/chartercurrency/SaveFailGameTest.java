package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.Shop;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.TxResult;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/**
 * Owner, 2026-11-15: "fix currency saves". With the server's real accounts.json unable to be written, a move that
 * takes coin for something gives the coin back and hands nothing over; once the disk works, the same move goes
 * through. Everything runs inside one test method, in one tick, so no other test sees the blocked file.
 */
public final class SaveFailGameTest {

    private static Path blocker() {
        return FabricLoader.getInstance().getConfigDir().resolve("chartercurrency").resolve("accounts.json.tmp");
    }

    @GameTest
    public void aMoveThatCannotBeSavedGivesTheCoinBack(GameTestHelper helper) throws Exception {
        Services s = Services.current;
        Currency coin = s.coin();
        Currency valor = s.currencies.byId("valor").orElseThrow();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        UUID id = player.getUUID();
        s.economy.deposit(id, coin, 64 * 10);
        s.economy.deposit(id, valor, 50);
        helper.assertTrue(s.flushMoneyOk.getAsBoolean(), "The money did not save before the test");

        ShopEntry dirt = ShopEntry.of("gametest_save_dirt", "minecraft:dirt", 4, coin, 64, "Test");
        String tag = "cc_save_fail_ran";
        ShopEntry tagger = ShopEntry.command("gametest_save_tag", Map.of(valor, 20L), "Test", true,
                new ShopEntry.Details("tag %uuid% add " + tag, "A test listing.", null, null, 0, 0));
        var commands = helper.getLevel().getServer().getCommands();

        Path block = blocker();
        Files.createDirectories(block);
        try {
            // Shop, coin price, item listing.
            Shop.PurchaseResult bought = ShopPurchase.attempt(s.economy, s.log, player, dirt, false);
            helper.assertTrue(bought.status() == Shop.PurchaseStatus.NOT_SAVED, "The shop said " + bought.status());
            helper.assertTrue(s.economy.getBalance(id, coin) == 640, "The shop kept the coin");
            helper.assertTrue(ItemBank.count(player, Items.DIRT) == 0, "The shop handed over the dirt");
            helper.assertTrue(SaveAlarm.failing(), "The save alarm did not notice the failing file");

            // Shop, Valor price, command listing: the command never runs.
            Shop.PurchaseResult ran = ShopPurchase.attempt(s.economy, s.log, player, tagger, false);
            helper.assertTrue(ran.status() == Shop.PurchaseStatus.NOT_SAVED
                            && s.economy.getBalance(id, valor) == 50 && !player.entityTags().contains(tag),
                    "A Valor listing ran or kept the Valor: " + ran.status());

            // Bulk buy: the first lot is checked.
            ShopMenu.bulkBuy(s.economy, s.log, player, dirt);
            helper.assertTrue(s.economy.getBalance(id, coin) == 640 && ItemBank.count(player, Items.DIRT) == 0,
                    "A bulk buy went through unsaved");

            // An external charge (Fortune stakes).
            TxResult charged = EconomyApi.chargeExternal(id, "Gambler", 320, "fortune_stake");
            helper.assertTrue(!charged.ok() && s.economy.getBalance(id, coin) == 640,
                    "An external charge stood unsaved");

            // Withdraw: no coins reach the inventory.
            commands.performPrefixedCommand(player.createCommandSourceStack(), "withdraw 1");
            helper.assertTrue(s.economy.getBalance(id, coin) == 640
                            && ItemBank.count(player, stack -> CoinStacks.markerOf(stack).isPresent()) == 0,
                    "A withdrawal handed out coins unsaved");
        } finally {
            Files.deleteIfExists(block);
        }

        // The disk works again: the same moves go through and the alarm clears.
        helper.assertTrue(s.flushMoneyOk.getAsBoolean() && !SaveAlarm.failing(), "The saves did not recover");
        helper.assertTrue(ShopPurchase.attempt(s.economy, s.log, player, dirt, false).ok()
                && ItemBank.count(player, Items.DIRT) == 4 && s.economy.getBalance(id, coin) == 576,
                "The shop did not work once the disk did");
        helper.assertTrue(EconomyApi.chargeExternal(id, "Gambler", 64, "fortune_stake").ok()
                && s.economy.getBalance(id, coin) == 512, "The external charge did not work once the disk did");
        commands.performPrefixedCommand(player.createCommandSourceStack(), "withdraw 1");
        helper.assertTrue(s.economy.getBalance(id, coin) == 448
                        && ItemBank.count(player, stack -> CoinStacks.markerOf(stack).isPresent()) > 0,
                "The withdrawal did not work once the disk did");
        helper.succeed();
    }
}
