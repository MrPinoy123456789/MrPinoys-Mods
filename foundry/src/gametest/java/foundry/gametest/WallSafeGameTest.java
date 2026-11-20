package foundry.gametest;

import foundry.mc.WallSafe;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Wall Safe (owner, 2026-11-20: "make it look like the concealed block for everyone then"): a Wall Safe Shell sneak
 * clicked on a single chest set against stone turns it into a safe every client is told is stone, with the chest's items
 * inside. It opens, gives a comparator signal and breaks at stone's speed; sneaking with empty hands turns it back into
 * a chest and gives the shell back; broken, it drops a chest, the shell and its items. Against air it is refused.
 */
public final class WallSafeGameTest {
    private static BlockHitResult click(BlockPos at) {
        return new BlockHitResult(Vec3.atCenterOf(at).add(0, 0, -0.5), Direction.NORTH, at, false);
    }

    private static ServerPlayer setUp(GameTestHelper helper, double x) {
        var p = RaceCraftsGameTest.player(helper, x, 3.5);
        p.setYRot(0f);
        p.setYHeadRot(0f);
        return p;
    }

    @GameTest(maxTicks = 20)
    public void aChestBecomesAWallThatStillOpens(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = setUp(helper, 3.5);
        helper.setBlock(new BlockPos(3, 2, 6), Blocks.STONE);
        helper.setBlock(new BlockPos(3, 2, 5), Blocks.CHEST);
        BlockPos chest = helper.absolutePos(new BlockPos(3, 2, 5));
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(4, new ItemStack(Items.DIAMOND, 5));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(WallSafe.SAFE_ITEM)));
        p.setShiftKeyDown(true);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, click(chest));
        var state = level.getBlockState(chest);
        helper.assertTrue(state.is(WallSafe.SAFE_BLOCK) && state.getValue(WallSafe.WallSafeBlock.LOOK) == WallSafe.Look.STONE,
                "the chest did not become a stone safe: " + state);
        helper.assertTrue(WallSafe.SAFE_BLOCK.getPolymerBlockState(state, null).is(Blocks.STONE), "clients are not shown stone");
        helper.assertTrue(p.getMainHandItem().isEmpty(), "the shell was not used up");
        var safe = (WallSafe.WallSafeEntity) level.getBlockEntity(chest);
        helper.assertTrue(safe.getItem(4).is(Items.DIAMOND) && safe.getItem(4).getCount() == 5, "the chest's items did not move in");
        helper.assertTrue(state.getAnalogOutputSignal(level, chest, Direction.NORTH) > 0, "no comparator signal");
        float stone = Blocks.STONE.defaultBlockState().getDestroyProgress(p, level, chest);
        helper.assertTrue(Math.abs(state.getDestroyProgress(p, level, chest) - stone) < 1e-6, "it does not break at stone's speed");
        // an open: the safe's chest screen
        p.setShiftKeyDown(false);
        p.gameMode.useItemOn(p, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, click(chest));
        helper.assertTrue(p.containerMenu instanceof net.minecraft.world.inventory.ChestMenu, "it did not open: " + p.containerMenu);
        p.closeContainer();
        // turned back
        p.setShiftKeyDown(true);
        p.gameMode.useItemOn(p, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, click(chest));
        helper.assertTrue(level.getBlockState(chest).is(Blocks.CHEST), "it did not turn back into a chest");
        helper.assertTrue(((ChestBlockEntity) level.getBlockEntity(chest)).getItem(4).is(Items.DIAMOND), "the items did not come back");
        helper.assertTrue(p.getInventory().countItem(RaceCraftsGameTest.item(WallSafe.SAFE_ITEM)) == 1, "the shell did not come back");
        helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse(WallSafe.SAFE_ITEM)), "race:azurius", "not a Merfolk recipe");
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void aBrokenSafeDropsItsChestShellAndItems(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = setUp(helper, 6.5);
        helper.setBlock(new BlockPos(6, 2, 6), Blocks.OAK_PLANKS);
        helper.setBlock(new BlockPos(6, 2, 5), Blocks.CHEST);
        BlockPos chest = helper.absolutePos(new BlockPos(6, 2, 5));
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.GOLD_INGOT, 3));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(WallSafe.SAFE_ITEM)));
        p.setShiftKeyDown(true);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, click(chest));
        helper.assertTrue(level.getBlockState(chest).getValue(WallSafe.WallSafeBlock.LOOK) == WallSafe.Look.OAK_PLANKS, "not an oak plank safe");
        level.destroyBlock(chest, true);
        int gold = 0, chests = 0, shells = 0;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(chest).inflate(2))) {
            if (e.getItem().is(Items.GOLD_INGOT)) gold += e.getItem().getCount();
            if (e.getItem().is(Items.CHEST)) chests += e.getItem().getCount();
            if (e.getItem().is(RaceCraftsGameTest.item(WallSafe.SAFE_ITEM))) shells += e.getItem().getCount();
        }
        helper.assertTrue(gold == 3 && chests == 1 && shells == 1, "broken: gold " + gold + ", chests " + chests + ", shells " + shells);
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void aChestAgainstAirIsRefused(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = setUp(helper, 9.5);
        helper.setBlock(new BlockPos(9, 2, 5), Blocks.CHEST);
        BlockPos chest = helper.absolutePos(new BlockPos(9, 2, 5));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(WallSafe.SAFE_ITEM)));
        p.setShiftKeyDown(true);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, click(chest));
        helper.assertTrue(level.getBlockState(chest).is(Blocks.CHEST), "a chest against air was hidden");
        helper.assertFalse(p.getMainHandItem().isEmpty(), "a refused shell was used up");
        helper.succeed();
    }
}
