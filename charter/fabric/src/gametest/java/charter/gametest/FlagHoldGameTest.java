package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.land.Protection;
import charter.mc.season.HolderNode;
import charter.mc.season.SeasonWorld;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.Direction;

import java.util.Random;

/**
 * Breaking a flag starts a capture the breakers must hold (owner, 2026-11-09, {@code seasonBreakHoldSeconds}): the flag
 * hangs grey with a filling wheel round it, the capturers cannot break their own grey flag, holding it out raises the
 * capturers' own banner, and the holders break a grey flag to snap it back to theirs.
 *
 * <p>The season is shared by every test, so the whole season runs inside this one test's single tick, as in
 * {@link FlagBreakGameTest}.
 */
public final class FlagHoldGameTest {

    private static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    private static Block block(Item banner) {
        return ((BlockItem) banner).getBlock();
    }

    /** Finishes the running turn now: almost all of it done, the capturers looked at in the plot, then one pass. */
    private static void holdOut(LandKit kit, SeasonBook.Standing s) {
        CharterRuntime rt = kit.rt;
        long now = rt.clock.now();
        s.turn.doneMillis = Seasons.turnMillis(rt.knobs, s.turn) - 1_000;
        SeasonWorld.look(kit.server);
        rt.state.season.lastPassAt = now - 2_000;
        rt.engine.recordSystem(Seasons.pass(rt.state, rt.knobs, now, new Random(5)));
        SeasonWorld.tend(kit.server);
    }

