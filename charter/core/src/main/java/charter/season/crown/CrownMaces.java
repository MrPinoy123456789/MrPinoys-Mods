package charter.season.crown;

import charter.history.HistoryEvent;
import charter.engine.Reason;
import charter.gov.Deciders;
import charter.gov.Office;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.Ranks;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.state.CharterState;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The Crown Mace (owner, 2026-11-09, docs/2026-11-09-crown-mace.md): one for each won season.
 *
 * <ul>
 *   <li>A season won mints one for the winner, held by its ruler (the first seat of its deciding office). The mace of
 *       the season before goes dark: it is retired and kept as a trophy.</li>
 *   <li>It stays on its holder: no chest, no frame, no drop. A death takes the copy away and the holder gets a fresh
 *       one. The holder may stash it and take it out again.</li>
 *   <li>The ruler hands it to any member of the kingdom and recalls it. A holder who leaves the kingdom loses it to the
 *       ruler; a kingdom that falls retires it.</li>
 * </ul>
 *
 * <p>Pure rules over {@link SeasonBook#maces}; the host makes and takes the item stacks. Every change to who should
 * carry the real copy bumps {@link SeasonBook.CrownMace#mark}, so the copy left behind is stale wherever it is.
 */
public final class CrownMaces {

    public static final Reason NONE = new Reason("crown_none", "No kingdom holds a Crown Mace.");
    public static final Reason NOT_RULER = new Reason("crown_not_ruler", "Only your kingdom's ruler hands out the Crown Mace.");
    public static final Reason NOT_MEMBER = new Reason("crown_not_member", "The Crown Mace stays in the kingdom. Pick a member.");
    public static final Reason NOT_HOLDER = new Reason("crown_not_holder", "You don't carry the Crown Mace.");
    public static final Reason ALREADY_STASHED = new Reason("crown_stashed", "The Crown Mace is already put away.");
    public static final Reason NOT_STASHED = new Reason("crown_not_stashed", "The Crown Mace isn't put away.");
    public static final Reason ALREADY_HOLDS = new Reason("crown_already", "They already carry it.");

    private CrownMaces() {
    }

    /** The one mace that is not retired, if any. */
    public static Optional<SeasonBook.CrownMace> live(CharterState state) {
        return state.season.maces.stream().filter(m -> !m.retired).reduce((a, b) -> b);
    }

    public static Optional<SeasonBook.CrownMace> ofSeason(CharterState state, int season) {
        return state.season.maces.stream().filter(m -> m.season == season).findFirst();
    }

    /** The kingdom's ruler: the first seat of its deciding office, or null with the office empty. */
    public static PlayerId ruler(CharterState state, OrgId kingdom) {
        Optional<Office> office = Deciders.of(state, kingdom);
        if (office.isEmpty() || office.get().vacant()) return null;
        return office.get().holders().getFirst().player();
    }

    /** The ruler, or an operator acting for them, may hand it out and recall it. */
    static boolean mayCommand(CharterState state, SeasonBook.CrownMace m, PlayerId by, boolean op) {
        return op || Ranks.isRuler(state, by, m.kingdom);
    }

    /** A season ended: the old live mace retires, and the winner (if any) gets a new one, owed to its ruler. */
    public static List<HistoryEvent> seasonWon(CharterState state, OrgId winner, int season, long now) {
        List<HistoryEvent> events = new ArrayList<>(retireAll(state, now));
        if (winner == null) return events;
        SeasonBook.CrownMace m = new SeasonBook.CrownMace();
        m.season = season;
        m.kingdom = winner;
        m.holder = ruler(state, winner);
        m.mark = 1;
        m.owed = m.holder != null;
        state.season.maces.add(m);
        state.season.touched();
        events.add(new SeasonEvents.CrownMaceWon(now, season, winner, m.holder));
        return events;
    }

    private static List<HistoryEvent> retireAll(CharterState state, long now) {
        List<HistoryEvent> events = new ArrayList<>();
        for (SeasonBook.CrownMace m : state.season.maces) {
            if (m.retired) continue;
            events.add(retire(state, m, now));
        }
        return events;
    }

    private static HistoryEvent retire(CharterState state, SeasonBook.CrownMace m, long now) {
        m.retired = true;
        // A stashed mace comes out as the trophy: the holder is owed it, to keep or show anywhere.
        if (m.stashed) {
            m.stashed = false;
            m.owed = m.holder != null;
        }
        state.season.touched();
        return new SeasonEvents.CrownMaceRetired(now, m.season, m.kingdom);
    }

    /** The ruler hands the mace to a member of the kingdom. */
    public static Outcome give(CharterState state, PlayerId by, boolean op, PlayerId to, long now) {
        SeasonBook.CrownMace m = live(state).orElse(null);
        if (m == null) return Outcome.no(NONE);
        if (!mayCommand(state, m, by, op)) return Outcome.no(NOT_RULER);
        if (!m.kingdom.equals(Ranks.kingdomOf(state, to).orElse(null))) return Outcome.no(NOT_MEMBER);
        if (to.equals(m.holder) && !m.stashed) return Outcome.no(ALREADY_HOLDS);
        handTo(state, m, to);
        return Outcome.ok(new SeasonEvents.CrownMaceGiven(now, m.season, m.kingdom, by, to));
    }

    /** The ruler takes the mace back, wherever its copy is. */
    public static Outcome recall(CharterState state, PlayerId by, boolean op, long now) {
        SeasonBook.CrownMace m = live(state).orElse(null);
        if (m == null) return Outcome.no(NONE);
        if (!mayCommand(state, m, by, op)) return Outcome.no(NOT_RULER);
        PlayerId from = m.holder;
        PlayerId to = Ranks.isRuler(state, by, m.kingdom) ? by : ruler(state, m.kingdom);
        if (to == null) return Outcome.no(NOT_RULER);
        handTo(state, m, to);
        return Outcome.ok(new SeasonEvents.CrownMaceRecalled(now, m.season, m.kingdom, by, from));
    }

    /** The holder puts the mace away: the copy on them goes stale. */
    public static Outcome stash(CharterState state, PlayerId player) {
        SeasonBook.CrownMace m = live(state).orElse(null);
        if (m == null || !player.equals(m.holder)) return Outcome.no(NOT_HOLDER);
        if (m.stashed) return Outcome.no(ALREADY_STASHED);
        m.stashed = true;
        m.owed = false;
        m.mark++;
        state.season.touched();
        return Outcome.ok(null);
    }

    /** The holder takes the stashed mace out: a fresh copy is due. */
    public static Outcome take(CharterState state, PlayerId player) {
        SeasonBook.CrownMace m = live(state).orElse(null);
        if (m == null || !player.equals(m.holder)) return Outcome.no(NOT_HOLDER);
        if (!m.stashed) return Outcome.no(NOT_STASHED);
        m.stashed = false;
        m.owed = true;
        m.mark++;
        state.season.touched();
        return Outcome.ok(null);
    }

    /** The holder died: the copy they had is stale, and they get a fresh one back. Retired maces drop as any item. */
    public static void died(CharterState state, PlayerId player) {
        SeasonBook.CrownMace m = live(state).orElse(null);
        if (m == null || !player.equals(m.holder) || m.stashed) return;
        m.mark++;
        m.owed = true;
        state.season.touched();
    }

    /**
     * Kept true to the kingdom, run now and then: a kingdom that fell retires its mace; a holder who left it, or a mace
     * with no holder, goes to the ruler.
     */
    public static List<HistoryEvent> keepUp(CharterState state, long now) {
        List<HistoryEvent> events = new ArrayList<>();
        SeasonBook.CrownMace m = live(state).orElse(null);
        if (m == null) return events;
        if (state.org(m.kingdom).isEmpty()) {
            events.add(retire(state, m, now));
            return events;
        }
        boolean stray = m.holder == null || !m.kingdom.equals(Ranks.kingdomOf(state, m.holder).orElse(null));
        if (!stray) return events;
        PlayerId ruler = ruler(state, m.kingdom);
        if (ruler == null) {
            if (m.holder != null) {
                m.holder = null;
                m.owed = false;
                m.stashed = false;
                m.mark++;
                state.season.touched();
            }
            return events;
        }
        PlayerId from = m.holder;
        handTo(state, m, ruler);
        events.add(new SeasonEvents.CrownMaceRecalled(now, m.season, m.kingdom, ruler, from));
        return events;
    }

    private static void handTo(CharterState state, SeasonBook.CrownMace m, PlayerId to) {
        m.holder = to;
        m.stashed = false;
        m.owed = true;
        m.mark++;
        state.season.touched();
    }

    /**
     * What the host should do with one copy of a mace found on a player. {@code mark} and {@code season} are read from
     * the stack's custom data.
     */
    public enum Seen { KEEP, TAKE_AWAY, MAKE_RETIRED }

    public static Seen seen(CharterState state, int season, int mark, PlayerId carrier) {
        SeasonBook.CrownMace m = ofSeason(state, season).orElse(null);
        if (m == null || mark != m.mark) return Seen.TAKE_AWAY;
        if (m.retired) return Seen.MAKE_RETIRED;
        if (m.stashed || !carrier.equals(m.holder)) return Seen.TAKE_AWAY;
        return Seen.KEEP;
    }

    /**
     * A copy is handed to this player now: the mace it is for, with {@code owed} cleared, or empty. The host calls it
     * when it can give the stack, and puts {@code owed} back with {@link #undeliver} if the item could not be made.
     */
    public static Optional<SeasonBook.CrownMace> deliver(CharterState state, PlayerId player) {
        for (SeasonBook.CrownMace m : state.season.maces) {
            if (!m.owed || !player.equals(m.holder)) continue;
            m.owed = false;
            state.season.touched();
            return Optional.of(m);
        }
        return Optional.empty();
    }

    public static void undeliver(CharterState state, SeasonBook.CrownMace m) {
        m.owed = true;
    }

    /** A refusal, or a done with the event to record (null for a stash or a take, which the Chronicle leaves out). */
    public record Outcome(Reason refused, HistoryEvent event) {
        static Outcome no(Reason why) {
            return new Outcome(why, null);
        }

        static Outcome ok(HistoryEvent event) {
            return new Outcome(null, event);
        }
    }
}
