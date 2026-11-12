package charter.season.battle;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.Ranks;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.Turnout;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The war hour (owner, 2026-11-09): a time for the kingdoms to meet on one big field and fight, apart from the outpost
 * season. Only an operator starts one. Members join with /battle, which takes them to their kingdom's camp on the
 * field. A death there is a normal death. A kill of another kingdom's member, both on the field, scores for the
 * killer's kingdom; the most kills when the time runs out wins the Chronicle line and Valor. No land or coin moves.
 */
public final class Battles {

    public static final Reason NO_FIELD = new Reason("battle_no_field", "No battlefield is marked. Stand in the middle and use battle field <radius>.");
    public static final Reason NO_CAMPS = new Reason("battle_no_camps", "The field has no camps. Stand where a kingdom arrives and use battle camp add.");
    public static final Reason RUNNING = new Reason("battle_running", "A war hour is already on.");
    public static final Reason NOT_RUNNING = new Reason("battle_not_running", "No war hour is on right now.");
    public static final Reason NOT_TODAY = new Reason("battle_not_today", "War hours are on Saturdays in the war week. Use battle start force to run one anyway.");
    public static final Reason NO_KINGDOM = new Reason("battle_no_kingdom", "Only a kingdom's members fight in the war hour.");

    private Battles() {
    }

    public static SeasonBook.Battle of(CharterState state) {
        return state.season.battle;
    }

    /** Marks the field: a circle of {@code radius} blocks round this spot. The camps are kept. */
    public static void setField(CharterState state, String dimension, int x, int z, int radius) {
        SeasonBook.Battle b = of(state);
        b.dimension = dimension;
        b.x = x;
        b.z = z;
        b.radius = radius;
        state.season.touched();
    }

    public static void addCamp(CharterState state, int x, int y, int z) {
        of(state).camps.add(new SeasonBook.Camp(x, y, z));
        state.season.touched();
    }

    public static void clearCamps(CharterState state) {
        of(state).camps.clear();
        state.season.touched();
    }

    public static boolean onField(CharterState state, String dimension, double x, double z) {
        SeasonBook.Battle b = of(state);
        if (b.dimension == null || !b.dimension.equals(dimension)) return false;
        double dx = x - (b.x + 0.5);
        double dz = z - (b.z + 0.5);
        return dx * dx + dz * dz <= (double) b.radius * b.radius;
    }

    public static Reason startProblem(CharterState state) {
        SeasonBook.Battle b = of(state);
        if (b.running) return RUNNING;
        if (b.dimension == null || b.radius <= 0) return NO_FIELD;
        if (b.camps.isEmpty()) return NO_CAMPS;
        return null;
    }

    public static List<HistoryEvent> start(CharterState state, Knobs knobs, long now, int minutes) {
        SeasonBook.Battle b = of(state);
        int length = minutes > 0 ? minutes : Math.max(1, knobs.battleMinutes);
        b.running = true;
        b.number++;
        b.startedAt = now;
        b.endsAt = now + Durations.minutes(length);
        b.sides.clear();
        b.kills.clear();
        b.playerKills.clear();
        b.fought.clear();
        state.season.touched();
        return List.of(new SeasonEvents.BattleStarted(now, b.number, length));
    }

    /** The camp this player's kingdom arrives at, dealing the kingdom one if it has none yet. Null: not theirs to join. */
    public static SeasonBook.Camp campFor(CharterState state, PlayerId player) {
        SeasonBook.Battle b = of(state);
        if (!b.running || b.camps.isEmpty()) return null;
        OrgId kingdom = Ranks.kingdomOf(state, player).orElse(null);
        if (kingdom == null) return null;
        Integer at = b.sides.get(kingdom);
        if (at == null) {
            at = b.sides.size() % b.camps.size();
            b.sides.put(kingdom, at);
            state.season.touched();
        }
        return b.camps.get(at);
    }

    /** As {@link #seen(CharterState, PlayerId)}, for a member the war roster lets fight. */
    public static void seen(CharterState state, Knobs knobs, long now, PlayerId player) {
        if (charter.season.Roster.mayFight(state, knobs, now, player)) seen(state, player);
    }

