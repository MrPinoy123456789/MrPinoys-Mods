package foundry.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Underwater nether portals (PortalShapeWater, PortalLightUnderwater): an obsidian frame standing in water lights with
 * flint and steel or a fire charge, the water inside turns to portal blocks, the water around it never breaks them, and
 * a broken frame in water still refuses.
 *
 * Every case is built inside a sealed glass tank (x 0 to 5, y 0 to 6, z 1 to 5) full of water, with the frame in the
 * middle row (z 3): obsidian from x 1 to 4 and y 1 to 5, so the inside is x 2 to 3 and y 2 to 4.
 */
public class UnderwaterPortalGameTest {

    private static final int FRAME_Z = 3;

    /** Builds the tank, fills it with water sources and stands the frame in it, its inside full of water too. */
    private static void tank(GameTestHelper helper, boolean wholeFrame) {
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int x = 0; x <= 5; x++) {
            for (int y = 0; y <= 6; y++) {
                for (int z = 1; z <= 5; z++) {
                    boolean wall = x == 0 || x == 5 || y == 0 || y == 6 || z == 1 || z == 5;
                    helper.setBlock(new BlockPos(x, y, z), wall ? Blocks.GLASS.defaultBlockState() : water);
                }
            }
        }
        for (int x = 1; x <= 4; x++) {
            for (int y = 1; y <= 5; y++) {
                boolean edge = x == 1 || x == 4 || y == 1 || y == 5;
                if (edge) helper.setBlock(new BlockPos(x, y, FRAME_Z), Blocks.OBSIDIAN);
            }
        }
        if (!wholeFrame) helper.setBlock(new BlockPos(3, 5, FRAME_Z), Blocks.GLASS);
    }

    /** Uses the item on the top face of the bottom obsidian at x 2, which aims at the water inside the frame. */
    @SuppressWarnings("removal")
    private static InteractionResult light(GameTestHelper helper, ItemStack held) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockPos clicked = helper.absolutePos(new BlockPos(2, 1, FRAME_Z));
        var hit = new BlockHitResult(Vec3.atCenterOf(clicked).add(0, 0.5, 0), Direction.UP, clicked, false);
        return held.getItem().useOn(new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, held, hit));
    }

    private static void assertInsideIs(GameTestHelper helper, net.minecraft.world.level.block.Block block, String why) {
        for (int x = 2; x <= 3; x++) {
            for (int y = 2; y <= 4; y++) {
                BlockPos at = new BlockPos(x, y, FRAME_Z);
                helper.assertTrue(helper.getBlockState(at).is(block), why + " (" + x + "," + y + " is " + helper.getBlockState(at) + ")");
            }
        }
    }

    @GameTest(maxTicks = 200)
    public void aFrameFullOfWaterLightsWithFlintAndSteelAndStaysLit(GameTestHelper helper) {
        tank(helper, true);
        ItemStack flint = new ItemStack(Items.FLINT_AND_STEEL);
        helper.assertTrue(light(helper, flint) == InteractionResult.SUCCESS, "flint and steel lights the water filled frame");
        assertInsideIs(helper, Blocks.NETHER_PORTAL, "every block inside the frame is a portal block");
        helper.assertTrue(flint.getDamageValue() == 1, "the flint and steel took its one point of wear");

        // Fresh water against both faces of the portal: sources in front, flowing water behind.
        BlockState flowing = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3);
        for (int x = 2; x <= 3; x++) {
            for (int y = 2; y <= 4; y++) {
                helper.setBlock(new BlockPos(x, y, FRAME_Z - 1), Blocks.WATER.defaultBlockState());
                helper.setBlock(new BlockPos(x, y, FRAME_Z + 1), flowing);
            }
        }
        helper.runAfterDelay(60, () -> {
            assertInsideIs(helper, Blocks.NETHER_PORTAL, "the water around it has not broken or washed out the portal");
            BlockPos portal = helper.absolutePos(new BlockPos(2, 2, FRAME_Z));
            helper.assertTrue(helper.getLevel().getPoiManager().getType(portal).map(type -> type.is(PoiTypes.NETHER_PORTAL)).orElse(false),
                    "the portal is registered as a nether portal, so the trip back from the nether finds it");
            helper.succeed();
        });
    }

    @GameTest
    public void flowingWaterAndAirLightWithAFireCharge(GameTestHelper helper) {
        tank(helper, true);
        // The inside: flowing water low down, a source in the middle, air at the top.
        helper.setBlock(new BlockPos(2, 2, FRAME_Z), Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 2));
        helper.setBlock(new BlockPos(3, 2, FRAME_Z), Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 6));
        helper.setBlock(new BlockPos(2, 4, FRAME_Z), Blocks.AIR);
        helper.setBlock(new BlockPos(3, 4, FRAME_Z), Blocks.AIR);
        ItemStack charge = new ItemStack(Items.FIRE_CHARGE, 2);
        helper.assertTrue(light(helper, charge) == InteractionResult.SUCCESS, "a fire charge lights a frame of flowing water and air");
        assertInsideIs(helper, Blocks.NETHER_PORTAL, "every block inside the frame is a portal block");
        helper.assertTrue(charge.getCount() == 1, "one fire charge was used");
        helper.succeed();
    }

    @GameTest
    public void aBrokenFrameInWaterStillRefuses(GameTestHelper helper) {
        tank(helper, false);
        ItemStack flint = new ItemStack(Items.FLINT_AND_STEEL);
        helper.assertTrue(light(helper, flint) == InteractionResult.FAIL, "flint and steel does nothing at a frame missing a block");
        assertInsideIs(helper, Blocks.WATER, "the water inside is untouched, and no fire was set in it");
        helper.assertTrue(flint.getDamageValue() == 0, "the flint and steel took no wear");
        helper.succeed();
    }
}
