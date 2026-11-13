package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.SpawnBuyer;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * Spawn turn-ins (owner, 2026-11-13): a full stack of plain items sells for Sovereigns into the account, a few a
 * day; renamed items are never taken; a bound block answers while it stands; an item the shop undersells is off.
 */
public final class SpawnTurnInsGameTest {

    private static final SpawnBuyer.Item IRON = new SpawnBuyer.Item("iron", "minecraft:iron_ingot", "Iron ingots", 25);
    private static final SpawnBuyer.Item COAL = new SpawnBuyer.Item("coal", "minecraft:coal", "Coal", 15);

    @GameTest(maxTicks = 100)
    public void aFullStackSellsForSovereignsAFewTimesADay(GameTestHelper helper) {
        Services s = Services.current;
        helper.assertTrue(s != null && s.turnIns != null, "The spawn turn-ins did not start with the server");
        SpawnTurnIns t = s.turnIns;
        SpawnBuyer.Settings before = t.buyer.settings();
        t.buyer.configure(new SpawnBuyer.Settings(2, false, List.of(IRON, COAL)));
        ServerPlayer seller = helper.makeMockServerPlayerInLevel();
        try {
            long coin = s.economy.getBalance(seller.getUUID(), s.coin());
            ItemStack renamed = new ItemStack(Items.IRON_INGOT, 64);
            renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky iron"));
            seller.getInventory().add(renamed);
            seller.getInventory().add(new ItemStack(Items.IRON_INGOT, 40));
            helper.assertTrue(t.sell(seller, IRON) == SpawnTurnIns.Sale.NO_STACK,
                    "40 plain iron and a renamed stack sold as a full stack");
            seller.getInventory().add(new ItemStack(Items.IRON_INGOT, 34));
            helper.assertTrue(t.sell(seller, IRON) == SpawnTurnIns.Sale.SOLD, "74 plain iron did not sell a stack");
            helper.assertTrue(s.economy.getBalance(seller.getUUID(), s.coin()) == coin + 25 * Analytics.MARKS_PER_SOVEREIGN,
                    "A stack of iron did not pay 25 Sovereigns into the account");
            helper.assertTrue(SpawnTurnIns.plainCount(seller.getInventory(), Items.IRON_INGOT) == 10,
                    "The sale did not take exactly 64 plain iron");
            int renamedLeft = 0;
            for (int i = 0; i < seller.getInventory().getContainerSize(); i++) {
                ItemStack st = seller.getInventory().getItem(i);
                if (st.is(Items.IRON_INGOT) && st.has(DataComponents.CUSTOM_NAME)) renamedLeft += st.getCount();
            }
            helper.assertTrue(renamedLeft == 64, "The renamed iron was taken");

            seller.getInventory().add(new ItemStack(Items.COAL, 64));
            helper.assertTrue(t.sell(seller, COAL) == SpawnTurnIns.Sale.SOLD, "A stack of coal did not sell");
            helper.assertTrue(t.buyer.left(seller.getUUID().toString(), "coal", s.settings.today()) == 0,
                    "Two turn-ins in all did not use up the day");
            seller.getInventory().add(new ItemStack(Items.COAL, 64));
            helper.assertTrue(t.sell(seller, COAL) == SpawnTurnIns.Sale.NO_TURN_INS, "A third turn-in today was taken");
            helper.assertTrue(SpawnTurnIns.plainCount(seller.getInventory(), Items.COAL) == 64,
                    "A refused turn-in still took the coal");

            t.buyer.configure(new SpawnBuyer.Settings(2, true, List.of(IRON, COAL)));
            helper.assertTrue(t.buyer.left(seller.getUUID().toString(), "iron", s.settings.today()) == 1,
                    "perItem did not count iron on its own");

            ShopEntry cheap = ShopEntry.of("gt_cheap_iron", "minecraft:iron_ingot", 64, s.coin(), 64L, "Test");
            t.shop.put(cheap);
            try {
                helper.assertTrue(t.resold(IRON) != null && !t.offered().contains(IRON),
                        "Iron the shop sells for 1 Sovereign a stack is still bought for 25");
            } finally {
                t.shop.remove("gt_cheap_iron");
            }
            helper.assertTrue(t.resold(IRON) == null, "Iron is refused with no cheap listing");
        } finally {
            t.buyer.configure(before);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aBoundBlockOpensTheTurnInsUntilItIsBroken(GameTestHelper helper) {
        Services s = Services.current;
        SpawnTurnIns t = s.turnIns;
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.BARREL.defaultBlockState());
        try {
            helper.assertTrue(!t.stands(helper.getLevel(), at), "An unbound barrel is a buyer");
            helper.assertTrue(t.add(helper.getLevel(), at, "minecraft:barrel") && t.stands(helper.getLevel(), at),
                    "A bound barrel is not a buyer");
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            PlayerBlockBreakEvents.AFTER.invoker().afterBlockBreak(helper.getLevel(), player, at,
                    Blocks.BARREL.defaultBlockState(), null);
            helper.assertTrue(!t.stands(helper.getLevel(), at) && !t.all().containsKey(MintSites.key(helper.getLevel(), at)),
                    "Breaking the barrel did not unbind it");
        } finally {
            t.remove(helper.getLevel(), at);
        }
        helper.succeed();
    }
}
