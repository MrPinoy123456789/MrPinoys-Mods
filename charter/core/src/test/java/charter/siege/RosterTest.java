package charter.siege;

import charter.Fixture;
import charter.engine.Reason;
import charter.gov.Preset;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.MemberRecord;
import charter.org.actions.CreateSubOrg;
import charter.season.Roster;
import charter.season.SeasonBook;
import charter.season.Thrones;
import charter.time.Durations;

import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** The war roster (owner, 2026-11-12): 7 days in a kingdom before fighting for it, kept across moves inside it. */
public final class RosterTest {

    private static final PlayerId KRIS = player("RosterKris");
    private static final PlayerId GIL = player("RosterGil");
    private static final PlayerId NEW = player("RosterNew");
    private static final PlayerId ZED = player("RosterZed");
    private static final PlayerId ANN = player("RosterAnn");

    private RosterTest() {
    }

    public static void run() {
        aNewMemberWaitsSevenDays();
        aMoveInsideTheKingdomKeepsTheTime();
        leavingAndComingBackStartsAgain();
        anOldSaveCountsFromJoining();
        staffAllowAndDeny();
        theOutpostSideLeavesOutTheNew();
        aNewKingdomIsSafeForTheSameDays();
        aThroneChallengeTakesItsRosterAtTheStart();
        timeReadsShort();
    }

    private static Fixture fixture() {
        Fixture f = new Fixture();
        f.knobs.warMemberDays = 7;
        return f;
    }

    static void aNewMemberWaitsSevenDays() {
        Fixture f = fixture();
        OrgId ashfall = f.found("Ashfall", Preset.LORDSHIP, KRIS, GIL);
        long now = f.clock.now();
        check("roster: a member of a day is too new", !Roster.mayFight(f.state, f.knobs, now, GIL));
        Reason why = Roster.refusal(f.state, f.knobs, now, GIL);
        check("roster: the refusal names the kingdom and the wait", why != null && why.text().contains("Ashfall") && why.text().contains("7d"));
        f.passDays(7);
        check("roster: after 7 days they fight", Roster.mayFight(f.state, f.knobs, f.clock.now(), GIL));
        eq("roster: no refusal once eligible", null, Roster.refusal(f.state, f.knobs, f.clock.now(), GIL));
        check("roster: no kingdom, no fight", !Roster.mayFight(f.state, f.knobs, f.clock.now(), NEW));
        eq("roster: no kingdom, no roster refusal (the mode says why)", null, Roster.refusal(f.state, f.knobs, f.clock.now(), NEW));
        f.knobs.warMemberDays = 0;
        f.seen(NEW);
        f.found("Brinewatch", Preset.LORDSHIP, ZED, ANN);
        check("roster: 0 days turns the rule off", Roster.mayFight(f.state, f.knobs, f.clock.now(), ANN));
        check("roster: ashfall still exists", f.state.org(ashfall).isPresent());
    }

    static void aMoveInsideTheKingdomKeepsTheTime() {
        Fixture f = fixture();
        OrgId ashfall = f.found("Ashfall", Preset.LORDSHIP, KRIS, GIL);
        long joined = f.state.membership(GIL).orElseThrow().inKingdomSince();
        f.passDays(8);
        var made = f.admin(new CreateSubOrg(ashfall, "Ash Vale", Preset.LORDSHIP, GIL));
        check("roster: the sub-faction was made: " + made, made.done());
        MemberRecord now = f.state.membership(GIL).orElseThrow();
        check("roster: they moved into the sub-faction", !now.org().equals(ashfall));
        eq("roster: the move kept their time in the kingdom", joined, now.inKingdomSince());
        check("roster: so they still fight", Roster.mayFight(f.state, f.knobs, f.clock.now(), GIL));
        check("roster: joinedAt itself is the move", now.joinedAt() > joined);
        // An appointment straight over a membership keeps it too.
        f.state.join(GIL, ashfall, f.clock.now());
        eq("roster: a join over a membership in the same kingdom keeps the time", joined, f.state.membership(GIL).orElseThrow().inKingdomSince());
    }

    static void leavingAndComingBackStartsAgain() {
        Fixture f = fixture();
        OrgId ashfall = f.found("Ashfall", Preset.LORDSHIP, KRIS, GIL);
        f.passDays(8);
        f.state.leave(GIL, f.clock.now());
        f.passDays(1);
        f.state.join(GIL, ashfall, f.clock.now());
        check("roster: coming back later starts again", !Roster.mayFight(f.state, f.knobs, f.clock.now(), GIL));
        OrgId brine = f.found("Brinewatch", Preset.LORDSHIP, ZED, ANN);
        f.passDays(8);
        f.state.leave(GIL, f.clock.now());
        f.state.join(GIL, brine, f.clock.now());
        check("roster: moving to another kingdom starts again", !Roster.mayFight(f.state, f.knobs, f.clock.now(), GIL));
        var record = f.state.knownPlayer(GIL).orElseThrow();
        eq("roster: leaving notes the kingdom", ashfall, record.formerKingdom);
        check("roster: and when they had joined it", record.formerKingdomSince > 0 && record.formerLeftAt == f.clock.now());
    }

