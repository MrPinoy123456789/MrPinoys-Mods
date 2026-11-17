package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.land.Protection;
import charter.mc.season.SeasonWorld;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.time.Durations;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Random;

/**
 * The outpost season in a real world: the flag platform is built and taken down again, the garrison wakes for a
 * neutral outpost, a kingdom's member in the ring caps it and holds it through the turn, the gate turns a stranger
 * out, and a horn outside the edge opens an assault. A mercenary on an outpost contract stands on the hiring kingdom's
 * side, {@code /outpost} goes only to a held flag, and the winner's banner stands at the operator's spot.
 *
 * <p>The season is shared by every test running at once, and while it runs, planting outposts and declaring war are
 * refused. So the whole season runs inside this one test's single tick, start to end, and nobody else ever sees it.
 */
public final class SeasonGameTest {

    private static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    @GameTest(maxTicks = 100)
    public void aWholeOutpostDayInOneTick(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            CharterRuntime rt = kit.rt;
            GamePort port = GamePort.of(rt);
            SeasonBook book = rt.state.season;
            helper.assertTrue(!book.running, "A season is already running in the test world");
            boolean enabledWas = rt.knobs.seasonEnabled;
            int outpostsWas = rt.knobs.seasonOutposts;
            var spotsWas = new java.util.ArrayList<>(book.spots);
            int warmupWas = rt.knobs.teleportWarmupSeconds;
            charter.guild.HireContract contract = null;
            boolean breakWas = rt.knobs.outpostCaptureByBreak;
            int padWas = rt.knobs.seasonFlagPadBlocks;
            rt.knobs.seasonEnabled = true;
            rt.knobs.seasonOutposts = 1;
            // This test plays the first build's rule: the ring round the flag and the stone pad (FlagBreakGameTest has the break).
            rt.knobs.outpostCaptureByBreak = false;
            rt.knobs.seasonFlagPadBlocks = 4;
            try {
                ServerPlayer lord = kit.faction("Holders");
                OrgId holders = kit.orgOf(lord);
                ServerPlayer rival = kit.faction("Raiders");
                OrgId raiders = kit.orgOf(rival);
                ServerPlayer stranger = kit.outsider();
                // A mercenary of the holders' race on an outpost contract with them.
                ServerPlayer merc = kit.outsider();
                rt.state.player(id(merc)).race = holders;
                contract = new charter.guild.HireContract();
                contract.id = rt.state.guild.nextId++;
                contract.kind = charter.guild.HireContract.Kind.OUTPOST;
                contract.kingdom = holders;
                contract.share = 64;
                contract.slots = 1;
                contract.expiresAtSiege = Long.MAX_VALUE;
                contract.assignments.add(new charter.guild.Assignment(id(merc), 0));
                rt.state.guild.contracts.add(contract);
                rt.knobs.teleportWarmupSeconds = 0;

                // One spot, in the kit's own forced chunks: the plot is rx..rx+2 by rz-1..rz+1.
                book.spots.clear();
                SeasonBook.Spot spot = new SeasonBook.Spot();
                spot.id = 9_000 + kit.rx;
                spot.chunk = new ChunkKey(Protection.dimension(kit.level), kit.rx + 1, kit.rz);
                spot.name = "Test Ford " + kit.rx;
                book.spots.add(spot);
                rt.engine.recordSystem(Seasons.start(rt.state, rt.knobs, rt.clock.now(), new Random(1), false));
                helper.assertTrue(book.running && book.standing.size() == 1, "The season did not start with one outpost");
                SeasonBook.Standing s = book.standing.getFirst();
                helper.assertTrue(rt.claims.at(spot.chunk) != null && rt.claims.at(spot.chunk.offset(1, 1)) != null,
                        "The claim index does not know the new outpost's plot");
                helper.assertTrue(holders.equals(Seasons.sideOf(rt.state, id(merc))), "The contracted mercenary is not on the holders' side");

                // The platform: a war banner on a stone pad at the middle of the flag chunk.
                BlockPos ground = new BlockPos(spot.chunk.x() * 16 + 8, kit.y, spot.chunk.z() * 16 + 8);
                var groundWas = kit.level.getBlockState(ground.below());
                SeasonWorld.tend(kit.server);
                helper.assertTrue(s.stamped && s.snapshot != null, "The flag platform was not built");
                BlockPos flag = new BlockPos(s.flagX, s.flagY, s.flagZ);
                helper.assertTrue(kit.level.getBlockState(flag).is(BlockTags.BANNERS), "No banner on the flag");
                helper.assertTrue(rt.state.claimAt(spot.chunk).map(c -> c.owner.equals(book.wilds)).orElse(false), "The plot is not the wilds'");

                // Awake and neutral, with a player near: the garrison comes.
                lord.teleportTo(s.flagX + 0.5, s.flagY, s.flagZ + 0.5);
                s.awake = true;
                SeasonWorld.tend(kit.server);
                helper.assertTrue(SeasonWorld.garrisonOf(s.spot) >= 1, "No garrison woke for a neutral outpost");

                // Nothing is held yet: /outpost never goes to a neutral flag.
                charter.mc.cmd.Teleports.reset();
                String refused = charter.mc.cmd.Teleports.start(lord, charter.mc.cmd.Teleports.Kind.OUTPOST);
                helper.assertTrue(charter.mc.Text.get("teleport.no_season_outpost").equals(refused), "/outpost to a neutral flag: " + refused);

                // The ring: ten seconds at the flag, unhurt, and it turns. The mercenary stands with the holders.
                merc.teleportTo(s.flagX + 1.5, s.flagY, s.flagZ + 0.5);
                for (int i = 0; i < 45 && s.turn == null; i++) SeasonWorld.look(kit.server);
                helper.assertTrue(s.turn != null && s.turn.by.equals(holders), "Ten seconds in the ring did not turn the flag");
                helper.assertTrue(SeasonWorld.present(s.spot, holders).contains(id(lord)), "The capper is not counted in the plot");
                helper.assertTrue(SeasonWorld.present(s.spot, holders).contains(id(merc)), "The mercenary is not counted for the holders");

                // The turn, by the rules' clock: three minutes with the capper in the plot.
                long now = rt.clock.now();
                book.lastPassAt = now;
                book.nextCountAt = now + Durations.HOUR * 5;
                rt.engine.recordSystem(Seasons.pass(rt.state, rt.knobs, now + Durations.minutes(4)));
                helper.assertTrue(holders.equals(s.holder), "The flag did not finish turning");
                SeasonWorld.tend(kit.server);
                helper.assertTrue(SeasonWorld.garrisonOf(s.spot) == 0, "The garrison stayed at a held outpost");

                // /outpost now goes to the held flag, for a member and for the contracted mercenary.
                for (ServerPlayer traveller : java.util.List.of(lord, merc)) {
                    traveller.teleportTo(kit.rx * 16 + 1.5, kit.y, kit.rz * 16 - 14.5);
                    charter.mc.cmd.Teleports.reset();
                    String went = charter.mc.cmd.Teleports.start(traveller, charter.mc.cmd.Teleports.Kind.OUTPOST);
                    double dx = traveller.getX() - (s.flagX + 0.5);
                    double dz = traveller.getZ() - (s.flagZ + 0.5);
                    helper.assertTrue(went == null && dx * dx + dz * dz <= 16, "/outpost did not reach the held flag: " + went + " at " + traveller.blockPosition());
                }
                SeasonWorld.look(kit.server);
                helper.assertTrue(SeasonWorld.present(s.spot, holders).contains(id(merc)), "The gate turned the holders' mercenary out");

                // The gate: a stranger inside a held plot is turned out past the edge.
                stranger.teleportTo(s.flagX + 4.5, s.flagY, s.flagZ + 0.5);
                SeasonWorld.look(kit.server);
                int cx = stranger.getBlockX() >> 4;
                int cz = stranger.getBlockZ() >> 4;
                helper.assertTrue(!Seasons.inPlot(spot.chunk, new ChunkKey(spot.chunk.dimension(), cx, cz), rt.knobs.seasonPlotRadius),
                        "The gate let a stranger stay: " + stranger.blockPosition());

                // The horn: a rival two chunks out from the flag asks once, then sounds it and stakes the coin.
                s.hornLockUntil = 0;
                book.nextCountAt = rt.clock.now() + Durations.HOUR * 5;
                port.fundWallet(id(rival), 10_000);
                rival.teleportTo((spot.chunk.x() + 2) * 16 + 8.5, kit.y, spot.chunk.z() * 16 + 8.5);
                rival.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GOAT_HORN));
                SeasonWorld.forget(rival.getUUID());
                helper.assertTrue(SeasonWorld.blow(rival, kit.level) == InteractionResult.FAIL, "The first blow did not ask");
                helper.assertTrue(book.assaults.isEmpty(), "The first blow started an assault");
                helper.assertTrue(SeasonWorld.blow(rival, kit.level) == InteractionResult.PASS, "The second blow did not sound the horn");
                var assault = book.assaultOn(s.spot).orElse(null);
                helper.assertTrue(assault != null && assault.attacker.equals(raiders) && assault.defender.equals(holders), "No assault on the holders");
                helper.assertTrue(port.wallet(id(rival)) == 10_000 - rt.knobs.outpostHornStakeSovereigns * 64L, "The stake was not taken");
                helper.assertTrue(rt.state.history.has(charter.season.SeasonEvents.OutpostHorned.class), "The horn is not in the history");
                rival.teleportTo(s.flagX + 0.5, s.flagY, s.flagZ + 0.5);
                SeasonWorld.look(kit.server);
                helper.assertTrue(!Seasons.inPlot(spot.chunk, new ChunkKey(spot.chunk.dimension(), rival.getBlockX() >> 4, rival.getBlockZ() >> 4),
                        rt.knobs.seasonPlotRadius), "The gate let an attacker in during the notice");
                helper.assertTrue(assault.early.contains(id(rival)), "An attacker inside before the gate was not marked");

