package charter.siege;

import charter.config.Knobs;
import charter.id.PlayerId;
import charter.season.juggernaut.Juggernaut;
import charter.season.juggernaut.JuggernautBook;
import charter.time.Durations;

import java.util.UUID;

import static charter.Check.check;
import static charter.Check.eq;

/**
 * Juggernaut (owner, 2026-11-19): the host starts with the title and never scores, the clock waits for the host's first
 * death, a kill passes the title, no killer hands it back to the host, the bell, overtime and the cap as on the hill.
 */
public final class JuggernautTest {

    private static final PlayerId HOST = player("host");
    private static final PlayerId ANNA = player("anna");
    private static final PlayerId BRAM = player("bram");
    private static final PlayerId CARA = player("cara");

    private JuggernautTest() {
    }

    private static PlayerId player(String name) {
        return new PlayerId(UUID.nameUUIDFromBytes(("jugg:" + name).getBytes()));
    }

    public static void run() {
        theClockWaitsForTheHost();
        aKillPassesTheTitle();
        theHostNeverScores();
        noKillerGoesBackToTheHost();
        theOpenTitleGoesToTheNextKill();
        outsideTheAreaScoresNothing();
        theBellWithTheLeaderHolding();
        overtimeWonByRetaking();
        overtimeEndsAtTheCap();
        aRestartPausesTheClock();
        refusals();
    }

    /** A round of 20 minutes with 10 of overtime. */
    private static final class Game {
        final Knobs k = new Knobs();
        final JuggernautBook j = new JuggernautBook();
        long now = 1_800_000_000_000L;

        Game() {
            check("jugg: default round is 20 minutes", k.juggernautMinutes == 20 && k.juggernautOvertimeMinutes == 10);
            check("jugg: starts", Juggernaut.start(j, k, now, HOST, "minecraft:overworld", 0, 64, 0, 0) == null);
        }

        /** Time passes in passes of 1 s, the holder inside the area unless said. */
        void pass(long millis) {
            pass(millis, true);
        }

        void pass(long millis, boolean inside) {
            long left = millis;
            while (left > 0 && j.running) {
                long step = Math.min(left, 1_000);
                now += step;
                left -= step;
                Juggernaut.pass(j, k, now, inside, true, true);
            }
        }

        Juggernaut.Took kill(PlayerId victim, PlayerId killer) {
            return Juggernaut.died(j, now, victim, killer, true, true);
        }

        long time(PlayerId p) {
            return j.time.getOrDefault(p, 0L);
        }
    }

    static void theClockWaitsForTheHost() {
        Game g = new Game();
        check("jugg: waiting at the start", g.j.waiting && HOST.equals(g.j.holder) && g.j.bellAt == 0);
        g.pass(Durations.minutes(30));
        check("jugg: no bell while waiting", g.j.running && !g.j.overtime);
        eq("jugg: a fall changes nothing while waiting", Juggernaut.Took.NONE, Juggernaut.died(g.j, g.now, HOST, null, true, true));
        eq("jugg: a kill outside the area changes nothing", Juggernaut.Took.NONE, Juggernaut.died(g.j, g.now, HOST, ANNA, false, true));
        eq("jugg: other deaths change nothing", Juggernaut.Took.NONE, g.kill(BRAM, ANNA));
        eq("jugg: the host's first death starts it", Juggernaut.Took.FIRST, g.kill(HOST, ANNA));
        check("jugg: the killer holds it, the clock runs", ANNA.equals(g.j.holder) && !g.j.waiting
                && g.j.bellAt == g.now + Durations.minutes(20) && g.j.capAt == g.j.bellAt + Durations.minutes(10));
    }

