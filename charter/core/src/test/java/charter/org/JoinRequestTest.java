package charter.org;

import charter.Fixture;
import charter.engine.Outcome;
import charter.gov.Preset;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AcceptInvite;
import charter.org.actions.AddMember;
import charter.org.actions.Admit;
import charter.org.actions.Apply;
import charter.org.actions.Expel;
import charter.org.actions.InviteMember;
import charter.org.actions.Reject;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** B3: asking to join, being admitted or turned away, and requests that lapse. */
public final class JoinRequestTest {

    static final PlayerId KRIS = player("Kris");
    static final PlayerId GIL = player("Gil");
    static final PlayerId DEE = player("Dee");

    private JoinRequestTest() {
    }

    public static void run() {
        admitMakesAMember();
        rejectLeavesNothing();
        aRequestLapses();
        onlyThoseWithThePowerAdmit();
        oneRequestAtATime();
        anInviteAcceptedClearsTheRequest();
        everyRouteIntoAKingdomClearsTheRequest();
        anOperatorCanRejectARequest();
        theJoinGateNeedsALink();
        anInviteCanBeDeclined();
    }

    private static OrgId world(Fixture f) {
        OrgId org = f.found("Ashfall", Preset.LORDSHIP, KRIS, GIL);
        f.seen(DEE);
        return org;
    }

    static void admitMakesAMember() {
        Fixture f = new Fixture();
        f.seen(KRIS, DEE);
        f.as(KRIS, new charter.org.actions.Found(KRIS, "Ashfall", Preset.LORDSHIP));
        OrgId org = f.state.orgNamed("Ashfall").orElseThrow().id;
        eq("1: forming at first", OrgStatus.FORMING, f.org(org).status());
        check("1: Dee asks", f.as(DEE, new Apply(DEE, org)).done());
        check("1: the request is open", f.state.joinRequest(org, DEE).isPresent());
        check("1: the Lord admits", f.as(KRIS, new Admit(org, DEE)).done());
        check("1: Dee is a member", f.state.isMember(DEE, org));
        check("1: the request is gone", f.state.joinRequest(org, DEE).isEmpty());
        eq("1: a second member activates it", OrgStatus.ACTIVE, f.org(org).status());
    }

