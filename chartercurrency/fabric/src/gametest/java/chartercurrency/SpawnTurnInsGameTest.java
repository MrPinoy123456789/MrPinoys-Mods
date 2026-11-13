package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.SpawnBuyer;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.entity.Display;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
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
                helper.assertTrue(t.resold(IRON) != null,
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
    public void aKitChestSellsAndShowsTextOnItsFront(GameTestHelper helper) {
        Services s = Services.current;
        SpawnTurnIns t = s.turnIns;
        SpawnBuyer.Settings before = t.buyer.settings();
        t.buyer.configure(new SpawnBuyer.Settings(2, false, List.of(IRON, COAL)));
        BlockPos chest = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, Direction.SOUTH));
        String site = MintSites.key(helper.getLevel(), chest);
        try {
            ItemStack kit = SpawnTurnIns.kitChest(IRON);
            helper.assertTrue("iron".equals(SpawnTurnIns.kitKey(kit)) && kit.getHoverName().getString().equals("Iron ingots Buyer"),
                    "The kit chest does not carry its item and name");
            helper.assertTrue(SpawnTurnIns.kitKey(new ItemStack(Items.CHEST)) == null, "A plain chest reads as a kit chest");
            helper.assertTrue(t.shopAt(helper.getLevel(), chest) == null, "An unbound chest is a buyer");
            helper.assertTrue(t.bind(helper.getLevel(), chest, "nothing") != null, "An unknown item was bound");
            String why = t.bind(helper.getLevel(), chest, "iron");
            helper.assertTrue(why == null && site.equals(t.shopAt(helper.getLevel(), chest)), "The chest was not bound: " + why);

            Display.TextDisplay text = t.displayOf(site);
            helper.assertTrue(text != null, "The buyer has no text");
            helper.assertTrue(text.getZ() > chest.getZ() + 1.0 && Math.abs(text.getX() - (chest.getX() + 0.5)) < 0.001
                    && text.getY() < chest.getY() + 0.5, "The text is not low on the chest's south front: " + text.position());
            String shown = SpawnTurnIns.worldText(IRON).getString();
            helper.assertTrue(shown.equals("[ SELL ]\n64 Iron ingots\n25 Sovereigns"), "The text everyone sees reads " + shown);

            ServerPlayer seller = helper.makeMockServerPlayerInLevel();
            seller.getInventory().add(new ItemStack(Items.IRON_INGOT, 64));
            // Mock players are creative and stay so: the click is checked as a refusal, the sale itself directly.
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(chest), Direction.SOUTH, chest, false);
            InteractionResult r = UseBlockCallback.EVENT.invoker().interact(seller, helper.getLevel(),
                    InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(r == InteractionResult.CONSUME, "The chest click was not taken (it would open)");
            helper.assertTrue(seller.isCreative() && SpawnTurnIns.plainCount(seller.getInventory(), Items.IRON_INGOT) == 64,
                    "A creative player sold to a buyer");
            helper.assertTrue(t.sell(seller, IRON) == SpawnTurnIns.Sale.SOLD
                    && SpawnTurnIns.plainCount(seller.getInventory(), Items.IRON_INGOT) == 0, "The stack did not sell");
            t.sendLine(seller, site, IRON);
            helper.assertTrue("1/2".equals(t.sentLine(seller, site)), "The seller's own line does not read 1/2: "
                    + t.sentLine(seller, site));
            ServerPlayer other = helper.makeMockServerPlayerInLevel();
            helper.assertTrue(t.viewerText(IRON, other).getString().endsWith("\n0/2"), "Another player's line does not read 0/2");

            // A survival, non-op player's click goes the whole way through the callback (review 2): Fabric's fake
            // player is neither creative nor an operator, unlike the gametest mock.
            net.fabricmc.fabric.api.entity.FakePlayer fake = net.fabricmc.fabric.api.entity.FakePlayer.get(helper.getLevel());
            fake.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            fake.getInventory().clearContent();
            fake.getInventory().add(new ItemStack(Items.IRON_INGOT, 64));
            helper.assertTrue(!fake.isCreative() && !SpawnTurnIns.staff(fake), "The fake player is creative or staff");
            InteractionResult fr = UseBlockCallback.EVENT.invoker().interact(fake, helper.getLevel(),
                    InteractionHand.MAIN_HAND, hit);
            helper.assertTrue(fr == InteractionResult.CONSUME
                    && SpawnTurnIns.plainCount(fake.getInventory(), Items.IRON_INGOT) == 0,
                    "A survival non-op's click did not sell");
            fake.getInventory().clearContent();

            helper.getLevel().setBlockAndUpdate(chest, Blocks.AIR.defaultBlockState());
            PlayerBlockBreakEvents.AFTER.invoker().afterBlockBreak(helper.getLevel(), seller, chest,
                    Blocks.CHEST.defaultBlockState(), null);
            helper.assertTrue(t.shopOf(site) == null && text.isRemoved(), "Breaking the chest did not remove the buyer and its text");
        } finally {
            t.unbind(helper.getLevel(), site, chest);
            t.buyer.configure(before);
        }
        helper.succeed();
    }
}
