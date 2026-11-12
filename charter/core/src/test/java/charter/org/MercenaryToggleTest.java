package charter.org;

import charter.Fixture;
import charter.gov.Preset;
import charter.guild.Guild;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AddMember;
import charter.org.actions.ChooseMercenaryRace;
import charter.org.actions.Leave;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** Mercenaries closed for now (owner, 2026-11-12): no new ones, the ones there are stay, and the knob opens it again. */
public final class MercenaryToggleTest {

    private static final PlayerId KRIS = player("TogKris");
    private static final PlayerId BOB = player("TogBob");
    private static final PlayerId OLD = player("TogOldMerc");
    private static final PlayerId NEW = player("TogNewcomer");
    private static final PlayerId STAFF = player("TogStaffMade");
    private static final PlayerId STAFF2 = player("TogStaffMade2");
    private static final PlayerId GUEST = player("TogGuest");

    private MercenaryToggleTest() {
    }

    public static void run() {
        Fixture f = new Fixture();
        OrgId org = f.found("Togland", Preset.LORDSHIP, KRIS, BOB);
        check("merc toggle: a mercenary from before", f.as(OLD, new ChooseMercenaryRace(OLD, org)).done() && Guild.mercenary(f.state, OLD));

        f.knobs.mercenaryChoiceEnabled = false;
        eq("merc toggle: a newcomer cannot become one", OrgReasons.MERC_CLOSED.key(), f.as(NEW, new ChooseMercenaryRace(NEW, org)).reasonKey());
        check("merc toggle: and has no race", f.state.raceOf(NEW).isEmpty());
        check("merc toggle: the mercenary from before stays one", Guild.mercenary(f.state, OLD));
        check("merc toggle: staff can still make one", f.admin(new ChooseMercenaryRace(STAFF, org)).done() && Guild.mercenary(f.state, STAFF));

        // Owner, "Let them be guests": a kingdomless race can still be picked, and makes a guest, not a mercenary.
        check("merc toggle: staff add a kingdomless race", f.admin(new charter.org.actions.CreateRace("Togblin")).done());
        OrgId togblin = f.state.orgNamed("Togblin").map(o -> o.id).orElseThrow();
        check("merc toggle: a newcomer picks the kingdomless race", f.as(GUEST, new ChooseMercenaryRace(GUEST, togblin)).done());
        check("merc toggle: and has it", f.state.raceOf(GUEST).map(togblin::equals).orElse(false));
        check("merc toggle: but is a guest, no mercenary", !Guild.mercenary(f.state, GUEST) && f.state.player(GUEST).notMercenary);
        f.admin(new charter.org.actions.CreateRace("Togfolk"));
        OrgId togfolk = f.state.orgNamed("Togfolk").map(o -> o.id).orElseThrow();
        eq("merc toggle: and cannot pick again", OrgReasons.RACE_CHOSEN.key(), f.as(GUEST, new ChooseMercenaryRace(GUEST, togfolk)).reasonKey());
        check("merc toggle: staff making a Togblin makes a real mercenary",
                f.admin(new ChooseMercenaryRace(STAFF2, togblin)).done() && Guild.mercenary(f.state, STAFF2));
        check("merc toggle: the guest is taken into a kingdom", f.admin(new AddMember(org, GUEST)).done() && !f.state.player(GUEST).notMercenary);

        check("merc toggle: staff release Bob", f.admin(new Leave(BOB)).done() && f.state.membership(BOB).isEmpty());
        check("merc toggle: Bob keeps his race", f.state.raceOf(BOB).map(org::equals).orElse(false));
        check("merc toggle: but is no mercenary", !Guild.mercenary(f.state, BOB));
        f.state.touch(BOB, "TogBob", f.clock.now());
        eq("merc toggle: his mercenary clock does not start", 0L, f.state.player(BOB).mercSince);

        check("merc toggle: staff move the old mercenary into a kingdom", f.admin(new AddMember(org, OLD)).done() && !Guild.mercenary(f.state, OLD));
        check("merc toggle: Bob taken back in loses the mark", f.admin(new AddMember(org, BOB)).done() && !f.state.player(BOB).notMercenary);

        f.knobs.mercenaryChoiceEnabled = true;
        check("merc toggle: open again, Bob leaves", f.as(BOB, new Leave(BOB)).done());
        check("merc toggle: and is a mercenary as before", Guild.mercenary(f.state, BOB));
        check("merc toggle: a newcomer may choose again", f.as(NEW, new ChooseMercenaryRace(NEW, org)).done());
    }
}
