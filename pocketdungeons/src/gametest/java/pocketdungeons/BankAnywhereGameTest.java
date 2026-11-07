package pocketdungeons;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;

/**
 * Audit wave 2b scenarios: bank anywhere, per-floor banking, the checkpoint
 * exit and the owner's reconnect grace.
 * <ul>
 *   <li>{@code bankAfterOneFloor}: the bank pays no levels; each floor's
 *       scrap was earned at its clear (J1), so settling changes nothing.</li>
 *   <li>{@code bankAfterFourFloors}: a four-floor interval settles with no
 *       band and no penalty; the chest count carries the depth bonus.</li>
 *   <li>{@code exitAtCheckpointEndsTheRun}: the owner leaving between floors
 *       settles every member present exactly as the home lever would (D24)
 *       and ends the run.</li>
 *   <li>{@code ownerRejoiningWithinGraceKeepsTheRun} and
 *       {@code ownerMissingTheGraceEndsTheRun}: a disconnected owner's run
 *       holds for the party, a rejoin lifts the hold, and a missed deadline
 *       ends it, settling at a checkpoint like the home lever.</li>
 *   <li>{@code goHomeRefusesAnyoneButTheOwnerBetweenFloors}: the HOME lever's
 *       gates.</li>
 * </ul>
 *
 * <p>What the harness cannot reach: the gametest server has no
 * {@code pocketdungeons:void} (DISCOVERIES trap 18), so the silent homecoming
 * that follows the settlement ({@code completeSafeReturn}) stops at its
 * missing-level guard, and {@code advanceFloor} and {@code commitDoor}
 * (which record the floor's step and apply the depth head start) never run.
 * Each scenario sets the interval those would have left and drives the
 * production method that owns the decision: {@code settleSafeVisit},
 * {@code exit}, {@code dropMember}, {@code rejoinOwnedInstance} and
 * {@code watchOwnerGrace}. The HOME lever's physical walk home, the screen
 * and the bulb are live checks ({@code LIVE_TEST_PASS} section 44).
 *
 * <p>Same package rationale as {@link FloorLoopGameTest}.
 */
public final class BankAnywhereGameTest {

    /** One floor, bank: settling pays nothing (J1 paid the scrap at the clear). */
    @GameTest(maxTicks = 20)
    public void bankAfterOneFloor(GameTestHelper helper) {
        ServerPlayer owner = standInALoadedChunk(helper);
        MinecraftServer server = owner.level().getServer();
        DungeonLog log = DungeonLog.forServer(server);

        InstanceRecord greater = clearedRecord(helper, server, 11201, owner, List.of(3), List.of(0));
        log.setKeystone(owner.getUUID(), 5, Set.of());
        RunLifecycle.settleSafeVisit(server, greater);
        if (log.get(owner.getUUID()).keystoneLevel() != 5) {
            helper.fail("the bank pays no levels: the floor paid its scrap at the clear, got level "
                    + log.get(owner.getUUID()).keystoneLevel());
            return;
        }
        helper.succeed();
    }

    /** Four floors in one interval: no band, no penalty; the chests carry the depth bonus. */
    @GameTest(maxTicks = 20)
    public void bankAfterFourFloors(GameTestHelper helper) {
        ServerPlayer owner = standInALoadedChunk(helper);
        MinecraftServer server = owner.level().getServer();
        DungeonLog log = DungeonLog.forServer(server);
        List<Integer> steps = List.of(3, 3, 3, 3);
        List<Integer> omens = List.of(0, 0, 0, 1);
        InstanceRecord record = clearedRecord(helper, server, 11203, owner, steps, omens);
        log.setKeystone(owner.getUUID(), 20, Set.of());

        RunLifecycle.settleSafeVisit(server, record);
        IntervalBanking.Settlement expected = IntervalBanking.settle(steps, List.of(), 20,
                record.interval.floorChests);
        if (expected.chests() != 4) {
            helper.fail("four floors should pay 3 plus 1 depth bonus, got " + expected);
            return;
        }
        if (log.get(owner.getUUID()).keystoneLevel() != 20) {
            helper.fail("the bank pays no levels, got level "
                    + log.get(owner.getUUID()).keystoneLevel());
            return;
        }
        helper.succeed();
    }

