package chartercurrency;

import chartercurrency.core.Denomination;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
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
            helper.assertTrue(CreativeCoinGuard.refuses(player, coin), "A non-op's creative coin was accepted");
            helper.assertTrue(CreativeCoinGuard.refuses(player, BankStation.item()),
                    "A non-op's creative Bank item was accepted");
            helper.assertFalse(CreativeCoinGuard.refuses(player, new ItemStack(Items.GOLD_INGOT, 64)),
                    "A plain gold ingot was refused");
            helper.assertFalse(CreativeCoinGuard.refuses(player, ItemStack.EMPTY), "An empty slot was refused");

            server.getPlayerList().op(player.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
            helper.assertFalse(CreativeCoinGuard.refuses(player, coin), "An op's creative coin was refused");
        } finally {
            server.getPlayerList().deop(player.nameAndId());
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aConfirmDialogBuysOnlyOnce(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        long token = ShopDialogs.issueBuyToken(player.getUUID());
        CompoundTag tag = new CompoundTag();
        tag.putLong(ShopDialogs.CTX_TOKEN, token);

        helper.assertFalse(ShopDialogs.takeBuyToken(player.getUUID(), new CompoundTag()),
                "A Buy with no token was honoured");
        CompoundTag wrong = new CompoundTag();
        wrong.putLong(ShopDialogs.CTX_TOKEN, token + 1);
        helper.assertFalse(ShopDialogs.takeBuyToken(player.getUUID(), wrong), "A Buy with a wrong token was honoured");
        helper.assertTrue(ShopDialogs.takeBuyToken(player.getUUID(), tag), "The dialog's own Buy was refused");
        helper.assertFalse(ShopDialogs.takeBuyToken(player.getUUID(), tag), "The same Buy was honoured twice");

        long first = ShopDialogs.issueBuyToken(player.getUUID());
        long second = ShopDialogs.issueBuyToken(player.getUUID());
        CompoundTag old = new CompoundTag();
        old.putLong(ShopDialogs.CTX_TOKEN, first);
        CompoundTag fresh = new CompoundTag();
        fresh.putLong(ShopDialogs.CTX_TOKEN, second);
        helper.assertTrue(first == second || !ShopDialogs.takeBuyToken(player.getUUID(), old),
                "An older dialog's Buy was honoured after a newer one opened");
        helper.assertTrue(ShopDialogs.takeBuyToken(player.getUUID(), fresh), "The newest dialog's Buy was refused");
        helper.succeed();
    }
}
