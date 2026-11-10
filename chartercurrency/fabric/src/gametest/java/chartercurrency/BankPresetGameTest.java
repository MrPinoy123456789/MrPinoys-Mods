package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.Denomination;
import eu.pb4.sgui.api.ClickType;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;

/**
 * The Bank menu's Bank 1, 8 and 64 buttons (book gaps 2026-11-09: {@code /bank <sovereigns>} had no menu path, and
 * Bedrock players cannot type it). Each press banks exactly that many of the largest coin and no more.
 */
public final class BankPresetGameTest {

    @GameTest
    public void theBankPresetsBankThatManyCoins(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null && s.station != null, "Charter Currency did not start with the server");
        Currency coin = s.coin();
        Denomination top = coin.largestFirst().get(0);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(0, CoinStacks.make(top, coin, 20));

        SimpleGui gui = s.station.menu(player);
        long before = s.economy.getBalance(player.getUUID(), coin);
        // Slots 2, 3 and 4 bank 1, 8 and 64.
        for (int n = 0; n < BankStation.BANK_PRESETS.length; n++) {
            var element = gui.getGuiElement(2 + n);
            helper.assertTrue(element != null && element.getItemStack().getHoverName().getString().startsWith("Bank "),
                    "Slot " + (2 + n) + " is not a Bank preset");
        }
        gui.getGuiElement(3).getGuiCallback().click(3, ClickType.MOUSE_LEFT, ContainerInput.PICKUP, gui);
        long banked = s.economy.getBalance(player.getUUID(), coin) - before;
        helper.assertTrue(banked == 8L * top.value(), "Bank 8 banked " + banked + " Marks, expected " + 8L * top.value());
        helper.assertTrue(ItemBank.count(player, stack -> CoinStacks.markerOf(stack).isPresent()) == 12,
                "Bank 8 left the wrong number of coins in the pockets");

        // More than the player carries banks nothing.
        long mid = s.economy.getBalance(player.getUUID(), coin);
        gui = s.station.menu(player);
        gui.getGuiElement(4).getGuiCallback().click(4, ClickType.MOUSE_LEFT, ContainerInput.PICKUP, gui);
        helper.assertTrue(s.economy.getBalance(player.getUUID(), coin) == mid, "Bank 64 banked coins the player did not carry");
        helper.succeed();
    }
}
