package charter.gametest;

import charter.engine.Actor;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.land.KeepBorders;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Owner, 2026-11-14: "show the border for all claims, not just keep claims". An admin kingdom's land far from its keep
 * gets the glowing line round its outside edge, not between its own chunks, and where it meets another kingdom's outpost
 * the shared edge is drawn once.
 */
public final class ClaimBorderGameTest {

    @GameTest(maxTicks = 100)
    public void everyClaimGroupHasABorderDrawnOnceWhereKingdomsMeet(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer lord = kit.faction("BordAdm");
        ServerPlayer rival = kit.faction("BordRiv");
        kit.keep(lord);
        var org = kit.rt.state.org(kit.rt.state.root(kit.orgOf(lord))).orElseThrow();
        OrgId other = kit.rt.state.root(kit.orgOf(rival));
        try {
            org.adminKingdom = true;
            var keep = kit.rt.state.coresOf(org.id).stream().filter(charter.land.Core::isKeep).findFirst().orElseThrow();
            var graph = new charter.land.LandGraph(kit.rt.state, kit.rt.knobs);
            // Two chunks well away from the keep, side by side, and a rival outpost touching the second.
            ChunkKey a = keep.center.offset(-(graph.radiusOf(org.id) + 12), 0);
            ChunkKey b = a.offset(1, 0);
            ChunkKey banner = a.offset(2, 0);
            PlayerId me = new PlayerId(lord.getUUID());
            for (ChunkKey c : List.of(a, b)) {
                var done = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, c));
                helper.assertTrue(done.done(), "The admin kingdom could not claim " + c + ": " + done);
            }
            graph.plantCamp(other, banner, kit.rt.clock.now(), charter.land.CampPhase.ACTIVE);
            kit.rt.claims.rebuild();

            List<KeepBorders.Side> sides = KeepBorders.sides(kit.rt, a.dimension(), a.x(), a.z());
            int ax = a.x() * 16;
            int az = a.z() * 16;
            // Sides on the group's box: x from ax to ax + 48, z from az to az + 16.
            List<KeepBorders.Side> ours = sides.stream().filter(s -> s.x1() >= ax && s.x2() <= ax + 48 && s.z1() >= az && s.z2() <= az + 16).toList();
            helper.assertTrue(ours.stream().noneMatch(s -> s.x1() == ax + 16 && s.x2() == ax + 16),
                    "The line between two of the admin kingdom's own chunks was drawn: " + ours);
            long shared = ours.stream().filter(s -> s.x1() == ax + 32 && s.x2() == ax + 32).count();
            helper.assertTrue(shared == 1, "The edge between the admin kingdom and the outpost was drawn " + shared + " times");
            // Two chunks and the outpost in a row: 3 along each long side, 1 at each end, 1 shared.
            helper.assertTrue(ours.size() == 9, "The border round the land is not 9 sides: " + ours);

            lord.setPos(ax + 8, kit.y, az + 8);
            helper.assertTrue(KeepBorders.draw(lord, kit.rt) > 0, "No dots were sent to a player standing on the far land");
            helper.succeed();
        } finally {
            org.adminKingdom = false;
            kit.close();
        }
    }
}
