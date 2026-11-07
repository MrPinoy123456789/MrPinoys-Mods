package pocketdungeons;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * The Hollow spike (decision 2026-11-06): what only a running server can answer. How long a stamp takes against a real
 * room dungeon, whether mobs walk a cave, whether blocks and buckets go where a player needs them, and whether a Hollow
 * stands up through the real wild start. Each fixture sits far from the test grid and from the others.
 */
public final class HollowSpikeGameTest {

    private static final long SEED = 42L;

    private static int slotOf(int test) {
        return 9960 + test;
    }

    private static BlockPos originOf(int test) {
        return new BlockPos(32000 + 1024 * test, 150, 32000);
    }

    private static HollowShape shape() {
        return HollowGenerator.generate(SEED).shape();
    }

    private static void load(ServerLevel level, BlockPos origin) {
        for (ChunkPos chunk : HollowStamper.chunks(origin)) {
            level.setChunkForced(chunk.x(), chunk.z(), true);
            level.getChunk(chunk.x(), chunk.z());
        }
    }

    private static void release(ServerLevel level, HollowPlace place, BlockPos origin) {
        HollowStamper.clear(level, place);
        for (ChunkPos chunk : HollowStamper.chunks(origin)) {
            level.setChunkForced(chunk.x(), chunk.z(), false);
        }
    }

