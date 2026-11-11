package charter.grant;

import charter.Fixture;
import charter.gov.Preset;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AddMember;
import charter.org.actions.Expel;
import charter.org.actions.Leave;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** A power given to a player by name ends when they leave the kingdom (audit DO_NOW 6, CC-1). */
public final class PersonalGrantsTest {

    private static final PlayerId KRIS = player("GrantKris");
    private static final PlayerId BOB = player("GrantBob");
    private static final PlayerId GIL = player("GrantGil");

    private PersonalGrantsTest() {
    }

    public static void run() {
        anExpelledMemberLosesTheirPowerForGood();
        leavingEndsItToo();
    }

    private static Grant grantTo(Fixture f, OrgId org, PlayerId who) {
        check("grants: the Lord gives a power by name",
                f.as(KRIS, new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(who), GrantScope.ANY, false, 0)).done());
        return f.state.grants().stream().filter(g -> !g.revoked() && g.recipient.equals(new Holder.OfPlayer(who))).findFirst().orElseThrow();
    }

    static void anExpelledMemberLosesTheirPowerForGood() {
        Fixture f = new Fixture();
        OrgId org = f.found("Grantia", Preset.LORDSHIP, KRIS, BOB, GIL);
        Grant g = grantTo(f, org, BOB);
        int before = f.state.history.of(GrantEvents.Revoked.class).size();
        check("grants: the Lord expels Bob", f.as(KRIS, new Expel(org, BOB)).done());
        check("grants: Bob's power ended with his place", g.revoked());
        eq("grants: one Revoked is recorded", before + 1, f.state.history.of(GrantEvents.Revoked.class).size());
        check("grants: staff take Bob back", f.admin(new AddMember(org, BOB)).done());
        eq("grants: coming back does not bring the power back", "needs_vote", f.as(BOB, new Expel(org, GIL)).reasonKey());
        check("grants: Gil is still in", f.state.isMember(GIL, org));
    }

    static void leavingEndsItToo() {
        Fixture f = new Fixture();
        OrgId org = f.found("Grantwell", Preset.LORDSHIP, KRIS, BOB, GIL);
        Grant bobs = grantTo(f, org, BOB);
        Grant gils = grantTo(f, org, GIL);
        check("grants: Bob leaves", f.as(BOB, new Leave(BOB)).done());
        check("grants: Bob's power ended", bobs.revoked());
        check("grants: Gil's own grant is untouched", !gils.revoked());
    }
}
