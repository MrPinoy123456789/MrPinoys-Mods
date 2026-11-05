package fortune.core;

import java.util.Optional;

/**
 * The calendar and the streak.
 *
 * <ul>
 *   <li>The week advances per claim, not per date: miss Tuesday and Wednesday is still day 2. Day 7 is the Golden
 *       Spin, then the strip starts again.</li>
 *   <li>The streak counts claims and survives a gap (day difference between claims) of 1 to {@code streakGraceDays};
 *       a longer gap starts it again at 1. Same rule as the old dailyquests.</li>
 *   <li>A claim {@code comebackDays} or more after the last one is a Welcome Back spin.</li>
 *   <li>Floors: days 1 and 2 pay any line, days 3 to 6 at least a pair, day 7 and Welcome Back at least three of a
 *       kind (their own tables).</li>
 * </ul>
 */
public final class Claims {

    public enum Kind { NORMAL, GOLDEN, WELCOME_BACK, TICKET }

    /** What today's claim will be, decided before the roll. */
    public record Plan(long day, int weekDay, Kind kind, Line floor, int streakAfter, boolean comeback,
                       int previousBest) {
    }

    private Claims() {
    }

    /** Today's plan, or empty when today's spin is already used. */
    public static Optional<Plan> plan(PlayerRecord record, long today, Settings settings) {
        if (record.claimedOn(today)) return Optional.empty();
        boolean first = record.lastClaimDay < 0;
        long gap = first ? Long.MAX_VALUE : today - record.lastClaimDay;
        int streakAfter = !first && gap <= settings.streakGraceDays ? record.streak + 1 : 1;
        boolean comeback = !first && gap >= settings.comebackDays;
        int weekDay = record.weekPosition + 1;
        Kind kind = weekDay >= 7 ? Kind.GOLDEN : comeback ? Kind.WELCOME_BACK : Kind.NORMAL;
        Line floor = switch (kind) {
            case GOLDEN, WELCOME_BACK -> Line.FIRST_TRIPLE;
            case NORMAL, TICKET -> weekDay >= 3 ? Line.PAIR : Line.NO_MATCH;
        };
        return Optional.of(new Plan(today, weekDay, kind, floor, streakAfter, comeback, record.bestStreak));
    }

    /**
     * A Fortune Ticket's spin, once today's own is used, or empty with no ticket or a spin
     * still free. It rolls the normal table with no floor. {@link #apply} must not be
     * called for it: a ticket is not a claim, so the week, the streak, the milestones and
     * what {@link #undoToday} gives back all stay as they are.
     */
    public static Optional<Plan> ticketPlan(PlayerRecord record, long today) {
        if (!record.claimedOn(today) || record.tickets <= 0) return Optional.empty();
        return Optional.of(new Plan(today, record.weekPosition + 1, Kind.TICKET, Line.NO_MATCH,
                record.streak, false, record.bestStreak));
    }

    /** The reward floor shown for a future day of the week strip. */
    public static Line floorForWeekDay(int weekDay) {
        return weekDay >= 7 ? Line.FIRST_TRIPLE : weekDay >= 3 ? Line.PAIR : Line.NO_MATCH;
    }

    /**
     * Records the claim. Returns the milestone reached, or 0. The week strip's symbols are cleared when a new week's
     * first claim lands, so a finished week stays on show until then.
     */
    public static int apply(PlayerRecord record, Plan plan, String headlineSymbol, Settings settings) {
        record.prevClaimDay = record.lastClaimDay;
        record.prevWeekPosition = record.weekPosition;
        record.prevWeekSymbols = new java.util.ArrayList<>(record.weekSymbols);
        record.prevStreak = record.streak;
        record.prevBestStreak = record.bestStreak;
        if (record.weekPosition == 0) record.weekSymbols.clear();
        record.weekSymbols.add(headlineSymbol);
        record.weekPosition = plan.weekDay() >= 7 ? 0 : plan.weekDay();
        record.lastClaimDay = plan.day();
        record.streak = plan.streakAfter();
        record.bestStreak = Math.max(record.bestStreak, record.streak);
        record.totalClaims++;
        for (Settings.Milestone m : settings.milestones) {
            if (m.claims == record.totalClaims) return m.claims;
        }
        return 0;
    }

    /**
     * Gives today's spin back: puts the calendar as it was before today's claim, so the next pull is today's claim
     * again (same week day, same streak step). The reward already paid stays paid. False when today was not claimed.
     */
    public static boolean undoToday(PlayerRecord record, long today) {
        if (record.lastClaimDay != today) return false;
        record.lastClaimDay = record.prevClaimDay;
        record.weekPosition = record.prevWeekPosition;
        record.weekSymbols = new java.util.ArrayList<>(record.prevWeekSymbols);
        record.streak = record.prevStreak;
        record.bestStreak = record.prevBestStreak;
        record.totalClaims = Math.max(0, record.totalClaims - 1);
        return true;
    }

    /** The last day a claim keeps the streak alive. */
    public static long streakSafeUntil(PlayerRecord record, Settings settings) {
        return record.lastClaimDay + settings.streakGraceDays;
    }
}
