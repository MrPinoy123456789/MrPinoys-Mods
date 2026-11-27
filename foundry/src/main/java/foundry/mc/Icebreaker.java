package foundry.mc;

import java.lang.reflect.Method;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Skarn's Icebreaker (owner, 2026-11-27): a boat a Skarn steers turns the ice ahead of it into water, so frozen seas
 * never stop it. Only plain and frosted ice that floats on water, at the boat's level or just under it, three wide and a
 * few blocks ahead along the bow; packed and blue ice (icebergs, ice roads) and ice on land stay. Never on land a kingdom
 * holds: Charter's public land map ({@code charter.api.CharterAreas}) is read by reflection, so Foundry runs without
 * Charter, and then nothing counts as held. Server thread only.
 */
public final class Icebreaker {
    private static Method held;
    private static boolean looked;
    /** For tests: stands in for Charter's land map, (level, block) to held. */
    private static BiPredicate<ServerLevel, BlockPos> heldForTest;

    private Icebreaker() {}

    /** Runs one pass for this player: true when they steer a boat and it broke some ice. */
    static boolean tick(ServerPlayer player, int ahead) {
        if (!(player.getVehicle() instanceof AbstractBoat boat) || boat.getControllingPassenger() != player) return false;
        return breakAhead(player.level(), boat, ahead) > 0;
    }

    /** Turns the ice ahead of this boat into water; returns how many blocks. Public for a test. */
    public static int breakAhead(ServerLevel level, AbstractBoat boat, int ahead) {
        float yaw = boat.getYRot() * ((float) Math.PI / 180f);
        Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 side = new Vec3(forward.z, 0, -forward.x);
        int y = BlockPos.containing(boat.position()).getY();
        int done = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int d = 0; d <= ahead; d++) {
            for (int s = -1; s <= 1; s++) {
                Vec3 spot = boat.position().add(forward.scale(d + 0.5)).add(side.scale(s));
                for (int dy = 0; dy >= -1; dy--) {
                    at.set(Math.floor(spot.x), y + dy, Math.floor(spot.z));
                    if (melt(level, at)) done++;
                }
            }
        }
        return done;
    }

    private static boolean melt(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.ICE) && !state.is(Blocks.FROSTED_ICE)) return false;
        if (!level.getFluidState(pos.below()).is(FluidTags.WATER)) return false;
        if (held(level, pos)) return false;
        BlockPos here = pos.immutable();
        level.levelEvent(2001, here, Block.getId(state));  // the break sound and bits, as a block broken by hand
        level.setBlock(here, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        return true;
    }

    /** True when a kingdom holds the land at this block. */
    static boolean held(ServerLevel level, BlockPos pos) {
        if (heldForTest != null) return heldForTest.test(level, pos);
        if (!looked) {
            looked = true;
            try {
                held = Class.forName("charter.api.CharterAreas").getMethod("isHeldAtBlock", String.class, int.class, int.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                held = null;
            }
        }
        if (held == null) return false;
        try {
            return (Boolean) held.invoke(null, level.dimension().identifier().toString(), pos.getX(), pos.getZ());
        } catch (ReflectiveOperationException | RuntimeException e) {
            // unreadable is not open: break nothing rather than ice someone may own
            return true;
        }
    }

    /** For tests: what counts as held land, or null for Charter's map again. */
    public static void heldForTest(BiPredicate<ServerLevel, BlockPos> rule) {
        heldForTest = rule;
    }
}
