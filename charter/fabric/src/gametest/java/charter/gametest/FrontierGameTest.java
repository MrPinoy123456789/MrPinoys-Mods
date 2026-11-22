package charter.gametest;

import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.LandGraph;
import charter.land.LandReasons;
import charter.mc.Frontier;
import charter.mc.LocateMarker;
import charter.mc.Text;
import charter.mc.cmd.Teleports;
import charter.mc.combat.Capture;
import charter.mc.combat.CombatLog;
import charter.mc.land.BuildAreaWand;
import charter.mc.land.BuildAreas;
import charter.mc.land.Protection;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;

import java.util.Optional;
import java.util.Set;

/**
 * The Frontier (owner, 2026-11-21): a second overworld that resets every two weeks, PvP on as in the wild. Only
 * /frontier goes in, to a random safe spot; any trip leaves; no land, build area, capture or portal there; a player
 * who left before a reset comes back at spawn, and locator markers into the old copy are dropped. The gametest server
 * makes only the vanilla dimensions (a data pack dimension never loads there), so the End stands in for the Frontier:
 * no other gametest goes there.
 */
public final class FrontierGameTest {

    static final String DIMENSION = "minecraft:the_end";
    static final ResourceKey<Level> KEY = Level.END;

    private static void into(ServerPlayer player, ServerLevel frontier, int x, int z) {
        frontier.getChunk(x >> 4, z >> 4);
        int y = frontier.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        player.teleportTo(frontier, x + 0.5, y, z + 0.5, Set.of(), 0, 0, true);
    }

