package charter.siege;

import charter.bounty.Bounties;
import charter.bounty.Bounty;
import charter.config.Knobs;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.land.actions.PlantCamp;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.SeasonReasons;
import charter.season.Seasons;
import charter.season.Turnout;
import charter.season.WarWeek;
import charter.season.actions.HornOutpost;
import charter.siege.actions.DeclareWar;
import charter.time.Durations;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.siege.SeasonTest.any;
import static charter.siege.SeasonTest.ch;
import static charter.siege.SiegeTest.KRIS;
import static charter.siege.SiegeTest.ZED;

/** The war week (owner, 2026-11-10): the clock, the outpost game and its finale, Saturday's wars, Sunday's rest. */
public final class WarWeekTest {

    static final ZoneId LA = ZoneId.of("America/Los_Angeles");

    private WarWeekTest() {
    }

    public static void run() {
        theClockReadsTheWeek();
        offChangesNothing();
        theFinaleScoresPaysAndFreezesTheWeekend();
        saturdaysWindowRunsTheWar();
        declaringFollowsTheWeekAndTheSeason();
        sundayRestsTheBountiesAndTheRewards();
    }

    /** Wall millis of a Pacific local time, "2027-01-15T15:00". */
    static long at(String local) {
        return ZonedDateTime.of(java.time.LocalDateTime.parse(local), LA).toInstant().toEpochMilli();
    }

    /** The first wall time at or after {@code from} that reads like "FRI 14:30" in Pacific time. */
    static long next(long from, String spec) {
        return WarWeek.next(week(), from, WarWeek.parse(spec));
    }

    static Knobs week() {
        Knobs k = new Knobs();
        k.weekScheduleEnabled = true;
        return k;
    }

