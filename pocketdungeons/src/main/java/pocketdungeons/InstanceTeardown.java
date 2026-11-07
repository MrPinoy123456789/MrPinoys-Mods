package pocketdungeons;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Ends a run: purge, and the tick-spread block clear it funnels into.
 * Fourth of {@code Instances}' six M9 C3 extractions; it was already its own
 * async state machine ({@link PendingClear}) before this move, which is what
 * made it a clean cut.
 *
 * <p>Calls back into {@code Instances} for two run-lifecycle side effects that
 * stay there ({@link Instances#eject}, {@link Instances#sendToWorldSpawn}) and
 * into {@code RunLifecycle} for two more that moved there in the same M9 C3
 * pass ({@link RunLifecycle#saveRoomIfOwner}, {@link RunLifecycle#returnKeystone}),
 * all four opened from {@code private} to package-visible for exactly this.
 */
final class InstanceTeardown {

    /** Teardowns still writing air. A slot stays allocated until its clear lands. */
    private static final List<PendingClear> pendingClears = new ArrayList<>();

    /**
     * The level teardowns write to in place of the dungeon dimension, for a
     * gametest (whose server has no dungeon dimension) that tears down cells it
     * stamped in its own level. Set and cleared within one synchronous test
     * body, so no tick ever sees it; {@code null} everywhere else.
     */
    static ServerLevel levelForTesting;

    private InstanceTeardown() {}

    private static ServerLevel dungeonLevel(MinecraftServer server) {
        return levelForTesting != null ? levelForTesting : server.getLevel(PocketDungeonsMod.DUNGEON_LEVEL);
    }

    /**
     * M25: tears down every live Pocket2 child of {@code record} before the
     * parent itself is handled. A child never survives its parent: the pocket's
     * door lives in the parent's geometry, so a parent teardown makes the
     * return point meaningless and the child must close with it.
     */
    private static void purgeChildren(MinecraftServer server, InstanceRecord record, String reason) {
        for (InstanceRecord child : new ArrayList<>(InstanceRegistry.bySlot.values())) {
            if (child.parentSlot == record.slot) {
                purge(server, child, "parent torn down: " + reason);
            }
        }
    }

    static void purge(MinecraftServer server, InstanceRecord record, String reason) {
        purge(server, record, reason, null);
    }

    /**
     * (M63) The recoverable record for a teardown whose last-chance room save
     * did not land.
     *
     * <p>The teardown still proceeds. There is no version of this where the
     * cell is kept: the run is over, the members have been ejected, and holding
     * the slot open for a save that has already failed leaks the slot the way
     * {@link #abandonClears} exists to prevent. What the operator gets instead
     * is this line naming the owner, plus the guarantee that
     * {@link RoomStore#save} leaves the previously saved room untouched when it
     * fails, so {@code /dungeon admin baserestore} still has somewhere to
     * recover from. What is lost is at most this run's decorating, never the
     * room.
     */
    private static void warnRoomNotSaved(InstanceRecord record, String reason) {
        PocketDungeonsMod.LOG.error("Could not save {}'s room before tearing down slot {} ({}); "
                        + "their previously saved room is still on disk and is what they will get "
                        + "on re-entry. Changes made during this run are lost.",
                record.owner, record.slot, reason);
    }

    static void purge(MinecraftServer server, InstanceRecord record,
                      String reason, UUID excludeFromStraySweep) {
        // Set before a single member is ejected: see InstanceRecord.tearingDown.
        record.tearingDown = true;
        // M25: a Pocket2 child dies with its parent. Purged first so the
        // child's members are returned to the door while the parent still
        // exists to receive them.
        purgeChildren(server, record, reason);
        // Safety net: eject has almost certainly saved already, but this is
        // the last chance to read the room.
        // Synchronous because teardown (below) queues a PendingClear that
        // will erase the room cell; a deferred save could race with it
        // (PD-8).
        ServerLevel purgeLevel = dungeonLevel(server);
        if (purgeLevel != null
                && !RunLifecycle.saveRoomIfOwnerSync(purgeLevel, server, record, record.owner)) {
            warnRoomNotSaved(record, reason);
        }
        // Every cell the instance has standing, captured before any field is
        // nulled: the room, the staging room, a preview, the floor, liminal
        // cells and homecoming leftovers. The teardown clears exactly these
        // and releases exactly their tickets.
        List<BlockPos> cells = new ArrayList<>(record.liveCells());
        // PD-34: null the room origin on the record itself. The member loop
        // right after this calls Instances.eject, which calls the deferred
        // RunLifecycle.saveRoomIfOwner; with roomCellOrigin still set, that
        // deferred save used to fire on a later tick and race the PendingClear
        // queued at the end of this method, overwriting the good synchronous
        // save above with a partially (or fully) cleared room. Both
        // saveRoomIfOwner and saveRoomIfOwnerSync already no-op on a null
        // roomCellOrigin, so this alone closes the race.
        record.roomCellOrigin = null;
        record.stagingCellOrigin = null;
        for (UUID member : new ArrayList<>(record.members.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player != null) {
                PlaytestJournal.hintLeave(member, "purge", record);
                Instances.eject(server, record, player);
                player.sendSystemMessage(Component.literal("Your dungeon has closed.")
                        .withStyle(ChatFormatting.GRAY));
            } else {
                // M43.2: detach handles onPad too, which this branch used to
                // miss.
                Instances.detach(server, record, member, null);
            }
            // U8 Stage 1: a purge, a shutdown or a crash is the server's fault and
            // never costs anything.
            RunLifecycle.returnKeystone(server, record, member, player, Keystones.Outcome.NO_CHANGE);
        }
        // Dungeon Storage belongs to its player and stays where it is. Only a live run that
        // still holds the old per-run storage moves it into the new one.
        RunStorage.migrateLegacy(server, record);
        OmenBar.close(record);
        if (record.untimed) {
            PocketDungeonsMod.LOG.info("UNTIMED dungeon in slot {} closed ({}), after {}s",
                    record.slot, reason,
                    (server.overworld().getGameTime() - record.createdAtTick) / 20L);
        }
        InstanceRegistry.bySlot.remove(record.slot);
        teardown(server, record.slot, record.origin, record.layout, reason, excludeFromStraySweep, cells, record.hollow);
    }

    /**
     * PD-201: drops every subsystem's state that is keyed by one cell's origin. A teardown calls it for
     * every cell it clears, and so does {@link Instances#clearCells}, which is how a floor ends; before,
     * only the teardown did, so a finished floor's locks, triggers and ordeals outlived its cells.
     * {@code CellStateForgetTest} fails if a cell-keyed {@code clear(BlockPos)} is added and not called here.
     */
    static void forgetCellState(BlockPos cellOrigin) {
        Locks.clear(cellOrigin);
        AltarOffering.clear(cellOrigin);
        PressureSources.clear(cellOrigin);
        Ordeals.clear(cellOrigin);
        HostileWolves.clear(cellOrigin);
        KennelSpecs.clear(cellOrigin);
        CreepingBricks.clear(cellOrigin);
        // Owner ask 2026-10-19: telegraphed area attacks die with their cell unspent.
        AoETelegraph.clear(cellOrigin);
        MineGuardianQueen.clear(cellOrigin);
        MineGuardianCoffins.clear(cellOrigin);
        MineGuardianSentry.clear(cellOrigin);
        MineGuardianForeman.clear(cellOrigin);
        MineGuardianFrost.clear(cellOrigin);
    }

    static void teardown(MinecraftServer server, int slot, BlockPos origin,
                         InstanceLayout layout, String reason) {
        teardown(server, slot, origin, layout, reason, null, List.of());
    }

    /**
     * Starts a teardown: evict strays now, queue the block clear, and release the
     * slot only once that clear has finished.
     *
     * <p>M0 cleared 7,168 blocks inline. A procedural layout is several times that
     * and a worst-case footprint is far more, so the clear is now spread across
     * ticks under a global budget. Three consequences, all deliberate:
     *
     * <ul>
     *   <li><strong>The slot is not returned to the free-list here.</strong> It
     *       goes back when the clear completes. Returning it immediately would let
     *       the next {@code /dungeon} be handed a slot still half-full of the last
     *       dungeon -- which is only survivable while clearing is instant.</li>
     *   <li><strong>Force-load tickets are released on completion too.</strong>
     *       The chunks have to stay loaded while the clear runs or the writes are
     *       silently dropped, the same trap section 8.2 flags for stamping.</li>
     *   <li><strong>The stray sweep still runs immediately</strong>, keeping its
     *       {@code excludeFromStraySweep} contract exactly as M0's disconnect fix
     *       left it. Nothing about that may be disturbed by the queueing.</li>
     * </ul>
     */
    static void teardown(MinecraftServer server, int slot, BlockPos origin,
                         InstanceLayout layout, String reason, UUID excludeFromStraySweep,
                         Collection<BlockPos> extraCells) {
        teardown(server, slot, origin, layout, reason, excludeFromStraySweep, extraCells, null);
    }

    /** As above, for a Hollow, whose blocks are walked from its shape: see {@link PendingClear#hollow}. */
    static void teardown(MinecraftServer server, int slot, BlockPos origin,
                         InstanceLayout layout, String reason, UUID excludeFromStraySweep,
                         Collection<BlockPos> extraCells, HollowPlace hollow) {
        // Every cell to clear: the layout's (or, with no layout, the widest
        // footprint a slot may hold) plus the cells standing outside it, each
        // once. A purge passes everything the instance has standing.
        Set<BlockPos> cellSet = new LinkedHashSet<>(layout != null
                ? layout.geometry().cellOrigins()
                : InstanceRegistry.maximalCellOrigins(origin));
        cellSet.addAll(extraCells);
        List<BlockPos> cellOrigins = new ArrayList<>(cellSet);

        // The cell-keyed subsystems go first: they hold positions in a dungeon
        // that is about to stop existing, and neither can tell a torn-down cell
        // from a cell whose player has simply walked away.
        for (BlockPos cellOrigin : cellOrigins) {
            forgetCellState(cellOrigin);
        }

        ServerLevel level = dungeonLevel(server);
        // Dungeon structure W7a: no capstone fight state or Warden outlives its instance.
        CapstoneFights.teardown(level, slot, layout);
        if (level == null) {
            InstanceRegistry.usedSlots.remove(slot);
            PocketDungeonsMod.LOG.info("Closed dungeon slot {} ({})", slot, reason);
            return;
        }

        // One in-flight clear per slot. Without this guard, an operator purging
        // the same slot twice while the first clear is still running (the tick
        // spread means that window is now seconds, not one tick) queues a second
        // PendingClear -- and when the *first* one finishes and frees the slot for
        // reuse, the second keeps running and silently overwrites whatever new
        // instance just got allocated there with air. The stray sweep below is
        // idempotent (nothing to evict a second time, since the first teardown
        // already emptied record.members before this was ever reachable again),
        // so skipping the rest of a duplicate call loses nothing.
        if (isClearing(slot)) {
            PocketDungeonsMod.LOG.warn(
                    "Slot {} already has a clear in progress; ignoring duplicate teardown ({})",
                    slot, reason);
            return;
        }

        // An unknown layout means a slot allocated without a record ever being
        // registered. Its cells above are the maximum footprint a layout is
        // allowed to occupy rather than a guess: it is bounded by the span
        // budget, it stays well inside the slot pitch, and the tick budget
        // makes the extra volume cheap.
        AABB bounds = layout != null ? layout.bounds() : InstanceRegistry.maximalBounds(origin);
        int storyReach = RoomGeometry.storyOffset(RoomGeometry.MAX_SPAN_Y);
        for (BlockPos cellOrigin : cellOrigins) {
            bounds = bounds.minmax(CellGeometry.cellBounds(cellOrigin).expandTowards(0, -storyReach, 0));
        }

        // Never clear a slot with someone inside (section 12) -- except the
        // member this teardown was triggered for leaving, whose entity may
        // still be physically present for a disconnecting player. Teleporting
        // them here, mid-disconnect, is what causes the "Loading terrain..."
        // hang on their next login -- their own connection handles their exit.
        List<ServerPlayer> inside = level.getEntitiesOfClass(ServerPlayer.class, bounds);
        for (ServerPlayer stray : inside) {
            if (excludeFromStraySweep != null && stray.getUUID().equals(excludeFromStraySweep)) {
                continue;
            }
            Instances.sendToWorldSpawn(server, stray);
        }

        pendingClears.add(new PendingClear(slot, bounds, cellOrigins, reason, hollow));
    }

    /**
     * (M63) Queues a clear without standing up an {@link InstanceRecord} or a
     * real dungeon, so {@code TeardownGameTest} can drive
     * {@link #processClears} and {@link #drainClears} on a gametest server,
     * which never has {@code pocketdungeons:void} (DISCOVERIES trap 18).
     *
     * <p>The seam is the queue, not the behaviour: what these two build is a
     * {@link PendingClear} identical to the one {@link #purge} builds, so the
     * slot-release path under test is the production one.
     */
    static void enqueueClearForTesting(int slot, AABB bounds, List<BlockPos> cellOrigins, String reason) {
        pendingClears.add(new PendingClear(slot, bounds, cellOrigins, reason, null));
    }

    /** (M63) How many clears are still queued. See {@link #enqueueClearForTesting}. */
    static int pendingClearCountForTesting() {
        return pendingClears.size();
    }

    static boolean isClearing(int slot) {
        for (PendingClear clear : pendingClears) {
            if (clear.slot == slot) {
                return true;
            }
        }
        return false;
    }

    /**
     * Drains the clear queue under one global per-tick block budget, so several
     * simultaneous teardowns share it rather than stacking -- the same reasoning
     * section 8.3 applies to stamping.
     */
    static void processClears(MinecraftServer server) {
        if (pendingClears.isEmpty()) {
            return;
        }
        ServerLevel level = dungeonLevel(server);
        if (level == null) {
            abandonClears("the dungeon level is not loaded");
            return;
        }

        int budget = PocketDungeonsConfig.clearBlocksPerTick();
        Iterator<PendingClear> it = pendingClears.iterator();
        while (it.hasNext() && budget > 0) {
            PendingClear clear = it.next();
            budget -= clear.advance(level, budget);
            if (clear.done()) {
                finishClear(server, level, clear);
                it.remove();
            }
        }
    }

    private static void finishClear(MinecraftServer server, ServerLevel level, PendingClear clear) {
        // Sweep after clearing, not before: anything the clear itself shakes
        // loose has to be caught too, or it outlives the instance.
        for (Entity entity : level.getEntitiesOfClass(
                Entity.class, clear.bounds, e -> !(e instanceof ServerPlayer) && !LemonBridge.isPart(e))) {
            entity.discard();
        }
        for (BlockPos cellOrigin : clear.cellOrigins) {
            level.setChunkForced(cellOrigin.getX() >> 4, cellOrigin.getZ() >> 4, false);
        }
        InstanceRegistry.usedSlots.remove(clear.slot);
        PocketDungeonsMod.LOG.info("Closed dungeon slot {} ({})", clear.slot, clear.reason);
    }

    /**
     * Gives up on every queued clear, releasing the slots they were holding.
     *
     * <p>M63: dropping the block-writing work when there is no level to write
     * it into is correct, but dropping the bookkeeping with it is not. A
     * {@code PendingClear} is the only thing that ever removes its slot from
     * {@link InstanceRegistry#usedSlots}, so a queue cleared without this leaks
     * one slot per abandoned teardown, permanently:
     * {@link InstanceRegistry#allocateSlot} walks past a slot that no live
     * instance owns and no future teardown will ever free. The blocks are
     * unreachable anyway once the level is gone, so releasing the slot costs
     * nothing and is the only outcome that leaves the registry honest.
     */
    private static void abandonClears(String why) {
        for (PendingClear clear : pendingClears) {
            InstanceRegistry.usedSlots.remove(clear.slot);
            PocketDungeonsMod.LOG.warn("Abandoned the clear for dungeon slot {} ({}): {}; "
                    + "the slot has been released", clear.slot, clear.reason, why);
        }
        pendingClears.clear();
    }

    /** Runs every queued clear to completion at once, ignoring the tick budget. */
    static void drainClears(MinecraftServer server) {
        ServerLevel level = dungeonLevel(server);
        if (level == null) {
            abandonClears("the dungeon level is not loaded");
            return;
        }
        for (PendingClear clear : new ArrayList<>(pendingClears)) {
            while (!clear.done()) {
                clear.advance(level, Integer.MAX_VALUE);
            }
            finishClear(server, level, clear);
        }
        pendingClears.clear();
    }

    /**
     * Programmatic clear of one instance, walked cell by cell across ticks.
     * {@code /fill} is unusable here -- 32,768 blocks per command (section 12).
     */
    private static final class PendingClear {
        private static final BlockState AIR = Blocks.AIR.defaultBlockState();

        final int slot;
        final AABB bounds;
        final List<BlockPos> cellOrigins;
        final String reason;
        /** A Hollow reaches far below a cell, so it is walked from its own shape, not cell by cell. */
        final HollowPlace hollow;

        private int cell;
        private int index;

        PendingClear(int slot, AABB bounds, List<BlockPos> cellOrigins, String reason, HollowPlace hollow) {
            this.slot = slot;
            this.bounds = bounds;
            this.cellOrigins = cellOrigins;
            this.reason = reason;
            this.hollow = hollow;
        }

        boolean done() {
            return hollow != null ? index >= hollow.shape().kinds.length : cell >= cellOrigins.size();
        }

        /** Writes at most {@code budget} blocks; returns how many it actually wrote. */
        int advance(ServerLevel level, int budget) {
            if (hollow != null) {
                return advanceHollow(level, budget);
            }
            // Clear the cell plus the one-block bedrock envelope (T2.3) around it:
            // sub-floor, over-ceiling, and the outer wall ring. Shared faces between
            // adjacent cells are cleared twice, which is harmless and cheaper than
            // computing the outer hull of the whole geometry.
            // M61: the clear also reaches below any lower story a cell may own.
            // Over-clearing a single-story cell is harmless: the extra volume is
            // dungeon void (air or bedrock this stamp placed).
            final int maxOffset = RoomGeometry.storyOffset(RoomGeometry.MAX_SPAN_Y);
            final int sizeX = RoomGeometry.CELL + 2;
            final int sizeY = RoomGeometry.CEILING_Y + 3 + maxOffset;
            final int sizeZ = RoomGeometry.CELL + 2;
            final int cellVolume = sizeX * sizeY * sizeZ;
            int written = 0;
            while (written < budget && cell < cellOrigins.size()) {
                BlockPos origin = cellOrigins.get(cell);
                int x = index / (sizeY * sizeZ);
                int rest = index % (sizeY * sizeZ);
                int z = rest / sizeY;
                int y = rest % sizeY;
                RoomBuilder.set(level, origin.offset(x - 1, y - 1 - maxOffset, z - 1), AIR);
                written++;
                if (++index >= cellVolume) {
                    index = 0;
                    cell++;
                }
            }
            return written;
        }

        /** Clears the shape's cells. Each cell looked at spends a little budget, so a scan cannot hog a tick. */
        private int advanceHollow(ServerLevel level, int budget) {
            byte[] kinds = hollow.shape().kinds;
            int spent = 0;
            int sideX = HollowShape.SIZE_X;
            int sideZ = HollowShape.SIZE_Z;
            while (spent < budget && index < kinds.length) {
                if (kinds[index] != HollowShape.VOID) {
                    int rest = index / sideX;
                    BlockPos pos = hollow.world(index % sideX, rest / sideZ, rest % sideZ);
                    if (!level.getBlockState(pos).isAir()) {
                        RoomBuilder.set(level, pos, AIR);
                        spent += 8;
                    }
                    spent++;
                }
                index++;
            }
            return Math.max(1, spent / 8);
        }
    }

    // ---- live cells: clears, envelopes and tickets ---------------------------

    /**
     * Clears one cell and the one-block margin around it -- the margin is where
     * the bedrock envelope lives, so a clear that stopped at the cell wall would
     * leave the shell standing.
     *
     * <p>{@code keepCells} are cell origins whose own 16x16 volume must survive.
     * That margin is not empty space: offset {@code CELL} from one cell origin is
     * the <em>neighbouring</em> cell's local 0 -- its wall column. Clearing it
     * unconditionally erases a live neighbour's entire wall, leaving only
     * whatever is written back afterwards (a resealed door slot reads as an
     * inside-out wall: stone exactly where the doorway was, air everywhere
     * else). Any cell that is still standing when this runs has to be named
     * here.
     *
     * <p>A kept cell's own bedrock is kept with it where the margin reaches
     * it outside this cell: its over-ceiling row along the seam and the two
     * ring columns at either end of the seam. Its ring on the face towards
     * this cell sits in this cell's wall column and goes with the clear;
     * {@link #clearCells} puts it back.
     */
    static void clearCellSync(ServerLevel level, BlockPos origin, List<BlockPos> keepCells) {
        // M61: clear below any lower story a cell may own. Over-clearing a
        // single-story cell is harmless: the extra volume is dungeon void.
        int maxOffset = RoomGeometry.storyOffset(RoomGeometry.MAX_SPAN_Y);
        for (int x = -1; x <= RoomGeometry.CELL; x++) {
            for (int y = -1 - maxOffset; y <= RoomGeometry.CEILING_Y + 1; y++) {
                for (int z = -1; z <= RoomGeometry.CELL; z++) {
                    BlockPos pos = origin.offset(x, y, z);
                    boolean ownFootprint = x >= 0 && x < RoomGeometry.CELL && z >= 0 && z < RoomGeometry.CELL;
                    if (ownFootprint ? CellGeometry.insideAnyCell(pos, keepCells)
                            : CellGeometry.inAnyShell(pos, keepCells)) {
                        continue;
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS
                                    | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS);
                }
            }
        }
        AABB bounds = new AABB(origin.getX() - 1, origin.getY() - 1 - maxOffset, origin.getZ() - 1,
                origin.getX() + RoomGeometry.CELL + 1, origin.getY() + RoomGeometry.CEILING_Y + 2,
                origin.getZ() + RoomGeometry.CELL + 1);
        for (Entity entity : level.getEntitiesOfClass(Entity.class, bounds,
                e -> !(e instanceof ServerPlayer) && !LemonBridge.isPart(e)
                        && !CellGeometry.insideAnyCell(e.blockPosition(), keepCells))) {
            entity.discard();
        }
    }

    /**
     * Clears {@code cells} of {@code record}'s instance with every other cell
     * it has standing kept, puts each kept neighbour's bedrock back on the face
     * that looked into a cleared cell, and releases the cleared cells' tickets.
     *
     * <p>What a kept neighbour's doorway on that face becomes is the caller's
     * call: sealed when nothing will stand there again, left open when a cell
     * is about to be stamped in the cleared spot. Either way the ring means a
     * doorway left open shows bedrock, never the void.
     */
    static void clearCells(ServerLevel level, InstanceRecord record, Collection<BlockPos> cells) {
        Set<BlockPos> clearing = new LinkedHashSet<>(cells);
        List<BlockPos> keep = new ArrayList<>(record.liveCells());
        keep.removeAll(clearing);
        for (BlockPos cell : clearing) {
            clearCellSync(level, cell, keep);
            forgetCellState(cell);
        }
        for (BlockPos kept : keep) {
            for (DoorMask.Direction face : DoorMask.Direction.values()) {
                if (clearing.contains(CellGeometry.offsetInDirection(kept, face, RoomGeometry.CELL))) {
                    BedrockEnvelope.applyFace(level, kept, face, storyDepth(record, kept));
                }
            }
        }
        releaseCells(level, clearing, keep);
    }

    /**
     * How far below its floor a cell's ring has to reach: the layout's deepest
     * lower story for one of its cells, nothing for a staging room or a room.
     */
    private static int storyDepth(InstanceRecord record, BlockPos cell) {
        if (record.layout != null && record.layout.geometry() != null
                && record.layout.geometry().cellOrigins().contains(cell)) {
            return record.layout.geometry().storyFloorOffset();
        }
        return 0;
    }

    /**
     * The sides of {@code origin} where another cell of the instance already
     * stands. An envelope applied to {@code origin} has to leave these off: its
     * ring would land in that neighbour's wall column and replace it.
     */
    static Set<DoorMask.Direction> standingSides(InstanceRecord record, BlockPos origin) {
        Set<BlockPos> live = record.liveCells();
        Set<DoorMask.Direction> sides = new HashSet<>();
        for (DoorMask.Direction face : DoorMask.Direction.values()) {
            BlockPos beside = CellGeometry.offsetInDirection(origin, face, RoomGeometry.CELL);
            if (!beside.equals(origin) && live.contains(beside)) {
                sides.add(face);
            }
        }
        return sides;
    }

    /** Force-loads the chunk under a cell about to be stamped: writes to an unloaded chunk are dropped. */
    static void holdCell(ServerLevel level, BlockPos cell) {
        level.setChunkForced(cell.getX() >> 4, cell.getZ() >> 4, true);
    }

    /**
     * Drops the force-load ticket under each of {@code cleared}, unless one of
     * {@code stillLive} sits in the same chunk. A ticket is a flag per chunk,
     * not a count, so releasing a chunk a live cell still needs would release
     * it for that cell too. A cell is exactly one chunk ({@link PlanGeometry}).
     */
    static void releaseCells(ServerLevel level, Collection<BlockPos> cleared, Collection<BlockPos> stillLive) {
        Set<ChunkPos> held = new HashSet<>();
        for (BlockPos cell : stillLive) {
            held.add(new ChunkPos(cell.getX() >> 4, cell.getZ() >> 4));
        }
        for (BlockPos cell : cleared) {
            if (!held.contains(new ChunkPos(cell.getX() >> 4, cell.getZ() >> 4))) {
                level.setChunkForced(cell.getX() >> 4, cell.getZ() >> 4, false);
            }
        }
    }
}
