package charter.gametest;

import charter.mc.land.KeepGate;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Keep protection dropped (owner, 2026-11-27: "a switch where I can drop keep protection", "just no chest access"). With
 * {@code dropKeepProtection} on, a stranger and another kingdom's Lord may walk into a closed keep, build, break and use
 * levers on a kingdom's land, and still never open, break or set a hopper under anything that holds items, nor touch the
 * Nexus. Off: protection as before. {@code /charter admin protection on|off} flips it.
 */
public final class DropKeepProtectionGameTest {

    private static InteractionResult use(LandKit kit, ServerPlayer player, BlockPos pos, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return UseBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, hit);
    }

    private static InteractionResult hit(LandKit kit, ServerPlayer player, BlockPos pos) {
        return AttackBlockCallback.EVENT.invoker().interact(player, kit.level, InteractionHand.MAIN_HAND, pos, Direction.UP);
    }

    @GameTest(maxTicks = 200)
    public void outsidersBuildAndBreakButNeverOpenChests(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        try {
            ServerPlayer lord = kit.faction("Open");
            kit.keep(lord);
            // All in the keep's ring chunk, east of the border.
            BlockPos lever = kit.pos(4, -4);
            kit.level.setBlockAndUpdate(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
            BlockPos chest = kit.pos(6, -4);
            kit.level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            BlockPos barrel = kit.pos(6, -6);
            kit.level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
            BlockPos furnace = kit.pos(6, -2);
            kit.level.setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState());
            kit.level.setChunkForced(chest.getX() >> 4, chest.getZ() >> 4, true);

            kit.rt.knobs.dropKeepProtection = true;
            ServerPlayer stranger = kit.outsider();
            ServerPlayer foe = kit.faction("Foe");
            List<String> wrong = new ArrayList<>();
            int row = 0;
            for (ServerPlayer p : List.of(stranger, foe)) {
                String who = p == stranger ? "a stranger" : "another kingdom's Lord";
                if (use(kit, p, lever, ItemStack.EMPTY) != InteractionResult.PASS) wrong.add(who + " could not pull a lever");
                if (use(kit, p, chest, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add(who + " opened a chest");
                if (use(kit, p, barrel, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add(who + " opened a barrel");
                if (use(kit, p, furnace, ItemStack.EMPTY) != InteractionResult.FAIL) wrong.add(who + " opened a furnace");
                p.gameMode.destroyBlock(chest);
                if (!kit.level.getBlockState(chest).is(Blocks.CHEST)) wrong.add(who + " broke a chest");
                BlockPos hopper = kit.pos(8 + row * 2, -4);
                kit.placeOn(p, new ItemStack(Items.HOPPER), hopper);
                if (kit.level.getBlockState(hopper).is(Blocks.HOPPER)) wrong.add(who + " placed a hopper");
                BlockPos stone = kit.pos(4 + row * 2, 4);
                kit.placeOn(p, new ItemStack(Items.COBBLESTONE), stone);
                if (!kit.level.getBlockState(stone).is(Blocks.COBBLESTONE)) wrong.add(who + " could not place cobblestone");
                if (hit(kit, p, stone) != InteractionResult.PASS) wrong.add(who + " could not break cobblestone");
                p.gameMode.destroyBlock(stone);
                if (!kit.level.getBlockState(stone).isAir()) wrong.add(who + " did not break the cobblestone");
                var nexus = kit.level.getBlockState(kit.nexusPos());
                p.gameMode.destroyBlock(kit.nexusPos());
                if (!kit.level.getBlockState(kit.nexusPos()).equals(nexus)) wrong.add(who + " broke the Nexus");
                row++;
            }
            helper.assertTrue(Protection.coreFixture(kit.level, kit.nexusPos()), "The Nexus is not a core fixture");
            helper.assertTrue(wrong.isEmpty(), "Dropped protection was wrong: " + wrong);

            // Off again: the stranger is a stranger.
            kit.rt.knobs.dropKeepProtection = false;
            helper.assertTrue(use(kit, stranger, lever, ItemStack.EMPTY) == InteractionResult.FAIL, "With protection on a stranger pulled a lever");
            BlockPos wall = kit.pos(10, 4);
            kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
            helper.assertTrue(hit(kit, stranger, wall) == InteractionResult.FAIL, "With protection on a stranger broke cobblestone");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void aClosedKeepLetsOutsidersInWhileDropped(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        boolean closed = kit.rt.knobs.closedKeeps;
        try {
            kit.rt.knobs.closedKeeps = true;
            ServerPlayer lord = kit.faction("Gate");
            kit.keep(lord);
            String dimension = Protection.dimension(kit.level);
            var ref = kit.rt.claims.at(dimension, kit.nexusPos().getX() >> 4, kit.nexusPos().getZ() >> 4);

            kit.rt.knobs.dropKeepProtection = true;
            helper.assertTrue(!KeepGate.covers(kit.rt, ref), "A closed keep is still shut with protection dropped");
            ServerPlayer visitor = kit.outsider();
            visitor.teleportTo(kit.nexusPos().getX() + 2, kit.y, kit.nexusPos().getZ() + 2);
            KeepGate.check(visitor, kit.rt);
            helper.assertTrue(kit.rt.claims.at(dimension, visitor.chunkPosition().x(), visitor.chunkPosition().z()) != null,
                    "An outsider was put out of a keep with protection dropped: " + visitor.position());

            kit.rt.knobs.dropKeepProtection = false;
            helper.assertTrue(KeepGate.covers(kit.rt, ref), "A closed keep opened with protection on");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.rt.knobs.closedKeeps = closed;
            kit.close();
        }
    }

    @GameTest(maxTicks = 100)
    public void theAdminCommandFlipsIt(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        boolean was = kit.rt.knobs.dropKeepProtection;
        try {
            var console = kit.server.createCommandSourceStack();
            var commands = kit.server.getCommands();
            kit.rt.knobs.dropKeepProtection = false;
            commands.performPrefixedCommand(console, "charter admin protection off");
            helper.assertTrue(kit.rt.knobs.dropKeepProtection, "protection off did not drop keep protection");
            commands.performPrefixedCommand(console, "charter admin protection");
            helper.assertTrue(kit.rt.knobs.dropKeepProtection, "asking the state changed it");
            commands.performPrefixedCommand(console, "charter admin protection on");
            helper.assertTrue(!kit.rt.knobs.dropKeepProtection, "protection on did not bring keep protection back");
            helper.succeed();
        } finally {
            kit.rt.knobs.dropKeepProtection = was;
            kit.close();
        }
    }
}