    private static void theClockReadsTheWeek() {
        Knobs k = week();
        eq("week: the knobs are sound", null, WarWeek.problem(k));
        // 2027-01-11 is a Monday.
        check("week: Monday 12:59 is not the outpost game", !WarWeek.outpostGame(k, at("2027-01-11T12:59")));
        check("week: Monday 13:00 starts it", WarWeek.outpostGame(k, at("2027-01-11T13:00")));
        check("week: Friday 12:59 is still it", WarWeek.outpostGame(k, at("2027-01-15T12:59")));
        check("week: Friday 13:00 ends it", !WarWeek.outpostGame(k, at("2027-01-15T13:00")));
        check("week: Friday 14:00 is frozen", WarWeek.frozen(k, at("2027-01-15T14:00")));
        check("week: the Chronicle calls the finale at 14:30", WarWeek.finaleSoon(k, at("2027-01-15T14:30"))
                && !WarWeek.finaleSoon(k, at("2027-01-15T14:29")));
        check("week: the finale runs 15:00 to 20:00", WarWeek.finale(k, at("2027-01-15T15:00")) && WarWeek.finale(k, at("2027-01-15T19:59"))
                && !WarWeek.finale(k, at("2027-01-15T20:00")));
        eq("week: the bell rings at 20:00", at("2027-01-15T20:00"), WarWeek.bellAt(k, at("2027-01-15T16:00")));
        check("week: Saturday's window is 12:00 to 20:00", WarWeek.warWindow(k, at("2027-01-16T12:00"))
                && !WarWeek.warWindow(k, at("2027-01-16T11:59")) && !WarWeek.warWindow(k, at("2027-01-16T20:00")));
        check("week: wars are declared Thursday and Friday", WarWeek.declareOpen(k, at("2027-01-14T00:00"))
                && WarWeek.declareOpen(k, at("2027-01-15T23:59")) && !WarWeek.declareOpen(k, at("2027-01-16T00:00"))
                && !WarWeek.declareOpen(k, at("2027-01-13T23:59")));
        check("week: Sunday rests", WarWeek.restDay(k, at("2027-01-17T09:00")) && !WarWeek.restDay(k, at("2027-01-16T23:59")));
        check("week: war hours are for Saturday", WarWeek.battleDay(k, at("2027-01-16T17:00")) && !WarWeek.battleDay(k, at("2027-01-15T17:00")));
        check("week: Monday's count does not score, Tuesday's to Friday's do", !WarWeek.scoringCount(k, at("2027-01-11T13:00"))
                && WarWeek.scoringCount(k, at("2027-01-12T13:00")) && WarWeek.scoringCount(k, at("2027-01-15T13:00"))
                && !WarWeek.scoringCount(k, at("2027-01-16T13:00")) && !WarWeek.scoringCount(k, at("2027-01-17T13:00")));
        check("week: Monday to Thursday reshuffle, Friday keeps the outposts", WarWeek.reshuffleCount(k, at("2027-01-11T13:00"))
                && WarWeek.reshuffleCount(k, at("2027-01-14T13:00")) && !WarWeek.reshuffleCount(k, at("2027-01-15T13:00")));
        eq("week: the count is at 1 pm Pacific in winter", at("2027-01-12T13:00"), WarWeek.nextCount(k, at("2027-01-12T09:00")));
        eq("week: and at 1 pm Pacific in summer", at("2027-07-13T13:00"), WarWeek.nextCount(k, at("2027-07-13T09:00")));
        eq("week: summer's count is 20:00 UTC", 20, ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(at("2027-07-13T13:00")), ZoneId.of("UTC")).getHour());
        eq("week: a war declared Thursday lapses when Saturday's window closes", at("2027-01-16T20:00"),
                WarWeek.warWindowCloses(k, at("2027-01-14T12:00")));
        k.warWindow = "SAT 20:00-12:00";
        check("week: a window that ends before it starts is refused", WarWeek.problem(k) != null);
    }

    private static void offChangesNothing() {
        Knobs k = new Knobs();
        check("week: off by default", !WarWeek.on(k));
        check("week: off, nothing is frozen", !WarWeek.frozen(k, at("2027-01-16T12:00")));
        check("week: off, no rest day", !WarWeek.restDay(k, at("2027-01-17T12:00")));
        check("week: off, a war hour may start any day", WarWeek.battleDay(k, at("2027-01-15T12:00")));
        eq("week: off, the count stays on the UTC hour", Seasons.nextCount(at("2027-01-15T00:00"), k) % Durations.HOUR, 0L);
    }

    /** A season over a Friday: frozen before the finale, a capture and an assault in it, the bell, a still weekend. */
    private static void theFinaleScoresPaysAndFreezesTheWeekend() {
        SeasonTest.Stage s = new SeasonTest.Stage(1);
        var k = s.w.f.knobs;
        k.weekScheduleEnabled = true;
        k.turnoutMemberDays = 0;
        // The live setting: outposts stay with their holders at the count.
        k.seasonDailyNeutral = false;
        s.spots(40, 0);
        check("week: the fixture starts before Monday's game", WarWeek.frozen(k, s.now));
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.stand(o, s.w.ashfall, KRIS);
        eq("week: Friday morning the outposts are frozen", SeasonReasons.FROZEN, s.cap(o, s.w.ashfall, KRIS).refused());

        long friday = next(s.now, "FRI 14:30");
        var soon = s.pass(friday - s.now);
        check("week: the Chronicle calls the finale", any(soon, SeasonEvents.FinaleSoon.class));
        var started = s.pass(next(s.now, "FRI 15:00") - s.now);
        check("week: the finale starts at 15:00", any(started, SeasonEvents.FinaleStarted.class));
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        long before = s.w.f.port.calls("credit", Seasons.HOLD_REASON).size();
        s.pass(Durations.minutes(70));

        long wallet = s.wallet(ZED);
        check("week: a finale horn", s.horn(ZED, o, s.hornAt(o, 2)).done());
        eq("week: the finale horn stakes 20 Sovereigns", wallet - 20 * 64L, s.wallet(ZED));
        SeasonBook.Assault a = s.book.assaultOn(o.spot).orElseThrow();
        eq("week: the gate opens in 5 minutes", Durations.minutes(5), a.opensAt - a.hornAt);
        s.stand(o, s.w.ashfall, KRIS);
        s.stand(o, s.w.brine, ZED);
        s.pass(Durations.minutes(16));
        check("week: the assault is over", s.book.assaults.isEmpty() && s.w.ashfall.equals(o.holder));
        eq("week: the finale lock is 20 minutes", Durations.minutes(20), o.hornLockUntil - (a.closesAt));
        s.leave(o);

        s.paid.clear();
        var rang = s.pass(next(s.now, "FRI 20:01") - s.now);
        check("week: the bell rings", any(rang, SeasonEvents.FinaleBell.class));
        eq("week: the finale pays no hourly coin", before, (long) s.w.f.port.calls("credit", Seasons.HOLD_REASON).size());
        eq("week: one bell purse of 100 Sovereigns", List.of(100 * 64L), s.w.f.port.calls("credit", Seasons.BELL_REASON).stream()
                .map(charter.FakePort.Call::marks).toList());
        eq("week: double places plus 2 for the flag", 12L, s.book.entry(s.w.ashfall).points);
        check("week: the night's winner gets 100 Renown " + s.paid, s.paid.contains("renown " + s.w.ashfall + " 100 finale_place_1"));
        check("week: the bell rings once", !any(s.pass(Durations.minutes(30)), SeasonEvents.FinaleBell.class));

        s.stand(o, s.w.brine, ZED);
        eq("week: Saturday nobody takes an outpost", SeasonReasons.FROZEN, s.cap(o, s.w.brine, ZED).refused());
        s.pass(next(s.now, "SAT 13:00") - s.now);
        eq("week: Saturday no horns", SeasonReasons.FROZEN.key(), s.horn(ZED, o, s.hornAt(o, 2)).reasonKey());
        check("week: the holder keeps it for the weekend", s.w.ashfall.equals(o.holder)
                && s.w.ashfall.equals(Seasons.holderSide(s.w.f.state, k, KRIS)));
        s.leave(o);
        var monday = s.pass(next(s.now, "MON 13:01") - s.now);
        check("week: no count is told from Saturday to Monday", !any(monday, SeasonEvents.DayCounted.class));
        eq("week: the weekend pays no hourly coin", before, (long) s.w.f.port.calls("credit", Seasons.HOLD_REASON).size());
        var tuesday = s.pass(next(s.now, "TUE 13:01") - s.now);
        check("week: Tuesday's count scores Monday's game", any(tuesday, SeasonEvents.DayCounted.class));
        check("week: and the hours pay again", s.w.f.port.calls("credit", Seasons.HOLD_REASON).size() > before);
    }

    /** Ashfall and Brinewatch, each with a raised outpost, side by side; the attackers stand where the test says. */
    private static final class Pair {
        final SiegeTest.World w = SiegeTest.world();
        final WarTest.Presence presence = new WarTest.Presence();
        Core theirs;

        Pair(boolean season) {
            w.f.knobs.weekScheduleEnabled = true;
            if (season) {
                w.f.state.season.running = true;
                w.f.state.season.endsAt = Long.MAX_VALUE / 4;
                w.f.state.season.nextCountAt = Long.MAX_VALUE / 4;
            }
            w.sim.inputs(presence);
            check("week: Ashfall plants", w.f.as(KRIS, new PlantCamp(w.ashfall, ch(40, 0))).done());
            check("week: Brinewatch plants", w.f.as(ZED, new PlantCamp(w.brine, ch(41, 0))).done());
            w.raise();
            theirs = w.f.state.coresOf(w.brine).stream().filter(c -> !c.isKeep()).findFirst().orElseThrow();
        }

        /** Runs the world on to the next "SAT 12:05" (Pacific). */
        void to(String spec) {
            long wall = next(w.f.clock.now(), spec);
            // Live, the siege clock follows the wall clock; here both are moved together, a minute at a time.
            while (w.f.clock.now() < wall) {
                long step = Math.min(Durations.MINUTE, wall - w.f.clock.now());
                w.f.clock.advance(step);
                w.advance(step);
            }
        }

        charter.engine.Outcome declare() {
            return w.f.as(KRIS, new DeclareWar(w.ashfall, theirs.id));
        }
    }

    private static void saturdaysWindowRunsTheWar() {
        Pair p = new Pair(false);
        p.to("THU 01:00");
        var declared = p.declare();
        check("week: declared on Thursday " + declared.reasonKey(), declared.done());
        WarBook.Goal goal = p.w.f.state.wars.goals.getFirst();
        eq("week: it runs until Saturday's window closes", next(p.w.f.clock.now(), "SAT 20:00"), goal.lapsesAtWall);
        p.w.f.knobs.guildEnabled = true;
        var hired = p.w.f.as(KRIS, new charter.guild.actions.PostContract(p.w.ashfall, KRIS, p.w.brine, 10, 1, 24));
        check("week: a war contract posted " + hired.reasonKey(), hired.done());
        charter.guild.HireContract contract = p.w.f.state.guild.contracts.getLast();
        eq("week: a contract lasts as long as its war", goal.lapsesAtWall - p.w.f.clock.now(),
                contract.expiresAtSiege - p.w.f.state.siegeClock.now());
        var claim = p.w.f.state.claimAt(p.theirs.center).orElseThrow();
        p.presence.attackers.put(p.theirs.id, 2);
        p.to("SAT 11:58");
        check("week: before the window nothing is held", goal.progress == 0 && !goal.opened);
        check("week: and the outpost is protected", p.w.rules().protectedClaimFor(claim, KRIS));
        check("week: no opening yet", !p.w.f.state.history.has(SiegeEvents.WarOpened.class));
        p.to("SAT 12:05");
        check("week: the window opens the war", goal.opened && p.w.f.state.history.has(SiegeEvents.WarOpened.class));
        p.to("SAT 12:12");
        check("week: ten minutes in the window captures it", p.w.f.state.core(p.theirs.id).isEmpty());

        Pair q = new Pair(false);
        q.to("FRI 18:00");
        check("week: a second war declared", q.declare().done());
        q.to("SAT 19:59");
        check("week: nobody came, the war still stands", !q.w.f.state.wars.goals.isEmpty());
        q.to("SAT 20:01");
        check("week: it lapses when the window closes", q.w.f.state.wars.goals.isEmpty() && q.w.f.state.history.has(SiegeEvents.WarLapsed.class));
    }

    private static void declaringFollowsTheWeekAndTheSeason() {
        Pair p = new Pair(true);
        p.to("THU 01:00");
        check("week: with the week on, a season lets kingdoms plant (done above) and declare", p.declare().done());
        Pair q = new Pair(true);
        q.to("SAT 00:30");
        eq("week: Saturday is too late to declare", DeclareWar.DECLARE_CLOSED.key(), q.declare().reasonKey());
        q.w.f.knobs.weekWarsDuringSeason = false;
        eq("week: without weekWarsDuringSeason the season still forbids wars", SeasonReasons.NO_WARS.key(), q.declare().reasonKey());
        q.w.f.knobs.weekScheduleEnabled = false;
        eq("week: off, the season forbids wars as before", SeasonReasons.NO_WARS.key(), q.declare().reasonKey());
    }

    private static void sundayRestsTheBountiesAndTheRewards() {
        SiegeTest.World w = SiegeTest.world();
        w.f.knobs.weekScheduleEnabled = true;
        w.f.knobs.bountyEnabled = true;
        Bounty b = new Bounty();
        b.id = 1;
        b.target = ZED;
        b.poster = KRIS;
        b.marks = 640;
        b.postedAt = at("2027-01-15T00:00");
        w.f.state.bounties.open.add(b);
        long sunday = at("2027-01-17T10:00");
        eq("week: no head is collected on Sunday", List.<HistoryEvent>of(), Bounties.kill(w.f.state, w.f.knobs, sunday, KRIS, ZED));
        long window = Bounties.windowLeft(b, w.f.knobs, sunday);
        Bounties.tick(w.f.state, w.f.knobs, sunday, Set.of(ZED), Durations.HOUR);
        eq("week: Sunday adds no survival time", 0L, b.activeMillis);
        eq("week: and the window waits it out", window, Bounties.windowLeft(b, w.f.knobs, sunday + Durations.HOUR));
        Bounties.tick(w.f.state, w.f.knobs, at("2027-01-18T10:00"), Set.of(ZED), Durations.HOUR);
        eq("week: Monday the clock runs again", Durations.HOUR, b.activeMillis);

        Map<PlayerId, OrgId> fought = new LinkedHashMap<>();
        fought.put(KRIS, w.ashfall);
        fought.put(ZED, w.brine);
        eq("week: Sunday pays no war rewards", Turnout.Paid.NOTHING, Turnout.pay(w.f.state, w.f.knobs, sunday, fought, w.ashfall, 10, 10, "test"));
    }
}
