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
        aBeefWarFromDeclarationToThePot();
        backingDownPaysTheFeeFromWhatThereIs();
        aNoShowForfeitsAndADrawGivesTheStakesBack();
        staffStartABeefWarAnyDay();
        aStaffBeefWarCanDrawStakeAndBeEnded();
    }

    /** Ashfall (Kris, Gil, Cy) and Brinewatch (Zed, Ann, Den) with a marked field, the week on, both treasuries set. */
    private static final class Beef {
        final SiegeTest.World w = SiegeTest.world();
        final List<String> paid = new java.util.ArrayList<>();
        final Set<PlayerId> standing = new java.util.LinkedHashSet<>();

        Beef(long ashfallMarks, long brineMarks) {
            this(ashfallMarks, brineMarks, true);
        }

        Beef(long ashfallMarks, long brineMarks, boolean week) {
            var k = w.f.knobs;
            k.weekScheduleEnabled = week;
            k.beefMemberDays = 0;
            k.turnoutMemberDays = 0;
            charter.season.battle.Battles.setField(w.f.state, "minecraft:overworld", 1000, 1000, 100);
            charter.season.battle.Battles.addCamp(w.f.state, 950, 64, 1000);
            charter.season.battle.Battles.addCamp(w.f.state, 1050, 64, 1000);
            w.f.state.season.rewards = new charter.season.SeasonRewards() {
                public void valor(PlayerId player, int amount, String why) {
                    paid.add("valor " + player.value() + " " + amount + " " + why);
                }

                public void renown(OrgId kingdom, int amount, String why) {
                    paid.add("renown " + kingdom + " " + amount + " " + why);
                }
            };
            w.f.port.balances.put(w.ashfall.toString(), ashfallMarks);
            w.f.port.balances.put(w.brine.toString(), brineMarks);
        }

        long now() {
            return w.f.clock.now();
        }

        void to(String spec) {
            long wall = next(now(), spec);
            if (wall > now()) w.f.clock.advance(wall - now());
        }

        List<HistoryEvent> pass() {
            return charter.season.battle.Beefs.pass(w.f.state, w.f.knobs, now(), standing);
        }

        List<HistoryEvent> run(long millis) {
            List<HistoryEvent> out = new java.util.ArrayList<>();
            for (long t = 0; t < millis; t += Durations.MINUTE) {
                w.f.clock.advance(Durations.MINUTE);
                out.addAll(pass());
            }
            return out;
        }

        charter.engine.Outcome declare(int slot) {
            return w.f.as(KRIS, new charter.season.actions.DeclareBeef(w.ashfall, w.brine, slot));
        }

        charter.engine.Outcome answer(boolean accept) {
            return w.f.as(ZED, new charter.season.actions.AnswerBeef(w.brine, beef().id, accept));
        }

        SeasonBook.Beef beef() {
            return w.f.state.season.beefs.getLast();
        }

        long marks(OrgId org) {
            return w.f.port.balances.getOrDefault(org.toString(), 0L);
        }

        void join(PlayerId... players) {
            for (PlayerId p : players) {
                var j = charter.season.battle.Beefs.join(w.f.state, w.f.knobs, now(), p, null);
                check("beef: " + p + " musters (" + j.refused() + ")", j.refused() == null);
                standing.add(p);
            }
        }
    }

    static final long STAKE = 5000 * 64L;

    /** Owner, 2026-11-11: staff mark the field and start a beef war between two kingdoms, any day, war week off. */
    private static void staffStartABeefWarAnyDay() {
        Beef t = new Beef(1000, 2000, false);
        var st = t.w.f.state;
        eq("staff beef: not against itself", charter.season.battle.Beefs.SELF, charter.season.battle.Beefs.adminProblem(st, t.w.ashfall, t.w.ashfall));
        charter.season.battle.Battles.start(st, t.w.f.knobs, t.now(), 60);
        eq("staff beef: not while a war hour holds the field", charter.season.battle.Beefs.FIELD_BUSY,
                charter.season.battle.Beefs.adminProblem(st, t.w.ashfall, t.w.brine));
        charter.season.battle.Battles.end(st, t.w.f.knobs, t.now());
        var camps = new java.util.ArrayList<>(st.season.battle.camps);
        charter.season.battle.Battles.clearCamps(st);
        charter.season.battle.Battles.addCamp(st, 950, 64, 1000);
        eq("staff beef: not with one camp", charter.season.battle.Beefs.NO_FIELD, charter.season.battle.Beefs.adminProblem(st, t.w.ashfall, t.w.brine));
        charter.season.battle.Battles.clearCamps(st);
        for (var c : camps) charter.season.battle.Battles.addCamp(st, c.x(), c.y(), c.z());
        eq("staff beef: allowed with the war week off", null, charter.season.battle.Beefs.adminProblem(st, t.w.ashfall, t.w.brine));

        var opened = charter.season.battle.Beefs.startAdmin(st, t.now(), t.w.ashfall, t.w.brine, 10, 0);
        SeasonBook.Beef b = t.beef();
        check("staff beef: the muster opens now", any(opened, SeasonEvents.BeefMuster.class) && "muster".equals(b.stage) && b.admin);
        eq("staff beef: a second one is refused while it holds the field", charter.season.battle.Beefs.FIELD_BUSY,
                charter.season.battle.Beefs.adminProblem(st, t.w.ashfall, t.w.brine));
        eq("staff beef: no stake taken", 1000L, t.marks(t.w.ashfall));
        t.join(KRIS, SiegeTest.GIL, ZED);
        check("staff beef: no hits in the muster", charter.season.battle.Beefs.refusesHit(st, ZED, KRIS));
        check("staff beef: a stranger may not stand on the field", !charter.season.battle.Beefs.mayStand(st, SiegeTest.ANN));
        var started = t.run(Durations.minutes(10));
        check("staff beef: the fight starts after the muster, war week off", any(started, SeasonEvents.BeefStarted.class) && "fight".equals(b.stage));
        var ended = charter.season.battle.Beefs.gone(st, t.w.f.knobs, t.now(), ZED);
        check("staff beef: last kingdom standing wins", any(ended, SeasonEvents.BeefEnded.class) && t.w.ashfall.equals(b.winner) && "won".equals(b.result));
        check("staff beef: earned Renown to the winner " + t.paid, t.paid.contains("renown " + t.w.ashfall + " 100 beef_won"));
        check("staff beef: the turnout pays " + t.paid, t.paid.contains("valor " + ZED.value() + " 10 battle_fought")
                && t.paid.stream().anyMatch(s -> s.startsWith("valor " + KRIS.value()) && s.endsWith("battle_won")));
        eq("staff beef: the winners hold the War Drum", t.w.ashfall, charter.season.battle.Beefs.drumSide(st, SiegeTest.CY, t.now()));
        check("staff beef: no truce, staff may run a rematch", st.season.beefTruces.isEmpty()
                && charter.season.battle.Beefs.adminProblem(st, t.w.ashfall, t.w.brine) == null);
        eq("staff beef: no coin moved", 2000L, t.marks(t.w.brine));
        check("staff beef: done, the field is free", charter.season.battle.Beefs.onField(st).isEmpty() && !charter.season.battle.Beefs.live(st, t.w.f.knobs));
    }

    private static void aStaffBeefWarCanDrawStakeAndBeEnded() {
        Beef d = new Beef(0, 0, false);
        var st = d.w.f.state;
        charter.season.battle.Beefs.startAdmin(st, d.now(), d.w.ashfall, d.w.brine, 5, 0);
        d.join(KRIS, ZED);
        d.run(Durations.minutes(5));
        var limit = d.run(Durations.minutes(31));
        check("staff beef: one each after 30 minutes is a draw", any(limit, SeasonEvents.BeefEnded.class) && "draw".equals(d.beef().result));
        check("staff beef: a draw gives no win Renown " + d.paid, d.paid.stream().noneMatch(s -> s.endsWith("beef_won")));
        check("staff beef: and no win pay", d.paid.stream().noneMatch(s -> s.endsWith("battle_won")));
        eq("staff beef: and no War Drum", null, charter.season.battle.Beefs.drumSide(st, SiegeTest.CY, d.now()));

        Beef s = new Beef(STAKE, STAKE, false);
        var ss = s.w.f.state;
        check("staff beef: a stake both can cover", charter.season.battle.Beefs.canStake(ss, s.w.ashfall, STAKE)
                && !charter.season.battle.Beefs.canStake(ss, s.w.ashfall, STAKE + 1));
        charter.season.battle.Beefs.startAdmin(ss, s.now(), s.w.ashfall, s.w.brine, 10, STAKE);
        eq("staff beef: the stake is held from both", 0L, s.marks(s.w.ashfall) + s.marks(s.w.brine));
        s.join(KRIS, ZED);
        s.run(Durations.minutes(10));
        charter.season.battle.Beefs.gone(ss, s.w.f.knobs, s.now(), KRIS);
        eq("staff beef: the winner takes both stakes", 2 * STAKE, s.marks(s.w.brine));

        Beef e = new Beef(STAKE, STAKE, false);
        var es = e.w.f.state;
        charter.season.battle.Beefs.startAdmin(es, e.now(), e.w.ashfall, e.w.brine, 10, STAKE);
        e.join(KRIS, ZED);
        e.run(Durations.minutes(12));
        var stop = charter.season.battle.Beefs.halt(es, e.now());
        check("staff beef: staff end it mid fight", any(stop, SeasonEvents.BeefEnded.class) && "ended".equals(e.beef().result)
                && charter.season.battle.Beefs.onField(es).isEmpty());
        eq("staff beef: ended gives the stakes back", STAKE, e.marks(e.w.ashfall));
        check("staff beef: ended pays nobody " + e.paid, e.paid.isEmpty());
        eq("staff beef: nothing to end twice", 0, charter.season.battle.Beefs.halt(es, e.now()).size());

        Beef w = new Beef(STAKE, STAKE, false);
        w.to("THU 12:00");
        w.w.f.knobs.weekScheduleEnabled = true;
        check("staff beef: a declared beef", w.declare(0).done());
        w.w.f.knobs.weekScheduleEnabled = false;
        w.run(next(w.now(), "SAT 00:01") - w.now());
        eq("staff beef: with the week off a declared beef waits", "asked", w.beef().stage);
    }

    private static void aBeefWarFromDeclarationToThePot() {
        Beef t = new Beef(STAKE + 1000, STAKE);
        t.to("WED 12:00");
        eq("beef: Wednesday is too early", charter.season.battle.Beefs.CLOSED.key(), t.declare(0).reasonKey());
        t.to("THU 10:00");
        t.w.f.knobs.weekScheduleEnabled = false;
        eq("beef: off without the war week", charter.season.battle.Beefs.OFF.key(), t.declare(0).reasonKey());
        t.w.f.knobs.weekScheduleEnabled = true;
        eq("beef: a slot that is not one", charter.season.battle.Beefs.NO_SLOT.key(), t.declare(9).reasonKey());
        check("beef: Ashfall declares for Saturday 12:00", t.declare(0).done());
        SeasonBook.Beef b = t.beef();
        eq("beef: the fight is Saturday 12:00 Pacific", next(t.now(), "SAT 12:00"), b.slotAt);
        eq("beef: the attacker's stake is held", 1000L, t.marks(t.w.ashfall));
        eq("beef: no second beef on the same pair", charter.season.battle.Beefs.ALREADY.key(), t.declare(1).reasonKey());
        check("beef: the defender accepts", t.answer(true).done());
        eq("beef: both stakes are held", 0L, t.marks(t.w.brine));
        t.to("SAT 11:44");
        var soon = t.run(Durations.MINUTE);
        check("beef: told 15 minutes before", any(soon, SeasonEvents.BeefSoon.class));
        t.to("SAT 11:49");
        var muster = t.run(Durations.MINUTE);
        check("beef: the muster opens 10 minutes before", any(muster, SeasonEvents.BeefMuster.class) && "muster".equals(b.stage));
        t.join(KRIS, SiegeTest.GIL, ZED);
        check("beef: no hits in the muster", charter.season.battle.Beefs.refusesHit(t.w.f.state, ZED, KRIS));
        check("beef: a stranger may not stand on the field", !charter.season.battle.Beefs.mayStand(t.w.f.state, SiegeTest.ANN)
                && charter.season.battle.Beefs.mayStand(t.w.f.state, KRIS));
        var started = t.run(Durations.minutes(10));
        check("beef: the fight starts at 12:00", any(started, SeasonEvents.BeefStarted.class) && "fight".equals(b.stage));
        check("beef: hits are allowed in the fight", !charter.season.battle.Beefs.refusesHit(t.w.f.state, ZED, KRIS));
        t.paid.clear();
        charter.season.battle.Beefs.gone(t.w.f.state, t.w.f.knobs, t.now(), KRIS);
        eq("beef: one of Ashfall is out", 1, charter.season.battle.Beefs.left(b, t.w.ashfall));
        var again = charter.season.battle.Beefs.join(t.w.f.state, t.w.f.knobs, t.now(), KRIS, null);
        check("beef: no rejoining once the fight began", again.refused() != null);
        var ended = charter.season.battle.Beefs.gone(t.w.f.state, t.w.f.knobs, t.now(), ZED);
        check("beef: the last of Brinewatch is out and Ashfall wins", any(ended, SeasonEvents.BeefEnded.class)
                && t.w.ashfall.equals(b.winner) && "won".equals(b.result));
        eq("beef: the winner takes the pot", 1000L + 2 * STAKE, t.marks(t.w.ashfall));
        check("beef: 100 earned Renown to the winner " + t.paid, t.paid.contains("renown " + t.w.ashfall + " 100 beef_won"));
        check("beef: the turnout pays everyone who fought " + t.paid, t.paid.contains("valor " + ZED.value() + " 10 battle_fought")
                && t.paid.contains("valor " + KRIS.value() + " 10 battle_won"));
        eq("beef: Ashfall's members hold the War Drum", t.w.ashfall, charter.season.battle.Beefs.drumSide(t.w.f.state, SiegeTest.CY, t.now()));
        eq("beef: until next Saturday", null, charter.season.battle.Beefs.drumSide(t.w.f.state, SiegeTest.CY, next(t.now() + Durations.HOUR, "SAT 00:01")));
        check("beef: a truce of 3 days is kept", t.w.f.state.season.beefTruces.stream()
                .anyMatch(x -> x.until == t.now() + Durations.days(3)));
        t.to("THU 10:00");
        eq("beef: after 3 days they may meet again", null,
                charter.season.battle.Beefs.declareProblem(t.w.f.state, t.w.f.knobs, t.now(), t.w.ashfall, t.w.brine, 0));
    }

    private static void backingDownPaysTheFeeFromWhatThereIs() {
        Beef t = new Beef(STAKE, 100);
        t.to("THU 10:00");
        check("beef: declared", t.declare(1).done());
        var accept = t.answer(true);
        eq("beef: a treasury short of the stake is told so", charter.season.battle.Beefs.NO_STAKE.key(), accept.reasonKey());
        check("beef: backing down", t.answer(false).done());
        eq("beef: the fee is what the treasury held, never below nothing", 0L, t.marks(t.w.brine));
        eq("beef: the attacker gets its stake back and the fee", STAKE + 100, t.marks(t.w.ashfall));
        check("beef: the Chronicle hears it", t.w.f.state.history.has(SeasonEvents.BeefBackedDown.class));

        Beef s = new Beef(STAKE, STAKE);
        s.to("THU 10:00");
        check("beef: declared again", s.declare(2).done());
        var silent = s.run(next(s.now(), "SAT 00:01") - s.now());
        check("beef: no answer by Friday night is backing down", any(silent, SeasonEvents.BeefBackedDown.class));
        eq("beef: and costs a tenth of the stake", STAKE + STAKE / 10, s.marks(s.w.ashfall));
        eq("beef: paid by the silent defender", STAKE - STAKE / 10, s.marks(s.w.brine));

        Beef poor = new Beef(100, STAKE);
        poor.to("THU 10:00");
        eq("beef: an attacker short of the stake is told so", charter.season.battle.Beefs.NO_STAKE.key(), poor.declare(0).reasonKey());
    }

    private static void aNoShowForfeitsAndADrawGivesTheStakesBack() {
        Beef t = new Beef(STAKE, STAKE);
        t.to("THU 10:00");
        t.declare(0);
        t.answer(true);
        t.to("SAT 11:50");
        t.run(Durations.MINUTE);
        t.join(KRIS);
        var start = t.run(Durations.minutes(10));
        check("beef: nobody from Brinewatch came, Ashfall wins by forfeit", any(start, SeasonEvents.BeefEnded.class)
                && "forfeit".equals(t.beef().result) && t.w.ashfall.equals(t.beef().winner));
        eq("beef: the forfeit pays the pot", 2 * STAKE, t.marks(t.w.ashfall));

        Beef d = new Beef(STAKE, STAKE);
        d.to("THU 10:00");
        d.declare(3);
        d.answer(true);
        d.to("SAT 18:20");
        d.run(Durations.MINUTE);
        d.join(KRIS, ZED);
        d.run(Durations.minutes(9));
        var limit = d.run(Durations.minutes(31));
        check("beef: after 30 minutes with one each it is a draw", any(limit, SeasonEvents.BeefEnded.class) && "draw".equals(d.beef().result));
        eq("beef: a draw gives the stakes back", STAKE, d.marks(d.w.ashfall));
        eq("beef: to both", STAKE, d.marks(d.w.brine));

        Beef v = new Beef(STAKE, STAKE);
        v.to("THU 10:00");
        v.declare(2);
        v.answer(true);
        v.to("SAT 14:50");
        v.run(Durations.minutes(11));
        check("beef: nobody came at all, it is void", "void".equals(v.beef().result));
        eq("beef: a void gives the stakes back", STAKE, v.marks(v.w.ashfall));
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
        Pair q = new Pair(false);
        q.to("SAT 00:30");
        eq("week: Saturday is too late to declare", DeclareWar.DECLARE_CLOSED.key(), q.declare().reasonKey());
        q.w.f.state.season.running = true;
        q.w.f.state.season.endsAt = Long.MAX_VALUE / 4;
        q.w.f.state.season.nextCountAt = Long.MAX_VALUE / 4;
        q.to("THU 01:00");
        eq("week: a season still forbids outpost wars", SeasonReasons.NO_WARS.key(), q.declare().reasonKey());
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
