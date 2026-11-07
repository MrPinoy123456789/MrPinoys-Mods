package pocketdungeons;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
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
 */
final class HollowStamper {

    /** Chunks a side. */
    static final int CHUNKS = HollowShape.SIZE_X / RoomGeometry.CELL;
    /** How far below the geometry's origin the shape starts. */
    static final int DEPTH = 42;

    /** The compass at which a Seal becomes obsidian. */
    static final int OBSIDIAN_FROM = 5;
    /** The mobs on the ledges that cover a gate. */
    static final String LEDGE_FAMILY = "bones";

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

    /**
     * Writes every block of the shape, and air into the open cave, so a leftover from a crash cannot block a new cave.
     * The Seal is softer at low compass: any pick opens cracked brick, and obsidian wants diamond. Returns the writes.
     */
    static int stamp(ServerLevel level, HollowPlace place, int compass) {
        BlockState rock = Blocks.DEEPSLATE.defaultBlockState();
        BlockState seal = (compass >= OBSIDIAN_FROM ? Blocks.OBSIDIAN : Blocks.CRACKED_DEEPSLATE_BRICKS).defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        BlockState lamp = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
        BlockState coal = Blocks.DEEPSLATE_COAL_ORE.defaultBlockState();
        BlockState copper = Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState();
        BlockState iron = Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int writes = 0;
        HollowShape shape = place.shape();
        for (int y = 0; y < HollowShape.SIZE_Y; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    byte kind = shape.kind(x, y, z);
                    if (kind == HollowShape.VOID || kind == HollowShape.FIXTURE) {
                        continue;
                    }
                    pos.set(place.corner().getX() + x, place.corner().getY() + y, place.corner().getZ() + z);
                    if (kind == HollowShape.AIR) {
                        if (!level.getBlockState(pos).isAir()) {
                            level.setBlock(pos, air, FLAGS);
                        }
                        continue;
                    }
                    level.setBlock(pos, switch (kind) {
                        case HollowShape.SEAL -> seal;
                        case HollowShape.LAVA -> lava;
                        case HollowShape.LIGHT -> lamp;
                        case HollowShape.VEIN_COAL -> coal;
                        case HollowShape.VEIN_COPPER -> copper;
                        case HollowShape.VEIN_IRON -> iron;
                        default -> rock;
                    }, FLAGS);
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
     * that has cells and no rooms, and no affixes, because those work in cells. {@code fresh} is false when adopting a
     * cave after a restart: the world already holds its blocks and its spawners' progress, so nothing is written.
     */
    static InstanceRecord start(MinecraftServer server, ServerLevel level, WildState.Lodestone lodestone,
                                WildRun.PlannedFloor planned, HollowShape shape, int slot, BlockPos origin, boolean fresh) {
        PlanGeometry geometry = geometry(origin);
        HollowPlace place = place(shape, origin);
        Instances.forceLoad(level, geometry.chunks(), true);
        int compass = planned.offer().level();
        int tier = DifficultyProfile.of(shape.chambers.size(), compass, LootBands.of(planned.offer().dungeonId())).lootTier();
        if (fresh) {
            stamp(level, place, compass);
            placeSpawners(level, place, shape.heartSpawners, tier, planned.themeId(), null);
            placeSpawners(level, place, shape.sideSpawners, tier, planned.themeId(), null);
            placeSpawners(level, place, shape.ledgeSpawners, tier, planned.themeId(), LEDGE_FAMILY);
        }
        HollowShape.Chamber arrival = shape.chambers.get(0);
        BlockPos entrance = place.world(arrival.x(), arrival.y(), arrival.z());
        BlockPos terminal = place.terminal();
        InstanceLayout layout = new InstanceLayout(origin, geometry, entrance, 0.0f, terminal, geometry.bounds(),
                shape.seed, shape.chambers.size(), shape.chambers.size(), tier, true, Set.of(), compass, terminal, 0, 0,
                place.allSpawners(), null, Set.of(), Set.of(), Set.of());

        PlanCell only = new PlanCell(0, 0);
        DungeonPlan plan = new DungeonPlan(shape.seed, Set.copyOf(geometry.cells()), Map.of(), Map.of(), Map.of(), Set.of(),
                only, only, List.of(only), null);
        InstanceRecord record = InstanceRecord.forWild(slot, origin, level.getGameTime(), layout, Set.of(), lodestone.id);
        record.hollow = place;
        InstanceRegistry.bySlot.put(slot, record);
        Instances.startWildFloor(server, level, record, planned.offer(), plan, layout, planned.themeId(), Set.of());
        for (int[] exit : shape.exits) {
            WildLodestones.placeExit(level, place.world(exit[0], exit[1], exit[2]), lodestone.id, false);
        }
        return record;
    }

    private static void placeSpawners(ServerLevel level, HollowPlace place, List<int[]> spots, int tier, String theme,
                                      String family) {
        for (int[] spot : spots) {
            TrialContent.placeSpawner(level, place.world(spot[0], spot[1], spot[2]), tier, theme, family);
        }
    }

    /** The chunks of a place, for a test to release. */
    static List<ChunkPos> chunks(BlockPos origin) {
        return geometry(origin).chunks();
    }
}
