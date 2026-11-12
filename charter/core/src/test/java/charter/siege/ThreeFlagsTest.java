package charter.siege;

import charter.engine.Outcome;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.SeasonInputs;
import charter.season.Seasons;
import charter.season.actions.HornOutpost;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.siege.SeasonTest.any;
import static charter.siege.SiegeTest.KRIS;
import static charter.siege.SiegeTest.ZED;

/** The Three Flags fixes (owner, 2026-11-12): warning by who is home, scarce horns, war effort points. */
public final class ThreeFlagsTest {

    private ThreeFlagsTest() {
    }

    public static void run() {
        aHornWithFewHomeGivesTheLongNotice();
        theGateOpensSoonOnceTheyAreHome();
        aHornWithEnoughHomeKeepsTheShortNotice();
        hornsAreScarceAndComeBack();
        warEffortAddsPointsToTheCap();
    }

    /** A stage whose inputs say how many of each kingdom are home. */
    private static final class Home {
        final SeasonTest.Stage s = new SeasonTest.Stage();
        int online;

        Home(int online) {
            this.online = online;
            SeasonInputs plot = s.book.inputs;
            s.book.inputs = new SeasonInputs() {
                @Override
                public Set<PlayerId> inPlot(SeasonBook.Standing outpost, OrgId side) {
                    return plot.inPlot(outpost, side);
                }

                @Override
                public int online(OrgId kingdom) {
                    return Home.this.online;
                }
            };
            s.spots(40, 0);
            s.start();
            s.pass(Durations.MINUTE);
            s.take(s.first(), s.w.ashfall, KRIS);
            s.leave(s.first());
            s.pass(Durations.minutes(70));
        }

        Outcome horn() {
            return s.horn(ZED, s.first(), s.hornAt(s.first(), 2));
        }
    }

    static void aHornWithFewHomeGivesTheLongNotice() {
        Home h = new Home(1);
        long at = h.s.now;
        check("flags: the horn sounds", h.horn().done());
        SeasonBook.Assault a = h.s.book.assaultOn(h.s.first().spot).orElseThrow();
        check("flags: one defender home is away", a.away);
        eq("flags: the long notice", at + Durations.minutes(90), a.opensAt);
        eq("flags: the window follows the gate", a.opensAt + Durations.minutes(10), a.closesAt);
    }

    static void theGateOpensSoonOnceTheyAreHome() {
        Home h = new Home(0);
        h.horn();
        SeasonBook.Assault a = h.s.book.assaultOn(h.s.first().spot).orElseThrow();
        h.s.pass(Durations.minutes(20));
        check("flags: still shut with nobody home", !a.opened && a.homeAt == 0);
        h.online = 2;
        List<charter.history.HistoryEvent> events = h.s.pass(Durations.MINUTE);
        check("flags: the defenders came home", a.homeAt > 0 && any(events, SeasonEvents.AssaultHurried.class));
        eq("flags: the gate opens ten minutes after", a.homeAt + Durations.minutes(10), a.opensAt);
        eq("flags: the window moved with it", a.opensAt + Durations.minutes(10), a.closesAt);
        h.s.pass(Durations.minutes(10));
        check("flags: and it opened", a.opened);
    }

    static void aHornWithEnoughHomeKeepsTheShortNotice() {
        Home h = new Home(2);
        long at = h.s.now;
        h.horn();
        SeasonBook.Assault a = h.s.book.assaultOn(h.s.first().spot).orElseThrow();
        check("flags: two home is home", !a.away);
        eq("flags: the short notice", at + Durations.minutes(10), a.opensAt);
    }

    static void hornsAreScarceAndComeBack() {
        Home h = new Home(2);
        var k = h.s.w.f.knobs;
        eq("flags: three horns a day", 3, HornOutpost.hornsLeft(h.s.w.f.state, k, h.s.w.brine));
        h.s.book.hornsToday.put(h.s.w.brine, 3);
        eq("flags: none left refuses the horn", HornOutpost.NO_HORNS.key(), h.horn().reasonKey());
        h.s.book.hornsToday.put(h.s.w.brine, 1);
        check("flags: a horn with one left sounds", h.horn().done());
        eq("flags: it was counted", 2, h.s.book.hornsToday.get(h.s.w.brine).intValue());
        h.s.pass(Durations.minutes(10));
        h.s.stand(h.s.first(), h.s.w.brine, ZED);
        check("flags: Brinewatch caps", h.s.cap(h.s.first(), h.s.w.brine, ZED).refused() == null);
        h.s.pass(Durations.minutes(3));
        eq("flags: the outpost is taken", h.s.w.brine, h.s.first().holder);
        eq("flags: a horn that took the outpost came back", 1, h.s.book.hornsToday.get(h.s.w.brine).intValue());
        h.s.book.nextCountAt = h.s.now + Durations.MINUTE;
        h.s.pass(Durations.MINUTE);
        check("flags: the count gives every horn back", h.s.book.hornsToday.isEmpty());
        k.outpostHornsPerDay = 0;
        eq("flags: 0 is no limit", -1, HornOutpost.hornsLeft(h.s.w.f.state, k, h.s.w.brine));
    }

    static void warEffortAddsPointsToTheCap() {
        SeasonTest.Stage s = new SeasonTest.Stage();
        List<charter.history.HistoryEvent> events = new ArrayList<>();
        eq("flags: no season, no effort", 0, Seasons.addEffort(s.w.f.state, s.w.f.knobs, s.now, s.w.ashfall, 1, "orders", events));
        s.spots(40, 0);
        s.start();
        for (int i = 0; i < 4; i++) Seasons.addEffort(s.w.f.state, s.w.f.knobs, s.now, s.w.ashfall, 1, "orders", events);
        eq("flags: four orders, four points", 4L, s.book.entry(s.w.ashfall).points);
        check("flags: the table shows it", Seasons.table(s.w.f.state, s.w.f.knobs).contains("war effort 4 of 6"));
        eq("flags: two more up to the cap", 2, Seasons.addEffort(s.w.f.state, s.w.f.knobs, s.now, s.w.ashfall, 5, "orders", events));
        eq("flags: none past the cap", 0, Seasons.addEffort(s.w.f.state, s.w.f.knobs, s.now, s.w.ashfall, 1, "orders", events));
        eq("flags: six in all", 6L, s.book.entry(s.w.ashfall).points);
        check("flags: each is in the history", events.stream().filter(e -> e instanceof SeasonEvents.EffortPoints).count() == 5);
        eq("flags: not a kingdom", 0, Seasons.addEffort(s.w.f.state, s.w.f.knobs, s.now, s.book.wilds, 1, "orders", events));
        check("flags: map unused", Map.of().isEmpty());
    }
}
