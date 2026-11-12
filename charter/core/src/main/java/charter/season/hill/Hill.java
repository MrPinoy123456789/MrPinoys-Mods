package charter.season.hill;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * King of the Hill (owner, 2026-11-14 event): one flag, every kingdom welcome. Anyone of a kingdom breaks the flag to
 * raise their own: it hangs grey for {@code hillHoldSeconds} while they keep someone near, then stands in their colour.
 * The holders may break a grey flag back. A kingdom gains time only while the flag stands fully in its colour.
 *
 * <p>At the bell the kingdom with the most time wins if it holds the flag then. Otherwise overtime: time keeps counting,
 * and the first moment the leader (whoever it is by then) holds the flag, it wins. After {@code hillOvertimeMinutes}
 * most time wins. No horn, no gate, no lockout, no war roster, no payout: staff award the prize.
 *
 * <p>Nothing here touches the outpost season. Pure bookkeeping on {@link HillBook}; the host reports who is near and
 * calls {@link #pass} every few seconds. All times are wall time.
 */
public final class Hill {

    public static final Reason NOT_RUNNING = new Reason("hill_not_running", "No King of the Hill is running.");
    public static final Reason RUNNING = new Reason("hill_running", "A King of the Hill is already running.");
    public static final Reason NO_KINGDOM = new Reason("hill_no_kingdom", "Join a kingdom to raise a flag.");
    public static final Reason YOURS = new Reason("hill_yours", "That's your flag. Hold it.");
    public static final Reason RAISING = new Reason("hill_raising", "Your flag is going up. Stay near it.");
    public static final Reason OVER = new Reason("hill_over", "The hill is decided.");

    /** A grey flag nobody of the raisers stands near gives up after this, back to whoever held it. */
    public static final long FADE_MILLIS = 60_000L;

    private Hill() {
    }

    public static boolean running(HillBook h) {
        return h != null && h.running;
    }

    // ---- start and stop ----

    public static Reason start(HillBook h, Knobs knobs, long now, String name, String dimension, int x, int y, int z, int minutes) {
        if (h.running) return RUNNING;
        h.reset();
        h.running = true;
        h.name = name;
        h.dimension = dimension;
        h.flagX = x;
        h.flagY = y;
        h.flagZ = z;
        h.startedAt = now;
        h.lastPassAt = now;
        h.bellAt = now + Durations.minutes(Math.max(1, minutes > 0 ? minutes : knobs.hillMinutes));
        h.capAt = h.bellAt + Durations.minutes(Math.max(0, knobs.hillOvertimeMinutes));
        h.touched();
        return null;
    }

    /** Staff stop it: no winner unless one was already decided. */
    public static void stop(HillBook h, long now) {
        if (!h.running) return;
        h.running = false;
        h.endedAt = now;
        if (h.endedBy == null) h.endedBy = "stopped";
        h.touched();
    }

    // ---- the flag ----

    /** Whether the flag stands grey now (a raise running). */
    public static boolean grey(HillBook h) {
        return h.raising != null;
    }

    /** Why this side may not break the flag now, or null. {@code side} is the breaker's kingdom, null for none. */
    public static Reason breakRefusal(HillBook h, OrgId side) {
        if (!h.running) return NOT_RUNNING;
        if (h.winner != null) return OVER;
        if (side == null) return NO_KINGDOM;
        if (h.raising != null) {
            if (side.equals(h.raising)) return RAISING;
            return null;
        }
        if (side.equals(h.holder)) return YOURS;
        return null;
    }

    /** What a break did, for the host's words. */
    public enum Broke { REFUSED, RAISING, SNAPPED_BACK, RESTARTED }

    /**
     * A side broke the flag. Holders break a grey flag back to themselves; any other side starts its own raise from
     * nothing (a grey flag broken by a third side starts again for them).
     */
    public static Broke breakFlag(HillBook h, Knobs knobs, long now, OrgId side) {
        if (breakRefusal(h, side) != null) return Broke.REFUSED;
        if (h.raising != null && side.equals(h.holder)) {
            h.raising = null;
            h.raisedMillis = 0;
            h.touched();
            return Broke.SNAPPED_BACK;
        }
        boolean restart = h.raising != null;
        h.raising = side;
        h.raisedMillis = 0;
        h.raiseMovedAt = now;
        h.touched();
        return restart ? Broke.RESTARTED : Broke.RAISING;
    }

    // ---- the clock ----

    /** One pass: the raise moves on while a raiser is near, the holder gains time, then the bell and overtime. */
    public static List<String> pass(HillBook h, Knobs knobs, long now, boolean raiserNear) {
        List<String> said = new ArrayList<>();
        if (!h.running) return said;
        long dt = Math.max(0, Math.min(now - h.lastPassAt, Durations.minutes(1)));
        h.lastPassAt = now;
        if (h.raising != null) {
            if (raiserNear) {
                h.raisedMillis += dt;
                h.raiseMovedAt = now;
            }
            if (h.raisedMillis >= Durations.seconds(Math.max(0, knobs.hillHoldSeconds))) {
                h.holder = h.raising;
                h.raising = null;
                h.raisedMillis = 0;
                said.add("raised");
            } else if (now - h.raiseMovedAt >= FADE_MILLIS) {
                h.raising = null;
                h.raisedMillis = 0;
                said.add("faded");
            }
        } else if (h.holder != null && dt > 0) {
            h.time.merge(h.holder, dt, Long::sum);
        }
        h.touched();
        decide(h, now, said);
        return said;
    }

    private static void decide(HillBook h, long now, List<String> said) {
        if (now < h.bellAt || h.winner != null) return;
        if (!h.overtime) {
            h.overtime = true;
            said.add("bell");
        }
        OrgId leader = leader(h);
        if (leader != null && leader.equals(h.holder) && h.raising == null) {
            finish(h, now, leader, "held");
            said.add("won");
        } else if (now >= h.capAt) {
            finish(h, now, leader, "time");
            said.add("won");
        }
    }

    private static void finish(HillBook h, long now, OrgId winner, String how) {
        h.winner = winner;
        h.endedBy = winner == null ? "nobody" : how;
        h.running = false;
        h.endedAt = now;
        h.touched();
    }

    /** The kingdom with the most time, or null with nobody on the board. A tie goes to whoever holds the flag. */
    public static OrgId leader(HillBook h) {
        OrgId best = null;
        long most = -1;
        for (Map.Entry<OrgId, Long> e : h.time.entrySet()) {
            long t = e.getValue();
            if (t > most || (t == most && e.getKey().equals(h.holder))) {
                best = e.getKey();
                most = t;
            }
        }
        return most <= 0 ? null : best;
    }

    /** Every kingdom's time, most first. */
    public static List<Map.Entry<OrgId, Long>> board(HillBook h) {
        List<Map.Entry<OrgId, Long>> out = new ArrayList<>(new LinkedHashMap<>(h.time).entrySet());
        out.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        return out;
    }

    /** "12:05": minutes and seconds. */
    public static String clock(long millis) {
        long s = Math.max(0, millis) / 1000;
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    /** The kingdom this player raises the flag for: a member of a player kingdom, or null. No war roster here. */
    public static OrgId sideOf(CharterState state, PlayerId player) {
        return charter.season.Seasons.kingdomOf(state, player);
    }
}
