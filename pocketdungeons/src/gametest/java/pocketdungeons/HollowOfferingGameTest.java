package pocketdungeons;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * The Hollow's offering (decision 2026-11-06): it stands up as a real wild record, clears at its Heart alone, pays on its
 * pad, closes without leaving a block, and comes back after a restart. Each fixture sits far from the grid and the others.
 */
public final class HollowOfferingGameTest {

    private static final String OFFERING = "pocketdungeons:the_hollow";

    private static int slotOf(int test) {
        return 9500 + test;
    }

    private static BlockPos originOf(int test) {
        return new BlockPos(40000 + 1024 * test, 150, 40000);
    }

    /** One standing Hollow, and everything a test must undo. */
    private static final class Rig implements AutoCloseable {
        final GameTestHelper helper;
        final ServerLevel level;
        final MinecraftServer server;
        final WildState state = new WildState();
        final WildState.Lodestone lode;
        final BlockPos origin;
        final int slot;
        InstanceRecord record;

        Rig(GameTestHelper helper, int test, long seed) {
            this.helper = helper;
            level = helper.getLevel();
            server = level.getServer();
            WildDungeons.loadFrom(server);
            origin = originOf(test);
            slot = slotOf(test);
            lode = new WildState.Lodestone("w-hollow-" + test, WildLodestones.dimensionKey(level), 5, 70, 5, OFFERING, 6,
                    1000L, 1000L + 86400L);
            state.add(lode);
            WildStore.setForTesting(state);
            WildMode.setActiveForTesting(true);
            WildReset.setDungeonForTesting(lode.id, level);
            for (ChunkPos chunk : HollowStamper.chunks(origin)) {
                level.setChunkForced(chunk.x(), chunk.z(), true);
                level.getChunk(chunk.x(), chunk.z());
            }
            WildDungeons.Offering offering = WildDungeons.byId(OFFERING);
            helper.assertTrue(offering != null, "the offering loads");
            WildRun.PlannedFloor planned = WildRun.offerFor(level, lode, offering);
            helper.assertTrue(planned != null, "the offer resolves");
            InstanceRegistry.usedSlots.add(slot);
            record = HollowRun.stand(server, level, lode, planned, HollowGenerator.generate(seed).shape(), seed, slot, origin);
            helper.assertTrue(record != null, "it stands");
            lode.markInProgress();
        }

        HollowPlace place() {
            return record.hollow;
        }

        void beat(Set<BlockPos> spawners) {
            for (BlockPos pos : spawners) {
                TrialSpawnerBlockEntity spawner = (TrialSpawnerBlockEntity) level.getBlockEntity(pos);
                helper.assertTrue(spawner != null, "a spawner stands at " + pos.toShortString());
                spawner.setState(level, TrialSpawnerState.COOLDOWN);
            }
        }

        int blocksLeft() {
            BlockPos corner = HollowStamper.place(new HollowShape(0L), origin).corner();
            int left = 0;
            for (int y = 0; y < HollowShape.SIZE_Y; y++) {
                for (int z = 0; z < HollowShape.SIZE_Z; z++) {
                    for (int x = 0; x < HollowShape.SIZE_X; x++) {
                        if (!level.getBlockState(corner.offset(x, y, z)).isAir()) {
                            left++;
                        }
                    }
                }
            }
            return left;
        }

        void teardown() {
            InstanceTeardown.levelForTesting = level;
            try {
                InstanceTeardown.purge(server, record, "hollow test");
                InstanceTeardown.drainClears(server);
            } finally {
                InstanceTeardown.levelForTesting = null;
            }
        }

        @Override
        public void close() {
            WildReset.setDungeonForTesting(lode.id, null);
            WildStore.setForTesting(null);
            WildMode.setActiveForTesting(null);
            WildLodestones.forgetExits(lode.id);
            if (InstanceRegistry.bySlot.containsKey(slot) || InstanceRegistry.usedSlots.contains(slot)) {
                InstanceTeardown.levelForTesting = level;
                try {
                    InstanceRecord live = InstanceRegistry.bySlot.get(slot);
                    if (live != null) {
                        InstanceTeardown.purge(server, live, "hollow test cleanup");
                    }
                    InstanceTeardown.drainClears(server);
                } finally {
                    InstanceTeardown.levelForTesting = null;
                }
                InstanceRegistry.usedSlots.remove(slot);
            }
            for (ChunkPos chunk : HollowStamper.chunks(origin)) {
                level.setChunkForced(chunk.x(), chunk.z(), false);
            }
        }
    }