    @GameTest(maxTicks = 200)
    public void theFrontierIsOneWayLandlessAndResets(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        var knobs = kit.rt.knobs;
        String frontierWas = knobs.frontierDimension;
        int radiusWas = knobs.frontierRadius;
        int warmup = knobs.teleportWarmupSeconds;
        int cooldown = knobs.teleportCooldownSeconds;
        String areaName = "Fr " + Long.toString(System.nanoTime() & 0xFFFFFF, 36);
        OrgId admin = null;
        ServerPlayer buyer = null;
        ServerPlayer other = null;
        java.util.List<ServerPlayer> ours = new java.util.ArrayList<>();
        try {
            ServerLevel frontier = kit.server.getLevel(KEY);
            helper.assertTrue(frontier != null, "The End did not load");

            // Off: nothing changes. The Frontier is just another unlisted dimension.
            knobs.frontierDimension = "";
            helper.assertTrue(Frontier.level(kit.server, kit.rt) == null, "The Frontier was on with the knob empty");
            ServerPlayer early = kit.outsider();
            helper.assertTrue(Text.get("frontier.closed").equals(Teleports.start(early, Teleports.Kind.FRONTIER)),
                    "/frontier went somewhere with the Frontier off");

            knobs.frontierDimension = DIMENSION;
            knobs.frontierRadius = 64;
            knobs.teleportWarmupSeconds = 0;
            knobs.teleportCooldownSeconds = 0;
            helper.assertTrue(Frontier.level(kit.server, kit.rt) == frontier, "The Frontier knob did not find its level");

            // No land there: a claim, a keep, a camp, an admin kingdom's claim. No build area either.
            ChunkKey wild = new ChunkKey(DIMENSION, 3, 3);
            ServerPlayer lord = kit.faction("Fr");
            OrgId org = kit.orgOf(lord);
            LandGraph land = new LandGraph(kit.rt.state, knobs);
            long now = kit.rt.clock.now();
            helper.assertTrue(land.claimProblem(org, wild, now).equals(Optional.of(LandReasons.WRONG_DIMENSION)), "A claim was allowed in the Frontier");
            helper.assertTrue(land.keepProblemForNew(wild).equals(Optional.of(LandReasons.WRONG_DIMENSION)), "A keep was allowed in the Frontier");
            helper.assertTrue(land.campProblem(wild).equals(Optional.of(LandReasons.WRONG_DIMENSION)), "A camp was allowed in the Frontier");
            kit.keep(lord);
            admin = kit.rt.state.root(org);
            kit.rt.state.org(admin).orElseThrow().adminKingdom = true;
            helper.assertTrue(land.claimProblem(org, wild, now).equals(Optional.of(LandReasons.WRONG_DIMENSION)),
                    "An admin kingdom claimed in the Frontier");
            helper.assertTrue(land.claimProblem(org, new ChunkKey(DIMENSION, -40, 9), now).isPresent()
                    && land.claimProblem(org, new ChunkKey("minecraft:the_nether", 40, 9), now).isEmpty(),
                    "The admin kingdom lost its claims in other dimensions");
            kit.rt.state.org(admin).orElseThrow().adminKingdom = false;
            BuildAreas.Area area = BuildAreas.create(areaName);
            helper.assertTrue(!BuildAreas.add(kit.rt, area, wild), "A build area took a Frontier chunk");

            // /frontier: in, on dry ground inside the radius, PvP on. Not twice, not in combat.
            ServerPlayer a = kit.outsider();
            int tagWas = knobs.combatTagSeconds;
            knobs.combatTagSeconds = 15;
            CombatLog.tag(a);
            knobs.combatTagSeconds = tagWas;
            helper.assertTrue(Text.get("teleport.in_combat").equals(Teleports.start(a, Teleports.Kind.FRONTIER)), "/frontier went in combat");
            CombatLog.untag(a);
            ours.add(a);
            String trip = Teleports.start(a, Teleports.Kind.FRONTIER);
            helper.assertTrue(trip == null && a.level() == frontier, "/frontier did not go in: " + trip);
            var border = frontier.getWorldBorder();
            helper.assertTrue(Math.abs(a.getX() - border.getCenterX()) <= 65 && Math.abs(a.getZ() - border.getCenterZ()) <= 65,
                    "/frontier landed outside the radius: " + a.position());
            BlockPos below = a.blockPosition().below();
            helper.assertTrue(frontier.getBlockState(below).isFaceSturdy(frontier, below, Direction.UP)
                    && frontier.getBlockState(a.blockPosition()).isAir(), "/frontier did not land on the ground: " + a.position());
            helper.assertTrue(Text.get("frontier.already").equals(Teleports.start(a, Teleports.Kind.FRONTIER)), "/frontier ran twice");
            helper.assertTrue(!BuildAreaWand.look(kit.rt, a, areaName).adds()
                    && Text.get("area.frontier").equals(BuildAreaWand.look(kit.rt, a, areaName).line()), "The area wand offered a Frontier chunk");

            // Nobody is brought in: an accepted /tpa to someone in the Frontier is refused.
            ServerPlayer friend = kit.outsider();
            helper.assertTrue(Text.get("frontier.only_way_in").equals(Teleports.startTpa(friend, a)), "A /tpa went into the Frontier");

            // No captures there: a down is a plain kill.
            ServerPlayer b = kit.outsider();
            ours.add(b);
            into(b, frontier, (int) a.getX() + 2, (int) a.getZ());
            Capture.scope(a.getUUID(), b.getUUID());
            helper.assertTrue("frontier".equals(Capture.whyNot(b, a)), "A capture could happen in the Frontier: " + Capture.whyNot(b, a));
            Capture.forget(a, b);

            // No portal works there.
            BlockPos at = a.blockPosition();
            helper.assertTrue(((NetherPortalBlock) Blocks.NETHER_PORTAL).getPortalDestination(frontier, a, at) == null,
                    "A Nether portal worked in the Frontier");
            helper.assertTrue(((EndPortalBlock) Blocks.END_PORTAL).getPortalDestination(frontier, a, at) == null,
                    "An End portal worked in the Frontier");

            // Any trip out: /spawn.
            trip = Teleports.start(a, Teleports.Kind.SPAWN);
            helper.assertTrue(trip == null && a.level() == kit.server.overworld(), "/spawn did not leave the Frontier: " + trip);

            // A fresh copy: a new stamp, and its locator markers dropped; a marker elsewhere stays.
            buyer = kit.outsider();
            other = kit.outsider();
            helper.assertTrue(LocateMarker.start(kit.server, buyer, DIMENSION, 10, 64, 10, 30, 0, "Hollow") == null, "No Frontier marker");
            helper.assertTrue(LocateMarker.start(kit.server, other, "charter-gametest:elsewhere", 10, 64, 10, 30, 0, "Hollow") == null, "No other marker");
            Frontier.forgetStamp(kit.server, kit.rt);
            long born = Frontier.born(kit.server, kit.rt);
            helper.assertTrue(born > 0 && Frontier.born(kit.server, kit.rt) == born, "The fresh Frontier was not stamped once");
            helper.assertTrue(!LocateMarker.has(buyer.getUUID()), "A marker into the old Frontier stayed");
            helper.assertTrue(LocateMarker.has(other.getUUID()), "A marker in another dimension was dropped");

            // Left before the reset: back at spawn, at the end of the tick, not inside the join. Left after it: stays put.
            ServerPlayer gone = kit.outsider();
            ours.add(gone);
            into(gone, frontier, 20, 20);
            kit.rt.state.player(new PlayerId(gone.getUUID())).lastSeen = born - 60_000;
            helper.assertTrue(Frontier.joined(gone, kit.rt) && gone.level() == frontier,
                    "The join moved a player itself, or did not pick them to go home");
            Frontier.sendHome(kit.server);
            helper.assertTrue(gone.level() == kit.server.overworld(), "A player who left before the reset stayed in the new Frontier");
            ServerPlayer stayed = kit.outsider();
            ours.add(stayed);
            into(stayed, frontier, 24, 20);
            kit.rt.state.player(new PlayerId(stayed.getUUID())).lastSeen = born + 60_000;
            helper.assertTrue(!Frontier.joined(stayed, kit.rt) && stayed.level() == frontier,
                    "A player who left after the reset was moved");
            // A Frontier with no stamp is new to Charter (switched on by a reload), not reset: stamped, nobody moved.
            Frontier.forgetStamp(kit.server, kit.rt);
            kit.rt.state.player(new PlayerId(stayed.getUUID())).lastSeen = 1;
            helper.assertTrue(!Frontier.joined(stayed, kit.rt) && Frontier.born(kit.server, kit.rt) > 0,
                    "A Frontier new to Charter sent a player home, or was not stamped");
            Frontier.sendHome(kit.server);
            helper.assertTrue(stayed.level() == frontier, "A player in a Frontier new to Charter was moved");
            helper.assertTrue(Protection.dimension(stayed.level()).equals(DIMENSION), "The test dimension id changed");
            helper.succeed();
        } finally {
            // Nobody stays in the End: a player there keeps its chunks and the dragon fight loaded for the rest of the run.
            // Only ours: the join test below may have a player there across ticks.
            for (ServerPlayer p : ours) if (p.level().dimension() == KEY && !p.isRemoved()) kit.server.getPlayerList().remove(p);
            if (admin != null) kit.rt.state.org(admin).ifPresent(o -> o.adminKingdom = false);
            BuildAreas.named(areaName).ifPresent(BuildAreas::delete);
            if (other != null) LocateMarker.dropIn(kit.server, "charter-gametest:elsewhere");
            if (buyer != null) LocateMarker.dropIn(kit.server, DIMENSION);
            knobs.frontierDimension = frontierWas;
            knobs.frontierRadius = radiusWas;
            knobs.teleportWarmupSeconds = warmup;
            knobs.teleportCooldownSeconds = cooldown;
            kit.close();
        }
    }

