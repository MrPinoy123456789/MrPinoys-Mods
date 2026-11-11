package charter.season;

import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.Organization;
import charter.season.battle.Beefs;
import charter.state.CharterState;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Throne challenges (owner, 2026-11-11). A challenger and her backers split into a rebel kingdom (set up by staff),
 * prepare for at least 7 days, then a staff beef war between the rebels and the kingdom decides it. While a challenge
 * runs, every member of the rebels is under the item lock: the game side sets their stash aside and keeps their ender
 * chest shut, so nobody can stack a stash before splitting. Ending the challenge, or the beef war between the two
 * ending in a result, releases everyone it ever locked. Leaving the rebels does not release anyone early.
 */
public final class Thrones {

    public static final Reason NOT_A_KINGDOM = new Reason("throne_not_a_kingdom", "Both sides must be kingdoms.");
    public static final Reason SAME = new Reason("throne_same", "The rebels can't be the kingdom they challenge.");
    public static final Reason ALREADY = new Reason("throne_already", "Those rebels already have a challenge running.");
    public static final Reason NONE = new Reason("throne_none", "No challenge is running for those rebels.");

    /** The beef war results that settle a challenge. A staff halt ("ended") does not, so staff can run it again. */
    public static final Set<String> SETTLING = Set.of("won", "forfeit", "draw", "void");

    private Thrones() {
    }

    public static List<SeasonBook.Throne> running(CharterState state) {
        return state.season.thrones.stream().filter(t -> t.endedAt == 0).toList();
    }

    public static Optional<SeasonBook.Throne> runningFor(CharterState state, OrgId rebels) {
        return state.season.thrones.stream().filter(t -> t.endedAt == 0 && t.rebels.equals(rebels)).findFirst();
    }

    /** Why staff may not start this challenge, or null. */
    public static Reason startProblem(CharterState state, OrgId kingdom, OrgId rebels) {
        if (!kingdom(state, kingdom) || !kingdom(state, rebels)) return NOT_A_KINGDOM;
        if (kingdom.equals(rebels)) return SAME;
        if (runningFor(state, rebels).isPresent()) return ALREADY;
        return null;
    }

    public static SeasonBook.Throne start(CharterState state, long now, OrgId kingdom, OrgId rebels) {
        SeasonBook.Throne t = new SeasonBook.Throne();
        t.kingdom = kingdom;
        t.rebels = rebels;
        t.startedAt = now;
        state.season.thrones.add(t);
        state.season.touched();
        return t;
    }

    /** Ends the running challenge for these rebels; null when none runs. Everyone it locked is to be released. */
    public static SeasonBook.Throne end(CharterState state, long now, OrgId rebels, String by) {
        SeasonBook.Throne t = runningFor(state, rebels).orElse(null);
        if (t == null) return null;
        t.endedAt = Math.max(1, now);
        t.endedBy = by;
        state.season.touched();
        return t;
    }

    /**
     * Ends every running challenge whose beef war (between the two, either way round, begun after the challenge) has
     * a settling result. Returns the ones ended.
     */
    public static List<SeasonBook.Throne> settle(CharterState state, long now) {
        List<SeasonBook.Throne> ended = new ArrayList<>();
        for (SeasonBook.Throne t : running(state)) {
            for (SeasonBook.Beef b : state.season.beefs) {
                if (Beefs.open(b) || b.declaredAt < t.startedAt || b.result == null || !SETTLING.contains(b.result)) continue;
                boolean pair = (t.kingdom.equals(b.attacker) && t.rebels.equals(b.defender))
                        || (t.rebels.equals(b.attacker) && t.kingdom.equals(b.defender));
                if (!pair) continue;
                t.endedAt = Math.max(1, now);
                t.endedBy = b.result;
                ended.add(t);
                break;
            }
        }
        if (!ended.isEmpty()) state.season.touched();
        return ended;
    }

    /** The running challenge that should lock this player now and has not yet: a member of its rebels. */
    public static Optional<SeasonBook.Throne> toLock(CharterState state, PlayerId player) {
        OrgId kingdom = Seasons.kingdomOf(state, player);
        if (kingdom == null) return Optional.empty();
        return running(state).stream().filter(t -> t.rebels.equals(kingdom) && !t.locked.contains(player)).findFirst();
    }

    /** Whether this player is under the lock now: locked by a challenge still running. */
    public static boolean locked(CharterState state, PlayerId player) {
        return running(state).stream().anyMatch(t -> t.locked.contains(player));
    }

    /** Marks the player locked by this challenge. The game side has already set their stash aside. */
    public static void markLocked(CharterState state, SeasonBook.Throne t, PlayerId player) {
        if (t.locked.add(player)) state.season.touched();
    }

    private static boolean kingdom(CharterState state, OrgId org) {
        Organization o = state.org(org).orElse(null);
        return o != null && o.isTopLevel() && !o.npc && !o.adminKingdom && !o.raceOnly;
    }
}
