package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.mc.CharterRuntime;
import charter.mc.land.Protection;
import charter.mc.land.Signals;
import charter.mc.map.MapView;
import charter.mc.season.HolderNode;
import charter.mc.season.SeasonWorld;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.Random;
import java.util.UUID;

/**
 * A neutral outpost's garrison is finite ({@code seasonGarrisonTotal}): each guard killed counts down, its bar shows
 * how many are left, and after the last one none spawns and the bar goes. The flag can still be broken while guards
 * stand, and the capture then shows the capturers' own colour. The plot's edge shows with no tool.
 *
 * <p>The season is shared by every test, so the whole season runs inside this one test's single tick, as in
 * {@link FlagHoldGameTest}. The kit's chunks are forced and their entities loaded before this runs, and the guards are
 * counted by their ids, never by an area query.
 */
public final class GarrisonGameTest {

    private static void kill(LandKit kit, ServerPlayer by, UUID id) {
        Entity e = kit.level.getEntity(id);
        kit.helper.assertTrue(e instanceof LivingEntity, "A garrison guard is missing: " + id);
        ((LivingEntity) e).hurtServer(kit.level, kit.level.damageSources().playerAttack(by), 1000f);
        kit.helper.assertTrue(e.isRemoved(), "A killed garrison guard is still in the world");
    }

    @GameTest(maxTicks = 100)
    public void aGarrisonRunsOutAndItsBarGoes(GameTestHelper helper) {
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
            int totalWas = rt.knobs.seasonGarrisonTotal;
            var coloursWas = rt.knobs.tagColors;
            var spotsWas = new java.util.ArrayList<>(book.spots);
            rt.knobs.seasonEnabled = true;
            rt.knobs.seasonOutposts = 1;
            rt.knobs.outpostCaptureByBreak = true;
            rt.knobs.seasonDailyNeutral = false;
            rt.knobs.seasonFlagPadBlocks = 0;
            rt.knobs.seasonBreakHoldSeconds = 60;
            rt.knobs.seasonGarrisonTotal = 3;
            ServerPlayer lord = null;
            try {
                lord = kit.faction("Garrison");
                OrgId side = kit.orgOf(lord);
                String name = rt.state.org(side).orElseThrow().name();
                rt.knobs.tagColors = new java.util.LinkedHashMap<>(coloursWas);
                rt.knobs.tagColors.put(MapView.colourKey(name), "#FF69B4");

                book.spots.clear();
                SeasonBook.Spot spot = new SeasonBook.Spot();
                spot.id = 9_800 + kit.rx;
                spot.chunk = new ChunkKey(Protection.dimension(kit.level), kit.rx + 1, kit.rz);
                spot.name = "Guard Post " + kit.rx;
                spot.stood = true;
                spot.x = spot.chunk.x() * 16 + 5;
                spot.y = kit.y;
                spot.z = spot.chunk.z() * 16 + 5;
                book.spots.add(spot);
                rt.engine.recordSystem(Seasons.start(rt.state, rt.knobs, rt.clock.now(), new Random(3), false));
                helper.assertTrue(book.running && book.standing.size() == 1, "The season did not start with one outpost");
                book.nextCountAt = rt.clock.now() + Durations.DAY;
                SeasonWorld.tend(kit.server);
                SeasonBook.Standing s = book.standing.getFirst();
                s.awake = true;
                BlockPos flag = new BlockPos(s.flagX, s.flagY, s.flagZ);
                lord.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);

                // Three in all: one spawns each slow pass, and a fourth pass adds none.
                for (int i = 0; i < 4; i++) SeasonWorld.tend(kit.server);
                helper.assertTrue(SeasonWorld.garrisonOf(s.spot) == 3, "Not three guards: " + SeasonWorld.garrisonOf(s.spot));
                var bar = SeasonWorld.garrisonBarOf(s.spot);
                helper.assertTrue(bar != null && bar.getName().getString().equals("Garrison: 3 left") && bar.getProgress() == 1f
                        && bar.getPlayers().contains(lord), "No full garrison bar for the player at the flag");

                // The plot's edge shows with no tool: light grey while neutral, and nothing from far away.
                var dots = Signals.outpostEdgeDots(rt, s, spot.chunk, lord);
                helper.assertTrue(!dots.isEmpty() && dots.stream().allMatch(d -> d.colour().equals("grey")), "No grey plot edge at a neutral outpost");

                // One down: two left, and none comes to replace it.
                kill(kit, lord, SeasonWorld.garrisonIds(s.spot).getFirst());
                helper.assertTrue(Seasons.garrisonLeft(rt.knobs, s) == 2 && s.garrisonKilled == 1, "A kill did not count down");
                SeasonWorld.tend(kit.server);
                helper.assertTrue(SeasonWorld.garrisonOf(s.spot) == 2, "A killed guard was replaced: " + SeasonWorld.garrisonOf(s.spot));
                bar = SeasonWorld.garrisonBarOf(s.spot);
                helper.assertTrue(bar != null && bar.getName().getString().equals("Garrison: 2 left"), "The bar did not count down");

                // The flag is not gated on the garrison.
                helper.assertTrue(SeasonWorld.digRefusal(rt, lord, s) == null, "The flag cannot be broken while guards stand");

                // The last two: none left, the bar goes, and nothing spawns after.
                for (UUID id : SeasonWorld.garrisonIds(s.spot)) kill(kit, lord, id);
                helper.assertTrue(Seasons.garrisonLeft(rt.knobs, s) == 0, "The garrison is not broken after the last kill");
                helper.assertTrue(SeasonWorld.garrisonBarOf(s.spot) == null, "The garrison bar stayed at none");
                for (int i = 0; i < 3; i++) SeasonWorld.tend(kit.server);
                helper.assertTrue(SeasonWorld.garrisonOf(s.spot) == 0, "A guard spawned after the last one: " + SeasonWorld.garrisonOf(s.spot));
                helper.assertTrue(SeasonWorld.garrisonBarOf(s.spot) == null, "The garrison bar came back");

                // The capture shows the capturers' colour: the bar's nearest colour, their name in their hex, the edge too.
                helper.assertTrue(!lord.gameMode.destroyBlock(flag) && s.turn != null && side.equals(s.turn.by), "Breaking the flag did not start a capture");
                SeasonWorld.look(kit.server);
                SeasonWorld.tend(kit.server);
                var capture = SeasonWorld.barOf(s.spot);
                helper.assertTrue(capture != null && capture.getColor() == BossEvent.BossBarColor.PINK,
                        "The capture bar is not pink: " + (capture == null ? null : capture.getColor()));
                boolean tinted = capture.getName().getSiblings().stream().anyMatch(c -> c.getString().equals(rt.describe.org(side))
                        && c.getStyle().getColor() != null && c.getStyle().getColor().getValue() == 0xFF69B4);
                helper.assertTrue(tinted, "The capturers' name is not in their colour: " + capture.getName());
                helper.assertTrue("#FF69B4".equals(Signals.outpostColour(rt, s, side)), "The plot edge is not the capturers' colour");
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
                if (lord != null) HolderNode.forget(lord.getUUID());
                rt.knobs.seasonEnabled = enabledWas;
                rt.knobs.seasonOutposts = outpostsWas;
                rt.knobs.outpostCaptureByBreak = breakWas;
                rt.knobs.seasonDailyNeutral = dailyWas;
                rt.knobs.seasonFlagPadBlocks = padWas;
                rt.knobs.seasonBreakHoldSeconds = holdWas;
                rt.knobs.seasonGarrisonTotal = totalWas;
                rt.knobs.tagColors = coloursWas;
            }
        }
        helper.succeed();
    }
}
