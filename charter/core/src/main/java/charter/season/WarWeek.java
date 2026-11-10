package charter.season;

import charter.config.Knobs;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

/**
 * The war week (owner, 2026-11-10), in the server's own time zone ({@code scheduleZone}, Pacific): Monday to Thursday
 * the outpost game, Friday the outpost finale, Saturday the declared kingdom wars, Sunday a rest from war. Pure clock
 * maths on wall time; nothing here changes state. Every rule that follows the week asks {@link #on} first, so with
 * {@code weekScheduleEnabled} false the week is never consulted and nothing changes.
 *
 * <p>Times in the knobs are "DAY HH:MM" (MON to SUN, 24 hour local time), and windows are "DAY HH:MM-HH:MM" on one
 * day. A point in the week is its minute from Monday 00:00 local, so a span may wrap past Sunday midnight.
 */
public final class WarWeek {

    static final int WEEK_MINUTES = 7 * 24 * 60;

    private WarWeek() {
    }

    /** Whether the week runs at all. */
    public static boolean on(Knobs knobs) {
        return knobs.weekScheduleEnabled;
    }

    public static ZoneId zone(Knobs knobs) {
        try {
            return ZoneId.of(knobs.scheduleZone);
        } catch (RuntimeException e) {
            return ZoneId.of("America/Los_Angeles");
        }
    }

    private static ZonedDateTime local(Knobs knobs, long wall) {
        return Instant.ofEpochMilli(wall).atZone(zone(knobs));
    }

    /** This wall time's minute in the local week, from Monday 00:00. */
    static int minute(Knobs knobs, long wall) {
        ZonedDateTime t = local(knobs, wall);
        return (t.getDayOfWeek().getValue() - 1) * 24 * 60 + t.getHour() * 60 + t.getMinute();
    }

    /** "FRI 13:00" as a minute of the week; -1 when it cannot be read. */
    public static int parse(String at) {
        if (at == null) return -1;
        String[] parts = at.strip().split("\\s+");
        if (parts.length != 2) return -1;
        int day = day(parts[0]);
        int time = time(parts[1]);
        return day < 0 || time < 0 ? -1 : day * 24 * 60 + time;
    }

    /** "SAT 12:00-20:00" as {from, to} minutes of the week; null when it cannot be read or ends before it starts. */
    public static int[] window(String spec) {
        if (spec == null) return null;
        String[] parts = spec.strip().split("\\s+");
        if (parts.length != 2) return null;
        int day = day(parts[0]);
        String[] times = parts[1].split("-");
        if (day < 0 || times.length != 2) return null;
        int from = time(times[0]);
        int to = time(times[1]);
        if (from < 0 || to <= from) return null;
        return new int[] {day * 24 * 60 + from, day * 24 * 60 + to};
    }

    /** MON to SUN as 0 to 6; -1 otherwise. */
    public static int day(String name) {
        if (name == null) return -1;
        String n = name.strip().toUpperCase(Locale.ROOT);
        for (DayOfWeek d : DayOfWeek.values()) {
            if (d.name().startsWith(n) && n.length() >= 3) return d.getValue() - 1;
        }
        return -1;
    }