    private static int lavaCount(ServerLevel level, HollowPlace place) {
        int count = 0;
        HollowShape shape = place.shape();
        for (int y = 0; y < HollowShape.SIZE_Y; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    if (shape.kind(x, y, z) != HollowShape.VOID && level.getBlockState(place.world(x, y, z)).is(Blocks.LAVA)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static int shapeLava(HollowShape shape) {
        int count = 0;
        for (byte kind : shape.kinds) {
            if (kind == HollowShape.LAVA) {
                count++;
            }
        }
        return count;
    }

    /** Stamp time against a real room dungeon, and lava that stays where it was put. */
    @GameTest(maxTicks = 300)
    public void aHollowStampsAndItsLavaStays(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = originOf(0);
        load(level, origin);
        long best = Long.MAX_VALUE;
        long clearBest = Long.MAX_VALUE;
        int writes = 0;
        HollowPlace place = HollowStamper.place(shape(), origin);
        for (int i = 0; i < 3; i++) {
            long start = System.nanoTime();
            writes = HollowStamper.stamp(level, place, 2);
            long took = System.nanoTime() - start;
            best = Math.min(best, took);
            start = System.nanoTime();
            HollowStamper.clear(level, place);
            long cleared = System.nanoTime() - start;
            clearBest = Math.min(clearBest, cleared);
            PocketDungeonsMod.LOG.info("Hollow spike: pass {} stamp {} ms clear {} ms", i, took / 1_000_000L,
                    cleared / 1_000_000L);
        }
        HollowStamper.stamp(level, place, 2);
        PocketDungeonsMod.LOG.info("Hollow spike: stamp {} blocks in {} ms, clear in {} ms", writes, best / 1_000_000L,
                clearBest / 1_000_000L);
        int expected = shapeLava(place.shape());
        helper.runAfterDelay(200, () -> {
            int lava = lavaCount(level, place);
            helper.assertValueEqual(lava, expected, "lava neither spread nor drained");
            release(level, place, origin);
            helper.succeed();
        });
    }

    /** The room dungeon a Hollow is measured against: the same wild start, timed the same way. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void aRoomDungeonForComparison(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        WildDungeons.loadFrom(server);
        WildState.Lodestone lode = new WildState.Lodestone("w-hollow-rooms", WildLodestones.dimensionKey(level), 5, 70, 5,
                "pocketdungeons:boiler_hall", 2, 1000L, 1000L + 86400L);
        WildState state = new WildState();
        state.add(lode);
        WildStore.setForTesting(state);
        WildMode.setActiveForTesting(true);
        InstanceRecord record = null;
        try {
            long planning = System.nanoTime();
            WildRun.PlannedFloor planned = WildRun.planFor(level, lode, WildDungeons.byId(lode.dungeon));
            long planned2 = System.nanoTime();
            for (ChunkPos chunk : PlanGeometry.of(originOf(4), planned.plan().cells()).chunks()) {
                level.setChunkForced(chunk.x(), chunk.z(), true);
                level.getChunk(chunk.x(), chunk.z());
            }
            long starting = System.nanoTime();
            InstanceRegistry.usedSlots.add(slotOf(4));
            record = WildRun.stampAt(server, level, lode, planned, slotOf(4), originOf(4));
            PocketDungeonsMod.LOG.info("Hollow spike: room dungeon plan {} ms, cold start {} ms, {} rooms",
                    (planned2 - planning) / 1_000_000L, (System.nanoTime() - starting) / 1_000_000L,
                    record.layout.roomCount());
            // Again, warm: templates are cached and the code has run, as on a server that has been up a while.
            for (int pass = 0; pass < 3; pass++) {
                dropRooms(level, record);
                WildState.Lodestone again = new WildState.Lodestone("w-hollow-rooms-" + pass, lode.dimension, 5, 70, 5,
                        lode.dungeon, 2, 1000L, 1000L + 86400L);
                state.add(again);
                WildRun.PlannedFloor warm = WildRun.planFor(level, again, WildDungeons.byId(again.dungeon));
                for (ChunkPos chunk : PlanGeometry.of(originOf(4), warm.plan().cells()).chunks()) {
                    level.setChunkForced(chunk.x(), chunk.z(), true);
                    level.getChunk(chunk.x(), chunk.z());
                }
                InstanceRegistry.usedSlots.add(slotOf(4));
                long warmStart = System.nanoTime();
                record = WildRun.stampAt(server, level, again, warm, slotOf(4), originOf(4));
                PocketDungeonsMod.LOG.info("Hollow spike: room dungeon warm start {} ms, {} rooms",
                        (System.nanoTime() - warmStart) / 1_000_000L, record.layout.roomCount());
            }
        } finally {
            WildStore.setForTesting(null);
            WildMode.setActiveForTesting(null);
            dropRooms(level, record);
        }
        helper.succeed();
    }

    private static void dropRooms(ServerLevel level, InstanceRecord record) {
        if (record == null) {
            return;
        }
        InstanceRegistry.bySlot.remove(record.slot);
        InstanceRegistry.usedSlots.remove(record.slot);
        java.util.Set<BlockPos> cells = new java.util.LinkedHashSet<>(record.liveCells());
        for (BlockPos cell : cells) {
            InstanceTeardown.clearCellSync(level, cell, java.util.List.of());
        }
        InstanceTeardown.releaseCells(level, cells, java.util.List.of());
        WildLodestones.forgetExits(record.wildId);
    }

    /** A vanilla zombie walks from an arrival to the Gallery and from the Hall to a pocket, over the real floor. */
    @GameTest(maxTicks = 900)
    public void mobsWalkTheCave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = originOf(1);
        load(level, origin);
        HollowPlace place = HollowStamper.place(shape(), origin);
        HollowStamper.stamp(level, place, 2);
        HollowShape shape = place.shape();
        HollowShape.Chamber arrival = shape.chambers.get(0);
        HollowShape.Chamber gallery = shape.chamber("gallery");
        HollowShape.Chamber hall = shape.chamber("hall");
        HollowShape.Chamber pocket = shape.chambers.get(6);
        Zombie top = spawn(level, place.world(arrival.x(), arrival.y(), arrival.z()));
        Zombie low = spawn(level, place.world(hall.x(), hall.y(), hall.z()));
        BlockPos topGoal = place.world(gallery.x(), gallery.y(), gallery.z());
        BlockPos lowGoal = place.world(pocket.x(), pocket.y(), pocket.z());
        int[] ticks = {0};
        helper.onEachTick(() -> {
            ticks[0]++;
            if (ticks[0] % 20 == 1) {
                top.getNavigation().moveTo(topGoal.getX() + 0.5, topGoal.getY(), topGoal.getZ() + 0.5, 1.2);
                low.getNavigation().moveTo(lowGoal.getX() + 0.5, lowGoal.getY(), lowGoal.getZ() + 0.5, 1.2);
            }
            boolean topThere = top.blockPosition().closerThan(topGoal, 4.0);
            boolean lowThere = low.blockPosition().closerThan(lowGoal, 4.0);
            if (ticks[0] % 100 == 0) {
                PocketDungeonsMod.LOG.info("Hollow spike: tick {} top {} of {}, low {} of {}", ticks[0],
                        top.blockPosition().toShortString(), topGoal.toShortString(),
                        low.blockPosition().toShortString(), lowGoal.toShortString());
            }
            if (topThere && lowThere) {
                PocketDungeonsMod.LOG.info("Hollow spike: mobs arrived in {} ticks", ticks[0]);
                top.discard();
                low.discard();
                release(level, place, origin);
                helper.succeed();
            } else if (ticks[0] == 880) {
                top.discard();
                low.discard();
                release(level, place, origin);
                helper.fail(net.minecraft.network.chat.Component.literal("mobs stalled: top " + topThere + " low " + lowThere));
            }
        });
    }

    private static Zombie spawn(ServerLevel level, BlockPos at) {
        Zombie zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        zombie.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0F, 0F);
        zombie.setPersistenceRequired();
        level.addFreshEntity(zombie);
        return zombie;
    }

    /** Through the real callbacks: blocks and buckets go anywhere open, rock refuses, a Seal takes the right pick. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void blocksAndBucketsWorkEverywhereInside(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        WildDungeons.loadFrom(server);
        BlockPos origin = originOf(2);
        WildState.Lodestone lode = new WildState.Lodestone("w-hollow-place", WildLodestones.dimensionKey(level), 5, 70, 5,
                "pocketdungeons:boiler_hall", 2, 1000L, 1000L + 86400L);
        WildState state = new WildState();
        state.add(lode);
        WildStore.setForTesting(state);
        WildMode.setActiveForTesting(true);
        InstanceRecord record = null;
        try {
            WildRun.PlannedFloor planned = WildRun.offerFor(level, lode, WildDungeons.byId(lode.dungeon));
            InstanceRegistry.usedSlots.add(slotOf(2));
            HollowShape shape = shape();
            record = HollowStamper.start(server, level, lode, planned, shape, slotOf(2), origin, true);
            HollowPlace place = record.hollow;
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            player.setGameMode(GameType.SURVIVAL);

            // Every open cell that faces rock from above takes a block, including those on a cell's would-be shell lines.
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE));
            int tried = 0;
            int refused = 0;
            for (int y = 2; y < HollowShape.SIZE_Y - 2; y++) {
                for (int z = 0; z < HollowShape.SIZE_Z; z += 3) {
                    for (int x = 0; x < HollowShape.SIZE_X; x++) {
                        if (shape.kind(x, y, z) == HollowShape.AIR && shape.kind(x, y - 1, z) == HollowShape.ROCK) {
                            tried++;
                            InteractionResult result = useOn(level, player, place.world(x, y - 1, z));
                            if (!result.equals(InteractionResult.PASS)) {
                                refused++;
                                PocketDungeonsMod.LOG.info("Hollow spike: refused at shape {} {} {} on {}: {}, above is {}",
                                        x, y, z, level.getBlockState(place.world(x, y - 1, z)), result,
                                        level.getBlockState(place.world(x, y, z)));
                            }
                        }
                    }
                }
            }
            PocketDungeonsMod.LOG.info("Hollow spike: {} placements tried, {} refused", tried, refused);
            helper.assertTrue(tried > 500, "tried a real number of spots: " + tried);
            helper.assertValueEqual(refused, 0, "blocks go anywhere open");

            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            HollowShape.Chamber hall = shape.chamber("hall");
            BlockPos open = openFloor(place, hall);
            InteractionResult poured = useOn(level, player, open);
            helper.assertTrue(poured.equals(InteractionResult.PASS), "a bucket pours inside: " + poured);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE));
            BlockPos wall = wallFacingRock(place);
            helper.assertTrue(wall != null, "the shape has a wall");
            helper.assertValueEqual(useOn(level, player, wall), InteractionResult.FAIL,
                    "a block cannot go into the rock skin");

            // Breaking goes through the real callback.
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
            BlockPos rock = open;
            helper.assertTrue(Instances.dungeonRecordAt(rock) == record, "the rule finds the record from the rock");
            helper.assertTrue(!mayBreak(level, player, place, rock), "rock refuses the best pick in the game");
            BlockPos seal = findSeal(place);
            helper.assertTrue(seal != null, "the shape has a Seal");
            helper.assertTrue(level.getBlockState(seal).is(Blocks.CRACKED_DEEPSLATE_BRICKS), "a low compass Seal is cracked brick");
            helper.assertTrue(mayBreak(level, player, place, seal), "a good pick opens a Seal");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SHOVEL));
            helper.assertTrue(!mayBreak(level, player, place, seal), "a shovel does not");
        } finally {
            WildStore.setForTesting(null);
            WildMode.setActiveForTesting(null);
            drop(level, record, origin);
        }
        helper.succeed();
    }

    private static InteractionResult useOn(ServerLevel level, ServerPlayer player, BlockPos floor) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false);
        return UseBlockCallback.EVENT.invoker().interact(player, level, InteractionHand.MAIN_HAND, hit);
    }

    /** The mock player always counts as creative, which skips the rule, so this asks the rule itself. */
    private static boolean mayBreak(ServerLevel level, ServerPlayer player, HollowPlace place, BlockPos pos) {
        return RoomProtection.hollowMayBreak(place, player, pos, level.getBlockState(pos));
    }

    /** A rock floor with open air on it, near a chamber's middle. */
    private static BlockPos openFloor(HollowPlace place, HollowShape.Chamber chamber) {
        for (int r = 0; r < chamber.radius(); r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (place.shape().kind(chamber.x() + dx, chamber.y(), chamber.z() + dz) == HollowShape.AIR
                            && place.shape().kind(chamber.x() + dx, chamber.y() - 1, chamber.z() + dz) == HollowShape.ROCK) {
                        return place.world(chamber.x() + dx, chamber.y() - 1, chamber.z() + dz);
                    }
                }
            }
        }
        throw new IllegalStateException("no open floor");
    }

    /** A skin block whose top face is more skin, so a block placed on it would land in the rock. */
    private static BlockPos wallFacingRock(HollowPlace place) {
        HollowShape shape = place.shape();
        for (int y = 2; y < HollowShape.SIZE_Y - 2; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    if (shape.kind(x, y, z) == HollowShape.ROCK && shape.kind(x, y + 1, z) == HollowShape.ROCK) {
                        return place.world(x, y, z);
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos findSeal(HollowPlace place) {
        HollowShape shape = place.shape();
        for (int y = 0; y < HollowShape.SIZE_Y; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                for (int x = 0; x < HollowShape.SIZE_X; x++) {
                    if (shape.kind(x, y, z) == HollowShape.SEAL) {
                        return place.world(x, y, z);
                    }
                }
            }
        }
        return null;
    }

    private static void drop(ServerLevel level, InstanceRecord record, BlockPos origin) {
        if (record == null) {
            return;
        }
        InstanceRegistry.bySlot.remove(record.slot);
        InstanceRegistry.usedSlots.remove(record.slot);
        for (java.util.UUID member : new java.util.ArrayList<>(record.members.keySet())) {
            InstanceRegistry.byMember.remove(member);
        }
        WildLodestones.forgetExits(record.wildId);
        release(level, record.hollow, origin);
    }

    /**
     * The whole join: a Hollow comes up through {@code startWildFloor} with a plan of no rooms, a player inside is adopted,
     * the watch tick runs, its clear gate sees the Heart's spawners, a mob low in the cave survives the stray sweep, and
     * the clear leaves nothing behind.
     */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 200)
    public void aHollowStandsUpThroughTheRealWildStart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        WildDungeons.loadFrom(server);
        BlockPos origin = originOf(3);
        WildState.Lodestone lode = new WildState.Lodestone("w-hollow-start", WildLodestones.dimensionKey(level), 5, 70, 5,
                "pocketdungeons:boiler_hall", 2, 1000L, 1000L + 86400L);
        WildState state = new WildState();
        state.add(lode);
        WildStore.setForTesting(state);
        WildMode.setActiveForTesting(true);
        WildReset.setDungeonForTesting(lode.id, level);
        InstanceRecord record = null;
        try {
            WildRun.PlannedFloor planned = WildRun.offerFor(level, lode, WildDungeons.byId(lode.dungeon));
            InstanceRegistry.usedSlots.add(slotOf(3));
            load(level, origin);
            long generating = System.nanoTime();
            HollowShape carved = shape();
            long starting = System.nanoTime();
            record = HollowStamper.start(server, level, lode, planned, carved, slotOf(3), origin, true);
            PocketDungeonsMod.LOG.info("Hollow spike: generate {} ms, full start {} ms, {} writes",
                    (starting - generating) / 1_000_000L, (System.nanoTime() - starting) / 1_000_000L, carved.writes());
            lode.markInProgress();
            HollowPlace place = record.hollow;
            HollowShape.Chamber heart = place.shape().chamber("heart");
            BlockPos floor = place.world(heart.x(), heart.y(), heart.z());

            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            player.teleportTo(level, floor.getX() + 0.5, floor.getY(), floor.getZ() + 0.5, Set.of(), 0F, 0F, false);
            WildRun.adoptStrangers(server, record, state, lode);
            helper.assertTrue(record.members.containsKey(player.getUUID()), "a player deep in the cave is adopted");

            Zombie deep = spawn(level, floor.offset(2, 0, 2));
            for (int i = 0; i < 5; i++) {
                WildRun.tick(server, record, WildClock.now(), 20);
            }
            helper.assertTrue(deep.isAlive(), "a mob low in the cave survives the stray sweep");
            helper.assertTrue(WildClear.hasSomethingToClear(record, level), "the clear gate sees the Heart's spawners");
            helper.assertTrue(lode.phase == WildState.Phase.IN_PROGRESS, "and it does not clear on its own");
            helper.assertValueEqual(record.layout.geometry().chunks().size(), 25, "25 chunks are held");
            helper.assertTrue(Instances.dungeonRecordAt(floor) == record, "the record is found from deep in the cave");
            deep.discard();
        } finally {
            WildReset.setDungeonForTesting(lode.id, null);
            WildStore.setForTesting(null);
            WildMode.setActiveForTesting(null);
            drop(level, record, origin);
        }
        helper.succeed();
    }
}
