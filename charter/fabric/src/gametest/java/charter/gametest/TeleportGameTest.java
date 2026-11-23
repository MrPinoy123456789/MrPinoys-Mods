package charter.gametest;

import charter.land.Core;
import charter.mc.Text;
import charter.mc.cmd.Teleports;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelData;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * /keep, /outpost and the waits (protected keeps, K3). The cooldown and the wait are knobs, set here for each test and
 * put back after; the shared wait tables are cleared first, since tests run side by side.
 */
public final class TeleportGameTest {

    private static final class Knobs implements AutoCloseable {
        final charter.config.Knobs knobs = charter.mc.CharterServer.runtime().knobs;
        final int warmup = knobs.teleportWarmupSeconds;
        final int cooldown = knobs.teleportCooldownSeconds;
        final List<String> dimensions = knobs.teleportDimensions;

        Knobs(int warmupSeconds, int cooldownSeconds) {
            knobs.teleportWarmupSeconds = warmupSeconds;
            knobs.teleportCooldownSeconds = cooldownSeconds;
        }

        @Override
        public void close() {
            knobs.teleportWarmupSeconds = warmup;
            knobs.teleportCooldownSeconds = cooldown;
            knobs.teleportDimensions = dimensions;
        }
    }

    @GameTest(maxTicks = 100)
    public void keepTakesAMemberToTheNexusAndTheCooldownHoldsTheNextTrip(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 30)) {
            ServerPlayer lord = kit.faction("Travel");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            helper.assertTrue(Teleports.start(stranger, Teleports.Kind.KEEP) != null, "A player with no nation was taken to a keep");

            lord.teleportTo(kit.border - 4, kit.y, kit.zc);
            Teleports.reset();
            helper.assertTrue(Teleports.start(lord, Teleports.Kind.KEEP) == null, "The Lord was refused their own keep");
            BlockPos nexus = kit.nexusPos();
            helper.assertTrue(Math.abs(lord.getX() - (nexus.getX() + 0.5)) < 1 && Math.abs(lord.getZ() - (nexus.getZ() + 0.5)) < 1,
                    "The Lord did not arrive at the Nexus: " + lord.position());
            String again = Teleports.start(lord, Teleports.Kind.KEEP);
            helper.assertTrue(again != null && again.contains("Wait"), "A second trip at once was not held by the cooldown: " + again);
            Teleports.reset();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void warpListsOnlyTheJourneysThatApplyToThePlayer(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 30)) {
            Teleports.reset();
            helper.assertTrue(helper.getLevel().getServer().getCommands().getDispatcher().getRoot().getChild("warp") != null,
                    "/warp is not a command");
            ServerPlayer lord = kit.faction("Warpers");
            kit.keep(lord);
            String member = String.join(" ", Teleports.list(lord).stream().map(c -> c.getString()).toList());
            helper.assertTrue(member.contains("/home") && member.contains("/spawn") && member.contains("/keep"),
                    "A member's list is missing a journey: " + member);
            helper.assertTrue(!member.contains("/outpost"), "A kingdom with no outpost was offered /outpost: " + member);
            String stranger = String.join(" ", Teleports.list(kit.outsider()).stream().map(c -> c.getString()).toList());
            helper.assertTrue(stranger.contains("/home") && stranger.contains("/spawn"), "The list left out a journey: " + stranger);
            helper.assertTrue(!stranger.contains("/keep") && !stranger.contains("/outpost"),
                    "A player with no kingdom was offered a kingdom's journey: " + stranger);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void spawnTakesAnyoneToTheWorldSpawnEvenWithoutAKingdom(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 30)) {
            ServerPlayer stranger = kit.outsider();
            Teleports.reset();
            helper.assertTrue(Teleports.start(stranger, Teleports.Kind.SPAWN) == null, "A player with no nation was refused spawn");
            BlockPos spawn = helper.getLevel().getRespawnData().pos();
            helper.assertTrue(Math.abs(stranger.getX() - (spawn.getX() + 0.5)) < 1 && Math.abs(stranger.getZ() - (spawn.getZ() + 0.5)) < 1,
                    "The player did not arrive at spawn: " + stranger.position());
            String again = Teleports.start(stranger, Teleports.Kind.SPAWN);
            helper.assertTrue(again != null && again.contains("Wait"), "A second trip at once was not held by the cooldown: " + again);
            Teleports.reset();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void hubTakesAnyoneToTheAdminKingdomAndItsKeepIsOpenToThem(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 30)) {
            ServerPlayer lord = kit.faction("Hub");
            kit.keep(lord);
            ServerPlayer stranger = kit.outsider();
            Teleports.reset();
            helper.assertTrue(Teleports.start(stranger, Teleports.Kind.HUB) != null, "/hub worked with no admin kingdom");
            kit.rt.state.org(kit.orgOf(lord)).orElseThrow().adminKingdom = true;
            kit.rt.knobs.closedKeeps = true;
            helper.assertTrue(Teleports.start(stranger, Teleports.Kind.HUB) == null, "A stranger was refused the hub");
            BlockPos nexus = kit.nexusPos();
            helper.assertTrue(Math.abs(stranger.getX() - (nexus.getX() + 0.5)) < 1 && Math.abs(stranger.getZ() - (nexus.getZ() + 0.5)) < 1,
                    "The stranger did not arrive at the hub: " + stranger.position());
            charter.mc.land.KeepGate.check(stranger, kit.rt);
            String dimension = charter.mc.land.Protection.dimension(kit.level);
            helper.assertTrue(kit.rt.claims.at(dimension, stranger.chunkPosition().x(), stranger.chunkPosition().z()) != null,
                    "The closed-keep gate turned a visitor out of the hub");
            kit.rt.knobs.closedKeeps = false;
            kit.rt.state.org(kit.orgOf(lord)).orElseThrow().adminKingdom = false;
            charter.mc.land.SpawnRules.refresh();
            Teleports.reset();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void outpostCostsFoodAndIsRefusedWhenTheSupplyIsEmpty(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 0)) {
            ServerPlayer lord = kit.faction("Post");
            helper.assertTrue(Teleports.start(lord, Teleports.Kind.OUTPOST) != null, "A player with no outpost was taken to one");
            kit.placeOn(lord, kit.hold(lord, charter.mc.land.LandItems.WAR_BANNER), kit.pos(-8, 0));
            Core camp = kit.rt.state.coresOf(kit.orgOf(lord)).stream().filter(c -> !c.isKeep()).findFirst().orElseThrow();
            helper.assertTrue(Teleports.start(lord, Teleports.Kind.OUTPOST) != null, "A camp still raising was a destination");
            camp.setPhase(charter.land.CampPhase.ACTIVE, 0);
            helper.assertTrue(camp.depositMarks > 0, "The outpost holds no deposit");
            String empty = Teleports.start(lord, Teleports.Kind.OUTPOST);
            helper.assertTrue(empty != null && empty.contains("no food"), "An outpost with no food was a destination: " + empty);

            kit.rt.state.siege.store(camp.id).provisions.add("minecraft:bread", 2);
            lord.teleportTo(kit.border - 4, kit.y, kit.zc + 6);
            helper.assertTrue(Teleports.start(lord, Teleports.Kind.OUTPOST) == null, "The Lord was refused their outpost");
            helper.assertTrue(kit.rt.state.siege.store(camp.id).provisions.count("minecraft:bread") == 1, "The trip did not cost one food");
            BlockPos banner = kit.pos(-8, 0);
            helper.assertTrue(Math.abs(lord.getX() - (banner.getX() + 0.5)) < 1.5, "The Lord did not arrive at the banner: " + lord.position());
            Teleports.reset();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void movingOrBeingHurtCancelsTheWait(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        Knobs k = new Knobs(1, 0);
        ServerPlayer lord = kit.faction("Wait");
        kit.keep(lord);
        lord.teleportTo(kit.border - 4, kit.y, kit.zc);
        Teleports.reset();
        helper.assertTrue(Teleports.start(lord, Teleports.Kind.KEEP) == null, "The trip did not start");
        helper.assertTrue(Teleports.waiting(lord), "The player is not waiting");
        lord.teleportTo(kit.border - 4, kit.y, kit.zc + 3);
        helper.runAfterDelay(3, () -> {
            try {
                helper.assertTrue(!Teleports.waiting(lord), "Moving did not cancel the wait");
                helper.assertTrue(Math.abs(lord.getX() - (kit.nexusPos().getX() + 0.5)) > 5, "A player who moved was taken anyway");
                helper.assertTrue(Teleports.start(lord, Teleports.Kind.KEEP) == null, "The second try did not start");
                lord.setHealth(lord.getHealth() - 1.0F);
                helper.runAfterDelay(3, () -> {
                    try {
                        helper.assertTrue(!Teleports.waiting(lord), "Being hurt did not cancel the wait");
                        helper.succeed();
                    } finally {
                        Teleports.reset();
                        k.close();
                        kit.close();
                    }
                });
            } catch (RuntimeException | Error e) {
                Teleports.reset();
                k.close();
                kit.close();
                throw e;
            }
        });
    }

    /** A floor in the Nether in a chunk of its own, forced while the test runs; players left here are not cleared by the harness. */
    private static final class Nether implements AutoCloseable {
        private static int next;
        final ServerLevel level;
        final int cx;
        final int cz = 20_000;
        final BlockPos at;

        Nether(GameTestHelper helper) {
            level = helper.getLevel().getServer().getLevel(Level.NETHER);
            helper.assertTrue(level != null, "The test server has no Nether");
            cx = 20_000 + next++ * 4;
            level.setChunkForced(cx, cz, true);
            at = new BlockPos(cx * 16 + 8, 64, cz * 16 + 8);
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    level.setBlockAndUpdate(at.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                    for (int y = 0; y < 3; y++) level.setBlockAndUpdate(at.offset(x, y, z), Blocks.AIR.defaultBlockState());
                }
            }
        }

        void stand(ServerPlayer player) {
            player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), 0.0F, 0.0F, true);
        }

        @Override
        public void close() {
            level.setChunkForced(cx, cz, false);
        }
    }

    private static void bringBack(ServerPlayer player, LandKit kit) {
        player.teleportTo(kit.level, kit.border - 4, kit.y, kit.zc, Set.of(), 0.0F, 0.0F, true);
    }

    @GameTest(maxTicks = 100)
    public void keepAndSpawnBringAPlayerHomeFromTheNether(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 0); Nether nether = new Nether(helper)) {
            ServerPlayer lord = kit.faction("Return");
            kit.keep(lord);
            Teleports.reset();

            nether.stand(lord);
            helper.assertTrue(lord.level() == nether.level, "The Lord never reached the Nether");
            helper.assertTrue(Teleports.option(lord, Teleports.Kind.KEEP).why() == null, "The book greyed the keep from the Nether: " + Teleports.option(lord, Teleports.Kind.KEEP).why());
            helper.assertTrue(Teleports.option(lord, Teleports.Kind.SPAWN).why() == null, "The book greyed spawn from the Nether: " + Teleports.option(lord, Teleports.Kind.SPAWN).why());
            String refusal = Teleports.start(lord, Teleports.Kind.KEEP);
            helper.assertTrue(refusal == null, "/keep was refused from the Nether: " + refusal);
            BlockPos nexus = kit.nexusPos();
            helper.assertTrue(lord.level() == kit.level, "/keep left the Lord in " + lord.level().dimension());
            helper.assertTrue(Math.abs(lord.getX() - (nexus.getX() + 0.5)) < 1 && Math.abs(lord.getZ() - (nexus.getZ() + 0.5)) < 1,
                    "The Lord did not arrive at the Nexus: " + lord.position());

            nether.stand(lord);
            refusal = Teleports.start(lord, Teleports.Kind.SPAWN);
            helper.assertTrue(refusal == null, "/spawn was refused from the Nether: " + refusal);
            helper.assertTrue(lord.level() == kit.level, "/spawn left the Lord in " + lord.level().dimension());
            Teleports.reset();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void homeCrossesToABedInTheNetherAndAGoneBedIsStillRefused(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 0); Nether nether = new Nether(helper)) {
            ServerPlayer player = kit.outsider();
            BlockPos bed = nether.at.offset(1, 0, 1);
            nether.level.setBlockAndUpdate(bed, Blocks.BED.red().defaultBlockState());
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(Level.NETHER, bed, 0.0F, 0.0F), true), false);
            Teleports.reset();

            String refusal = Teleports.start(player, Teleports.Kind.HOME);
            helper.assertTrue(refusal == null, "/home was refused a bed in the Nether: " + refusal);
            helper.assertTrue(player.level() == nether.level, "/home left the player in " + player.level().dimension());
            helper.assertTrue(player.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(bed)) < 1.5, "The player did not arrive at the bed: " + player.position());

            bringBack(player, kit);
            nether.level.setBlockAndUpdate(bed, Blocks.AIR.defaultBlockState());
            refusal = Teleports.start(player, Teleports.Kind.HOME);
            helper.assertTrue(Text.get("teleport.no_bed").equals(refusal), "A bed that is gone was not refused: " + refusal);
            helper.assertTrue(player.level() == kit.level, "A refused /home moved the player");
            Teleports.reset();
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void aDimensionOffTheListIsRefusedBothWaysAndHomeStillWorks(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper); Knobs k = new Knobs(0, 0); Nether nether = new Nether(helper)) {
            ServerPlayer lord = kit.faction("Listed");
            kit.keep(lord);
            BlockPos bed = nether.at.offset(1, 0, 1);
            nether.level.setBlockAndUpdate(bed, Blocks.BED.red().defaultBlockState());
            lord.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(Level.NETHER, bed, 0.0F, 0.0F), true), false);
            Teleports.reset();
            k.knobs.teleportDimensions = new ArrayList<>(List.of("minecraft:overworld"));
            String closed = Text.get("teleport.other_dimension");

            String to = Teleports.start(lord, Teleports.Kind.HOME);
            helper.assertTrue(closed.equals(to), "A bed in a closed dimension was not refused: " + to);
            helper.assertTrue(lord.level() == kit.level, "A refused trip moved the Lord");

            nether.stand(lord);
            String from = Teleports.start(lord, Teleports.Kind.KEEP);
            helper.assertTrue(closed.equals(from), "Leaving a closed dimension was not refused: " + from);
            helper.assertTrue(lord.level() == nether.level, "A refused trip moved the Lord");
            helper.assertTrue(Text.get("teleport.other_dimension.short").equals(Teleports.option(lord, Teleports.Kind.SPAWN).why()),
                    "The book did not grey spawn from a closed dimension");

            // From a dungeon the refusal points the way out; every other dimension keeps the plain line. The gametest
            // server has no dungeon dimension, so the line is read by the dimension id the refusal uses.
            helper.assertTrue("No teleports in here. Use /dungeon exit or an Exit.".equals(Text.get(Teleports.otherDimension("pocketdungeons:instance_3"))),
                    "A trip out of a dungeon did not point to /dungeon exit");
            helper.assertTrue(closed.equals(Text.get(Teleports.otherDimension("minecraft:the_nether"))), "A closed dimension lost the plain line");
            bringBack(lord, kit);
            String same = Teleports.start(lord, Teleports.Kind.KEEP);
            helper.assertTrue(same == null, "A trip within a listed dimension was refused: " + same);
            Teleports.reset();
            helper.succeed();
        }
    }

    /**
     * Every other test here calls {@link Teleports#reset}, which would end this wait, so the waits that run across ticks
     * have a batch of their own and do not reset.
     */
    @GameTest(maxTicks = 100, environment = "charter-gametest:travel_wait")
    public void theWaitEndsInTheOtherDimensionAndCoolsDown(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        Nether nether = new Nether(helper);
        ServerPlayer player = kit.outsider();
        nether.stand(player);
        // Held for this tick only: tests run side by side and the wait is fixed when it starts.
        try (Knobs k = new Knobs(1, 0)) {
            helper.assertTrue(Teleports.start(player, Teleports.Kind.SPAWN) == null, "The trip did not start");
        }
        var bar = Teleports.bar(player);
        helper.assertTrue(bar != null, "The wait has no bar");
        helper.runAfterDelay(30, () -> {
            try {
                helper.assertTrue(!Teleports.waiting(player), "The wait never ended");
                helper.assertTrue(player.level() == kit.level, "The trip left the player in " + player.level().dimension());
                helper.assertTrue(bar.getPlayers().isEmpty(), "The bar stayed after the trip");
                String again = Teleports.start(player, Teleports.Kind.SPAWN);
                helper.assertTrue(again != null && again.contains("Wait"), "The cooldown did not follow the trip: " + again);
                helper.succeed();
            } finally {
                nether.close();
                kit.close();
            }
        });
    }

    @GameTest(maxTicks = 100, environment = "charter-gametest:travel_wait")
    public void changingDimensionAtTheSameCoordinatesCancelsTheWait(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        Nether nether = new Nether(helper);
        ServerPlayer player = kit.outsider();
        // The same x, y and z in both dimensions, so only the level tells them apart.
        kit.level.setBlockAndUpdate(nether.at.below(), Blocks.STONE.defaultBlockState());
        player.teleportTo(kit.level, nether.at.getX() + 0.5, nether.at.getY(), nether.at.getZ() + 0.5, Set.of(), 0.0F, 0.0F, true);
        try (Knobs k = new Knobs(1, 0)) {
            helper.assertTrue(Teleports.start(player, Teleports.Kind.SPAWN) == null, "The trip did not start");
        }
        nether.stand(player);
        helper.runAfterDelay(3, () -> {
            try {
                helper.assertTrue(!Teleports.waiting(player), "A change of dimension did not cancel the wait");
                helper.assertTrue(player.level() == nether.level, "The cancelled trip moved the player");
                bringBack(player, kit);
                helper.succeed();
            } finally {
                nether.close();
                kit.close();
            }
        });
    }
}
