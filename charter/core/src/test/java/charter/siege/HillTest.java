package charter.siege;

import charter.config.Knobs;
import charter.id.OrgId;
import charter.season.hill.Hill;
import charter.season.hill.HillBook;
import charter.time.Durations;

import java.util.UUID;

import static charter.Check.check;
import static charter.Check.eq;

/** King of the Hill (owner, 2026-11-14): a break takes the flag at once, time only for the holder, the bell, overtime, the cap. */
public final class HillTest {

    private static final OrgId FAE = new OrgId(UUID.nameUUIDFromBytes("hill:fae".getBytes()));
    private static final OrgId AUR = new OrgId(UUID.nameUUIDFromBytes("hill:aur".getBytes()));
    private static final OrgId AZR = new OrgId(UUID.nameUUIDFromBytes("hill:azr".getBytes()));

    private HillTest() {
    }

    public static void run() {
        timeCountsOnlyInColour();
        aBreakTakesItAtOnce();
        theBellWithTheLeaderHolding();
        overtimeWonByRetaking();
        overtimeWonByOvertaking();
        overtimeEndsAtTheCap();
        refusals();
        aRestartPausesTheClock();
    }

    /** Owner, 2026-11-16: the server down for 20 minutes past the bell gives nobody time and rings no bell at boot. */
    static void aRestartPausesTheClock() {
        Game g = new Game();
        g.take(FAE);
        g.pass(10 * 60_000L);
        long held = g.time(FAE);
        long bell = g.h.bellAt;
        g.now += 40 * 60_000L;
        long down = Hill.resume(g.h, g.now);
        check("hill: the downtime is the pause", down == 40 * 60_000L);
        check("hill: the bell moves with it", g.h.bellAt == bell + down);
        Hill.pass(g.h, g.k, g.now);
        check("hill: still running after the restart", g.h.running && !g.h.overtime);
        check("hill: no time gained while down", g.time(FAE) == held);
        check("hill: a short gap is no pause", Hill.resume(g.h, g.now + 5_000) == 0);
    }

    /** A hill of 30 minutes with 15 of overtime. */
    private static final class Game {
        final Knobs k = new Knobs();
        final HillBook h = new HillBook();
        long now = 1_800_000_000_000L;

        Game() {
            k.hillMinutes = 30;
            k.hillOvertimeMinutes = 15;
            check("hill: starts", Hill.start(h, k, now, "Hill", "minecraft:overworld", 0, 64, 0, 0) == null);
        }

        /** Time passes in passes of 5 s. */
        void pass(long millis) {
            long left = millis;
            while (left > 0 && h.running) {
                long step = Math.min(left, 5_000);
                now += step;
                left -= step;
                Hill.pass(h, k, now);
            }
        }

        /** A side breaks the flag: theirs at once. */
        void take(OrgId side) {
            eq("hill: " + side + " breaks", Hill.Broke.TAKEN, Hill.breakFlag(h, k, now, side));
            eq("hill: theirs", side, h.holder);
        }

        long time(OrgId side) {
            return h.time.getOrDefault(side, 0L);
        }
    }

    static void timeCountsOnlyInColour() {
        Game g = new Game();
        g.pass(Durations.minutes(2));
        eq("hill: nobody gains time on a white flag", 0, g.h.time.size());
        g.take(FAE);
        g.pass(Durations.minutes(5));
        eq("hill: the holder gains time from the break", Durations.minutes(5), g.time(FAE));
    }

    static void aBreakTakesItAtOnce() {
        Game g = new Game();
        g.take(FAE);
        g.pass(Durations.minutes(1));
        g.now += 2_000;
        g.take(AUR);
        eq("hill: the old holder keeps every second up to the break", Durations.minutes(1) + 2_000, g.time(FAE));
        g.pass(Durations.seconds(30));
        eq("hill: the new holder gains from the break", Durations.seconds(30), g.time(AUR));
        eq("hill: the old holder gains no more", Durations.minutes(1) + 2_000, g.time(FAE));
        g.take(AZR);
        g.take(FAE);
        eq("hill: two breaks at the same moment: the last one holds, nobody gains for it", Durations.seconds(30), g.time(AUR));
        check("hill: and Azrak gained nothing in no time", g.time(AZR) == 0);
    }

    static void theBellWithTheLeaderHolding() {
        Game g = new Game();
        g.take(FAE);
        g.pass(Durations.minutes(40));
        check("hill: the leader holding at the bell wins at once", !g.h.running && FAE.equals(g.h.winner) && "held".equals(g.h.endedBy));
    }

    static void overtimeWonByRetaking() {
        Game g = new Game();
        g.take(FAE);
        g.pass(Durations.minutes(20));
        g.take(AUR);
        g.pass(Durations.minutes(8));
        check("hill: before the bell", g.h.running && !g.h.overtime);
        g.pass(Durations.minutes(2));
        check("hill: Aurelia holds but Faeloria leads, so overtime", g.h.running && g.h.overtime && g.h.winner == null);
        g.take(FAE);
        g.pass(Durations.seconds(5));
        check("hill: Faeloria retakes and wins", !g.h.running && FAE.equals(g.h.winner));
    }

    static void overtimeWonByOvertaking() {
        Game g = new Game();
        g.take(FAE);
        g.pass(Durations.minutes(18));
        g.take(AUR);
        g.pass(Durations.minutes(12));
        g.pass(Durations.seconds(30));
        check("hill: overtime with Faeloria ahead", g.h.overtime && g.h.running && g.time(FAE) > g.time(AUR));
        long fae = g.time(FAE);
        while (g.h.running && g.time(AUR) <= fae) g.pass(5_000);
        check("hill: Aurelia passes Faeloria while holding and wins", !g.h.running && AUR.equals(g.h.winner));
    }

    static void overtimeEndsAtTheCap() {
        Game g = new Game();
        g.take(FAE);
        g.pass(Durations.minutes(20));
        // Aurelia and Azrak take turns taking it, so neither catches Faeloria and Faeloria never holds it again.
        for (int i = 0; i < 400 && g.h.running; i++) {
            Hill.breakFlag(g.h, g.k, g.now, i % 2 == 0 ? AUR : AZR);
            g.pass(Durations.seconds(30));
        }
        check("hill: it ended at the cap", !g.h.running && "time".equals(g.h.endedBy));
        check("hill: no later than the cap", g.now <= g.h.capAt + 5_000);
        eq("hill: most time wins", Hill.leader(g.h), g.h.winner);
    }

    static void refusals() {
        Game g = new Game();
        eq("hill: no kingdom, no flag", Hill.NO_KINGDOM, Hill.breakRefusal(g.h, null));
        g.take(FAE);
        eq("hill: your own flag", Hill.YOURS, Hill.breakRefusal(g.h, FAE));
        eq("hill: and breaking it does nothing", Hill.Broke.REFUSED, Hill.breakFlag(g.h, g.k, g.now, FAE));
        Hill.stop(g.h, g.now);
        eq("hill: stopped", Hill.NOT_RUNNING, Hill.breakRefusal(g.h, AUR));
        eq("hill: the clock reads", "12:05", Hill.clock(Durations.minutes(12) + Durations.seconds(5)));
    }
}