    static void anOldSaveCountsFromJoining() {
        MemberRecord old = new MemberRecord(KRIS, new OrgId(java.util.UUID.randomUUID()), 1234L, Set.of(), 0L);
        eq("roster: a record with no kingdomSince counts from joinedAt", 1234L, old.inKingdomSince());
        eq("roster: the four-field record keeps them equal", 99L, new MemberRecord(KRIS, old.org(), 99L, Set.of()).inKingdomSince());
    }

    static void staffAllowAndDeny() {
        Fixture f = fixture();
        f.found("Ashfall", Preset.LORDSHIP, KRIS, GIL);
        long now = f.clock.now();
        f.state.season.rosterAllow.add(GIL);
        check("roster: an allowed member fights at once", Roster.mayFight(f.state, f.knobs, now, GIL));
        f.state.season.rosterAllow.remove(GIL);
        f.passDays(8);
        f.state.season.rosterDeny.add(GIL);
        check("roster: a denied member never fights", !Roster.mayFight(f.state, f.knobs, f.clock.now(), GIL));
        eq("roster: the deny says so", Roster.BENCHED, Roster.refusal(f.state, f.knobs, f.clock.now(), GIL));
    }

    static void theOutpostSideLeavesOutTheNew() {
        Fixture f = fixture();
        OrgId ashfall = f.found("Ashfall", Preset.LORDSHIP, KRIS);
        f.passDays(8);
        f.seen(GIL);
        f.state.join(GIL, ashfall, f.clock.now());
        long now = f.clock.now();
        eq("roster: an old member takes outposts for their kingdom", ashfall, Roster.fighterSide(f.state, f.knobs, now, KRIS));
        eq("roster: a new one counts for nobody", null, Roster.fighterSide(f.state, f.knobs, now, GIL));
        eq("roster: but is still on the kingdom's side for walking its plot", ashfall, charter.season.Seasons.sideOf(f.state, GIL));
    }

    static void aNewKingdomIsSafeForTheSameDays() {
        Fixture f = fixture();
        OrgId ashfall = f.found("Ashfall", Preset.LORDSHIP, KRIS);
        Reason young = Roster.newKingdomRefusal(f.state, f.knobs, f.clock.now(), ashfall);
        check("roster: a kingdom founded today cannot be attacked", young != null && young.text().contains("Ashfall"));
        f.passDays(7);
        eq("roster: after 7 days it can", null, Roster.newKingdomRefusal(f.state, f.knobs, f.clock.now(), ashfall));
    }

    static void aThroneChallengeTakesItsRosterAtTheStart() {
        Fixture f = fixture();
        f.knobs.membersCanLeave = true;
        OrgId crown = f.found("Aurelia", Preset.LORDSHIP, KRIS, GIL, ZED);
        f.passDays(10, KRIS, GIL, ZED);
        // An import who joined two days ago.
        f.seen(NEW);
        f.state.join(NEW, crown, f.clock.now() - Durations.days(2));
        // Staff split the rebels: Gil (10 days) and the import go over, in one move each.
        f.seen(ANN);
        OrgId rebels = f.found("Aurelia Rising", Preset.LORDSHIP, ANN);
        f.state.leave(GIL, f.clock.now());
        f.state.join(GIL, rebels, f.clock.now());
        f.state.leave(NEW, f.clock.now());
        f.state.join(NEW, rebels, f.clock.now());
        f.passDays(1, KRIS, GIL, ZED, NEW, ANN);
        SeasonBook.Throne t = Thrones.start(f.state, f.clock.now(), crown, rebels);
        Roster.takeThroneRoster(f.state, f.knobs, t);
        check("roster: the crown's old members are on it", t.roster.contains(KRIS) && t.roster.contains(ZED));
        check("roster: a rebel with 10 days in the kingdom is on it", t.roster.contains(GIL));
        check("roster: the import is not", !t.roster.contains(NEW));
        check("roster: the rebel leader, never in the kingdom, is not", !t.roster.contains(ANN));
        PlayerId late = player("RosterLate");
        f.seen(late);
        f.state.join(late, crown, f.clock.now() - Durations.days(30));
        check("roster: nobody added after the start fights it", !Roster.onThroneRoster(t, late));
        SeasonBook.Throne old = new SeasonBook.Throne();
        check("roster: a challenge from before the rule takes anyone", Roster.onThroneRoster(old, late));
    }

    static void timeReadsShort() {
        eq("roster: days and hours", "3d 4h", Roster.shortTime(Durations.days(3) + Durations.hours(4)));
        eq("roster: hours and minutes", "5h 12m", Roster.shortTime(Durations.hours(5) + Durations.minutes(12)));
        eq("roster: minutes", "12m", Roster.shortTime(Durations.minutes(12)));
        eq("roster: under a minute is a minute", "1m", Roster.shortTime(5_000));
    }
}
