package charter.gametest;

import charter.id.OrgId;
import charter.mc.CharterRuntime;
import charter.mc.season.HillWorld;
import charter.season.hill.Hill;
import charter.season.hill.HillBook;
import charter.time.Durations;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;

/**
 * King of the Hill in a real world (owner, 2026-11-14): the flag stands where staff start it, a kingdom's break hangs
 * it grey and raises theirs, a player with no kingdom cannot, nobody may break it as a block, the bar shows the hill
 * to players near, and stopping takes the flag down. The rules' clock (bell, overtime, the cap) is HillTest's. The whole
 * hill runs inside this test's single tick, so no other test sees it.
 */
public final class HillGameTest {

    private static final net.minecraft.world.level.block.Block WHITE =
            ((net.minecraft.world.item.BlockItem) net.minecraft.world.item.Items.BANNER.white()).getBlock();
    private static final net.minecraft.world.level.block.Block GREY =
            ((net.minecraft.world.item.BlockItem) net.minecraft.world.item.Items.BANNER.gray()).getBlock();

    private static boolean breaks(LandKit kit, ServerPlayer player, BlockPos pos) {
        return PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(kit.level, player, pos, kit.level.getBlockState(pos), null);
    }

    @GameTest(maxTicks = 100)
    public void aKingdomBreaksTheFlagAndHoldsTheHill(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            HillBook h = rt.state.season.hill;
            helper.assertTrue(!h.running, "A hill is already running in the test world");
            ServerPlayer fae = kit.faction("HillFae");
            OrgId faeland = kit.orgOf(fae);
            ServerPlayer drifter = kit.outsider();
            BlockPos flag = kit.pos(12, 0);
            try {
                kit.level.setBlockAndUpdate(flag, Blocks.AIR.defaultBlockState());
                long now = rt.clock.now();
                helper.assertTrue(Hill.start(h, rt.knobs, now, "Test Hill", charter.mc.land.Protection.dimension(kit.level),
                        flag.getX(), flag.getY(), flag.getZ(), 30) == null, "The hill did not start");
                fae.teleportTo(flag.getX() + 2.5, flag.getY(), flag.getZ() + 0.5);
                drifter.teleportTo(flag.getX() - 2.5, flag.getY(), flag.getZ() + 0.5);
                HillWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).is(WHITE), "No white flag stood: " + kit.level.getBlockState(flag));
                helper.assertTrue(HillWorld.bar() != null && HillWorld.bar().getPlayers().contains(fae), "A player by the hill has no bar");
                helper.assertTrue(HillWorld.marked(fae) && HillWorld.marked(drifter), "The hill is not on the locator bar of players in its world");

                // Owner, 2026-11-16: the flag's dig speed only while aiming at the flag, at the hill's 3 seconds.
                fae.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(flag.getX() + 0.5, flag.getY() + 8, flag.getZ() + 0.5));
                charter.mc.season.FlagDig.apply(rt, fae);
                var speed = fae.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_BREAK_SPEED);
                helper.assertTrue(speed.getModifier(charter.mc.season.FlagDig.MODIFIER) == null, "Digging was changed while not aiming at the flag");
                fae.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new net.minecraft.world.phys.Vec3(flag.getX() + 0.5, flag.getY() + 0.5, flag.getZ() + 0.5));
                charter.mc.season.FlagDig.apply(rt, fae);
                helper.assertTrue(speed.getModifier(charter.mc.season.FlagDig.MODIFIER) != null, "Aiming at the flag did not set its dig speed");
                helper.assertTrue(rt.knobs.hillFlagBreakSeconds == 3, "The hill's break time is not 3 seconds");

                // A player with no kingdom: refused, nothing changes, the block stays.
                helper.assertTrue(!breaks(kit, drifter, flag), "The flag broke as a block for a drifter");
                helper.assertTrue(h.holder == null, "A drifter took the flag");

                // A kingdom's break: the flag is theirs at once (no grey hold, owner 2026-11-13), never broken as a block.
                helper.assertTrue(!breaks(kit, fae, flag), "The flag broke as a block");
                helper.assertTrue(faeland.equals(h.holder), "The break did not make the flag Faeland's");
                helper.assertTrue(HillWorld.lastCue().equals("hill.cue.taken_title"), "Taking the hill gave no cue: " + HillWorld.lastCue());
                helper.assertTrue(!kit.level.getBlockState(flag).is(GREY), "The flag hangs grey: " + kit.level.getBlockState(flag));
                h.lastPassAt = now;
                Hill.pass(h, rt.knobs, now + Durations.seconds(60));
                helper.assertTrue(h.time.getOrDefault(faeland, 0L) == Durations.seconds(60), "Faeland's minute in colour was not counted: " + h.time);
                HillWorld.tend(kit.server);
                // A test kingdom's banner may be plain white, so the check is that the grey is gone and a banner stands.
                helper.assertTrue(kit.level.getBlockState(flag).is(BlockTags.BANNERS) && !kit.level.getBlockState(flag).is(GREY),
                        "The flag does not show Faeland's banner: " + kit.level.getBlockState(flag));
                String bar = HillWorld.barText(rt, h, now + Durations.seconds(121));
                String faeShort = rt.describe.org(faeland).length() > 12 ? rt.describe.org(faeland).substring(0, 12) : rt.describe.org(faeland);
                helper.assertTrue(bar.contains(" | ") && bar.contains(faeShort + " holds"), "The bar is not the short form: " + bar);
                helper.assertTrue(bar.length() <= 66, "The bar is too long for Bedrock: " + bar.length() + " " + bar);
                helper.assertTrue(!breaks(kit, fae, flag) && faeland.equals(h.holder), "The holders broke their own flag");

                // Overtime (owner, 2026-11-15): the kingdoms' count-up times are still on the bar, still counting.
                h.overtime = true;
                long ot = h.bellAt + Durations.seconds(30);
                h.time.put(faeland, Durations.seconds(95));
                String over = HillWorld.barText(rt, h, ot);
                String fae12 = rt.describe.org(faeland).length() > 12 ? rt.describe.org(faeland).substring(0, 12) : rt.describe.org(faeland);
                helper.assertTrue(over.startsWith("OVERTIME ") && over.contains(fae12 + " holds")
                        && over.contains(fae12 + " leads " + Hill.clock(Durations.seconds(95))), "The overtime bar dropped the timers: " + over);
                h.overtime = false;

                // Stopping takes it down and puts the ground back.
                Hill.stop(h, rt.clock.now());
                HillWorld.tend(kit.server);
                helper.assertTrue(kit.level.getBlockState(flag).isAir(), "The flag is still standing: " + kit.level.getBlockState(flag));
                helper.assertTrue(HillWorld.bar() == null, "The bar stayed after the hill");
                helper.assertTrue(!HillWorld.marked(fae) && !HillWorld.marked(drifter), "The locator bar marker stayed after the hill");
            } finally {
                if (h.running) Hill.stop(h, rt.clock.now());
                HillWorld.tend(kit.server);
                rt.state.season.hill = new HillBook();
            }
        }
        helper.succeed();
    }
}
