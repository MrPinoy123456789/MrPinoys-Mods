package charter.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * Charter's explosion filter chains with other mods' hooks on ServerExplosion.calculateExplodedPositions instead of
 * shutting them out. Live, 2026-11-14: Charter's hook always set the value from a cancellable inject, so Wild
 * Dungeons' hook on the same return never ran and TNT broke dungeon roofs and rubble. Two stand-in hooks sit on
 * either side of Charter's (EarlierExplosionHookMixin, LaterExplosionHookMixin).
 */
public final class ExplosionHookChainGameTest {

    private static void dirtBox(LandKit kit) {
        for (int x = kit.border - 4; x <= kit.border + 3; x++) {
            for (int z = kit.zc - 3; z <= kit.zc + 3; z++) {
                for (int y = kit.y; y < kit.y + 3; y++) kit.level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.DIRT.defaultBlockState());
            }
        }
    }

    private static int dirt(LandKit kit, int x0, int x1) {
        int n = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = kit.zc - 3; z <= kit.zc + 3; z++) {
                for (int y = kit.y; y < kit.y + 3; y++) if (kit.level.getBlockState(new BlockPos(x, y, z)).is(Blocks.DIRT)) n++;
            }
        }
        return n;
    }

    /** Both other hooks run, the one after Charter's included, and the keep is still spared. */
    @GameTest(maxTicks = 100)
    public void charterDoesNotShutOutALaterExplosionHook(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            kit.keep(kit.faction("Chain"));
            ServerPlayer stranger = kit.outsider();
            dirtBox(kit);
            int claimed = dirt(kit, kit.border, kit.border + 3);
            int earlier = ExplosionHooks.earlierRan, later = ExplosionHooks.laterRan;
            var tnt = new PrimedTnt(kit.level, kit.border - 1.5, kit.y + 1.5, kit.zc, stranger);
            kit.level.explode(tnt, kit.border, kit.y + 1.5, kit.zc, 4.0F, Level.ExplosionInteraction.TNT);
            helper.assertTrue(ExplosionHooks.earlierRan > earlier, "The hook before Charter's did not run");
            helper.assertTrue(ExplosionHooks.laterRan > later, "Charter's explosion hook shut out the hook after it");
            helper.assertTrue(dirt(kit, kit.border - 4, kit.border - 1) < 4 * 7 * 3, "The blast broke nothing on neutral ground, so the test proves nothing");
            helper.assertTrue(dirt(kit, kit.border, kit.border + 3) == claimed, "A blast broke blocks inside a keep");
            helper.succeed();
        }
    }

    /** A hook before Charter's that sets the value (as Wild Dungeons does) does not skip Charter's filter. */
    @GameTest(maxTicks = 100)
    public void anEarlierHookThatSetsTheValueDoesNotSkipCharter(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            kit.keep(kit.faction("Before"));
            ServerPlayer stranger = kit.outsider();
            dirtBox(kit);
            int claimed = dirt(kit, kit.border, kit.border + 3);
            int earlier = ExplosionHooks.earlierRan;
            ExplosionHooks.earlierSets = true;
            try {
                var tnt = new PrimedTnt(kit.level, kit.border - 1.5, kit.y + 1.5, kit.zc, stranger);
                kit.level.explode(tnt, kit.border, kit.y + 1.5, kit.zc, 4.0F, Level.ExplosionInteraction.TNT);
            } finally {
                ExplosionHooks.earlierSets = false;
            }
            helper.assertTrue(ExplosionHooks.earlierRan > earlier, "The hook before Charter's did not run");
            helper.assertTrue(dirt(kit, kit.border - 4, kit.border - 1) < 4 * 7 * 3, "The blast broke nothing on neutral ground, so the test proves nothing");
            helper.assertTrue(dirt(kit, kit.border, kit.border + 3) == claimed, "An earlier hook that set the value skipped Charter's filter: the keep was broken");
            helper.succeed();
        }
    }
}
