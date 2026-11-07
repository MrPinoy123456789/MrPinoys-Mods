package pocketdungeons;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Where a {@link HollowShape} stands in the world: {@code corner} is the world position of shape cell (0, 0, 0). A
 * record that holds one answers the questions a cell's shell rules get wrong for a cave.
 *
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

    /**
     * Whether breaking here is even a question. Rock, lamps and fixtures refuse everyone; Seals, veins and whatever a
     * player placed in the open follow the tool rule.
     */
    boolean mayTry(BlockPos pos) {
        byte kind = kindAt(pos);
        return kind == HollowShape.SEAL || kind == HollowShape.AIR || HollowShape.isVein(kind);
    }

    /** The spawners that decide the clear. */
    Set<BlockPos> heartSpawners() {
        return positions(shape.heartSpawners);
    }

    /** Every spawner in the cave. */
    Set<BlockPos> allSpawners() {
        Set<BlockPos> out = positions(shape.heartSpawners);
        out.addAll(positions(shape.sideSpawners));
        out.addAll(positions(shape.ledgeSpawners));
        return out;
    }

    private Set<BlockPos> positions(List<int[]> spots) {
        Set<BlockPos> out = new LinkedHashSet<>();
        for (int[] spot : spots) {
            out.add(world(spot[0], spot[1], spot[2]));
        }
        return out;
    }

    /** Where a player lands: one arrival of the three, by {@code roll}, so a camper cannot know which. */
    BlockPos arrival(int roll) {
        HollowShape.Chamber chamber = shape.chambers.get(Math.floorMod(roll, HollowGenerator.ARRIVALS));
        return world(chamber.x(), chamber.y(), chamber.z());
    }

    /**
     * The Heart as a cell corner, which is how the reward code reads a terminal: 8 back from the middle and one below
     * the floor. So the barrel, the chest and the clear Exit stand on the Heart's flat pad.
     */
    BlockPos terminal() {
        HollowShape.Chamber heart = shape.chamber("heart");
        return world(heart.x() - RoomGeometry.CELL / 2, heart.y() - 1, heart.z() - RoomGeometry.CELL / 2);
    }
}