    /**
     * Live, 2026-11-22: the join moved a player out of a reset Frontier from inside {@code placeNewPlayer}, before the
     * player was in a level, and their next change of world threw. This joins a player through the real path, standing
     * in the Frontier from their saved data, then changes world twice.
     */
    @GameTest(maxTicks = 100)
    public void aJoinSentHomeCanChangeWorldAgain(GameTestHelper helper) {
        charter.mc.CharterRuntime rt = charter.mc.CharterServer.runtime();
        var knobs = rt.knobs;
        String frontierWas = knobs.frontierDimension;
        var server = helper.getLevel().getServer();
        ServerLevel frontier = server.getLevel(KEY);
        helper.assertTrue(frontier != null, "The End did not load");
        knobs.frontierDimension = DIMENSION;
        ServerPlayer[] joined = new ServerPlayer[1];
        Runnable done = () -> {
            if (joined[0] != null && !joined[0].isRemoved()) server.getPlayerList().remove(joined[0]);
            knobs.frontierDimension = frontierWas;
        };
        try {
            long born = Frontier.born(server, rt);
            helper.assertTrue(born > 0, "The Frontier was not stamped");
            // Logged out in the Frontier before it was reset.
            ServerPlayer first = helper.makeMockServerPlayerInLevel();
            com.mojang.authlib.GameProfile profile = first.getGameProfile();
            into(first, frontier, 36, 36);
            server.getPlayerList().remove(first);
            rt.state.player(new PlayerId(profile.id())).lastSeen = born - 60_000;

            // Back, through placeNewPlayer, as a real login is: the login builds the player in their saved level, at their spot.
            ServerPlayer back = new ServerPlayer(server, frontier, profile, net.minecraft.server.level.ClientInformation.createDefault()) {
                @Override
                public net.minecraft.world.level.GameType gameMode() {
                    return net.minecraft.world.level.GameType.SURVIVAL;
                }
            };
            back.setPos(first.getX(), first.getY(), first.getZ());
            var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
            new io.netty.channel.embedded.EmbeddedChannel(connection);
            server.getPlayerList().placeNewPlayer(connection, back,
                    net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false));
            joined[0] = back;
            helper.assertTrue(back.level() == frontier && frontier.players().contains(back),
                    "The player did not join in the Frontier: " + back.level().dimension());
        } catch (RuntimeException | AssertionError e) {
            done.run();
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                ServerPlayer back = joined[0];
                ServerLevel overworld = server.overworld();
                helper.assertTrue(back.level() == overworld && overworld.players().contains(back) && !frontier.players().contains(back),
                        "The player was not sent home, or is in two levels: " + back.level().dimension());
                ServerLevel nether = server.getLevel(Level.NETHER);
                nether.getChunk(0, 0);
                back.teleportTo(nether, 0.5, 80, 0.5, Set.of(), 0, 0, true);
                helper.assertTrue(back.level() == nether && nether.players().contains(back) && !overworld.players().contains(back),
                        "The next change of world failed");
                back.teleportTo(overworld, 0.5, 100, 0.5, Set.of(), 0, 0, true);
                helper.assertTrue(back.level() == overworld && overworld.players().contains(back), "The change of world back failed");
                helper.succeed();
            } finally {
                done.run();
            }
        });
    }
}
