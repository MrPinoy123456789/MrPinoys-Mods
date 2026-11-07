package pocketdungeons;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes a {@link HollowShape} into the world and stands it up as a wild record (decision 2026-11-06).
 *
 * <p>The join to the rest of the mod: the Hollow poses as one cell per chunk column on a single story, with
 * {@code storyFloorOffset} reaching down the full 48 blocks. A column of one cell ignores height, so bounds, force loading
 * and cell lookups work unchanged, and {@link InstanceRecord#hollow} answers where a cell's shell rules are wrong.
 *
 * <p>SPIKE: only the gametests call this. No offering builds a Hollow.
 */
final class HollowStamper {

    /** Chunks a side. */
    static final int CHUNKS = HollowShape.SIZE_X / RoomGeometry.CELL;
    /** How far below the geometry's origin the shape starts. */
    static final int DEPTH = 42;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private HollowStamper() {}

    /** The geometry of a Hollow whose top corner is {@code origin}. */
    static PlanGeometry geometry(BlockPos origin) {
        List<PlanCell> cells = new ArrayList<>();
        for (int x = 0; x < CHUNKS; x++) {
            for (int z = 0; z < CHUNKS; z++) {
                cells.add(new PlanCell(x, z));
            }
        }
        return PlanGeometry.of(origin, cells, DEPTH);
    }

    static HollowPlace place(HollowShape shape, BlockPos origin) {
        return new HollowPlace(shape, origin.below(DEPTH));
    }

    /** Writes every block of the shape. Returns how many. */
    static int stamp(ServerLevel level, HollowPlace place) {
        BlockState rock = Blocks.DEEPSLATE.defaultBlockState();
        BlockState seal = Blocks.OBSIDIAN.defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int writes = 0;
        HollowShape shape = place.shape();
        for (int y = 0; y < HollowShape.SIZE_Y; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    byte kind = shape.kind(x, y, z);
                    if (kind <= HollowShape.AIR) {
                        continue;
                    }
                    pos.set(place.corner().getX() + x, place.corner().getY() + y, place.corner().getZ() + z);
                    level.setBlock(pos, kind == HollowShape.ROCK ? rock : kind == HollowShape.SEAL ? seal : lava, FLAGS);
                    writes++;
                }
            }
        }
        return writes;
    }

    /** Clears only what could hold a block: {@link #stamp}'s cells and the open cave, where players build. */
    static int clear(ServerLevel level, HollowPlace place) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int writes = 0;
        HollowShape shape = place.shape();
        for (int y = 0; y < HollowShape.SIZE_Y; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    if (shape.kind(x, y, z) == HollowShape.VOID) {
                        continue;
                    }
                    pos.set(place.corner().getX() + x, place.corner().getY() + y, place.corner().getZ() + z);
                    if (!level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, air, Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS
                                | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS);
                        writes++;
                    }
                }
            }
        }
        return writes;
    }

    /**
     * Stands a Hollow up through the real wild start: the same {@code startWildFloor} a room dungeon takes, with a plan
     * that has cells and no rooms. Trial spawners stand on the Heart's floor.
     */
    static InstanceRecord start(MinecraftServer server, ServerLevel level, WildState.Lodestone lodestone,
                                WildRun.PlannedFloor planned, HollowShape shape, int slot, BlockPos origin) {
        PlanGeometry geometry = geometry(origin);
        HollowPlace place = place(shape, origin);
        Instances.forceLoad(level, geometry.chunks(), true);
        stamp(level, place);

        HollowShape.Chamber arrival = shape.chambers.get(0);
        HollowShape.Chamber heart = shape.chamber("heart");
        BlockPos entrance = place.world(arrival.x(), arrival.y(), arrival.z());
        BlockPos terminal = place.world(heart.x(), heart.y(), heart.z());
        Set<BlockPos> spawners = new LinkedHashSet<>();
        for (int[] offset : new int[][] {{4, 0}, {-4, 0}, {0, 4}}) {
            BlockPos spot = terminal.offset(offset[0], 0, offset[1]);
            level.setBlock(spot, Blocks.TRIAL_SPAWNER.defaultBlockState(), Block.UPDATE_CLIENTS);
            spawners.add(spot);
        }
        InstanceLayout layout = new InstanceLayout(origin, geometry, entrance, 0.0f, terminal, geometry.bounds(),
                shape.seed, shape.chambers.size(), shape.chambers.size(), planned.offer().level(), true, planned.affixes(),
                planned.offer().level(), terminal, 0, 0, spawners, null, Set.of(), Set.of(), Set.of());

        PlanCell only = new PlanCell(0, 0);
        DungeonPlan plan = new DungeonPlan(shape.seed, Set.copyOf(geometry.cells()), Map.of(), Map.of(), Map.of(), Set.of(),
                only, only, List.of(only), null);
        InstanceRecord record = InstanceRecord.forWild(slot, origin, level.getGameTime(), layout, Set.of(), lodestone.id);
        record.hollow = place;
        InstanceRegistry.bySlot.put(slot, record);
        Instances.startWildFloor(server, level, record, planned.offer(), plan, layout, planned.themeId(),
                planned.affixes());
        for (int[] exit : shape.exits) {
            BlockPos floor = place.world(exit[0], exit[1], exit[2]);
            WildLodestones.placeExit(level, floor.offset(1, 0, 1), lodestone.id, false);
        }
        return record;
    }

    /** The chunks of a place, for a test to release. */
    static List<ChunkPos> chunks(BlockPos origin) {
        return geometry(origin).chunks();
    }
}
