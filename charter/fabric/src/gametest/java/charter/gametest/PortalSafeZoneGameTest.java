package charter.gametest;

import charter.mc.CharterServer;
import charter.mc.land.PortalSafeZone;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Nether portal safe zone (owner, 2026-11-10): 8 blocks around a portal in the Nether. Players cannot hurt each
 * other when either is inside, lava and the like cannot be set down, the frame cannot be broken but can be relit, mobs
 * still count, and radius 0 turns it off.
 */
public final class PortalSafeZoneGameTest {

    private static ServerPlayer inNether(GameTestHelper helper, ServerLevel nether, BlockPos at) {
        ServerPlayer mock = helper.makeMockServerPlayerInLevel();
        ServerPlayer real = helper.getLevel().getServer().getPlayerList().respawn(mock, false, Entity.RemovalReason.KILLED);
        real.setGameMode(GameType.SURVIVAL);
        real.teleportTo(nether, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
        return real;
    }

    @GameTest(maxTicks = 100)
    public void theNetherSideOfAPortalIsSafe(GameTestHelper helper) {
        var knobs = CharterServer.runtime().knobs;
        int was = knobs.netherPortalSafeRadius;
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        BlockPos portal = new BlockPos(70_000 + (int) (System.nanoTime() & 0xFF) * 16, 80, 70_000);
        nether.getChunk(portal);
        nether.getChunk(portal.offset(16, 0, 0));
        try {
            knobs.netherPortalSafeRadius = 8;
            for (int dx = -2; dx <= 12; dx++) {
                for (int dy = -1; dy <= 3; dy++) nether.setBlock(portal.offset(dx, dy, 0), Blocks.AIR.defaultBlockState(), 2);
                nether.setBlock(portal.offset(dx, -1, 0), Blocks.NETHERRACK.defaultBlockState(), 2);
            }
            nether.setBlock(portal.offset(-1, 0, 0), Blocks.OBSIDIAN.defaultBlockState(), 2);
            nether.setBlock(portal, Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.Z), 2 | 16);
            helper.assertTrue(PortalSafeZone.inZone(nether, portal.offset(5, 0, 0)), "5 blocks from the portal is not in the zone");
            helper.assertTrue(!PortalSafeZone.inZone(nether, portal.offset(10, 0, 0)), "10 blocks from the portal is in the zone");
            helper.assertTrue(!PortalSafeZone.inZone(helper.getLevel(), helper.absolutePos(BlockPos.ZERO)), "The overworld has a zone");

            ServerPlayer inside = inNether(helper, nether, portal.offset(2, 0, 0));
            ServerPlayer outside = inNether(helper, nether, portal.offset(11, 0, 0));
            ServerPlayer farther = inNether(helper, nether, portal.offset(12, 0, 0));
            var hit = nether.damageSources().playerAttack(outside);
            helper.assertTrue(PortalSafeZone.refusesHit(inside, outside), "A hit into the zone landed");
            helper.assertTrue(PortalSafeZone.refusesHit(outside, inside), "A hit out of the zone landed");
            helper.assertTrue(!PortalSafeZone.refusesHit(farther, outside), "A hit far from the portal was refused");
            var allow = net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.invoker();
            helper.assertTrue(!allow.allowDamage(inside, hit, 2.0F), "The damage event let a player hurt a player at the portal");
            var piglin = EntityTypes.ZOMBIFIED_PIGLIN.create(nether, EntitySpawnReason.COMMAND);
            piglin.snapTo(inside.getX(), inside.getY(), inside.getZ(), 0, 0);
            helper.assertTrue(allow.allowDamage(inside, nether.damageSources().mobAttack(piglin), 2.0F), "A mob could not hurt a player at the portal");
            piglin.discard();

            // Lava refused, flint and steel on the frame allowed, the frame not breakable.
            inside.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
            BlockPos floor = portal.offset(2, -1, 0);
            BlockHitResult onFloor = new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false);
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(inside, nether, InteractionHand.MAIN_HAND, onFloor) == InteractionResult.FAIL,
                    "Lava was set down at the portal");
            inside.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FLINT_AND_STEEL));
            BlockPos frame = portal.offset(-1, 0, 0);
            BlockHitResult onFrame = new BlockHitResult(Vec3.atCenterOf(frame), Direction.UP, frame, false);
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(inside, nether, InteractionHand.MAIN_HAND, onFrame) != InteractionResult.FAIL,
                    "Flint and steel on the frame was refused, so a portal could not be relit");
            helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(inside, nether, InteractionHand.MAIN_HAND, onFloor) == InteractionResult.FAIL,
                    "Fire was set on the floor at the portal");
            helper.assertTrue(!PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(nether, inside, frame, nether.getBlockState(frame), null),
                    "A player could break the portal frame");
            inside.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            knobs.netherPortalSafeRadius = 0;
            helper.assertTrue(!PortalSafeZone.inZone(nether, portal.offset(2, 0, 0)), "Radius 0 did not turn the zone off");
            helper.assertTrue(!PortalSafeZone.refusesHit(inside, outside), "Radius 0 still refused a hit");
            helper.succeed();
        } finally {
            knobs.netherPortalSafeRadius = was;
            nether.setBlock(portal, Blocks.AIR.defaultBlockState(), 2 | 16);
            nether.setBlock(portal.offset(-1, 0, 0), Blocks.AIR.defaultBlockState(), 2);
        }
    }
}