    @GameTest(maxTicks = 100)
    public void aBrokenFlagHangsGreyUntilItIsHeld(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            helper.assertTrue(!book.running, "A season is already running in the test world");
            boolean enabledWas = rt.knobs.seasonEnabled;
            int outpostsWas = rt.knobs.seasonOutposts;
            boolean breakWas = rt.knobs.outpostCaptureByBreak;
            boolean dailyWas = rt.knobs.seasonDailyNeutral;
            int padWas = rt.knobs.seasonFlagPadBlocks;
            int holdWas = rt.knobs.seasonBreakHoldSeconds;
            var spotsWas = new java.util.ArrayList<>(book.spots);
            rt.knobs.seasonEnabled = true;
            rt.knobs.seasonOutposts = 1;
            rt.knobs.outpostCaptureByBreak = true;
            rt.knobs.seasonDailyNeutral = false;
            rt.knobs.seasonFlagPadBlocks = 0;
            rt.knobs.seasonBreakHoldSeconds = 60;
            ServerPlayer lord = null;
            ServerPlayer rival = null;
            try {
                lord = kit.faction("Holdfast");
                OrgId holders = kit.orgOf(lord);
                rival = kit.faction("Greycloaks");
                OrgId takers = kit.orgOf(rival);
                // Each side flies its own colour (the kit's kingdoms have none set), so whose flag it is can be seen.
                rt.state.org(holders).orElseThrow().people.banner = "{\"item\":\"minecraft:blue_banner\"}";
                rt.state.org(takers).orElseThrow().people.banner = "{\"item\":\"minecraft:red_banner\"}";

                book.spots.clear();
                SeasonBook.Spot spot = new SeasonBook.Spot();
                spot.id = 9_600 + kit.rx;
                spot.chunk = new ChunkKey(Protection.dimension(kit.level), kit.rx + 1, kit.rz);
                spot.name = "Grey Ruin " + kit.rx;
                spot.stood = true;
                spot.x = spot.chunk.x() * 16 + 5;
                spot.y = kit.y;
                spot.z = spot.chunk.z() * 16 + 5;
                book.spots.add(spot);
                rt.engine.recordSystem(Seasons.start(rt.state, rt.knobs, rt.clock.now(), new Random(3), false));
                helper.assertTrue(book.running && book.standing.size() == 1, "The season did not start with one outpost");
                // No daily count in the middle of this test.
                book.nextCountAt = rt.clock.now() + Durations.DAY;
                SeasonWorld.tend(kit.server);
                SeasonBook.Standing s = book.standing.getFirst();
                BlockPos flag = new BlockPos(s.flagX, s.flagY, s.flagZ);
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.white())), "A neutral flag is not white");
                s.awake = true;

                // Broken, the neutral flag is not taken: it hangs grey, and the wheel round it starts empty.
                lord.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);
                SeasonWorld.look(kit.server);
                helper.assertTrue(!lord.gameMode.destroyBlock(flag), "The vanilla break went through");
                helper.assertTrue(s.holder == null && s.turn != null && s.turn.byBreak && holders.equals(s.turn.by),
                        "Breaking the neutral flag did not start a capture");
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.gray())),
                        "A capturing flag is not grey: " + kit.level.getBlockState(flag));
                helper.assertTrue(SeasonWorld.wheelLit(rt, s) < SeasonWorld.WHEEL_POINTS, "The wheel is full at the break");
                SeasonWorld.tend(kit.server);
                var bar = SeasonWorld.barOf(s.spot);
                helper.assertTrue(bar != null && bar.getProgress() < 0.5f, "No capture bar, or it is already full");
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.gray())), "The grey flag went at the slow pass");

                // The capturers cannot break their own grey flag.
                helper.assertTrue(!lord.gameMode.destroyBlock(flag) && s.turn != null && holders.equals(s.turn.by) && s.holder == null,
                        "The capturers broke their own grey flag");

                // Held out, it is theirs: their own banner stands, and the wheel is gone.
                holdOut(kit, s);
                helper.assertTrue(holders.equals(s.holder) && s.turn == null, "Holding the plot did not take the outpost");
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.blue())),
                        "The winners' banner is not up: " + kit.level.getBlockState(flag));
                helper.assertTrue(SeasonWorld.wheelLit(rt, s) == 0, "A wheel round a flag that is not capturing");

                // An assault: the takers break the flag in the open gate and it hangs grey, still the holders'.
                long now = rt.clock.now();
                SeasonBook.Assault a = new SeasonBook.Assault();
                a.id = book.nextAssaultId++;
                a.spot = s.spot;
                a.attacker = takers;
                a.defender = holders;
                a.blower = id(rival);
                a.hornAt = now;
                a.opened = true;
                a.opensAt = now;
                a.closesAt = now + Durations.minutes(10);
                book.assaults.add(a);
                rival.teleportTo(s.flagX - 1.5, s.flagY, s.flagZ + 0.5);
                SeasonWorld.look(kit.server);
                helper.assertTrue(!rival.gameMode.destroyBlock(flag), "The vanilla break went through for the takers");
                helper.assertTrue(holders.equals(s.holder) && s.turn != null && takers.equals(s.turn.by), "The takers' break did not start a capture");
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.gray())), "The fought flag is not grey");
                helper.assertTrue(book.assaultOn(s.spot).isPresent(), "The assault closed at the break");

                // The holders break the grey flag: it snaps back to their banner.
                helper.assertTrue(!lord.gameMode.destroyBlock(flag), "The vanilla break went through for the holders");
                helper.assertTrue(holders.equals(s.holder) && s.turn == null, "The holders' break did not snap it back");
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.blue())),
                        "The holders' banner is not back: " + kit.level.getBlockState(flag));

                // The takers break it again and hold it out: their banner, and the assault is over.
                helper.assertTrue(!rival.gameMode.destroyBlock(flag) && s.turn != null && takers.equals(s.turn.by), "The takers could not break it again");
                holdOut(kit, s);
                helper.assertTrue(takers.equals(s.holder) && s.turn == null, "Holding the plot did not take it for the takers");
                helper.assertTrue(kit.level.getBlockState(flag).is(block(Items.BANNER.red())),
                        "The takers' banner is not up: " + kit.level.getBlockState(flag));
                helper.assertTrue(book.assaultOn(s.spot).isEmpty(), "The assault stayed open after the take");
            } finally {
                if (book.running) {
                    rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
                    SeasonWorld.tend(kit.server);
                }
                book.spots.clear();
                book.spots.addAll(spotsWas);
                book.table.clear();
                book.champion = null;
                book.championSeason = 0;
                book.champions.clear();
                for (ServerPlayer p : new ServerPlayer[]{lord, rival}) if (p != null) HolderNode.forget(p.getUUID());
                rt.knobs.seasonEnabled = enabledWas;
                rt.knobs.seasonOutposts = outpostsWas;
                rt.knobs.outpostCaptureByBreak = breakWas;
                rt.knobs.seasonDailyNeutral = dailyWas;
                rt.knobs.seasonFlagPadBlocks = padWas;
                rt.knobs.seasonBreakHoldSeconds = holdWas;
            }
        }
        helper.succeed();
    }
    /**
     * Review 2026-11-08, finding 5: while a season runs no nether portal links into an outpost plot. The game builds no
     * frame there, and a portal already standing inside is never found. With the knob off both work, so the mixin is
     * what stopped them.
     */
    @GameTest(maxTicks = 100)
    public void noPortalLinksIntoAPlot(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            SeasonBook book = rt.state.season;
            helper.assertTrue(!book.running, "A season is already running in the test world");
            boolean enabledWas = rt.knobs.seasonEnabled;
            int outpostsWas = rt.knobs.seasonOutposts;
            int padWas = rt.knobs.seasonFlagPadBlocks;
            boolean portalsWas = rt.knobs.seasonNoPortalsInPlots;
            var spotsWas = new java.util.ArrayList<>(book.spots);
            rt.knobs.seasonEnabled = true;
            rt.knobs.seasonOutposts = 1;
            rt.knobs.seasonFlagPadBlocks = 0;
            rt.knobs.seasonNoPortalsInPlots = true;
            BlockPos built = null;
            try {
                book.spots.clear();
                SeasonBook.Spot spot = new SeasonBook.Spot();
                spot.id = 9_700 + kit.rx;
                spot.chunk = new ChunkKey(Protection.dimension(kit.level), kit.rx + 1, kit.rz);
                spot.name = "Portal Ruin " + kit.rx;
                spot.stood = true;
                spot.x = spot.chunk.x() * 16 + 5;
                spot.y = kit.y;
                spot.z = spot.chunk.z() * 16 + 5;
                book.spots.add(spot);
                rt.engine.recordSystem(Seasons.start(rt.state, rt.knobs, rt.clock.now(), new Random(3), false));
                helper.assertTrue(book.running && book.standing.size() == 1, "The season did not start with one outpost");
                book.nextCountAt = rt.clock.now() + Durations.DAY;
                BlockPos at = new BlockPos(spot.x + 2, kit.y + 1, spot.z + 2);
                var forcer = kit.level.getPortalForcer();
                var border = kit.level.getWorldBorder();

                helper.assertTrue(forcer.createPortal(at, Direction.Axis.X).isEmpty(), "A nether portal was built in an outpost plot");

                // With the rule off a frame goes up, which shows the rule is what stopped it.
                rt.knobs.seasonNoPortalsInPlots = false;
                var frame = forcer.createPortal(at, Direction.Axis.X);
                helper.assertTrue(frame.isPresent(), "No portal could be built with the rule off, so the test proves nothing");
                built = frame.get().minCorner;
                helper.assertTrue(forcer.findClosestPortalPosition(at, false, border).isPresent(),
                        "The new portal is not found with the rule off, so the test proves nothing");

                // With the rule on, the portal standing in the plot is never used.
                rt.knobs.seasonNoPortalsInPlots = true;
                helper.assertTrue(forcer.findClosestPortalPosition(at, false, border).isEmpty(),
                        "A portal inside an outpost plot was used");
                helper.succeed();
            } finally {
                if (built != null) {
                    for (BlockPos p : BlockPos.betweenClosed(built.offset(-2, -2, -2), built.offset(6, 6, 6))) {
                        var st = kit.level.getBlockState(p);
                        if (st.is(Blocks.NETHER_PORTAL) || st.is(Blocks.OBSIDIAN)) kit.level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16);
                    }
                }
                if (book.running) {
                    rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
                    SeasonWorld.tend(kit.server);
                }
                book.spots.clear();
                book.spots.addAll(spotsWas);
                book.table.clear();
                book.champion = null;
                book.championSeason = 0;
                book.champions.clear();
                rt.knobs.seasonEnabled = enabledWas;
                rt.knobs.seasonOutposts = outpostsWas;
                rt.knobs.seasonFlagPadBlocks = padWas;
                rt.knobs.seasonNoPortalsInPlots = portalsWas;
            }
        }
    }
}
