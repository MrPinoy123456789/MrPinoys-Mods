package pocketdungeons.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/** The rules that keep one gametest out of another's way: {@link ChunkForceGuard} and {@link TestSlots}. */
public final class TestIsolationGameTest {

    /** A test cannot give up a chunk the runner holds for a test still running, itself included. */
    @GameTest
    public void aReleaseInsideARunningTestIsRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos own = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        helper.assertFalse(level.setChunkForced(own.x(), own.z(), false), "the release is refused");
        helper.assertTrue(level.getForceLoadedChunks().contains(own.pack()), "and the ticket stands");
        helper.succeed();
    }

    /** A force returns with the chunk in play, and a far chunk nobody owns can be released. */
    @GameTest
    public void aFarChunkSettlesBeforeTheForceReturnsAndReleasesFreely(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos far = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO).offset(7400, 0, 0));
        helper.assertTrue(level.setChunkForced(far.x(), far.z(), true), "the far chunk was not forced before");
        helper.assertTrue(level.areEntitiesActuallyLoadedAndTicking(far), "its entities are in play at once");
        helper.assertTrue(level.setChunkForced(far.x(), far.z(), false), "the release goes through");
        helper.assertFalse(level.getForceLoadedChunks().contains(far.pack()), "and the ticket is gone");
        helper.succeed();
    }

    /** A chunk touches a box by column, whatever the blocks inside it. */
    @GameTest
    public void footprintsAreMeasuredInChunks(GameTestHelper helper) {
        var box = new net.minecraft.world.level.levelgen.structure.BoundingBox(16, 0, 16, 47, 8, 31);
        helper.assertTrue(ChunkForceGuard.touches(box, 1, 1), "the corner chunk");
        helper.assertTrue(ChunkForceGuard.touches(box, 2, 1), "the far column");
        helper.assertFalse(ChunkForceGuard.touches(box, 3, 1), "one column past it");
        helper.assertFalse(ChunkForceGuard.touches(box, 1, 2), "one row past it");
        helper.succeed();
    }

    /** The second class to use a slot is told so, on every run, whatever the order. */
    @GameTest
    public void aSlotBelongsToOneClass(GameTestHelper helper) {
        TestSlots.claimAs(9001, "FirstGameTest");
        TestSlots.claimAs(9001, "FirstGameTest");
        boolean refused = false;
        try {
            TestSlots.claimAs(9001, "SecondGameTest");
        } catch (IllegalStateException expected) {
            refused = expected.getMessage().contains("FirstGameTest");
        }
        helper.assertTrue(refused, "the second class is refused, naming the first");
        helper.succeed();
    }
}