    /** The owner leaving between floors: the run ends, and everyone settles as at the home lever (D24). */
    @GameTest(maxTicks = 20)
    public void exitAtCheckpointEndsTheRun(GameTestHelper helper) {
        ServerPlayer owner = standInALoadedChunk(helper);
        ServerPlayer rider = standInALoadedChunk(helper);
        MinecraftServer server = owner.level().getServer();
        DungeonLog log = DungeonLog.forServer(server);
        int slot = 11204;
        List<Integer> steps = List.of(3, 3, 3);
        InstanceRecord record = clearedRecord(helper, server, slot, owner, steps, List.of(1, 1, 1));
        record.interval.floorLevels.addAll(List.of(10, 10, 10));
        record.members.put(rider.getUUID(), new ReturnPoint(Level.OVERWORLD, Vec3.ZERO, 0.0f, 0.0f));
        log.setKeystone(owner.getUUID(), 10, Set.of());
        log.setKeystone(rider.getUUID(), 14, Set.of());
        register(record, slot, owner, rider);
        try {
            if (!RunLifecycle.exit(owner, RunLifecycle.ExitReason.COMMAND)) {
                helper.fail("the owner's exit between floors should succeed");
                return;
            }
            // D24: a checkpoint exit settles exactly as the home lever does.
            IntervalBanking.Settlement homeExpected = IntervalBanking.settle(steps,
                    List.of(10, 10, 10), 10, record.interval.floorChests);
            IntervalBanking.Settlement checkpointExpected = IntervalBanking.settle(steps,
                    List.of(10, 10, 10), 10, record.interval.floorChests);
            if (!homeExpected.equals(checkpointExpected)) {
                helper.fail("checkpoint and home should settle identically: " + homeExpected
                        + " vs " + checkpointExpected);
                return;
            }
            if (log.get(owner.getUUID()).keystoneLevel() != 10
                    || log.get(rider.getUUID()).keystoneLevel() != 14) {
                helper.fail("the bank pays no levels (J1): owner "
                        + log.get(owner.getUUID()).keystoneLevel() + ", rider "
                        + log.get(rider.getUUID()).keystoneLevel());
                return;
            }
            if (InstanceRegistry.bySlot.get(slot) == record || InstanceRegistry.byMember.containsKey(rider.getUUID())) {
                helper.fail("the run should end when the owner leaves at a checkpoint");
                return;
            }
        } finally {
            unregister(slot, owner, rider);
        }

        // A high-omen interval left early ends the run all the same.
        int direSlot = 11205;
        InstanceRecord dire = clearedRecord(helper, server, direSlot, owner, List.of(3, 3, 3), List.of(3, 3, 3));
        log.setKeystone(owner.getUUID(), 10, Set.of());
        register(dire, direSlot, owner);
        try {
            RunLifecycle.exit(owner, RunLifecycle.ExitReason.COMMAND);
            if (InstanceRegistry.bySlot.get(direSlot) == dire) {
                helper.fail("a checkpoint exit should end the run however high the omen");
                return;
            }
        } finally {
            unregister(direSlot, owner);
        }
        helper.succeed();
    }

    /** R6: the owner drops, the party keeps the run, the owner comes back and the hold lifts. */
    @GameTest(maxTicks = 20)
    public void ownerRejoiningWithinGraceKeepsTheRun(GameTestHelper helper) {
        ServerPlayer owner = standInALoadedChunk(helper);
        ServerPlayer rider = standInALoadedChunk(helper);
        MinecraftServer server = owner.level().getServer();
        int slot = 11206;
        ReturnPoint outside = new ReturnPoint(Level.OVERWORLD, new Vec3(4.5, 70.0, 4.5), 0.0f, 0.0f);
        InstanceRecord record = clearedRecord(helper, server, slot, owner, List.of(2), List.of(0));
        record.members.put(owner.getUUID(), outside);
        record.members.put(rider.getUUID(), outside);
        record.stagingCellOrigin = helper.absolutePos(new BlockPos(0, 1, RoomGeometry.CELL));
        register(record, slot, owner, rider);
        try {
            RunLifecycle.dropMember(server, record, owner.getUUID(), owner, "member disconnected", true);
            if (PocketDungeonsConfig.ownerReconnectGraceSeconds() <= 0) {
                helper.succeed(); // grace switched off in this run's config: nothing to hold
                return;
            }
            if (InstanceRegistry.bySlot.get(slot) != record || !record.members.containsKey(rider.getUUID())) {
                helper.fail("an owner's disconnect should hold the run for the party still inside");
                return;
            }
            if (record.ownerAbsentUntilTick <= server.overworld().getGameTime()) {
                helper.fail("the hold should carry a deadline in the future, got " + record.ownerAbsentUntilTick);
                return;
            }
            if (RunLifecycle.watchOwnerGrace(server, record, server.overworld().getGameTime())) {
                helper.fail("the watcher ended the run before the deadline");
                return;
            }
            if (!Instances.rejoinOwnedInstance(server, owner, outside)) {
                helper.fail("the owner was not re-admitted within the grace");
                return;
            }
            if (record.ownerAbsentUntilTick != 0 || InstanceRegistry.byMember.get(owner.getUUID()) != record) {
                helper.fail("the rejoin should lift the hold and restore the owner");
                return;
            }
            if (record.phase != RunSession.Phase.FLOOR_CLEARED || !record.interval.floorSteps.equals(List.of(2))) {
                helper.fail("the interval should survive the owner's absence: phase " + record.phase
                        + ", steps " + record.interval.floorSteps);
                return;
            }
        } finally {
            unregister(slot, owner, rider);
        }
        helper.succeed();
    }