    /** "13:00" as minutes from midnight; -1 otherwise. */
    public static int time(String hhmm) {
        try {
            LocalTime t = LocalTime.parse(hhmm.strip().length() == 4 ? "0" + hhmm.strip() : hhmm.strip());
            return t.getHour() * 60 + t.getMinute();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Whether {@code at} lies in [from, to), round the end of the week if need be. */
    static boolean within(int at, int from, int to) {
        if (from < 0 || to < 0 || from == to) return false;
        return from < to ? at >= from && at < to : at >= from || at < to;
    }

    private static boolean in(Knobs knobs, long wall, int from, int to) {
        return within(minute(knobs, wall), from, to);
    }

    // ---- the parts of the week ----

    /** Monday to Thursday: horns, caps, hours for the day's places and the hourly coin. */
    public static boolean outpostGame(Knobs knobs, long wall) {
        return in(knobs, wall, parse(knobs.outpostWeekStart), parse(knobs.outpostWeekEnd));
    }

    /** Friday's finale window. */
    public static boolean finale(Knobs knobs, long wall) {
        int[] w = window(knobs.finaleWindow);
        return w != null && in(knobs, wall, w[0], w[1]);
    }

    /** The minutes before the finale in which the Chronicle calls it. */
    public static boolean finaleSoon(Knobs knobs, long wall) {
        int[] w = window(knobs.finaleWindow);
        if (w == null || knobs.finaleWarnMinutes <= 0) return false;
        int from = Math.floorMod(w[0] - knobs.finaleWarnMinutes, WEEK_MINUTES);
        return in(knobs, wall, from, w[0]);
    }

    /** The season's outposts stand still: no horns, no captures, no hours and no coin. */
    public static boolean frozen(Knobs knobs, long wall) {
        return on(knobs) && !outpostGame(knobs, wall) && !finale(knobs, wall);
    }

    /** Saturday's window, when a declared war's capture clock runs. */
    public static boolean warWindow(Knobs knobs, long wall) {
        int[] w = window(knobs.warWindow);
        return w != null && in(knobs, wall, w[0], w[1]);
    }

    /** When wars may be declared. */
    public static boolean declareOpen(Knobs knobs, long wall) {
        return in(knobs, wall, parse(knobs.warDeclareFrom), parse(knobs.warDeclareTo));
    }

    /** The day of rest: no war rewards, no bounty claims, no bounty clocks. Normal PvP is untouched. */
    public static boolean restDay(Knobs knobs, long wall) {
        int d = day(knobs.restDay);
        return on(knobs) && d >= 0 && local(knobs, wall).getDayOfWeek().getValue() - 1 == d;
    }

    /** Whether an operator may start a war hour today without forcing it. */
    public static boolean battleDay(Knobs knobs, long wall) {
        if (!on(knobs)) return true;
        int today = local(knobs, wall).getDayOfWeek().getValue() - 1;
        for (String d : knobs.battleDays == null ? new String[0] : knobs.battleDays) {
            if (day(d) == today) return true;
        }
        return false;
    }

    // ---- moments ----

    /** The first wall time at or after {@code wall} that is this minute of the local week. */
    public static long next(Knobs knobs, long wall, int weekMinute) {
        ZonedDateTime t = local(knobs, wall);
        LocalDate monday = t.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (int week = 0; week < 3; week++) {
            ZonedDateTime at = monday.plusWeeks(week).plusDays(weekMinute / (24 * 60))
                    .atTime(LocalTime.of(weekMinute % (24 * 60) / 60, weekMinute % 60)).atZone(zone(knobs));
            long ms = at.toInstant().toEpochMilli();
            if (ms >= wall) return ms;
        }
        return Long.MAX_VALUE;
    }

    /** The finale's bell: the end of the finale window next at or after {@code wall}. */
    public static long bellAt(Knobs knobs, long wall) {
        int[] w = window(knobs.finaleWindow);
        return w == null ? Long.MAX_VALUE : next(knobs, wall, w[1]);
    }

    /** When the war window next at or after {@code wall} closes: a war still open then lapses. */
    public static long warWindowCloses(Knobs knobs, long wall) {
        int[] w = window(knobs.warWindow);
        return w == null ? Long.MAX_VALUE : next(knobs, wall, w[1]);
    }

    /** The next daily count after {@code wall}, at {@code seasonCountLocal} in the week's zone. */
    public static long nextCount(Knobs knobs, long wall) {
        int t = time(knobs.seasonCountLocal);
        if (t < 0) t = 13 * 60;
        ZonedDateTime now = local(knobs, wall);
        ZonedDateTime count = now.toLocalDate().atTime(LocalTime.of(t / 60, t % 60)).atZone(zone(knobs));
        if (!count.isAfter(now)) count = now.toLocalDate().plusDays(1).atTime(LocalTime.of(t / 60, t % 60)).atZone(zone(knobs));
        return count.toInstant().toEpochMilli();
    }

    /** A count at this moment scores the day: Tuesday to Friday, the counts that end a day of the outpost game. */
    public static boolean scoringCount(Knobs knobs, long countAt) {
        int from = parse(knobs.outpostWeekStart);
        int to = parse(knobs.outpostWeekEnd);
        if (from < 0 || to < 0) return true;
        // (from, to]: the count at the week's start closes a frozen day, the one at its end closes the last game day.
        return within(Math.floorMod(minute(knobs, countAt) - 1, WEEK_MINUTES), from, to);
    }

    /** A count at this moment may reshuffle the outposts: Monday to Thursday, never Friday's (the finale keeps them). */
    public static boolean reshuffleCount(Knobs knobs, long countAt) {
        return outpostGame(knobs, countAt);
    }

    /** A key for the week this wall time falls in: the local Monday's epoch day. */
    public static long weekOf(Knobs knobs, long wall) {
        return local(knobs, wall).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay();
    }

    /** Problems with the week's knobs, for {@link Knobs#problems}. */
    public static String problem(Knobs knobs) {
        try {
            ZoneId.of(knobs.scheduleZone);
        } catch (RuntimeException e) {
            return "scheduleZone must be a time zone such as America/Los_Angeles.";
        }
        if (time(knobs.seasonCountLocal) < 0) return "seasonCountLocal must be a time such as 13:00.";
        if (parse(knobs.outpostWeekStart) < 0 || parse(knobs.outpostWeekEnd) < 0) return "outpostWeekStart and outpostWeekEnd must read like MON 13:00.";
        if (parse(knobs.warDeclareFrom) < 0 || parse(knobs.warDeclareTo) < 0) return "warDeclareFrom and warDeclareTo must read like THU 00:00.";
        if (window(knobs.finaleWindow) == null || window(knobs.warWindow) == null) return "finaleWindow and warWindow must read like FRI 15:00-20:00.";
        if (day(knobs.restDay) < 0) return "restDay must be a day such as SUN.";
        if (knobs.finaleWarnMinutes < 0 || knobs.finaleHornStakeSovereigns < 0 || knobs.finaleAssaultNoticeMinutes < 0
                || knobs.finaleHornLockMinutes < 0 || knobs.finaleBellPoints < 0 || knobs.finaleBellSovereigns < 0) {
            return "finale numbers cannot be negative.";
        }
        if (knobs.finalePlacePoints == null || knobs.finaleRenown == null) return "finalePlacePoints and finaleRenown cannot be null.";
        return null;
    }
}
