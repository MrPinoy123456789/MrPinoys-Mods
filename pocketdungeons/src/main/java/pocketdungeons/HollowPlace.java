package pocketdungeons;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Where a {@link HollowShape} stands in the world: {@code corner} is the world position of shape cell (0, 0, 0). A
 * record that holds one answers the questions a cell's shell rules get wrong for a cave.
 *
 * <p>SPIKE: nothing outside the gametests sets one.
 */
record HollowPlace(HollowShape shape, BlockPos corner) {

    BlockPos world(int x, int y, int z) {
        return corner.offset(x, y, z);
    }

    byte kindAt(BlockPos pos) {
        return shape.kind(pos.getX() - corner.getX(), pos.getY() - corner.getY(), pos.getZ() - corner.getZ());
    }

    /** Whether a point is in the open cave, for the mob sweep. */
    boolean inCave(Vec3 pos) {
        return kindAt(BlockPos.containing(pos)) == HollowShape.AIR;
    }

    /** Whether a block may be placed here: anywhere open, and nowhere else. */
    boolean mayPlace(BlockPos pos) {
        return kindAt(pos) == HollowShape.AIR;
    }

    /** Whether breaking here is even a question: rock refuses everyone; Seals and placed blocks follow the tool rule. */
    boolean mayTry(BlockPos pos) {
        byte kind = kindAt(pos);
        return kind == HollowShape.SEAL || kind == HollowShape.AIR;
    }
}
