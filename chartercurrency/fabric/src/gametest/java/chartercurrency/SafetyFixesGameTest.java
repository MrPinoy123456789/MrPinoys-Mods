package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.Denomination;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Optional;

/** The small safety fixes of 2026-11-10: forged creative coin (N8) and one-shot confirm dialogs (N6). */
public final class SafetyFixesGameTest {

    private static Denomination gold(Services s) {
        return s.coin().denominations().stream().filter(d -> d.id().equals("gold")).findFirst().orElseThrow();
    }

    @GameTest(maxTicks = 100)
    public void aCreativeNonOpCannotWriteCoin(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var server = helper.getLevel().getServer();
        ItemStack coin = CoinStacks.make(gold(s), s.coin(), 64);
        try {
            helper.assertTrue(CreativeCoinGuard.refuses(player, -1, coin), "A non-op's creative coin was accepted");
            helper.assertTrue(CreativeCoinGuard.refuses(player, -1, BankStation.item()),
                    "A non-op's creative Bank item was accepted");
            helper.assertFalse(CreativeCoinGuard.refuses(player, -1, new ItemStack(Items.GOLD_INGOT, 64)),
                    "A plain gold ingot was refused");
            helper.assertFalse(CreativeCoinGuard.refuses(player, -1, ItemStack.EMPTY), "An empty slot was refused");

            server.getPlayerList().op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
            helper.assertFalse(CreativeCoinGuard.refuses(player, -1, coin), "An op's creative coin was refused");
        } finally {
            server.getPlayerList().deop(player.nameAndId());
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aCreativeNonOpCannotClearACoinSlot(GameTestHelper helper) {
        Services s = Services.current;
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // Slot 36 of the inventory menu is the first hotbar slot.
        player.getInventory().setItem(0, CoinStacks.make(gold(s), s.coin(), 5));
        helper.assertTrue(CreativeCoinGuard.carriesMarker(player.inventoryMenu.getSlot(36).getItem()),
                "The hotbar coin is not where the test expects it");
        helper.assertTrue(CreativeCoinGuard.refuses(player, 36, ItemStack.EMPTY),
                "Clearing a coin slot was accepted, so a creative move could lose the coin");
        helper.assertFalse(CreativeCoinGuard.refuses(player, 37, ItemStack.EMPTY), "Clearing an empty slot was refused");
        helper.assertFalse(CreativeCoinGuard.refuses(player, -1, new ItemStack(Items.DIRT)), "A plain drop was refused");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aConfirmDialogBuysOnlyOnce(GameTestHelper helper) {
        Services s = Services.current;
        ShopCatalog catalog = ShopDialogs.catalogForTests();
        Currency valor = s.currencies.byId("valor").orElseThrow();
        String key = "gametest_once";
        catalog.put(ShopEntry.of(key, "minecraft:dirt", 1, valor, 5, "Test"));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        s.economy.set(player.getUUID(), valor, 100);
        try {
            CompoundTag none = buy(key, null);
            DialogRouter.handle(player, action(ShopDialogs.BUY), Optional.of(none));
            helper.assertTrue(player.getInventory().countItem(Items.DIRT) == 0, "A Buy with no token bought");

            String token = ShopDialogs.issueBuyToken(player.getUUID());
            DialogRouter.handle(player, action(ShopDialogs.BUY), Optional.of(buy(key, token + "x")));
            helper.assertTrue(player.getInventory().countItem(Items.DIRT) == 0, "A Buy with a wrong token bought");
            DialogRouter.handle(player, action(ShopDialogs.BUY), Optional.of(buy(key, token)));
            helper.assertTrue(player.getInventory().countItem(Items.DIRT) == 1, "The dialog's own Buy did not buy");
            DialogRouter.handle(player, action(ShopDialogs.BUY), Optional.of(buy(key, token)));
            helper.assertTrue(player.getInventory().countItem(Items.DIRT) == 1, "The same Buy bought twice");
            helper.assertTrue(s.economy.getBalance(player.getUUID(), valor) == 95, "Charged more than once");

            String first = ShopDialogs.issueBuyToken(player.getUUID());
            String second = ShopDialogs.issueBuyToken(player.getUUID());
            helper.assertFalse(!first.equals(second) && ShopDialogs.takeBuyToken(player.getUUID(), buy(key, first)),
                    "An older dialog's Buy was honoured after a newer one opened");
            helper.assertTrue(ShopDialogs.takeBuyToken(player.getUUID(), buy(key, second)),
                    "The newest dialog's Buy was refused");
        } finally {
            catalog.remove(key);
        }
        helper.succeed();
    }

    private static Identifier action(String path) {
        return Identifier.fromNamespaceAndPath(CharterCurrencyMod.MOD_ID, path);
    }

    private static CompoundTag buy(String key, String token) {
        CompoundTag tag = new CompoundTag();
        tag.putString("ctx_target", key);
        tag.putInt("ctx_lots", 1);
        tag.putBoolean("ctx_bulk", false);
        tag.putString("ctx_category", "Test");
        tag.putInt("ctx_page", 0);
        if (token != null) tag.putString(ShopDialogs.CTX_TOKEN, token);
        return tag;
    }
}