    /** Off by default: the top up never rolls one until an operator says so, and the offering still loads. */
    @GameTest
    public void hollowsAreOffUntilSwitchedOn(GameTestHelper helper) {
        WildDungeons.loadFrom(helper.getLevel().getServer());
        helper.assertTrue(!PocketDungeonsConfig.wildHollows(), "the knob defaults off");
        helper.assertTrue(!PocketDungeonsConfig.wildHeldGround() && PocketDungeonsConfig.wildClearCommand().isEmpty(),
                "and so do Held Ground and Valor for clears, which ship on their own");
        helper.assertTrue(WildDungeons.byId(OFFERING) != null, "it is loaded, so a saved one still resolves");
        helper.assertTrue(WildDungeons.all().stream().noneMatch(o -> WildDungeons.HOLLOW.equals(o.type())),
                "and the top up cannot roll it");
        helper.succeed();
    }

    /** A lodestone cannot hold a Hollow with the knob off: not by the top up, and not by an operator's place either. */
    @GameTest
    public void noLodestoneHoldsAHollow(GameTestHelper helper) {
        WildDungeons.loadFrom(helper.getLevel().getServer());
        java.util.Random random = new java.util.Random(7L);
        for (int roll = 0; roll < 500; roll++) {
            WildDungeons.Offering rolled = WildDungeons.pick(WildDungeons.all(), 5000.0, random);
            helper.assertTrue(rolled != null && !WildDungeons.HOLLOW.equals(rolled.type()), "the top up rolled a Hollow");
        }
        WildDungeons.Offering hollow = WildDungeons.hollow();
        helper.assertTrue(hollow != null && OFFERING.equals(hollow.id()), "the admin command still finds the offering");
        helper.assertTrue(WildCommands.refusePlacing(hollow) != null, "wild place refuses a Hollow");
        WildDungeons.Offering plain = WildDungeons.all().get(0);
        helper.assertTrue(WildCommands.refusePlacing(plain) == null, "and nothing else");
        helper.succeed();
    }

