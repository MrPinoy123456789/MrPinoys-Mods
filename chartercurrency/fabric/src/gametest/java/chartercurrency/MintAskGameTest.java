package chartercurrency;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Stop and ask (owner, 2026-11-10): a strike stops at the configured full rate limit and keeps the rest of the
 * ingots; a second click within ten seconds strikes past it, and after that nothing asks again that day.
 */
public final class MintAskGameTest {

    private static void click(GameTestHelper helper, ServerPlayer player, BlockPos at) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false);
        UseBlockCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, hit);
    }

    private static long struckToday(Services s, ServerPlayer player) {
        return s.mint.state(player.getUUID(), s.settings.today()).ingotsToday;
    }

    /** Fills the main inventory's first slots with this many gold ingots. */
    private static void ingots(ServerPlayer player, int count) {
        player.getInventory().clearContent();
        for (int slot = 0; count > 0; slot++) {
            int n = Math.min(64, count);
            player.getInventory().setItem(slot, new ItemStack(Items.GOLD_INGOT, n));
            count -= n;
        }
        player.getInventory().setSelectedSlot(0);
    }

    @GameTest(maxTicks = 100)
    public void aStrikeStopsAtTheFullRateAndAsksBeforeGoingPast(GameTestHelper helper) {
        Services s = Services.current;
        int cap = s.settings.mint.softCapIngots();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setShiftKeyDown(true);
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.SMITHING_TABLE.defaultBlockState());
        s.sites.bind(helper.getLevel(), at);
        try {
            // Up to five short of the cap, which asks nothing.
            ingots(player, cap - 5);
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) == cap - 5, "The strike under the cap did not land: " + struckToday(s, player));

            // A full stack: five strike at full rate, the other 59 stay in the inventory.
            ingots(player, 64);
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) == cap, "The strike did not stop at the cap: " + struckToday(s, player));
            helper.assertTrue(ItemBank.count(player, Items.GOLD_INGOT) == 59,
                    "The ingots past the cap were not kept: " + ItemBank.count(player, Items.GOLD_INGOT));

            // The click again strikes them at the reduced rate.
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) > cap, "The click again did not strike past the cap");
            helper.assertTrue(ItemBank.count(player, Items.GOLD_INGOT) < 2,
                    "The click again left " + ItemBank.count(player, Items.GOLD_INGOT) + " ingots");

            // Agreed for today: a later strike past the cap asks nothing.
            long before = struckToday(s, player);
            ingots(player, 8);
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) > before, "A strike after saying yes asked again");
        } finally {
            s.sites.unbind(helper.getLevel(), at);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void atTheCapTheFirstClickStrikesNothing(GameTestHelper helper) {
        Services s = Services.current;
        int cap = s.settings.mint.softCapIngots();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setShiftKeyDown(true);
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.SMITHING_TABLE.defaultBlockState());
        s.sites.bind(helper.getLevel(), at);
        try {
            ingots(player, cap);
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) == cap, "The full rate strike did not land");

            ingots(player, 16);
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) == cap, "The first click past the cap struck");
            helper.assertTrue(ItemBank.count(player, Items.GOLD_INGOT) == 16, "The first click past the cap took ingots");
            click(helper, player, at);
            helper.assertTrue(struckToday(s, player) > cap, "The click again did not strike");
        } finally {
            s.sites.unbind(helper.getLevel(), at);
        }
        helper.succeed();
    }
}