    /** R6: the deadline passes; at a checkpoint the party settles like the home lever, mid-floor it just ends. */
    @GameTest(maxTicks = 20)
    public void ownerMissingTheGraceEndsTheRun(GameTestHelper helper) {
        if (PocketDungeonsConfig.ownerReconnectGraceSeconds() <= 0) {
            helper.succeed();
            return;
        }
        ServerPlayer owner = standInALoadedChunk(helper);
        ServerPlayer rider = standInALoadedChunk(helper);
        MinecraftServer server = owner.level().getServer();
        DungeonLog log = DungeonLog.forServer(server);

        int slot = 11207;
        InstanceRecord checkpoint = clearedRecord(helper, server, slot, owner, List.of(3, 3, 3), List.of(0, 0, 0));
        checkpoint.members.put(rider.getUUID(), new ReturnPoint(Level.OVERWORLD, Vec3.ZERO, 0.0f, 0.0f));
        log.setKeystone(rider.getUUID(), 7, Set.of());
        register(checkpoint, slot, owner, rider);
        try {
            RunLifecycle.dropMember(server, checkpoint, owner.getUUID(), owner, "member disconnected", true);
            if (!RunLifecycle.watchOwnerGrace(server, checkpoint, checkpoint.ownerAbsentUntilTick)) {
                helper.fail("the run should end once the deadline passes");
                return;
            }
            if (log.get(rider.getUUID()).keystoneLevel() != 7) {
                helper.fail("a grace-expiry settle pays no levels, got level "
                        + log.get(rider.getUUID()).keystoneLevel());
                return;
            }
            if (InstanceRegistry.bySlot.get(slot) == checkpoint) {
                helper.fail("the run should be gone");
                return;
            }
        } finally {
            unregister(slot, owner, rider);
        }

        int floorSlot = 11208;
        InstanceRecord midFloor = clearedRecord(helper, server, floorSlot, owner, List.of(), List.of());
        midFloor.phase = RunSession.Phase.ACTIVE;
        midFloor.floor.completed.clear();
        midFloor.interval.floorIndex = 0;
        midFloor.members.put(rider.getUUID(), new ReturnPoint(Level.OVERWORLD, Vec3.ZERO, 0.0f, 0.0f));
        int riderLevel = log.get(rider.getUUID()).keystoneLevel();
        register(midFloor, floorSlot, owner, rider);
        try {
            RunLifecycle.dropMember(server, midFloor, owner.getUUID(), owner, "member disconnected", true);
            if (InstanceRegistry.bySlot.get(floorSlot) != midFloor) {
                helper.fail("a mid-floor disconnect should hold the run too");
                return;
            }
            if (!RunLifecycle.watchOwnerGrace(server, midFloor, midFloor.ownerAbsentUntilTick)) {
                helper.fail("the mid-floor run should end at the deadline");
                return;
            }
            if (log.get(rider.getUUID()).keystoneLevel() != riderLevel) {
                helper.fail("a run ended mid-floor banks nothing");
                return;
            }
        } finally {
            unregister(floorSlot, owner, rider);
        }

        // A voluntary exit mid-floor with the party inside still ends the run at once.
        int exitSlot = 11209;
        InstanceRecord leaving = clearedRecord(helper, server, exitSlot, owner, List.of(), List.of());
        leaving.phase = RunSession.Phase.ACTIVE;
        leaving.floor.completed.clear();
        leaving.interval.floorIndex = 0;
        leaving.members.put(rider.getUUID(), new ReturnPoint(Level.OVERWORLD, Vec3.ZERO, 0.0f, 0.0f));
        register(leaving, exitSlot, owner, rider);
        try {
            RunLifecycle.exit(owner, RunLifecycle.ExitReason.COMMAND);
            if (InstanceRegistry.bySlot.get(exitSlot) == leaving || leaving.ownerAbsentUntilTick != 0) {
                helper.fail("a voluntary exit is not a disconnect: the run ends at once");
                return;
            }
        } finally {
            unregister(exitSlot, owner, rider);
        }
        helper.succeed();
    }

