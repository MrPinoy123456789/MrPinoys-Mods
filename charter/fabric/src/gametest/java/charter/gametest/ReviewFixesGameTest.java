package charter.gametest;

import charter.mc.land.Protection;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Regressions for the adversarial review of 2026-11-08, one test per finding. */
public final class ReviewFixesGameTest {

    private static InteractionResult useItem(LandKit kit, ServerPlayer player, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        return UseItemCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND);
    }

    private static BlockHitResult clip(LandKit kit, ServerPlayer player, ClipContext.Fluid fluid) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(player.blockInteractionRange()));
        return kit.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, fluid, player));
    }

    /** H8: a full bucket aims through fluids, so Charter must judge the block past a pool, not the pool. */
    @GameTest(maxTicks = 100)
    public void lavaCannotBePouredThroughAPoolIntoAClaim(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Pool");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos pool = kit.pos(-1, 0);
            kit.level.setBlockAndUpdate(pool, Blocks.WATER.defaultBlockState());
            try {
                // In the wild two blocks west of the border, looking east and down through the pool at the keep's floor.
                stranger.snapTo(kit.border - 1.5, kit.y, kit.zc + 0.5, -90, 28.4F);
                BlockHitResult water = clip(kit, stranger, ClipContext.Fluid.ANY);
                helper.assertTrue(water.getType() == HitResult.Type.BLOCK && water.getBlockPos().equals(pool),
                        "The stranger's aim does not meet the pool first: " + water.getBlockPos());
                BlockHitResult through = clip(kit, stranger, ClipContext.Fluid.NONE);
                helper.assertTrue(through.getType() == HitResult.Type.BLOCK && Protection.claimed(kit.level, through.getBlockPos()),
                        "The stranger's aim through the pool does not reach the keep: " + through.getBlockPos());

                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.LAVA_BUCKET)) == InteractionResult.FAIL,
                        "A stranger poured lava through a pool into the keep");
                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.WATER_BUCKET)) == InteractionResult.FAIL,
                        "A stranger poured water through a pool into the keep");

                // Still free in the wild: the same stranger looking west at open ground.
                stranger.snapTo(kit.border - 1.5, kit.y, kit.zc + 0.5, 90, 45F);
                helper.assertTrue(useItem(kit, stranger, new ItemStack(Items.WATER_BUCKET)) == InteractionResult.PASS,
                        "A stranger could not pour water in the wild");
            } finally {
                kit.level.setBlockAndUpdate(pool, Blocks.AIR.defaultBlockState());
            }
            helper.succeed();
        }
    }

    private static BlockState chest(ChestType type) {
        return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH).setValue(ChestBlock.TYPE, type);
    }

    /** H9: a chest set down in the wild must not join a kingdom's chest on the border, and a straddling one is judged at both halves. */
    @GameTest(maxTicks = 100)
    public void aChestInTheWildDoesNotOpenAKingdomsChest(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Chest");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos theirs = kit.pos(0, 2);
            BlockPos mine = kit.pos(-1, 2);
            helper.assertTrue(Protection.claimed(kit.level, theirs) && !Protection.claimed(kit.level, mine),
                    "The test's chests do not sit either side of the border");
            kit.level.setBlockAndUpdate(theirs, chest(ChestType.SINGLE));
            // Facing north, so the new chest faces south like the kingdom's and would pair with it.
            stranger.snapTo(kit.border - 3.5, kit.y, theirs.getZ() + 0.5, 180, 0);
            kit.placeOn(stranger, new ItemStack(Items.CHEST), mine);
            helper.assertTrue(kit.level.getBlockState(mine).is(Blocks.CHEST), "The stranger could not set a chest down in the wild");
            helper.assertTrue(kit.level.getBlockState(mine).getValue(ChestBlock.TYPE) == ChestType.SINGLE,
                    "A chest in the wild joined the kingdom's chest");
            helper.assertTrue(kit.level.getBlockState(theirs).getValue(ChestBlock.TYPE) == ChestType.SINGLE,
                    "The kingdom's chest joined a chest in the wild");

            // Two chests in the wild still make a double chest.
            BlockPos a = kit.pos(-8, 2);
            BlockPos b = kit.pos(-9, 2);
            kit.level.setBlockAndUpdate(a, chest(ChestType.SINGLE));
            kit.placeOn(stranger, new ItemStack(Items.CHEST), b);
            helper.assertTrue(kit.level.getBlockState(b).is(Blocks.CHEST) && kit.level.getBlockState(b).getValue(ChestBlock.TYPE) != ChestType.SINGLE,
                    "Two chests in the wild no longer join");

            // A double chest that already straddles the border: the wild half no longer opens the kingdom's half.
            kit.level.setBlock(theirs, chest(ChestType.LEFT), 2);
            kit.level.setBlock(mine, chest(ChestType.RIGHT), 2);
            helper.assertTrue(ChestBlock.getConnectedBlockPos(mine, kit.level.getBlockState(mine)).equals(theirs),
                    "The test's straddling chest is not one double chest");
            stranger.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(mine), Direction.UP, mine, false);
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND, hit) == InteractionResult.FAIL,
                    "A stranger opened a double chest whose other half is the kingdom's");
            BlockHitResult wildHit = new BlockHitResult(Vec3.atCenterOf(b), Direction.UP, b, false);
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(stranger, kit.level, InteractionHand.MAIN_HAND, wildHit) == InteractionResult.PASS,
                    "A stranger could not open a double chest in the wild");
            for (BlockPos p : java.util.List.of(theirs, mine, a, b)) kit.level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            helper.succeed();
        }
    }
}