    static void aKillPassesTheTitle() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.minutes(2));
        eq("jugg: the holder gains a second a second", Durations.minutes(2), g.time(ANNA));
        eq("jugg: killing the holder takes it", Juggernaut.Took.TAKEN, g.kill(ANNA, BRAM));
        check("jugg: Bram holds it", BRAM.equals(g.j.holder));
        g.pass(Durations.minutes(1));
        eq("jugg: Anna stops gaining", Durations.minutes(2), g.time(ANNA));
        eq("jugg: Bram gains", Durations.minutes(1), g.time(BRAM));
        eq("jugg: a kill of someone else passes nothing", Juggernaut.Took.NONE, g.kill(CARA, ANNA));
        check("jugg: still Bram's", BRAM.equals(g.j.holder));
    }

    static void theHostNeverScores() {
        Game g = new Game();
        g.pass(Durations.minutes(3));
        g.kill(HOST, ANNA);
        g.kill(ANNA, HOST);
        check("jugg: the host can take it back", HOST.equals(g.j.holder));
        g.pass(Durations.minutes(3));
        eq("jugg: the host has no time", 0L, g.time(HOST));
        check("jugg: the host is never the leader", Juggernaut.leader(g.j) == null);
    }

    static void noKillerGoesBackToTheHost() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.seconds(30));
        eq("jugg: lava with nobody behind it: back to the host", Juggernaut.Took.BACK_TO_HOST,
                Juggernaut.died(g.j, g.now, ANNA, null, true, true));
        check("jugg: the host holds it", HOST.equals(g.j.holder));
        g.pass(Durations.minutes(1));
        check("jugg: the clock keeps running", g.j.running && !g.j.waiting);
        eq("jugg: the host holding it again falls and keeps it", Juggernaut.Took.NONE, Juggernaut.died(g.j, g.now, HOST, null, true, true));
        check("jugg: still the host's", HOST.equals(g.j.holder));
        g.kill(HOST, BRAM);
        eq("jugg: logging out: back to the host", Juggernaut.Took.BACK_TO_HOST, Juggernaut.left(g.j, g.now, BRAM, true));
        eq("jugg: Bram's time kept", Durations.seconds(0), g.time(BRAM));
        eq("jugg: Anna's time kept", Durations.seconds(30), g.time(ANNA));
    }

    static void theOpenTitleGoesToTheNextKill() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        eq("jugg: no killer and no host: open", Juggernaut.Took.OPEN, Juggernaut.died(g.j, g.now, ANNA, null, true, false));
        check("jugg: nobody holds it", g.j.holder == null);
        g.pass(Durations.minutes(1));
        eq("jugg: nobody gains on an open title", 0L, g.time(ANNA) + g.time(BRAM));
        eq("jugg: a kill outside the area does not take it", Juggernaut.Took.NONE, Juggernaut.died(g.j, g.now, CARA, BRAM, false, true));
        eq("jugg: the next kill in the area takes it", Juggernaut.Took.TAKEN, g.kill(CARA, BRAM));
        check("jugg: Bram holds it", BRAM.equals(g.j.holder));
        eq("jugg: a player without the title leaving changes nothing", Juggernaut.Took.NONE, Juggernaut.left(g.j, g.now, ANNA, true));
        check("jugg: still Bram's", BRAM.equals(g.j.holder));
    }

    /** Outside the area the Juggernaut scores nothing and keeps the title; offline at a pass, it goes back to the host. */
    static void outsideTheAreaScoresNothing() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.minutes(2), false);
        eq("jugg: no time outside the area", 0L, g.time(ANNA));
        check("jugg: still Anna's outside", ANNA.equals(g.j.holder));
        g.pass(Durations.minutes(1), true);
        eq("jugg: time back inside", Durations.minutes(1), g.time(ANNA));
        g.now += 1_000;
        java.util.List<String> said = Juggernaut.pass(g.j, g.k, g.now, false, false, true);
        check("jugg: offline at a pass goes back to the host", said.contains("back") && HOST.equals(g.j.holder));
        Game o = new Game();
        o.kill(HOST, ANNA);
        o.now += 1_000;
        check("jugg: offline with the host gone leaves it open",
                Juggernaut.pass(o.j, o.k, o.now, false, false, false).contains("open") && o.j.holder == null);
    }

    static void theBellWithTheLeaderHolding() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.minutes(20));
        check("jugg: the leader holding at the bell wins", !g.j.running && ANNA.equals(g.j.winner) && "held".equals(g.j.endedBy));
    }

    static void overtimeWonByRetaking() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.minutes(12));
        g.kill(ANNA, BRAM);
        g.pass(Durations.minutes(8));
        check("jugg: Bram holds at the bell, Anna leads: overtime", g.j.running && g.j.overtime);
        g.pass(Durations.minutes(1));
        check("jugg: still overtime", g.j.running);
        g.kill(BRAM, ANNA);
        g.pass(Durations.seconds(1));
        check("jugg: the leader retaking it wins", !g.j.running && ANNA.equals(g.j.winner) && "held".equals(g.j.endedBy));
    }

    static void overtimeEndsAtTheCap() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.minutes(15));
        g.kill(ANNA, BRAM);
        Juggernaut.died(g.j, g.now, BRAM, null, true, true);
        g.pass(Durations.minutes(5));
        check("jugg: the host holding it at the bell: overtime", g.j.running && g.j.overtime);
        g.pass(Durations.minutes(10));
        check("jugg: at the cap most time wins", !g.j.running && ANNA.equals(g.j.winner) && "time".equals(g.j.endedBy));
    }

    static void aRestartPausesTheClock() {
        Game g = new Game();
        g.kill(HOST, ANNA);
        g.pass(Durations.minutes(5));
        long held = g.time(ANNA);
        long bell = g.j.bellAt;
        g.now += Durations.minutes(40);
        long down = Juggernaut.resume(g.j, g.now);
        check("jugg: the downtime is the pause", down == Durations.minutes(40));
        check("jugg: the bell moves with it", g.j.bellAt == bell + down);
        Juggernaut.pass(g.j, g.k, g.now, true, true, true);
        check("jugg: no time gained while down", g.time(ANNA) == held && g.j.running && !g.j.overtime);
    }

    static void refusals() {
        Game g = new Game();
        eq("jugg: one round at a time", Juggernaut.RUNNING, Juggernaut.start(g.j, g.k, g.now, ANNA, "minecraft:overworld", 0, 64, 0, 0));
        Juggernaut.stop(g.j, g.now);
        check("jugg: stopped, no winner", !g.j.running && g.j.winner == null && "stopped".equals(g.j.endedBy));
        eq("jugg: nothing passes after the end", Juggernaut.Took.NONE, g.kill(HOST, ANNA));
    }
}
