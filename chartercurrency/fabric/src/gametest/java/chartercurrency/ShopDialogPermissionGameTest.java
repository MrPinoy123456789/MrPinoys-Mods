package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;

import java.util.Optional;

/**
 * A dialog button is only a packet. A modified client can send the shop editor's Save or
 * Delete with any payload, so the server must ask who clicked, not trust that only an
 * admin saw the screen (review 2026-11-08, C1).
 */
public final class ShopDialogPermissionGameTest {

    private static Identifier action(String path) {
        return Identifier.fromNamespaceAndPath(CharterCurrencyMod.MOD_ID, path);
    }

    private static CompoundTag forgedSave(String key, Currency currency) {
        CompoundTag tag = new CompoundTag();
        tag.putString("ctx_target", key);
        tag.putString("key", key);
        tag.putString("category", "Test");
        tag.putString("quantity", "64");
        tag.putString("price_" + currency.id(), "1");
        tag.putBoolean("enabled", true);
        return tag;
    }

    @GameTest(maxTicks = 100)
    public void aPlayerCannotForgeTheShopEditor(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null, "Charter Currency did not start with the server");
        ShopCatalog catalog = ShopDialogs.catalogForTests();
        helper.assertTrue(catalog != null, "The shop dialogs were not wired");
        Currency valor = s.currencies.byId("valor").orElseThrow();

        String key = "gametest_forged";
        catalog.put(ShopEntry.of(key, "minecraft:gold_ingot", 64, valor, 5_000, "Test"));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        var server = helper.getLevel().getServer();
        try {
            DialogRouter.handle(player, action(ShopDialogs.EDIT_SAVE), Optional.of(forgedSave(key, valor)));
            long price = catalog.find(key).orElseThrow().price().get(valor);
            helper.assertTrue(price == 5_000, "A forged Save from a non-admin repriced the listing to " + price);

            CompoundTag delete = new CompoundTag();
            delete.putString("ctx_target", key);
            DialogRouter.handle(player, action(ShopDialogs.EDIT_DELETE), Optional.of(delete));
            helper.assertTrue(catalog.find(key).isPresent(), "A forged Delete from a non-admin removed the listing");

            // The same click from an admin still works, so the gate is not closed to everyone.
            server.getPlayerList().op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
            helper.assertTrue(ShopDialogs.mayEdit(player), "An op was not allowed to edit");
            DialogRouter.handle(player, action(ShopDialogs.EDIT_SAVE), Optional.of(forgedSave(key, valor)));
            long saved = catalog.find(key).orElseThrow().price().get(valor);
            helper.assertTrue(saved == 1, "An admin's Save did not apply, price is " + saved);
        } finally {
            server.getPlayerList().deop(player.nameAndId());
            catalog.remove(key);
        }
        helper.succeed();
    }
}