    /** Only an operator reaches the command: the real tree, parsed as a real non-operator and as the console. */
    @GameTest
    public void onlyAnOperatorCanOpenAHollow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        WildMode.setActiveForTesting(true);
        try {
            CommandDispatcher<CommandSourceStack> tree = new CommandDispatcher<>();
            tree.register(DungeonCommands.wildRoot(CommandBuildContext.simple(level.registryAccess(), level.enabledFeatures())));
            ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
            String[] commands = {"dungeon admin hollow open", "dungeon admin hollow open 5", "dungeon admin hollow open 5 1 70 1",
                    "dungeon admin hollow enter w1", "dungeon admin hollow close w1"};
            for (String command : commands) {
                helper.assertTrue(unparsed(tree, command, stranger.createCommandSourceStack()),
                        "a player reached " + command);
                helper.assertTrue(!unparsed(tree, command, level.getServer().createCommandSourceStack()),
                        "the console could not reach " + command);
            }
        } finally {
            WildMode.setActiveForTesting(null);
        }
        helper.succeed();
    }

    private static boolean unparsed(CommandDispatcher<CommandSourceStack> tree, String command, CommandSourceStack source) {
        return tree.parse(command, source).getReader().canRead();
    }

    /** An admin Hollow has no door: a player beside it cannot enter, a click finds nothing, and no count sees it. */
    @GameTest(maxTicks = 100)
    public void anAdminHollowHasNoWayIn(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 8, 41L)) {
            ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
            WildState.Lodestone beside = new WildState.Lodestone("w-open-8", rig.lode.dimension, stranger.blockPosition().getX(),
                    stranger.blockPosition().getY(), stranger.blockPosition().getZ(), rig.lode.dungeon, 6, 1000L, 90000L);
            WildState.Lodestone hidden = new WildState.Lodestone("w-hidden-8", rig.lode.dimension, beside.x, beside.y, beside.z,
                    rig.lode.dungeon, 6, 1000L, 90000L);
            hidden.adminOnly = true;
            helper.assertTrue(WildRun.refuseEntry(stranger, beside) == null, "the same spot lets a plain lodestone in");
            helper.assertTrue(WildRun.refuseEntry(stranger, hidden) != null, "a forged enter is refused");
            rig.state.add(hidden);
            helper.assertTrue(rig.state.atEntrance(hidden.dimension, hidden.x, hidden.y, hidden.z) == null, "a click finds nothing");
            helper.assertTrue(rig.state.inTheWorld().stream().noneMatch(l -> l.adminOnly), "and no stock count sees it");
            rig.state.remove(hidden.id);
        }
        helper.succeed();
    }

    /** The command's whole body: a real slot, a real build, and a close that gives the slot back. */
    @GameTest(maxTicks = 100)
    public void anOperatorOpensAndClosesOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        WildDungeons.loadFrom(server);
        WildState state = new WildState();
        String id = "w1";
        WildStore.setForTesting(state);
        WildMode.setActiveForTesting(true);
        WildReset.setDungeonForTesting(id, level);
        InstanceTeardown.levelForTesting = level;
        try {
            WildState.Lodestone opened = HollowRun.openForAdmin(server, level, state, WildDungeons.hollow(),
                    WildLodestones.dimensionKey(level), new BlockPos(5, 70, 5), 6);
            helper.assertTrue(opened != null && id.equals(opened.id), "it opens");
            helper.assertTrue(opened.adminOnly && opened.phase == WildState.Phase.IN_PROGRESS, "admin only, and in progress");
            int slot = opened.hollowSlot;
            InstanceRecord record = WildRun.liveRecord(id);
            helper.assertTrue(slot >= 0 && HollowRun.isSaved(slot) && record != null && record.hollow != null, "a real Hollow");
            helper.assertTrue(state.inTheWorld().isEmpty(), "and nothing in the world's stock");
            WildCollapse.collapse(server, opened);
            InstanceTeardown.drainClears(server);
            helper.assertTrue(state.get(id) == null && WildRun.liveRecord(id) == null, "closed");
            helper.assertTrue(!InstanceRegistry.usedSlots.contains(slot), "and its slot is free");
        } finally {
            InstanceTeardown.levelForTesting = null;
            WildReset.setDungeonForTesting(id, null);
            WildStore.setForTesting(null);
            WildMode.setActiveForTesting(null);
        }
        helper.succeed();
    }

    /** Closing one takes the cave and writes nothing at the spot: no ruin, no rubble, no block. */
    @GameTest(maxTicks = 100)
    public void closingAnAdminHollowLeavesNothing(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 9, 43L)) {
            rig.lode.adminOnly = true;
            WildState.Lodestone lode = rig.lode;
            BlockPos spot = new BlockPos(lode.x, lode.y, lode.z);
            BlockState at = rig.level.getBlockState(spot);
            BlockState under = rig.level.getBlockState(spot.below());
            InstanceTeardown.levelForTesting = rig.level;
            try {
                WildCollapse.collapse(rig.server, lode);
                InstanceTeardown.drainClears(rig.server);
            } finally {
                InstanceTeardown.levelForTesting = null;
            }
            helper.assertTrue(rig.state.get(lode.id) == null, "it is gone from the state");
            helper.assertTrue(WildRun.liveRecord(lode.id) == null, "and from the registry");
            helper.assertTrue(rig.blocksLeft() == 0, "the whole box is air");
            helper.assertTrue(!HollowRun.isSaved(rig.slot), "and its slot is free for the next boot");
            helper.assertTrue(rig.level.getBlockState(spot).equals(at) && rig.level.getBlockState(spot.below()).equals(under),
                    "no rubble at " + spot.toShortString());
        }
        helper.succeed();
    }

    /** It stands with real spawners, runs none of the cell content, and its fixtures cannot be mined. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void itStandsWithRealContent(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 0, 77L)) {
            HollowPlace place = rig.place();
            helper.assertTrue(place.allSpawners().size() >= 10, "spawners stand all through the cave");
            var configs = rig.level.registryAccess().lookupOrThrow(
                    net.minecraft.core.registries.Registries.TRIAL_SPAWNER_CONFIG);
            String family = ThemeManifest.current().byId(rig.record.floor.theme).meta().spawnerPrefix;
            for (int tier = 1; tier <= 3; tier++) {
                for (String prefix : new String[] {family, HollowStamper.LEDGE_FAMILY}) {
                    String id = TrialContent.configId(prefix, tier, false);
                    helper.assertTrue(configs.getValue(net.minecraft.resources.Identifier.parse(id)) != null,
                            "the spawner config exists: " + id);
                }
            }
            for (BlockPos pos : place.allSpawners()) {
                helper.assertTrue(rig.level.getBlockState(pos).is(Blocks.TRIAL_SPAWNER), "a real spawner");
            }
            helper.assertTrue(!FloorObjectives.gatesPad(rig.record), "no room objective");
            helper.assertTrue(rig.record.floor.affixes.isEmpty(), "no affix, because those work in cells");
            helper.assertTrue(!ZoneRules.bossCapstone(rig.record.floor.theme), "no boss at a pretend terminal");
            helper.assertTrue(rig.level.getBlockState(place.world(place.shape().exits.get(0)[0], place.shape().exits.get(0)[1],
                    place.shape().exits.get(0)[2])).is(Blocks.BEDROCK), "an Exit stands");
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            BlockPos heartSpawner = place.heartSpawners().iterator().next();
            helper.assertTrue(!RoomProtection.hollowMayBreak(place, player, heartSpawner,
                    rig.level.getBlockState(heartSpawner)), "nobody can mine a Heart spawner away");
            for (int i = 0; i < 3; i++) {
                helper.assertTrue(place.arrival(i).getY() > place.terminal().getY(), "an arrival is above the Heart");
            }
            BlockPos a = place.arrival(0);
            BlockPos b = place.arrival(1);
            helper.assertTrue(!a.equals(b), "the arrivals differ");
        }
        helper.succeed();
    }

    /** Only the Heart clears it, and the pay stands on the pad. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void itClearsAtTheHeartAndPaysThere(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 1, 78L)) {
            HollowPlace place = rig.place();
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            HollowShape.Chamber heart = place.shape().chamber("heart");
            BlockPos floor = place.world(heart.x(), heart.y(), heart.z());
            player.teleportTo(rig.level, floor.getX() + 0.5, floor.getY(), floor.getZ() + 0.5, Set.of(), 0F, 0F, false);
            WildRun.adoptStrangers(rig.server, rig.record, rig.state, rig.lode);

            Set<BlockPos> others = new java.util.LinkedHashSet<>(place.allSpawners());
            others.removeAll(place.heartSpawners());
            rig.beat(others);
            WildClear.tick(rig.server, rig.record, rig.lode, 0L);
            helper.assertTrue(rig.lode.phase == WildState.Phase.IN_PROGRESS, "every other spawner beaten clears nothing");

            rig.beat(place.heartSpawners());
            WildClear.tick(rig.server, rig.record, rig.lode, 0L);
            helper.assertTrue(rig.lode.phase == WildState.Phase.CLEARED, "the Heart clears it");
            BlockPos terminal = place.terminal();
            int stood = 0;
            for (int dx = 4; dx <= 12; dx += 4) {
                BlockPos spot = terminal.offset(dx, 1, 4);
                helper.assertTrue(place.kindAt(spot) == HollowShape.AIR, "the row is open cave");
                helper.assertTrue(!rig.level.getBlockState(spot.below()).isAir(), "with rock under it");
                stood += rig.level.getBlockState(spot).isAir() ? 0 : 1;
            }
            helper.assertTrue(stood == 3, "barrel, chest and clear Exit stand on the pad: " + stood);
            helper.assertTrue(WildLodestones.hasExit(rig.lode.id, true), "the clear Exit is live");
        }
        helper.succeed();
    }

    /** A purge leaves nothing behind in any of the 48 blocks, though a cell's own clear stops far short of the bottom. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void aPurgeClearsTheWholeCave(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 2, 79L)) {
            helper.assertTrue(rig.blocksLeft() > 15000, "the cave stands");
            rig.teardown();
            helper.assertValueEqual(rig.blocksLeft(), 0, "blocks left after a purge");
        }
        helper.succeed();
    }

    /** A restart drops the record. Adopting from the saved seed gets the same cave, its progress and its Exits. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void aHollowSurvivesARestart(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 3, 80L)) {
            HollowPlace before = rig.place();
            Set<BlockPos> beaten = Set.of(before.allSpawners().iterator().next());
            rig.beat(beaten);
            HollowShape.Chamber hall = before.shape().chamber("hall");
            BlockPos bridge = before.world(hall.x() + 1, hall.y() + 3, hall.z() - 1);
            rig.level.setBlock(bridge, Blocks.COBBLESTONE.defaultBlockState(), 3);

            // What a stop leaves: the world, and the wild store. Memory is gone.
            InstanceRegistry.bySlot.remove(rig.slot);
            InstanceRegistry.usedSlots.remove(rig.slot);
            WildLodestones.forgetExits(rig.lode.id);
            helper.assertTrue(HollowRun.isSaved(rig.slot), "the boot reconcile would leave this slot alone");

            // Through the file, as a real boot reads it.
            helper.assertValueEqual(rig.lode.hollowSlot, rig.slot, "the lodestone names its slot");
            rig.record = HollowRun.adopt(rig.server, rig.level, rig.lode, rig.origin);
            helper.assertTrue(rig.record != null, "it is adopted");
            helper.assertTrue(java.util.Arrays.equals(rig.record.hollow.shape().kinds, before.shape().kinds), "the same cave");
            helper.assertTrue(rig.level.getBlockState(bridge).is(Blocks.COBBLESTONE), "what a player built is still there");
            TrialSpawnerBlockEntity spawner = (TrialSpawnerBlockEntity) rig.level.getBlockEntity(beaten.iterator().next());
            helper.assertTrue(spawner.getState() == TrialSpawnerState.COOLDOWN, "a beaten spawner stays beaten");
            helper.assertTrue(WildLodestones.hasExit(rig.lode.id, false), "the Exits work again");
            helper.assertTrue(rig.lode.phase == WildState.Phase.IN_PROGRESS, "and it carries on");
            helper.assertTrue(Instances.dungeonRecordAt(bridge) == rig.record, "protection finds it again");
        }
        helper.succeed();
    }

    /** A Hollow from another generator cannot be rebuilt from its seed, so its whole box goes and the lodestone reopens. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 100)
    public void anOldVersionIsClearedNotAdopted(GameTestHelper helper) {
        try (Rig rig = new Rig(helper, 4, 81L)) {
            InstanceRegistry.bySlot.remove(rig.slot);
            rig.lode.hollowVersion = HollowGenerator.VERSION - 1;
            InstanceTeardown.levelForTesting = rig.level;
            try {
                helper.assertTrue(HollowRun.adopt(rig.server, rig.level, rig.lode, rig.origin) == null, "it is not adopted");
                InstanceTeardown.drainClears(rig.server);
            } finally {
                InstanceTeardown.levelForTesting = null;
            }
            helper.assertValueEqual(rig.blocksLeft(), 0, "blocks left");
            helper.assertTrue(rig.lode.phase == WildState.Phase.READY && rig.lode.hollowSlot < 0, "the lodestone reopens");
        }
        helper.succeed();
    }

    /** Water poured at a lava gate's edge makes a way across, which is the bucket answer in the world, not only the proof. */
    @SuppressWarnings("removal")
    @GameTest(maxTicks = 200)
    public void waterMakesTheLavaCrossable(GameTestHelper helper) {
        long seed = 1L;
        while (HollowGenerator.generate(seed).shape().ways.stream().noneMatch(w -> w.type() == HollowShape.GateType.LAVA)) {
            seed++;
        }
        Rig rig = new Rig(helper, 5, seed);
        HollowPlace place = rig.place();
        HollowShape shape = place.shape();
        BlockPos lava = null;
        for (int y = 0; y < HollowShape.SIZE_Y && lava == null; y++) {
            for (int z = 0; z < HollowShape.SIZE_Z && lava == null; z++) {
                for (int x = 0; x < HollowShape.SIZE_X && lava == null; x++) {
                    if (shape.kind(x, y, z) == HollowShape.LAVA) {
                        lava = place.world(x, y, z);
                    }
                }
            }
        }
        BlockPos top = lava.above();
        rig.level.setBlock(top, Blocks.WATER.defaultBlockState(), 3);
        BlockPos first = lava;
        helper.runAfterDelay(120, () -> {
            boolean hardened = !rig.level.getBlockState(first).is(Blocks.LAVA);
            rig.close();
            helper.assertTrue(hardened, "water turned the lava under it to stone");
            helper.succeed();
        });
    }
}