    /** As {@link #killed(CharterState, PlayerId, PlayerId)}, scoring only when the war roster lets both fight. */
    public static OrgId killed(CharterState state, Knobs knobs, long now, PlayerId killer, PlayerId victim) {
        if (!charter.season.Roster.mayFight(state, knobs, now, killer) || !charter.season.Roster.mayFight(state, knobs, now, victim)) return null;
        return killed(state, killer, victim);
    }

    /** A member seen on the field while the war hour runs: they fought, and are paid at the end. */
    public static void seen(CharterState state, PlayerId player) {
        SeasonBook.Battle b = of(state);
        if (!b.running) return;
        OrgId kingdom = Ranks.kingdomOf(state, player).orElse(null);
        if (kingdom == null || b.fought.containsKey(player)) return;
        b.fought.put(player, kingdom);
        state.season.touched();
    }

    /**
     * A player died on the field at another's hand. It scores when the war hour runs and both belong to different
     * kingdoms. Returns the killer's kingdom when it scored, else null.
     */
    public static OrgId killed(CharterState state, PlayerId killer, PlayerId victim) {
        SeasonBook.Battle b = of(state);
        if (!b.running || killer.equals(victim)) return null;
        OrgId mine = Ranks.kingdomOf(state, killer).orElse(null);
        OrgId theirs = Ranks.kingdomOf(state, victim).orElse(null);
        if (mine == null || theirs == null || mine.equals(theirs)) return null;
        b.kills.merge(mine, 1, Integer::sum);
        b.playerKills.merge(killer, 1, Integer::sum);
        b.fought.putIfAbsent(killer, mine);
        b.fought.putIfAbsent(victim, theirs);
        state.season.touched();
        return mine;
    }

    /** The kingdom ahead now, or null with no kills or a tie at the top. */
    public static OrgId leader(CharterState state) {
        SeasonBook.Battle b = of(state);
        int best = 0;
        OrgId at = null;
        boolean tie = false;
        for (Map.Entry<OrgId, Integer> e : b.kills.entrySet()) {
            if (e.getValue() > best) {
                best = e.getValue();
                at = e.getKey();
                tie = false;
            } else if (e.getValue() == best && best > 0) {
                tie = true;
            }
        }
        return tie ? null : at;
    }

    public static List<HistoryEvent> pass(CharterState state, Knobs knobs, long now) {
        SeasonBook.Battle b = of(state);
        if (b.running && now >= b.endsAt) return end(state, knobs, now);
        return List.of();
    }

    /** The war hour ends now: the winner named, the turnout paid (Valor and Renown to everyone who fought, more to the winners). */
    public static List<HistoryEvent> end(CharterState state, Knobs knobs, long now) {
        SeasonBook.Battle b = of(state);
        if (!b.running) return List.of();
        b.running = false;
        OrgId winner = leader(state);
        Turnout.pay(state, knobs, now, b.fought, winner, knobs.battleValorFought, knobs.battleValorWon, Turnout.RENOWN_BATTLE);
        state.season.touched();
        return List.of(new SeasonEvents.BattleEnded(now, b.number, winner, winner == null ? 0 : b.kills.get(winner), table(state)));
    }

    /** "Faeloria 7, Azrak 4", most kills first; "no kills" when nobody scored. */
    public static String table(CharterState state) {
        SeasonBook.Battle b = of(state);
        if (b.kills.isEmpty()) return "no kills";
        List<Map.Entry<OrgId, Integer>> rows = new ArrayList<>(b.kills.entrySet());
        rows.sort(Comparator.comparingInt((Map.Entry<OrgId, Integer> e) -> -e.getValue()));
        List<String> out = new ArrayList<>();
        for (var e : rows) out.add(state.orgIncludingDissolved(e.getKey()).map(o -> o.name()).orElse("a kingdom") + " " + e.getValue());
        return String.join(", ", out);
    }
}
