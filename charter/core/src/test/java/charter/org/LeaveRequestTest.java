package charter.org;

import charter.Fixture;
import charter.contract.ContractReasons;
import charter.contract.Justice;
import charter.contract.Term;
import charter.contract.actions.AdminFree;
import charter.contract.actions.AdminImprison;
import charter.gov.Preset;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.org.actions.AnswerLeave;
import charter.org.actions.AskToLeave;
import charter.time.Durations;

import java.util.List;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** Asking to leave (owner, 2026-11-12), and staff setting and clearing prisoner and bonded status. */
public final class LeaveRequestTest {

    private static final PlayerId KRIS = player("AskKris");
    private static final PlayerId BOB = player("AskBob");
    private static final PlayerId GIL = player("AskGil");

    private LeaveRequestTest() {
    }

    public static void run() {
        askReleaseAndKeep();
        staffPrisonerAndBonded();
    }

    static void askReleaseAndKeep() {
        Fixture f = new Fixture();
        f.knobs.membersCanLeave = false;
        f.knobs.expelLordsOnly = true;
        OrgId org = f.found("Askland", Preset.LORDSHIP, KRIS, BOB, GIL);
        eq("ask: the Lord just leaves instead", AskToLeave.JUST_LEAVE.key(), f.as(KRIS, new AskToLeave(KRIS)).reasonKey());
        check("ask: Bob asks to leave", f.as(BOB, new AskToLeave(BOB)).done() && f.state.leaveRequestOf(BOB).isPresent());
        eq("ask: the request names the kingdom", org, f.state.leaveRequestOf(BOB).orElseThrow().kingdom());
        eq("ask: not twice", AskToLeave.ALREADY.key(), f.as(BOB, new AskToLeave(BOB)).reasonKey());
        eq("ask: only Bob asks for Bob", OrgReasons.NOT_YOU.key(), f.as(GIL, new AskToLeave(BOB)).reasonKey());

        f.as(KRIS, new GrantPower(org, Power.MANAGE_MEMBERS, new Holder.OfPlayer(GIL), GrantScope.ANY, false, 0));
        eq("ask: an officer who is not the Lord cannot answer", Release.EXPEL_LORDS_ONLY.key(),
                f.as(GIL, new AnswerLeave(org, BOB, true)).reasonKey());

        check("ask: the Lord keeps Bob", f.as(KRIS, new AnswerLeave(org, BOB, false)).done());
        check("ask: Bob stays, the request is gone", f.state.isMember(BOB, org) && f.state.leaveRequestOf(BOB).isEmpty());
        eq("ask: Bob waits before asking again", AskToLeave.COOLDOWN.key(), f.as(BOB, new AskToLeave(BOB)).reasonKey());
        f.clock.advance(Durations.hours(24));
        check("ask: a day later he asks again", f.as(BOB, new AskToLeave(BOB)).done());
        eq("ask: no answer without a request", AnswerLeave.NO_REQUEST.key(), f.as(KRIS, new AnswerLeave(org, GIL, true)).reasonKey());
        check("ask: the Lord releases Bob", f.as(KRIS, new AnswerLeave(org, BOB, true)).done());
        check("ask: Bob is out and the request is gone", f.state.membership(BOB).isEmpty() && f.state.leaveRequestOf(BOB).isEmpty());
        check("ask: Bob's own grant would have ended too; Gil's stays",
                f.state.grants().stream().anyMatch(g -> !g.revoked() && g.recipient.equals(new Holder.OfPlayer(GIL))));

        f.as(GIL, new AskToLeave(GIL));
        check("ask: staff release Gil some other way, and the request goes with him",
                f.admin(new charter.org.actions.Leave(GIL)).done() && f.state.leaveRequestOf(GIL).isEmpty());
    }

    static void staffPrisonerAndBonded() {
        charter.siege.SiegeTest.World w = charter.siege.SiegeTest.world();
        Fixture f = w.f;
        f.knobs.labourTerms = true;
        Core keep = w.keep;
        PlayerId held = player("HeldOne");
        f.state.touch(held, "HeldOne", f.clock.now());
        List<Term> bond = List.of(new Term.Tether(Durations.hours(2), keep.id));
        eq("staff: a player cannot do this", OrgReasons.NOT_YOU.key(), f.as(charter.siege.SiegeTest.KRIS, new AdminImprison(held, w.ashfall, bond)).reasonKey());
        check("staff: bond a player to Ashfall's keep", f.admin(new AdminImprison(held, w.ashfall, bond)).done());
        check("staff: they are held", Justice.holding(f.state, f.knobs, held, f.clock.now()).isPresent());
        eq("staff: not twice", ContractReasons.ALREADY_HELD.key(),
                f.admin(new AdminImprison(held, w.ashfall, List.of(new Term.Confinement(Durations.hours(1), keep.id, "Cell")))).reasonKey());
        check("staff: free them", f.admin(new AdminFree(held)).done() && Justice.holding(f.state, f.knobs, held, f.clock.now()).isEmpty());
        eq("staff: nothing left to free", ContractReasons.NOT_HELD.key(), f.admin(new AdminFree(held)).reasonKey());
        check("staff: right away again, no cooldown for staff", f.admin(new AdminImprison(held, w.ashfall,
                List.of(new Term.Confinement(Durations.hours(1), keep.id, "Cell")))).done());
        f.knobs.labourTerms = false;
        f.admin(new AdminFree(held));
        check("staff: no bond while labourTerms is off", !f.admin(new AdminImprison(held, w.ashfall, bond)).done());
    }
}
