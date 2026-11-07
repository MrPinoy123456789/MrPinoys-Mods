package pocketdungeons;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * The wild life of a Hollow (decision 2026-11-06): built from a lodestone, and alive across a restart. A room dungeon is
 * memory only, but "come back with the right gear" fails if a deploy wipes the cave, so a Hollow saves its slot and seed on
 * the lodestone. Its shape is pure from the seed, and the world keeps its blocks, spawners and whatever players built.
 *
 * <p>Boot order matters. {@link WildStore} loads first and leaves a saved Hollow's phase alone; the boot reconcile skips
 * its slot ({@link #isSaved}); and this adopts it once the offerings have loaded, which is why {@link #register} comes
 * after {@link WildDungeons#register}.
 */
final class HollowRun {

    private HollowRun() {}

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(HollowRun::adoptAll);
    }

    /**
     * Opens a Hollow for an operator: a lodestone that stands nowhere, built now so a failure shows now. Returns it, or
     * {@code null} with nothing saved when the build failed.
     */
    static WildState.Lodestone openForAdmin(MinecraftServer server, ServerLevel dungeon, WildState state,
                                            WildDungeons.Offering offering, String dimension, BlockPos spot, int level) {
        long now = WildClock.now();
        String id = state.nextId();
        WildState.Lodestone lodestone = new WildState.Lodestone(id, dimension, spot.getX(), spot.getY(), spot.getZ(),
                offering.id(), level, now, WildLifespan.expiresAt(now, PocketDungeonsConfig.wildLifespanDays(), id));
        lodestone.adminOnly = true;
        state.add(lodestone);
        if (WildRun.build(server, dungeon, lodestone) == null) {
            state.remove(id);
            return null;
        }
        lodestone.markInProgress();
        WildStore.save();
        return lodestone;
    }

    /** Carves and stands up the lodestone's Hollow in the next free slot, or {@code null} when nothing was built. */
    static InstanceRecord build(MinecraftServer server, ServerLevel level, WildState.Lodestone lodestone,
                                WildDungeons.Offering offering) {
        WildRun.PlannedFloor planned = WildRun.offerFor(level, lodestone, offering);
        long seed = level.getRandom().nextLong();
        HollowGenerator.Result carved = planned == null ? null : HollowGenerator.generate(seed);
        if (carved == null) {
            PocketDungeonsMod.LOG.error("Wild lodestone {}: no Hollow from seed {}", lodestone.id, seed);
            return null;
        }
        int slot = InstanceRegistry.allocateSlot();
        return stand(server, level, lodestone, planned, carved.shape(), seed, slot, InstanceRegistry.originForSlot(slot));
    }

    /** Stamps and starts a shape, and notes it on the lodestone. Package private so a gametest can choose the place. */
    static InstanceRecord stand(MinecraftServer server, ServerLevel level, WildState.Lodestone lodestone,
                                WildRun.PlannedFloor planned, HollowShape shape, long seed, int slot, BlockPos origin) {
        InstanceRecord record;
        try {
            record = HollowStamper.start(server, level, lodestone, planned, shape, slot, origin, true);
        } catch (RuntimeException e) {
            PocketDungeonsMod.LOG.error("Building a Hollow for lodestone {} failed; clearing it", lodestone.id, e);
            clear(server, HollowStamper.place(shape, origin), slot, origin, "hollow build failed");
            return null;
        }
        lodestone.hollowSlot = slot;
        lodestone.hollowSeed = seed;
        lodestone.hollowVersion = HollowGenerator.VERSION;
        PocketDungeonsMod.LOG.info("Hollow built for lodestone {} in slot {} (level {}, seed {}, {} writes)", lodestone.id,
                slot, record.layout.keystoneLevel(), seed, shape.writes());
        return record;
    }

    /** Whether a saved Hollow stands in this slot. The boot reconcile asks this before it clears a forced slot. */
    static boolean isSaved(int slot) {
        WildState state = WildStore.state();
        if (state != null) {
            for (WildState.Lodestone lodestone : state.all()) {
                if (lodestone.hollowSlot == slot) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void adoptAll(MinecraftServer server) {
        WildState state = WildStore.state();
        ServerLevel level = server.getLevel(PocketDungeonsMod.DUNGEON_LEVEL);
        if (state == null || level == null) {
            return;
        }
        boolean changed = false;
        for (WildState.Lodestone lodestone : state.all()) {
            if (lodestone.hollowSlot >= 0) {
                adopt(server, level, lodestone, InstanceRegistry.originForSlot(lodestone.hollowSlot));
                changed = true;
            }
        }
        if (changed) {
            WildStore.save();
        }
    }

    /**
     * Takes back a saved Hollow after a restart, without writing to the cave. A cleared one has paid out, so it closes. A
     * Hollow from another generator version cannot be rebuilt from its seed, so the whole box is cleared and it closes.
     */
    static InstanceRecord adopt(MinecraftServer server, ServerLevel level, WildState.Lodestone lodestone, BlockPos origin) {
        int slot = lodestone.hollowSlot;
        long seed = lodestone.hollowSeed;
        InstanceRegistry.usedSlots.add(slot);
        if (lodestone.hollowVersion != HollowGenerator.VERSION) {
            PocketDungeonsMod.LOG.warn("Hollow of lodestone {} is generator version {}, not {}; clearing its box",
                    lodestone.id, lodestone.hollowVersion, HollowGenerator.VERSION);
            close(server, lodestone, HollowShape.wholeBox(seed), slot, origin, "hollow from another version");
            return null;
        }
        HollowGenerator.Result carved = HollowGenerator.generate(seed);
        HollowShape shape = carved == null ? HollowShape.wholeBox(seed) : carved.shape();
        WildDungeons.Offering offering = WildDungeons.byId(lodestone.dungeon);
        WildRun.PlannedFloor planned = offering == null || carved == null ? null
                : WildRun.offerFor(level, lodestone, offering);
        if (planned == null || lodestone.phase != WildState.Phase.IN_PROGRESS) {
            close(server, lodestone, shape, slot, origin, "hollow not adopted");
            return null;
        }
        InstanceRecord record = HollowStamper.start(server, level, lodestone, planned, shape, slot, origin, false);
        PocketDungeonsMod.LOG.info("Hollow of lodestone {} adopted in slot {}", lodestone.id, slot);
        return record;
    }

    private static void close(MinecraftServer server, WildState.Lodestone lodestone, HollowShape shape, int slot,
                              BlockPos origin, String reason) {
        clear(server, HollowStamper.place(shape, origin), slot, origin, reason);
        lodestone.markReady();
    }

    private static void clear(MinecraftServer server, HollowPlace place, int slot, BlockPos origin, String reason) {
        PlanGeometry geometry = HollowStamper.geometry(origin);
        InstanceTeardown.teardown(server, slot, origin, InstanceLayout.forClearingOnly(origin, geometry), reason, null,
                geometry.cellOrigins(), place);
    }
}
