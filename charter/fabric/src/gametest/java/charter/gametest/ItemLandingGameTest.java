package charter.gametest;

import charter.mc.land.ItemLanding;
import charter.mc.land.SpawnRules;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Review L1, 2026-11-21: Foundry's Singing Shell is not a block item and is set down on the block beside the one
 * clicked, so a click on a wild block's side put it one block inside a claim or the spawn. A block an item's use sets
 * beside the click now needs the right to build there.
 *
 * <p>Foundry is not on this classpath, so the shell is stood in for by a use that does what its placing code does (a
 * {@link BlockPlaceContext} from the click, then {@code setBlock} on its position, and FAIL when that is refused). The
 * false refusal checks go through the real click path with vanilla items.
 */
public final class ItemLandingGameTest {

    /** Foundry's placeShell, minus the shell: the block lands where a placed block would, and FAIL keeps the item. */
    private static InteractionResult setDown(LandKit kit, ServerPlayer player, BlockPos clicked, Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NAUTILUS_SHELL));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(clicked).relative(face, 0.5), face, clicked, false);
        UseOnContext ctx = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
        return ItemLanding.around(ctx, () -> {
            BlockPlaceContext place = new BlockPlaceContext(ctx);
            if (!place.canPlace()) return InteractionResult.FAIL;
            return kit.level.setBlock(place.getClickedPos(), Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL)
                    ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        });
    }

    private static InteractionResult click(LandKit kit, ServerPlayer player, ItemStack stack, BlockPos clicked, Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(clicked).relative(face, 0.5), face, clicked, false);
        return player.gameMode.useItemOn(player, kit.level, stack, InteractionHand.MAIN_HAND, hit);
    }

    /** A wild stone one block west of the border, whose east face looks into the land. */
    private static BlockPos edge(LandKit kit, int dz) {
        BlockPos stone = kit.pos(-1, dz);
        kit.level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        return stone;
    }

    @GameTest(maxTicks = 100)
    public void aShellCannotBeSetDownInsideAClaimFromTheWild(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("LandLord");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            BlockPos stone = edge(kit, 0);
            BlockPos inside = stone.east();
            helper.assertTrue(setDown(kit, stranger, stone, Direction.EAST) == InteractionResult.FAIL && kit.level.getBlockState(inside).isAir(),
                    "A shell was set down inside the claim from the wild");
            BlockPos wild = stone.north();
            helper.assertTrue(setDown(kit, stranger, stone, Direction.NORTH) == InteractionResult.SUCCESS && kit.level.getBlockState(wild).is(Blocks.GLASS),
                    "A shell could not be set down in the wild");
            helper.assertTrue(setDown(kit, lord, stone, Direction.EAST) == InteractionResult.SUCCESS && kit.level.getBlockState(inside).is(Blocks.GLASS),
                    "The Lord could not set a shell down on their own land from the wild");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aShellCannotBeSetDownInsideTheSpawnFromTheWild(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("SpawnLord");
            kit.keep(lord);
            var org = kit.rt.state.org(kit.orgOf(lord)).orElseThrow();
            boolean rulesWere = kit.rt.knobs.spawnRulesEnabled;
            boolean bypassWas = kit.rt.knobs.adminKingdomBypass;
            org.adminKingdom = true;
            kit.rt.knobs.spawnRulesEnabled = true;
            kit.rt.knobs.adminKingdomBypass = false;
            SpawnRules.refresh();
            try {
                ServerPlayer visitor = kit.outsider();
                BlockPos stone = edge(kit, 2);
                BlockPos inside = stone.east();
                helper.assertTrue(setDown(kit, visitor, stone, Direction.EAST) == InteractionResult.FAIL && kit.level.getBlockState(inside).isAir(),
                        "A shell was set down inside the spawn from the wild");
                BlockPos wild = stone.north();
                helper.assertTrue(setDown(kit, visitor, stone, Direction.NORTH) == InteractionResult.SUCCESS && kit.level.getBlockState(wild).is(Blocks.GLASS),
                        "A shell could not be set down in the wild beside the spawn");
                helper.succeed();
            } finally {
                org.adminKingdom = false;
                kit.rt.knobs.spawnRulesEnabled = rulesWere;
                kit.rt.knobs.adminKingdomBypass = bypassWas;
                SpawnRules.refresh();
            }
        }
    }

    @GameTest(maxTicks = 100)
    public void aPlayerStillUsesTheirOwnThingsAtTheBorderWithAnItemInHand(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("EdgeLord");
            kit.keep(lord);
            ServerPlayer neighbour = kit.outsider();

            // Their own chest in the wild, its east face looking into the claim, opened with a sword in hand.
            BlockPos chest = kit.pos(-1, 0);
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            click(kit, neighbour, new ItemStack(Items.IRON_SWORD), chest, Direction.EAST);
            helper.assertTrue(neighbour.containerMenu != neighbour.inventoryMenu, "A chest at the border would not open with a sword in hand");
            neighbour.closeContainer();

            // Their own door the same way, with food in hand.
            BlockPos door = kit.pos(-1, 3);
            kit.level.setBlock(door, Blocks.OAK_DOOR.defaultBlockState(), Block.UPDATE_CLIENTS);
            kit.level.setBlock(door.above(), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
            click(kit, neighbour, new ItemStack(Items.BREAD, 3), door, Direction.EAST);
            helper.assertTrue(kit.level.getBlockState(door).getValue(DoorBlock.OPEN), "A door at the border would not open with bread in hand");

            // A hoe on the side of their own dirt facing the claim still tills it: the tool works on the clicked block.
            BlockPos dirt = kit.pos(-1, -3);
            kit.level.setBlockAndUpdate(dirt, Blocks.DIRT.defaultBlockState());
            click(kit, neighbour, new ItemStack(Items.IRON_HOE), dirt, Direction.EAST);
            helper.assertTrue(kit.level.getBlockState(dirt).is(Blocks.FARMLAND), "A hoe on the side of dirt at the border did not till it");

            // The Lord on their own side does the same facing out into the wild.
            BlockPos own = kit.pos(0, -5);
            kit.level.setBlockAndUpdate(own, Blocks.DIRT.defaultBlockState());
            click(kit, lord, new ItemStack(Items.IRON_HOE), own, Direction.WEST);
            helper.assertTrue(kit.level.getBlockState(own).is(Blocks.FARMLAND), "The Lord's hoe at the border did not till");
            helper.succeed();
        }
    }
}
