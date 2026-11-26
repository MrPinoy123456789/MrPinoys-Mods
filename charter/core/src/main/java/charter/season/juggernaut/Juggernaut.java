package charter.season.juggernaut;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.id.PlayerId;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Juggernaut (owner, 2026-11-19), built like King of the Hill but for single players. A staff host starts as the
 * Juggernaut. Whoever kills the Juggernaut takes the title and scores a second for every second they hold it inside the
 * area. The host never scores, and the clock only starts when the host is first killed (owner: "host doesn't score,
 * timer doesn't start til host dies either").
 *
 * <p>A Juggernaut who dies with no player behind it, or logs out, hands the title back to the host (or leaves it open
 * when the host is gone, and the next player kill in the area takes it). The clock keeps running meanwhile.
 *
 * <p>At the bell the player with the most time wins if they hold the title then. Otherwise overtime: time keeps counting,
 * and the first moment the leader holds the title, they win. After {@code juggernautOvertimeMinutes} most time wins.
 * Staff award the prize. Pure bookkeeping; the host calls {@link #pass} every second. All times are wall time.
 */
public final class Juggernaut {

    public static final Reason NOT_RUNNING = new Reason("juggernaut_not_running", "No Juggernaut round is running.");
    public static final Reason RUNNING = new Reason("juggernaut_running", "A Juggernaut round is already running.");

    /** A gap between passes longer than this is the server being down, not a slow tick. */
    public static final long DOWNTIME_MILLIS = 30_000;

    private Juggernaut() {
    }

    public static boolean running(JuggernautBook j) {
        return j != null && j.running;
    }

    // ---- start and stop ----

    /** Starts a round with {@code host} holding the title. The clock waits for the host's first death. */
    public static Reason start(JuggernautBook j, Knobs knobs, long now, PlayerId host, String dimension, int x, int y, int z, int minutes) {
        return start(j, knobs, now, host, dimension, "", x, y, z, minutes);
    }

    /** As above, held in the build area {@code area}; {@code x y z} is where in it a pulled back Juggernaut lands first. */
    public static Reason start(JuggernautBook j, Knobs knobs, long now, PlayerId host, String dimension, String area, int x, int y, int z,
                               int minutes) {
        if (j.running) return RUNNING;
        j.reset();
        j.area = area == null ? "" : area;
        j.running = true;
        j.waiting = true;
        j.host = host;
        j.holder = host;
        j.dimension = dimension;
        j.x = x;
        j.y = y;
        j.z = z;
        j.minutes = Math.max(1, minutes > 0 ? minutes : knobs.juggernautMinutes);
        j.overtimeMinutes = Math.max(0, knobs.juggernautOvertimeMinutes);
        j.startedAt = now;
        j.lastPassAt = now;
        j.touched();
        return null;
    }

    /** The server is back up with a round running: every clock moves on by the downtime, as the hill does. */
    public static long resume(JuggernautBook j, long now) {
        if (!j.running) return 0;
        long down = now - j.lastPassAt;
        if (down <= DOWNTIME_MILLIS) return 0;
        j.startedAt += down;
        if (!j.waiting) {
            j.clockAt += down;
            j.bellAt += down;
            j.capAt += down;
        }
        j.lastPassAt = now;
        j.touched();
        return down;
    }

    /** Staff stop it: no winner unless one was already decided. */
    public static void stop(JuggernautBook j, long now) {
        if (!j.running) return;
        j.running = false;
        j.endedAt = now;
        if (j.endedBy == null) j.endedBy = "stopped";
        j.touched();
    }

    // ---- the title ----

    /** What a death or a leave did, for the host's words. */
    public enum Took {
        /** Nothing changed. */
        NONE,
        /** The host was killed for the first time: the clock starts and the killer is the first scoring Juggernaut. */
        FIRST,
        /** A player killed the Juggernaut, or took the open title, and holds it now. */
        TAKEN,
        /** The Juggernaut died with nobody behind it, or left: the title went back to the host. */
        BACK_TO_HOST,
        /** As above with the host gone: the title is open. */
        OPEN
    }

    /**
     * A player died. {@code killer} is the player credited with the kill, or null. {@code inArea} is whether the death
     * was inside the round's area. {@code hostHere} is whether the host is online to take the title back.
     */
    public static Took died(JuggernautBook j, long now, PlayerId victim, PlayerId killer, boolean inArea, boolean hostHere) {
        if (!j.running || j.winner != null || victim == null) return Took.NONE;
        boolean credited = killer != null && !killer.equals(victim) && inArea;
        if (j.holder == null) {
            // The title is open: the next player kill in the area takes it.
            if (!credited) return Took.NONE;
            credit(j, now);
            j.holder = killer;
            j.touched();
            return Took.TAKEN;
        }
        if (!victim.equals(j.holder)) return Took.NONE;
        if (j.waiting) {
            // Until the host is killed by a player nothing starts; a fall or a mob changes nothing.
            if (!credited) return Took.NONE;
            j.waiting = false;
            j.clockAt = now;
            j.bellAt = now + Durations.minutes(j.minutes);
            j.capAt = j.bellAt + Durations.minutes(j.overtimeMinutes);
            j.lastPassAt = now;
            j.holder = killer;
            j.touched();
            return Took.FIRST;
        }
        // The host holding it again and dying to a fall or a mob keeps it: they respawn and are still the target.
        if (!credited && j.holder.equals(j.host)) return Took.NONE;
        credit(j, now);
        if (credited) {
            j.holder = killer;
            j.touched();
            return Took.TAKEN;
        }
        return fallBack(j, hostHere);
    }

    /** A player logged out. The Juggernaut leaving hands the title back as a death with no killer does. */
    public static Took left(JuggernautBook j, long now, PlayerId player, boolean hostHere) {
        if (!j.running || j.winner != null || j.waiting || player == null || !player.equals(j.holder)) return Took.NONE;
        credit(j, now);
        return fallBack(j, hostHere);
    }

    private static Took fallBack(JuggernautBook j, boolean hostHere) {
        boolean toHost = hostHere && !j.host.equals(j.holder);
        j.holder = toHost ? j.host : null;
        j.touched();
        return toHost ? Took.BACK_TO_HOST : Took.OPEN;
    }

    /** The holder's time up to {@code now}. Only a scoring holder inside the area gains; the host never does. */
    private static void credit(JuggernautBook j, long now, boolean inArea) {
        long dt = Math.max(0, Math.min(now - j.lastPassAt, Durations.minutes(1)));
        j.lastPassAt = Math.max(j.lastPassAt, now);
        if (j.waiting || j.holder == null || j.holder.equals(j.host) || !inArea || dt <= 0) return;
        j.time.merge(j.holder, dt, Long::sum);
    }

    /** A hand-over between passes credits the outgoing holder as if inside: the last pass already saw them there. */
    private static void credit(JuggernautBook j, long now) {
        credit(j, now, j.lastInArea);
    }

    // ---- the clock ----

    /**
     * One pass: the holder gains time if {@code holderInArea}, then the bell and overtime. The Juggernaut cannot leave
     * the area (owner, 2026-11-19: "juggernaut can't leave the arena"; the host turns them back at the edge), but a
     * scoring Juggernaut who is offline at a pass loses the title as a death with no killer does, so a round never sticks
     * on someone who never comes back. Returns what to tell: "back", "open", "bell", "won".
     */
    public static List<String> pass(JuggernautBook j, Knobs knobs, long now, boolean holderInArea, boolean holderOnline, boolean hostHere) {
        List<String> said = new ArrayList<>();
        if (!j.running) return said;
        credit(j, now, holderInArea);
        j.lastInArea = holderInArea;
        j.touched();
        if (j.waiting) return said;
        if (j.winner == null && j.holder != null && !j.holder.equals(j.host) && !holderOnline) {
            said.add(fallBack(j, hostHere) == Took.BACK_TO_HOST ? "back" : "open");
        }
        decide(j, now, said);
        return said;
    }

    private static void decide(JuggernautBook j, long now, List<String> said) {
        if (now < j.bellAt || j.winner != null) return;
        if (!j.overtime) {
            j.overtime = true;
            said.add("bell");
        }
        PlayerId leader = leader(j);
        if (leader != null && leader.equals(j.holder)) {
            finish(j, now, leader, "held");
            said.add("won");
        } else if (now >= j.capAt) {
            finish(j, now, leader, "time");
            said.add("won");
        }
    }

    private static void finish(JuggernautBook j, long now, PlayerId winner, String how) {
        j.winner = winner;
        j.endedBy = winner == null ? "nobody" : how;
        j.running = false;
        j.endedAt = now;
        j.touched();
    }

    /** The player with the most time, or null with nobody on the board. A tie goes to the holder. */
    public static PlayerId leader(JuggernautBook j) {
        PlayerId best = null;
        long most = -1;
        for (Map.Entry<PlayerId, Long> e : j.time.entrySet()) {
            long t = e.getValue();
            if (t > most || (t == most && e.getKey().equals(j.holder))) {
                best = e.getKey();
                most = t;
            }
        }
        return most <= 0 ? null : best;
    }

    /** Every player's time, most first. */
    public static List<Map.Entry<PlayerId, Long>> board(JuggernautBook j) {
        List<Map.Entry<PlayerId, Long>> out = new ArrayList<>(new LinkedHashMap<>(j.time).entrySet());
        out.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        return out;
    }

    /** "12:05": minutes and seconds. */
    public static String clock(long millis) {
        long s = Math.max(0, millis) / 1000;
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }
}
