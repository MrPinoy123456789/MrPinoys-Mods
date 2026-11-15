package charter.gametest;

import charter.engine.Actor;
import charter.id.PlayerId;
import charter.mc.CharterPerms;
import charter.mc.land.KeepGate;
import charter.mc.land.Protection;
import charter.mc.moderation.LordModeration;
import charter.org.actions.AddMember;
import charter.org.actions.Leave;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * A member of an admin kingdom (any rank) builds in and enters another kingdom's closed keep; a member of an ordinary
 * kingdom cannot. The pass follows membership: leaving ends it, and the {@code adminKingdomBypass} knob turns it off.
 */
public final class AdminKingdomBypassGameTest {

    @GameTest(maxTicks = 100)
    public void anAdminKingdomMemberMayBuildInAndEnterAnotherKingdomsClosedKeep(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer staffLord = kit.faction("Staff");
        var staff = kit.rt.state.org(kit.orgOf(staffLord)).orElseThrow();
        try {
            ServerPlayer lord = kit.faction("Gate");
            kit.keep(lord);
            staff.adminKingdom = true;
            ServerPlayer plain = kit.faction("Plain");
            ServerPlayer helperMember = kit.outsider();
            PlayerId helperId = new PlayerId(helperMember.getUUID());
            kit.rt.state.touch(helperId, "staffer", kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("test"), new AddMember(staff.id, helperId)).done(),
                    "The staffer did not join the admin kingdom");
            kit.rt.knobs.closedKeeps = true;
            BlockPos wall = kit.pos(8, 0);
            BlockPos inside = kit.nexusPos();
            String dimension = Protection.dimension(kit.level);

            helper.assertTrue(!CharterPerms.bypass(plain) && CharterPerms.bypass(helperMember),
                    "Only the admin kingdom member has the pass");
            helper.assertTrue(!Protection.mayAct(plain, kit.level, wall), "An ordinary kingdom's Lord may build in another kingdom's keep");
            helper.assertTrue(Protection.mayAct(helperMember, kit.level, wall), "An admin kingdom member may not build in another kingdom's keep");
            helper.assertTrue(Protection.mayAct(helperMember, kit.level, inside), "An admin kingdom member may not build in the keep's core");
            kit.level.setBlockAndUpdate(wall, Blocks.COBBLESTONE.defaultBlockState());
            kit.level.setChunkForced(wall.getX() >> 4, wall.getZ() >> 4, true);
            helper.assertTrue(helperMember.gameMode.destroyBlock(wall) && kit.level.getBlockState(wall).isAir(),
                    "An admin kingdom member could not break a block in another kingdom's keep");

            plain.teleportTo(inside.getX(), kit.y, inside.getZ());
            KeepGate.check(plain, kit.rt);
            helper.assertTrue(kit.rt.claims.at(dimension, plain.chunkPosition().x(), plain.chunkPosition().z()) == null,
                    "An ordinary kingdom's Lord stayed inside a closed keep");
            helperMember.teleportTo(inside.getX(), kit.y, inside.getZ());
            KeepGate.check(helperMember, kit.rt);
            helper.assertTrue(kit.rt.claims.at(dimension, helperMember.chunkPosition().x(), helperMember.chunkPosition().z()) != null,
                    "An admin kingdom member was put out of a closed keep");

            // Their own Lord can still moderate them: the kingdom pass is not staff for Lord discipline.
            helper.assertTrue(!LordModeration.staff(helperMember), "The admin kingdom pass made a member immune to their Lord");

            kit.rt.knobs.adminKingdomBypass = false;
            helper.assertTrue(!Protection.mayAct(helperMember, kit.level, wall), "With the knob off the member still built in another keep");
            kit.rt.knobs.adminKingdomBypass = true;

            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("test"), new Leave(helperId)).done(), "The staffer could not leave");
            helper.assertTrue(!CharterPerms.bypass(helperMember) && !Protection.mayAct(helperMember, kit.level, wall),
                    "The pass outlived membership of the admin kingdom");
            helper.succeed();
        } finally {
            kit.rt.knobs.closedKeeps = false;
            kit.rt.knobs.adminKingdomBypass = true;
            staff.adminKingdom = false;
            kit.close();
        }
    }

    /**
     * Owner, 2026-11-13: an admin kingdom claims the chunk beside its keep plot with keep claims off, and it is spawn
     * land at once; an ordinary kingdom is still held to its plot ("A keep is its plot and cannot grow").
     */
    @GameTest(maxTicks = 100)
    public void anAdminKingdomClaimsBesideItsKeepAndItIsSpawnLand(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer lord = kit.faction("AdmLand");
        kit.keep(lord);
        var org = kit.rt.state.org(kit.rt.state.root(kit.orgOf(lord))).orElseThrow();
        boolean claimsWas = kit.rt.knobs.keepClaims;
        int freeWas = kit.rt.knobs.freeKeepClaims;
        boolean rulesWas = kit.rt.knobs.spawnRulesEnabled;
        try {
            kit.rt.knobs.keepClaims = false;
            // An ordinary kingdom with no free claim (2026-11-13): FreeClaim lives in LandTest.
            kit.rt.knobs.freeKeepClaims = 0;
            kit.rt.knobs.spawnRulesEnabled = true;
            var keep = kit.rt.state.coresOf(org.id).stream().filter(charter.land.Core::isKeep).findFirst().orElseThrow();
            int r = new charter.land.LandGraph(kit.rt.state, kit.rt.knobs).radiusOf(org.id);
            charter.id.ChunkKey beside = keep.center.offset(r + 1, 0);
            PlayerId me = new PlayerId(lord.getUUID());
            var refused = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, beside));
            helper.assertTrue(!refused.done() && kit.rt.state.claimAt(beside).isEmpty(), "An ordinary kingdom claimed beside its keep");

            org.adminKingdom = true;
            charter.mc.land.SpawnRules.refresh();
            var done = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, beside));
            helper.assertTrue(done.done() && kit.rt.state.claimAt(beside).isPresent(), "The admin kingdom could not claim beside its keep: " + done);
            BlockPos inside = new BlockPos(beside.x() * 16 + 8, kit.y, beside.z() * 16 + 8);
            helper.assertTrue(charter.mc.land.SpawnRules.inSpawn(kit.level, inside), "The admin kingdom's new chunk is not spawn land");

            // Owner, 2026-11-14: no restrictions. A chunk well away from its land is claimed, held, and spawn land.
            charter.id.ChunkKey far = keep.center.offset(r + 6, r + 6);
            var away = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, far));
            var held = kit.rt.state.claimAt(far);
            helper.assertTrue(away.done() && held.isPresent() && !held.get().contested() && held.get().core() != null,
                    "The admin kingdom could not hold a chunk away from its land: " + away);
            BlockPos farInside = new BlockPos(far.x() * 16 + 8, kit.y, far.z() * 16 + 8);
            helper.assertTrue(charter.mc.land.SpawnRules.inSpawn(kit.level, farInside), "The admin kingdom's far chunk is not spawn land");
            helper.succeed();
        } finally {
            org.adminKingdom = false;
            kit.rt.knobs.keepClaims = claimsWas;
            kit.rt.knobs.freeKeepClaims = freeWas;
            kit.rt.knobs.spawnRulesEnabled = rulesWas;
            charter.mc.land.SpawnRules.refresh();
            kit.close();
        }
    }
    /**
     * Owner, 2026-11-14, "even owned land": an admin kingdom takes another kingdom's chunk and the claim index shows it
     * at once; a chunk that makes up an outpost, or holds a marked cell, is refused.
     */
    @GameTest(maxTicks = 100)
    public void anAdminKingdomTakesOwnedLandButNotACoreOrACell(GameTestHelper helper) {
        LandKit kit = new LandKit(helper);
        ServerPlayer lord = kit.faction("AdmTake");
        ServerPlayer rival = kit.faction("RivTake");
        kit.keep(lord);
        var org = kit.rt.state.org(kit.rt.state.root(kit.orgOf(lord))).orElseThrow();
        charter.id.OrgId other = kit.rt.state.root(kit.orgOf(rival));
        var cells = charter.mc.justice.CellBook.of(kit.rt.state);
        charter.mc.justice.CellBook.Cell cell = null;
        try {
            var keep = kit.rt.state.coresOf(org.id).stream().filter(charter.land.Core::isKeep).findFirst().orElseThrow();
            var graph = new charter.land.LandGraph(kit.rt.state, kit.rt.knobs);
            // The rival's outpost and two chunks of its land, well away from the admin kingdom's keep.
            charter.id.ChunkKey banner = keep.center.offset(-(graph.radiusOf(org.id) + 10), 0);
            graph.plantCamp(other, banner, kit.rt.clock.now(), charter.land.CampPhase.ACTIVE);
            charter.id.ChunkKey theirs = banner.offset(1, 0);
            charter.id.ChunkKey celled = banner.offset(-1, 0);
            graph.claim(other, theirs, kit.rt.clock.now());
            graph.claim(other, celled, kit.rt.clock.now());
            kit.rt.claims.rebuild();
            helper.assertTrue(kit.rt.state.claimAt(theirs).map(c -> c.owner.equals(other)).orElse(false), "The rival's land was not laid");
            org.adminKingdom = true;
            PlayerId me = new PlayerId(lord.getUUID());
            var took = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, theirs));
            var index = kit.rt.claims.at(theirs);
            helper.assertTrue(took.done() && index != null && kit.rt.state.root(index.owner()).equals(org.id),
                    "The admin kingdom did not take the rival's chunk: " + took);
            var outpost = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, banner));
            helper.assertTrue(!outpost.done() && outpost instanceof charter.engine.Outcome.Refused(var why) && why.key().equals("holds_core"),
                    "The admin kingdom took an outpost's banner chunk: " + outpost);
            BlockPos at = new BlockPos(celled.x() * 16 + 4, kit.y, celled.z() * 16 + 4);
            cell = new charter.mc.justice.CellBook.Cell(kit.rt.state.coresOf(other).get(0).id, "gametest", celled.dimension(),
                    new charter.mc.justice.CellBook.Pos(at.getX(), at.getY(), at.getZ()),
                    java.util.List.of(new charter.mc.justice.CellBook.Pos(at.getX(), at.getY(), at.getZ())));
            cells.add(cell);
            var jail = kit.rt.engine.run(new Actor.Player(me), new charter.land.actions.ClaimLand(org.id, celled));
            helper.assertTrue(!jail.done() && jail instanceof charter.engine.Outcome.Refused(var why) && why.key().equals("holds_cell")
                    && kit.rt.state.claimAt(celled).map(c -> c.owner.equals(other)).orElse(false),
                    "The admin kingdom took a chunk with a cell in it: " + jail);
            helper.succeed();
        } finally {
            if (cell != null) cells.remove(cell.keep, cell.name);
            org.adminKingdom = false;
            kit.close();
        }
    }
}