                // The end: the holders win, the outposts come down and the ground goes back.
                BlockPos bannerAt = new BlockPos(kit.rx * 16 + 10, kit.y, kit.rz * 16 + 3);
                book.bannerSpot = new SeasonBook.BannerSpot(Protection.dimension(kit.level), bannerAt.getX(), bannerAt.getY(), bannerAt.getZ());
                book.entry(holders).points = 5;
                rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
                SeasonWorld.tend(kit.server);
                helper.assertTrue(holders.equals(book.champion) && Seasons.champion(rt.state, id(lord)), "The winner's member carries no title");
                helper.assertTrue(!Seasons.champion(rt.state, id(merc)), "The mercenary carries the title");
                helper.assertTrue(charter.mc.Tags.tagText(rt, id(lord), "x").contains("Champion") || rt.knobs.tagColors.get(
                        charter.mc.map.MapView.colourKey(rt.describe.org(holders))) == null, "The tag has no title: " + charter.mc.Tags.tagText(rt, id(lord), "x"));
                helper.assertTrue(kit.level.getBlockState(bannerAt).is(BlockTags.BANNERS) && holders.equals(book.bannerShown), "The champion's banner is not standing");
                book.champion = null;
                SeasonWorld.tend(kit.server);
                helper.assertTrue(!kit.level.getBlockState(bannerAt).is(BlockTags.BANNERS) && book.bannerShown == null, "The banner stayed with no champion");
                helper.assertTrue(!book.running && book.standing.isEmpty() && book.restores.isEmpty(), "The season did not close");
                helper.assertTrue(!kit.level.getBlockState(flag).is(BlockTags.BANNERS), "The banner is still standing");
                helper.assertTrue(kit.level.getBlockState(ground.below()).equals(groundWas), "The ground under the pad was not put back");
                helper.assertTrue(rt.state.claimAt(spot.chunk).isEmpty(), "The plot is still claimed");
                // Live 16 Nov: the season ended but the index kept the plot, so it still read as an outpost.
                helper.assertTrue(rt.claims.at(spot.chunk) == null && rt.claims.at(spot.chunk.offset(1, 1)) == null,
                        "The claim index still holds the ended outpost's plot");
            } finally {
                if (book.running) {
                    rt.engine.recordSystem(Seasons.end(rt.state, rt.knobs, rt.clock.now()));
                    SeasonWorld.tend(kit.server);
                }
                book.spots.clear();
                book.spots.addAll(spotsWas);
                book.table.clear();
                SeasonWorld.takeDownBanner(kit.server, book);
                book.bannerSpot = null;
                book.champion = null;
                book.championSeason = 0;
                book.champions.clear();
                if (contract != null) rt.state.guild.contracts.remove(contract);
                charter.mc.cmd.Teleports.reset();
                rt.knobs.teleportWarmupSeconds = warmupWas;
                rt.knobs.seasonEnabled = enabledWas;
                rt.knobs.seasonOutposts = outpostsWas;
                rt.knobs.outpostCaptureByBreak = breakWas;
                rt.knobs.seasonFlagPadBlocks = padWas;
            }
        }
        helper.succeed();
    }
}
