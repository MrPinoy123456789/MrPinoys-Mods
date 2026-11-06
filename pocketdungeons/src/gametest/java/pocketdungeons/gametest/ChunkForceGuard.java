package pocketdungeons.gametest;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.network.chat.Component;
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
 * <p>Fixtures that must see a release take effect (SeamGameTest counts tickets) belong far from the grid.
 */
public final class ChunkForceGuard {
    /** Blocks around a test's structure that stay force-loaded while it runs. */
    public static final int MARGIN = 32;
    /** A test that has not started after this many ticks is failed. */
    static final int START_LIMIT_TICKS = 1200;

    /** PD_CHUNK_GUARD=off runs without the guard, to see what it prevents; =log names every refusal. */
    private static final boolean ENABLED = !"off".equals(System.getenv("PD_CHUNK_GUARD"));
    private static final boolean LOG = "log".equals(System.getenv("PD_CHUNK_GUARD"));

    private static final Map<GameTestInfo, Integer> WAITING = new IdentityHashMap<>();
    /** The runner's live list, as last handed to {@link #tick}. */
    private static Collection<GameTestInfo> running = List.of();

    private ChunkForceGuard() {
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

    /** Whether a release must wait because an unfinished test still owns the chunk. */
    public static boolean refuseRelease(int chunkX, int chunkZ) {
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
            int waited = WAITING.merge(info, 1, Integer::sum);
            if (waited == START_LIMIT_TICKS) {
                info.fail(Component.literal("never started: chunks not ready after " + waited + " ticks: "
                        + notReady(info)));
            }
        }
    }

    private static List<ChunkPos> notReady(GameTestInfo info) {
        return footprint(info.getTestInstanceBlockEntity()).intersectingChunks()
                .filter(chunk -> !info.getLevel().areEntitiesActuallyLoadedAndTicking(chunk))
                .toList();
    }
}
