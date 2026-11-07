package pocketdungeons.gametest;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.TestInstanceBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Keeps one gametest's chunks safe from the others in the same batch.
 *
 * <p>A force ticket is a flag on a chunk, not a count, and the runner packs tests about 15 blocks apart, so several
 * tests share a chunk. A test that released its own fixture chunk also released the ticket the runner holds for its
 * neighbours. A neighbour that had not started then waited for ever on a chunk that would never load, and vanilla has
 * no timeout for a test that has not started: the run ticked until the heap ran out. Which tests shared a chunk came
 * from the class order and the random start position, so it happened on some runs only. A neighbour that had started
 * lost its entities to the same release, which showed as a flake.
 *
 * <p>So, for the length of a test: {@link #refuseRelease} keeps every chunk in its {@link #footprint}, whoever asks and
 * whatever code path asks; the footprint is the structure plus {@link #MARGIN}, because tests build and spawn past
 * their structure (a terminal wall is a whole cell wide); and {@link #tick} fails a test that has waited too long to
 * start, so an unknown cause ends in a named failure, not a hang. The runner's own release at the end of a batch comes
 * when no test is unfinished, so it passes.
 *
 * <p>Far fixtures share chunks too: two tests in neighbouring grid cells that each build at their own position plus 6500
 * overlap, and the first to finish used to freeze the other's mobs. So a force is remembered against the test that made
 * it, and a release only takes effect once no unfinished test holds the chunk. One test forcing a chunk twice is one
 * holder, not two, so a test that releases what it forced still sees the ticket go.
 *
 * <p>The gametest server runs unthrottled, so hundreds of ticks can pass while a chunk loads on another thread. A test
 * that forces a far fixture and waits 40 ticks may still act on a chunk whose entities are not in play, and a mob placed
 * there stands still. {@link #settle} makes a force during a run return only once the chunk is ready, so tick counts in
 * a test mean game time and nothing else. The limits below are real time for the same reason.
 *
 * <p>Fixtures that must see a release take effect (SeamGameTest counts tickets) belong far from the grid.
 */
public final class ChunkForceGuard {
    /** Blocks around a test's structure that stay force-loaded while it runs. */
    public static final int MARGIN = 24;
    /** Blocks left between tests in the grid, in place of vanilla's 5 and 6: past a two cell search from either side. */
    private static final int GRID_GAP = 48;
    /** A test that has not started after this long is failed. */
    private static final long START_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(60);
    /** How long one force may wait for its chunk before the test carries on and finds out. */
    private static final long SETTLE_LIMIT_NANOS = TimeUnit.SECONDS.toNanos(10);

    /** PD_CHUNK_GUARD=off runs without the guard, to see what it prevents; =log names every refusal. */
    private static final boolean ENABLED = !"off".equals(System.getenv("PD_CHUNK_GUARD"));
    private static final boolean LOG = "log".equals(System.getenv("PD_CHUNK_GUARD"));

    private static final Map<GameTestInfo, Long> WAITING = new IdentityHashMap<>();
    /** The runner's live list, as last handed to {@link #tick}. */
    private static Collection<GameTestInfo> running = List.of();
    /** The tests holding each chunk they forced for themselves, by packed chunk position. */
    private static final Map<Long, Set<GameTestInfo>> HOLDERS = new HashMap<>();
    /** The test whose tick is running, or {@code null} between tests. */
    private static GameTestInfo current;
    /** True while the runner places a batch: it forces hundreds of chunks and each test waits for its own. */
    private static boolean placing;

    private ChunkForceGuard() {
    }

    /** The space to leave between tests. */
    public static int gridGap(int vanilla) {
        return ENABLED ? GRID_GAP : vanilla;
    }

    /** The area one test owns: its structure and the margin around it. */
    public static BoundingBox footprint(TestInstanceBlockEntity block) {
        return ENABLED ? block.getStructureBoundingBox().inflatedBy(MARGIN) : block.getStructureBoundingBox();
    }

    /** Whether a chunk touches a box, by chunk column. */
    public static boolean touches(BoundingBox box, int chunkX, int chunkZ) {
        return (box.minX() >> 4) <= chunkX && chunkX <= (box.maxX() >> 4)
                && (box.minZ() >> 4) <= chunkZ && chunkZ <= (box.maxZ() >> 4);
    }

    /** The test about to tick, or {@code null} once it has. */
    public static void ticking(GameTestInfo info) {
        current = info;
    }

    /** Remembers the running test as a holder of a chunk it just forced. */
    public static void noteForce(int chunkX, int chunkZ) {
        if (ENABLED && current != null) {
            HOLDERS.computeIfAbsent(ChunkPos.pack(chunkX, chunkZ), key -> new HashSet<>()).add(current);
        }
    }

    /** Whether a release must wait because an unfinished test still owns the chunk. */
    public static boolean refuseRelease(int chunkX, int chunkZ) {
        long key = ChunkPos.pack(chunkX, chunkZ);
        Set<GameTestInfo> holders = ENABLED ? HOLDERS.get(key) : null;
        if (holders != null) {
            holders.remove(current);
            holders.removeIf(GameTestInfo::isDone);
            if (holders.isEmpty()) {
                HOLDERS.remove(key);
            } else {
                if (LOG) {
                    System.out.println("[CHUNKGUARD] held " + chunkX + "," + chunkZ + " for "
                            + holders.iterator().next().id().getPath());
                }
                return true;
            }
        }
        for (GameTestInfo info : running) {
            if (!info.isDone() && touches(footprint(info.getTestInstanceBlockEntity()), chunkX, chunkZ)) {
                if (!ENABLED || LOG) {
                    System.out.println("[CHUNKGUARD] " + (ENABLED ? "kept " : "lost ") + chunkX + "," + chunkZ + " for "
                            + info.id().getPath() + " started=" + info.hasStarted() + " tick=" + info.getTick());
                }
                return ENABLED;
            }
        }
        return false;
    }

    /** Called once a tick with the runner's live list of tests. */
    public static void tick(Collection<GameTestInfo> infos) {
        running = infos;
        WAITING.keySet().removeIf(info -> info.isDone() || info.hasStarted());
        for (GameTestInfo info : infos) {
            if (info.isDone() || info.hasStarted()) {
                continue;
            }
            long since = WAITING.computeIfAbsent(info, key -> System.nanoTime());
            if (System.nanoTime() - since > START_LIMIT_NANOS) {
                info.fail(Component.literal("never started: chunks not ready after "
                        + TimeUnit.NANOSECONDS.toSeconds(START_LIMIT_NANOS) + " seconds: " + notReady(info)));
            }
        }
    }

    /** The runner is placing a batch, or has finished. */
    public static void placing(boolean now) {
        placing = now;
    }

    /** Called after a force during a run: blocks the tick until the chunk's entities are loaded and ticking. */
    public static void settle(ServerLevel level, int chunkX, int chunkZ, Runnable processPendingLoads) {
        if (!ENABLED || placing || running.isEmpty()) {
            return;
        }
        ChunkPos chunk = new ChunkPos(chunkX, chunkZ);
        long deadline = System.nanoTime() + SETTLE_LIMIT_NANOS;
        level.getServer().managedBlock(() -> {
            processPendingLoads.run();
            return level.areEntitiesActuallyLoadedAndTicking(chunk) || System.nanoTime() > deadline;
        });
    }

    private static List<ChunkPos> notReady(GameTestInfo info) {
        return footprint(info.getTestInstanceBlockEntity()).intersectingChunks()
                .filter(chunk -> !info.getLevel().areEntitiesActuallyLoadedAndTicking(chunk))
                .toList();
    }
}