    static void rejectLeavesNothing() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        check("2: the Lord rejects", f.as(KRIS, new Reject(org, DEE)).done());
        check("2: no member", !f.state.isMember(DEE, org));
        check("2: no request", f.state.joinRequest(org, DEE).isEmpty());
    }

    static void aRequestLapses() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        f.pass(charter.time.Durations.days(f.knobs.joinRequestDays) + 60_000, KRIS, GIL, DEE);
        check("3: the request lapsed", f.state.joinRequest(org, DEE).isEmpty());
        long lapsed = f.state.history.entries().stream().filter(e -> e.event() instanceof OrgEvents.RequestLapsed).count();
        eq("3: one RequestLapsed", 1L, lapsed);
    }

    static void onlyThoseWithThePowerAdmit() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        Outcome refused = f.as(GIL, new Admit(org, DEE));
        check("4: a plain member cannot admit", refused.refused());
        check("4: the request stands", f.state.joinRequest(org, DEE).isPresent());
    }

    static void oneRequestAtATime() {
        Fixture f = new Fixture();
        OrgId ashfall = world(f);
        PlayerId lee = player("Lee");
        f.found("Brightwater", Preset.LORDSHIP, lee, player("Max"));
        OrgId bright = f.state.orgNamed("Brightwater").orElseThrow().id;
        f.as(DEE, new Apply(DEE, ashfall));
        eq("5: a second ask anywhere is refused", OrgReasons.ALREADY_ASKING.key(), f.as(DEE, new Apply(DEE, bright)).reasonKey());
        eq("5: the same faction too", OrgReasons.ALREADY_ASKING.key(), f.as(DEE, new Apply(DEE, ashfall)).reasonKey());
        eq("5: a member cannot ask", OrgReasons.ALREADY_MEMBER.key(), f.as(GIL, new Apply(GIL, bright)).reasonKey());
    }

    static void anInviteAcceptedClearsTheRequest() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        check("6: invited as well", f.as(KRIS, new InviteMember(org, DEE)).done());
        check("6: accepted", f.as(DEE, new AcceptInvite(DEE, org)).done());
        check("6: the request went with it", f.state.joinRequest(org, DEE).isEmpty());
        eq("6: a later admit is refused", OrgReasons.NO_REQUEST.key(), f.as(KRIS, new Admit(org, DEE)).reasonKey());
    }

    static void everyRouteIntoAKingdomClearsTheRequest() {
        // An operator adds the player straight in (the live bug: the request stayed behind).
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        check("7: an operator adds Dee", f.admin(new charter.org.actions.AddMember(org, DEE)).done());
        check("7: AddMember cleared the request", f.state.joinRequestOf(DEE).isEmpty());

        // Joining a different kingdom than the one asked.
        Fixture g = new Fixture();
        OrgId ashfall = world(g);
        PlayerId lee = player("Lee");
        g.found("Brightwater", Preset.LORDSHIP, lee, player("Max"));
        OrgId bright = g.state.orgNamed("Brightwater").orElseThrow().id;
        g.as(DEE, new Apply(DEE, ashfall));
        g.admin(new charter.org.actions.AddMember(bright, DEE));
        check("7: joining another kingdom clears the request too", g.state.joinRequestOf(DEE).isEmpty());

        // Signing on as a mercenary.
        Fixture h = new Fixture();
        OrgId hOrg = world(h);
        h.as(DEE, new Apply(DEE, hOrg));
        check("7: Dee signs on as a mercenary", h.as(DEE, new charter.org.actions.ChooseMercenaryRace(DEE, hOrg)).done());
        check("7: the mercenary has no request", h.state.joinRequestOf(DEE).isEmpty());

        // The raw state join, which appointments and founding use.
        Fixture i = new Fixture();
        OrgId iOrg = world(i);
        i.as(DEE, new Apply(DEE, iOrg));
        i.state.join(DEE, iOrg, i.clock.now());
        check("7: State.join clears the request", i.state.joinRequestOf(DEE).isEmpty());

        // A kingdom that dissolves takes its requests.
        Fixture j = new Fixture();
        OrgId jOrg = world(j);
        j.as(DEE, new Apply(DEE, jOrg));
        j.state.setStatus(jOrg, OrgStatus.DISSOLVED);
        check("7: a dissolved kingdom keeps no requests", j.state.joinRequestOf(DEE).isEmpty());
    }

    static void anOperatorCanRejectARequest() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        check("8: an operator rejects", f.admin(new Reject(org, DEE)).done());
        check("8: the request is gone", f.state.joinRequestOf(DEE).isEmpty());
        check("8: nobody joined", !f.state.isMember(DEE, org));
        eq("8: a second reject finds nothing", OrgReasons.NO_REQUEST.key(), f.admin(new Reject(org, DEE)).reasonKey());
    }

    /** The host's join gate (Charter's Discord link rule): it turns away asking, invites and answers, never an admin. */
    static void theJoinGateNeedsALink() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(DEE, new Apply(DEE, org));
        f.state.joinGate = p -> !p.equals(DEE);
        eq("gate: an old request cannot be admitted", "they_not_linked", f.as(KRIS, new Admit(org, DEE)).reasonKey());
        f.as(KRIS, new Reject(org, DEE));
        eq("gate: asking is refused", "not_linked", f.as(DEE, new Apply(DEE, org)).reasonKey());
        eq("gate: inviting is refused", "they_not_linked", f.as(KRIS, new InviteMember(org, DEE)).reasonKey());
        check("gate: an admin still adds", f.admin(new AddMember(org, DEE)).done());
        check("gate: Dee is in", f.state.isMember(DEE, org));
        f.state.joinGate = p -> true;
        f.admin(new Expel(org, DEE));
        check("gate: open again, asking works", f.as(DEE, new Apply(DEE, org)).done());
    }

    static void anInviteCanBeDeclined() {
        Fixture f = new Fixture();
        OrgId org = world(f);
        f.as(KRIS, new InviteMember(org, DEE));
        eq("decline: only the invited player", "not_you", f.as(GIL, new charter.org.actions.DeclineInvite(DEE, org)).reasonKey());
        check("decline: Dee says no", f.as(DEE, new charter.org.actions.DeclineInvite(DEE, org)).done());
        check("decline: the invite is gone", f.state.invite(org, DEE).isEmpty() && !f.state.isMember(DEE, org));
        eq("decline: nothing left to decline", "no_invite", f.as(DEE, new charter.org.actions.DeclineInvite(DEE, org)).reasonKey());
    }
}
