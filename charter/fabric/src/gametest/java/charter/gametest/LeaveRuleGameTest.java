package charter.gametest;

import charter.engine.Actor;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.cmd.LeaveRule;
import charter.org.Release;
import charter.org.actions.Expel;
import charter.org.actions.Leave;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Leaving and expelling are for Lords and staff (owner, 2026-11-11): a member cannot leave alone and sees no Leave
 * button, a Lord can, an officer with the manage members power but not the Lord office cannot expel, the Lord (by
 * /charter lord expel) and staff (/charter admin faction remove) can, and both knobs bring the old way back.
 * Synchronous, so the knobs are restored before any other test looks.
 */
public final class LeaveRuleGameTest {

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static void console(LandKit kit, String command) {
        kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static ServerPlayer member(LandKit kit, OrgId org) {
        ServerPlayer p = kit.outsider();
        console(kit, "charter admin faction add \"" + kit.rt.describe.org(org) + "\" " + p.getUUID());
        kit.helper.assertTrue(kit.rt.state.isMember(id(p), org), "faction add did not take the player in");
        return p;
    }

    @GameTest(maxTicks = 100)
    public void onlyLordsAndStaffLetPeopleOut(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            boolean leaveWas = rt.knobs.membersCanLeave;
            boolean expelWas = rt.knobs.expelLordsOnly;
            try {
                rt.knobs.membersCanLeave = false;
                rt.knobs.expelLordsOnly = true;
                ServerPlayer lord = kit.faction("KeptIn");
                OrgId org = kit.orgOf(lord);
                ServerPlayer bob = member(kit, org);
                ServerPlayer gil = member(kit, org);
                ServerPlayer dee = member(kit, org);
                ServerPlayer eve = member(kit, org);

                var refused = rt.engine.run(new Actor.Player(id(bob)), new Leave(id(bob)));
                helper.assertTrue(refused.reasonKey() != null && refused.reasonKey().equals(Release.LEAVE_LORDS_ONLY.key()),
                        "A member was not refused leaving: " + refused);
                helper.assertTrue(rt.state.isMember(id(bob), org), "The member left anyway");
                helper.assertTrue(!LeaveRule.mayLeaveAlone(rt, id(bob)), "The book would show a member the Leave button");
                helper.assertTrue(LeaveRule.mayLeaveAlone(rt, id(lord)), "The book would not show the Lord the Leave button");

                helper.assertTrue(rt.engine.run(new Actor.Player(id(lord)),
                        new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(id(bob)), GrantScope.ANY, false, 0)).done(),
                        "The Lord could not give Bob the manage members power");
                var officer = rt.engine.run(new Actor.Player(id(bob)), new Expel(org, id(gil)));
                helper.assertTrue(Release.EXPEL_LORDS_ONLY.key().equals(officer.reasonKey()), "An officer who is not the Lord expelled: " + officer);
                kit.server.getCommands().performPrefixedCommand(bob.createCommandSourceStack(), "charter lord expel " + gil.getUUID());
                helper.assertTrue(rt.state.isMember(id(gil), org), "An officer expelled by the Lord's command");

                kit.server.getCommands().performPrefixedCommand(lord.createCommandSourceStack(), "charter lord expel " + gil.getUUID());
                helper.assertTrue(!rt.state.isMember(id(gil), org), "The Lord could not expel by /charter lord expel");
                console(kit, "charter admin faction remove \"" + rt.describe.org(org) + "\" " + dee.getUUID());
                helper.assertTrue(!rt.state.isMember(id(dee), org), "Staff could not remove a member");

                rt.knobs.expelLordsOnly = false;
                helper.assertTrue(rt.engine.run(new Actor.Player(id(bob)), new Expel(org, id(eve))).done(), "With expelLordsOnly off the officer still could not expel");
                rt.knobs.membersCanLeave = true;
                helper.assertTrue(rt.engine.run(new Actor.Player(id(bob)), new Leave(id(bob))).done(), "With membersCanLeave on a member still could not leave");
                rt.knobs.membersCanLeave = false;

                helper.assertTrue(rt.engine.run(new Actor.Player(id(lord)), new Leave(id(lord))).done(), "The Lord could not leave");
                helper.succeed();
            } finally {
                rt.knobs.membersCanLeave = leaveWas;
                rt.knobs.expelLordsOnly = expelWas;
            }
        }
    }

    /** Audit DO_NOW 6 (CC-1): a member released by the Lord loses a power given by name, and coming back does not restore it. */
    @GameTest(maxTicks = 100)
    public void aReleasedMemberLosesTheirPersonalPower(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            ServerPlayer lord = kit.faction("GrantEnds");
            OrgId org = kit.orgOf(lord);
            ServerPlayer bob = member(kit, org);
            ServerPlayer gil = member(kit, org);
            helper.assertTrue(rt.engine.run(new Actor.Player(id(lord)),
                    new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(id(bob)), GrantScope.ANY, false, 0)).done(),
                    "The Lord could not give Bob a power");
            var grant = rt.state.grants().stream().filter(g -> !g.revoked() && g.recipient.equals(new Holder.OfPlayer(id(bob)))).findFirst();
            helper.assertTrue(grant.isPresent(), "No grant names Bob");

            kit.server.getCommands().performPrefixedCommand(lord.createCommandSourceStack(), "charter lord expel " + bob.getUUID());
            helper.assertTrue(!rt.state.isMember(id(bob), org), "The Lord did not release Bob");
            helper.assertTrue(grant.get().revoked(), "Bob kept the power after he was released");

            console(kit, "charter admin faction add \"" + rt.describe.org(org) + "\" " + bob.getUUID());
            helper.assertTrue(rt.state.isMember(id(bob), org), "Staff could not take Bob back");
            boolean before = rt.knobs.expelLordsOnly;
            try {
                // With the Lords only rule off, only the power itself would let Bob expel: it must be gone.
                rt.knobs.expelLordsOnly = false;
                var tried = rt.engine.run(new Actor.Player(id(bob)), new Expel(org, id(gil)));
                helper.assertTrue(!tried.done() && rt.state.isMember(id(gil), org), "Coming back brought Bob's power back: " + tried);
            } finally {
                rt.knobs.expelLordsOnly = before;
            }
            helper.succeed();
        }
    }
}
