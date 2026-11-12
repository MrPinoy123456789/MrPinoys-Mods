package charter.siege;

import charter.config.Knobs;
import charter.id.OrgId;
import charter.season.hill.Hill;
import charter.season.hill.HillBook;
import charter.time.Durations;

import java.util.UUID;

import static charter.Check.check;
import static charter.Check.eq;

/** King of the Hill (owner, 2026-11-14): time only in colour, the grey hold, the bell, overtime and its cap. */
public final class HillTest {

    private static final OrgId FAE = new OrgId(UUID.nameUUIDFromBytes("hill:fae".getBytes()));
    private static final OrgId AUR = new OrgId(UUID.nameUUIDFromBytes("hill:aur".getBytes()));
    private static final OrgId AZR = new OrgId(UUID.nameUUIDFromBytes("hill:azr".getBytes()));

    private HillTest() {
    }

    public static void run() {
        timeCountsOnlyInColour();
        greyGivesNone();
        theBellWithTheLeaderHolding();
        overtimeWonByRetaking();
        overtimeWonByOvertaking();
        overtimeEndsAtTheCap();
        refusals();
    }

    /** A hill of 30 minutes with 15 of overtime and a 60 s hold; {@code t[0]} is the clock. */
    private static final class Game {
        final Knobs k = new Knobs();
        final HillBook h = new HillBook();
        long now = 1_800_000_000_000L;

        Game() {
            k.hillMinutes = 30;
            k.hillOvertimeMinutes = 15;
            k.hillHoldSeconds = 60;
            check("hill: starts", Hill.start(h, k, now, "Hill", "minecraft:overworld", 0, 64, 0, 0) == null);
        }

        /** Time passes in passes of 5 s, the raisers near (or not). */
        void pass(long millis, boolean near) {
            long left = millis;
            while (left > 0 && h.running) {
                long step = Math.min(left, 5_000);
                now += step;
                left -= step;
                Hill.pass(h, k, now, near);
            }
        }

        /** A side breaks the flag and holds near it through the grey. */
        void raise(OrgId side) {
            check("hill: " + side + " breaks", Hill.breakFlag(h, k, now, side) != Hill.Broke.REFUSED);
            pass(Durations.seconds(60), true);
            eq("hill: raised", side, h.holder);
        }

        long time(OrgId side) {
            return h.time.getOrDefault(side, 0L);
        }
    }

    static void timeCountsOnlyInColour() {
        Game g = new Game();
        g.pass(Durations.minutes(2), false);
        eq("hill: nobody gains time on a white flag", 0, g.h.time.size());
        g.raise(FAE);
        g.pass(Durations.minutes(5), false);
        eq("hill: the holder gains time while it stands in colour", Durations.minutes(5), g.time(FAE));
    }

    static void greyGivesNone() {
        Game g = new Game();
        g.raise(FAE);
        g.pass(Durations.minutes(1), false);
        long fae = g.time(FAE);
        Hill.breakFlag(g.h, g.k, g.now, AUR);
        check("hill: the flag hangs grey", Hill.grey(g.h));
        g.pass(Durations.seconds(30), true);
        eq("hill: the holder gains nothing while it is grey", fae, g.time(FAE));
        eq("hill: nor do the raisers", 0L, g.time(AUR));
        eq("hill: the holders break it back", Hill.Broke.SNAPPED_BACK, Hill.breakFlag(g.h, g.k, g.now, FAE));
        check("hill: back in Faeloria's colour", !Hill.grey(g.h) && FAE.equals(g.h.holder));
        Hill.breakFlag(g.h, g.k, g.now, AUR);
        g.pass(Durations.seconds(30), true);
        eq("hill: a third side breaking a grey flag starts again for them", Hill.Broke.RESTARTED, Hill.breakFlag(g.h, g.k, g.now, AZR));
        g.pass(Durations.seconds(30), true);
        check("hill: their hold starts from nothing", Hill.grey(g.h) && AZR.equals(g.h.raising));
        g.pass(Durations.seconds(70), false);
        check("hill: a grey flag nobody stands by fades back", !Hill.grey(g.h) && FAE.equals(g.h.holder));
    }

    static void theBellWithTheLeaderHolding() {
        Game g = new Game();
        g.raise(FAE);
        g.pass(Durations.minutes(40), false);
        check("hill: the leader holding at the bell wins at once", !g.h.running && FAE.equals(g.h.winner) && "held".equals(g.h.endedBy));
    }

    static void overtimeWonByRetaking() {
        Game g = new Game();
        g.raise(FAE);
        g.pass(Durations.minutes(20), false);
        g.raise(AUR);
        g.pass(Durations.minutes(7), false);
        check("hill: before the bell", g.h.running && !g.h.overtime);
        g.pass(Durations.minutes(2), false);
        check("hill: Aurelia holds but Faeloria leads, so overtime", g.h.running && g.h.overtime && g.h.winner == null);
        g.raise(FAE);
        g.pass(Durations.seconds(5), false);
        check("hill: Faeloria retakes and wins", !g.h.running && FAE.equals(g.h.winner));
    }

    static void overtimeWonByOvertaking() {
        Game g = new Game();
        g.raise(FAE);
        g.pass(Durations.minutes(18), false);
        g.raise(AUR);
        g.pass(Durations.minutes(10), false);
        g.pass(Durations.seconds(30), false);
        check("hill: overtime with Faeloria ahead", g.h.overtime && g.h.running && g.time(FAE) > g.time(AUR));
        long fae = g.time(FAE);
        while (g.h.running && g.time(AUR) <= fae) g.pass(5_000, false);
        check("hill: Aurelia passes Faeloria while holding and wins", !g.h.running && AUR.equals(g.h.winner));
    }

    static void overtimeEndsAtTheCap() {
        Game g = new Game();
        g.raise(FAE);
        g.pass(Durations.minutes(20), false);
        // Aurelia and Azrak take turns breaking it, so it hangs grey to the end: nobody gains time and nobody holds.
        for (int i = 0; i < 400 && g.h.running; i++) {
            Hill.breakFlag(g.h, g.k, g.now, i % 2 == 0 ? AUR : AZR);
            g.pass(Durations.seconds(30), true);
        }
        check("hill: it ended at the cap", !g.h.running && "time".equals(g.h.endedBy));
        check("hill: no later than the cap", g.now <= g.h.capAt + 5_000);
        eq("hill: most time wins", Hill.leader(g.h), g.h.winner);
    }

    static void refusals() {
        Game g = new Game();
        eq("hill: no kingdom, no flag", Hill.NO_KINGDOM, Hill.breakRefusal(g.h, null));
        g.raise(FAE);
        eq("hill: your own flag", Hill.YOURS, Hill.breakRefusal(g.h, FAE));
        Hill.breakFlag(g.h, g.k, g.now, AUR);
        eq("hill: your raise is running", Hill.RAISING, Hill.breakRefusal(g.h, AUR));
        Hill.stop(g.h, g.now);
        eq("hill: stopped", Hill.NOT_RUNNING, Hill.breakRefusal(g.h, AUR));
        eq("hill: the clock reads", "12:05", Hill.clock(Durations.minutes(12) + Durations.seconds(5)));
    }
}
