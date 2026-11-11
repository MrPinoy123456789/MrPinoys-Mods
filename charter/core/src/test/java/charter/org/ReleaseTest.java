package charter.org;

import charter.Fixture;
import charter.gov.Preset;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.BreakAway;
import charter.org.actions.Expel;
import charter.org.actions.Leave;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** Leaving and expelling are for Lords and staff (owner, 2026-11-11), with both knobs flipping it back. */
public final class ReleaseTest {

    private static final PlayerId KRIS = player("ReleaseKris");
    private static final PlayerId BOB = player("ReleaseBob");
    private static final PlayerId GIL = player("ReleaseGil");
    private static final PlayerId DEE = player("ReleaseDee");

    private ReleaseTest() {
    }

    public static void run() {
        aMemberCannotLeaveButTheLordCan();
        onlyTheLordAndStaffExpel();
        theKnobsBringTheOldWayBack();
    }

    /** The shipped values: members kept in, expel for Lords. */
    private static Fixture live() {
        Fixture f = new Fixture();
        f.knobs.membersCanLeave = false;
        f.knobs.expelLordsOnly = true;
        return f;
    }

    static void aMemberCannotLeaveButTheLordCan() {
        Fixture f = live();
        OrgId org = f.found("Releasia", Preset.LORDSHIP, KRIS, BOB, GIL);
        eq("leave: a member is refused", Release.LEAVE_LORDS_ONLY.key(), f.as(BOB, new Leave(BOB)).reasonKey());
        check("leave: and is still a member", f.state.isMember(BOB, org));
        eq("leave: a member cannot break away either", Release.LEAVE_LORDS_ONLY.key(), f.as(BOB, new BreakAway(BOB)).reasonKey());
        check("leave: staff release a member", f.admin(new Leave(GIL)).done() && f.state.membership(GIL).isEmpty());
        check("leave: the Lord may leave", f.as(KRIS, new Leave(KRIS)).done() && f.state.membership(KRIS).isEmpty());
    }

    static void onlyTheLordAndStaffExpel() {
        Fixture f = live();
        OrgId org = f.found("Expellia", Preset.LORDSHIP, KRIS, BOB, GIL, DEE);
        check("expel: the Lord grants Bob the manage members power",
                f.as(KRIS, new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(BOB), GrantScope.ANY, false, 0)).done());
        eq("expel: an officer who is not the Lord is refused", Release.EXPEL_LORDS_ONLY.key(), f.as(BOB, new Expel(org, GIL)).reasonKey());
        check("expel: and Gil stays", f.state.isMember(GIL, org));
        check("expel: the Lord expels", f.as(KRIS, new Expel(org, GIL)).done() && !f.state.isMember(GIL, org));
        check("expel: staff expel", f.admin(new Expel(org, DEE)).done() && !f.state.isMember(DEE, org));
    }

    static void theKnobsBringTheOldWayBack() {
        Fixture f = live();
        OrgId org = f.found("Oldways", Preset.LORDSHIP, KRIS, BOB, GIL);
        f.as(KRIS, new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(BOB), GrantScope.ANY, false, 0));
        f.knobs.expelLordsOnly = false;
        check("knobs: with expelLordsOnly off an officer expels", f.as(BOB, new Expel(org, GIL)).done() && !f.state.isMember(GIL, org));
        f.knobs.membersCanLeave = true;
        check("knobs: with membersCanLeave on a member leaves", f.as(BOB, new Leave(BOB)).done() && f.state.membership(BOB).isEmpty());
    }
}