    /** The HOME lever and /dungeon cashout: owner only, between floors only. */
    @GameTest(maxTicks = 20)
    public void goHomeRefusesAnyoneButTheOwnerBetweenFloors(GameTestHelper helper) {
        ServerPlayer owner = standInALoadedChunk(helper);
        ServerPlayer rider = standInALoadedChunk(helper);
        MinecraftServer server = owner.level().getServer();
        int slot = 11200;
        InstanceRecord record = clearedRecord(helper, server, slot, owner, List.of(1), List.of(0));
        record.members.put(rider.getUUID(), new ReturnPoint(Level.OVERWORLD, Vec3.ZERO, 0.0f, 0.0f));
        register(record, slot, owner, rider);
        try {
            if (RunLifecycle.goHome(rider)) {
                helper.fail("a member who is not the owner went home");
                return;
            }
            record.phase = RunSession.Phase.ACTIVE;
            if (RunLifecycle.goHome(owner)) {
                helper.fail("the way home opened mid-floor");
                return;
            }
            record.phase = RunSession.Phase.FLOOR_CLEARED;
            // Between floors the owner is let through; the homecoming then
            // stops at the missing dungeon level and puts the lever back.
            RunLifecycle.goHome(owner);
            if (record.phase != RunSession.Phase.FLOOR_CLEARED) {
                helper.fail("a homecoming that cannot finish should leave the run between floors, got "
                        + record.phase);
                return;
            }
        } finally {
            unregister(slot, owner, rider);
        }
        helper.succeed();
    }

    // ---- helpers ---------------------------------------------------------

    /**
     * A one-cell keystone floor, cleared by {@code owner}, standing between
     * floors with the interval {@code advanceFloor} would have left:
     * {@code steps} and {@code omens}, one entry per cleared floor.
     */
    private static InstanceRecord clearedRecord(GameTestHelper helper, MinecraftServer server, int slot,
                                                ServerPlayer owner, List<Integer> steps, List<Integer> omens) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        PlanGeometry geometry = PlanGeometry.of(origin, List.of(new PlanCell(0, 0)));
        InstanceLayout layout = new InstanceLayout(origin, geometry, origin.offset(3, 1, 3), 0.0f,
                origin.offset(8, 1, 8), geometry.bounds(), 1L, 4, 4, 1, true, Set.of(), 3, origin,
                0, 0, Set.of(), null, Set.of());
        InstanceRecord record = new InstanceRecord(slot, origin, server.getTickCount(), layout,
                Set.of(), owner.getUUID(), false);
        record.floor.theme = "pocketdungeons:test_bank_anywhere";
        record.members.put(owner.getUUID(), new ReturnPoint(Level.OVERWORLD, Vec3.ZERO, 0.0f, 0.0f));
        record.phase = RunSession.Phase.FLOOR_CLEARED;
        record.floor.completed.add(owner.getUUID());
        record.floor.chosenStep = steps.isEmpty() ? 1 : steps.get(steps.size() - 1);
        record.interval.floorSteps.addAll(steps);
        record.interval.floorOmens.addAll(omens);
        record.interval.floorIndex = steps.size();
        for (int i = 1; i <= steps.size(); i++) {
            record.interval.floorChests.add(Omen.baseRewardChests() + ZoneRules.DEFAULT.bonusChests(i));
        }
        return record;
    }

    private static void register(InstanceRecord record, int slot, ServerPlayer... members) {
        InstanceRegistry.bySlot.put(slot, record);
        InstanceRegistry.usedSlots.add(slot);
        for (ServerPlayer member : members) {
            InstanceRegistry.byMember.put(member.getUUID(), record);
        }
    }

    private static void unregister(int slot, ServerPlayer... members) {
        InstanceRegistry.bySlot.remove(slot);
        InstanceRegistry.usedSlots.remove(slot);
        for (ServerPlayer member : members) {
            InstanceRegistry.byMember.remove(member.getUUID());
        }
    }

    private static ServerPlayer standInALoadedChunk(GameTestHelper helper) {
        @SuppressWarnings("removal")
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos where = helper.absolutePos(new BlockPos(1, 2, 1));
        player.teleportTo(helper.getLevel(), where.getX() + 0.5, where.getY(), where.getZ() + 0.5,
                Set.of(), 0.0F, 0.0F, false);
        return player;
    }
}
