package charter.gametest;

import charter.id.OrgId;
import charter.siege.WarBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * /tpa (owner, 2026-11-12): a request, an accept, and the journey; refused into enemy land during a war (checked at
 * arrival), while off, and for a prisoner; /tpahere brings the other player. No warm-up here so it lands in one tick;
 * the knobs are put back.
 */
public final class TpaGameTest {

    private static void as(ServerPlayer p, String command) {
        p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
    }

    private static boolean near(ServerPlayer p, BlockPos at) {
        return p.blockPosition().distManhattan(at) <= 2;
    }

    @GameTest(maxTicks = 100)
    public void requestsAcceptsAndTheWarRule(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            int warmWas = rt.knobs.teleportWarmupSeconds;
            int coolWas = rt.knobs.teleportCooldownSeconds;
            boolean onWas = rt.knobs.tpaEnabled;
            WarBook.Goal goal = null;
            try {
                rt.knobs.teleportWarmupSeconds = 0;
                rt.knobs.teleportCooldownSeconds = 0;
                ServerPlayer ann = kit.faction("TpaAnn");
                OrgId annKingdom = kit.orgOf(ann);
                ServerPlayer ben = kit.faction("TpaBen");
                OrgId benKingdom = kit.orgOf(ben);
                kit.keep(ben);
                BlockPos benAt = kit.nexusPos().offset(2, 0, 0);
                ben.teleportTo(benAt.getX() + 0.5, benAt.getY(), benAt.getZ() + 0.5);
                BlockPos annAt = kit.at(kit.rx * 16 + 2, kit.zc);
                ann.teleportTo(annAt.getX() + 0.5, kit.y, annAt.getZ() + 0.5);

                // A war between the two: Ben stands on his own keep, enemy land to Ann. Refused when she would land.
                goal = new WarBook.Goal();
                goal.attacker = annKingdom;
                goal.defender = benKingdom;
                rt.state.wars.goals.add(goal);
                as(ann, "tpa " + ben.getUUID());
                as(ben, "tpaccept " + ann.getUUID());
                helper.assertTrue(!near(ann, benAt), "Ann teleported into enemy land during a war");
                rt.state.wars.goals.remove(goal);
                goal = null;

                as(ann, "tpa " + ben.getUUID());
                as(ben, "tpdeny");
                helper.assertTrue(!near(ann, benAt), "A denied request moved Ann");
                as(ann, "tpa " + ben.getUUID());
                as(ben, "tpaccept");
                helper.assertTrue(near(ann, benAt), "An accepted /tpa did not take Ann to Ben: " + ann.blockPosition() + " vs " + benAt);

                ann.teleportTo(annAt.getX() + 0.5, kit.y, annAt.getZ() + 0.5);
                as(ann, "tpahere " + ben.getUUID());
                as(ben, "tpaccept " + ann.getUUID());
                helper.assertTrue(near(ben, ann.blockPosition()), "An accepted /tpahere did not bring Ben to Ann");

                rt.knobs.tpaEnabled = false;
                as(ann, "tpa " + ben.getUUID());
                helper.assertTrue(charter.mc.cmd.TpaCommands.book().waitingOn(new charter.id.PlayerId(ben.getUUID()), rt.clock.now(), 60).isEmpty(),
                        "A request was sent with /tpa off");
                helper.succeed();
            } finally {
                if (goal != null) rt.state.wars.goals.remove(goal);
                rt.knobs.teleportWarmupSeconds = warmWas;
                rt.knobs.teleportCooldownSeconds = coolWas;
                rt.knobs.tpaEnabled = onWas;
            }
        }
    }

    @GameTest(maxTicks = 100)
    public void aPrisonerCannotSendOrAccept(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            boolean labourWas = rt.knobs.labourTerms;
            try {
                rt.knobs.labourTerms = true;
                ServerPlayer lord = kit.faction("TpaJail");
                OrgId org = kit.orgOf(lord);
                kit.keep(lord);
                ServerPlayer held = kit.outsider();
                rt.state.touch(new charter.id.PlayerId(held.getUUID()), "held", rt.clock.now());
                kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack().withSuppressedOutput(),
                        "charter admin justice bond " + held.getUUID() + " \"" + rt.describe.org(org) + "\" 2h");
                helper.assertTrue(charter.mc.cmd.TpaCommands.held(rt, held), "The bonded player does not count as held");
                as(held, "tpa " + lord.getUUID());
                helper.assertTrue(charter.mc.cmd.TpaCommands.book().waitingOn(new charter.id.PlayerId(lord.getUUID()), rt.clock.now(), 60).isEmpty(),
                        "A prisoner sent a teleport request");
                as(lord, "tpa " + held.getUUID());
                helper.assertTrue(charter.mc.cmd.TpaCommands.book().waitingOn(new charter.id.PlayerId(held.getUUID()), rt.clock.now(), 60).isEmpty(),
                        "A request reached a prisoner");
                kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack().withSuppressedOutput(),
                        "charter admin justice free " + held.getUUID());
                helper.succeed();
            } finally {
                rt.knobs.labourTerms = labourWas;
            }
        }
    }
}
