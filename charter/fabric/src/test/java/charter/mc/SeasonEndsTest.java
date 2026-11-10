package charter.mc;

import charter.mc.season.SeasonCommands;
import charter.time.Durations;

import static charter.mc.FabricSuite.check;

/** The season's end time reads as a countdown, never a raw timestamp. */
final class SeasonEndsTest {

    private SeasonEndsTest() {
    }

    static void run() {
        long now = 1_800_000_000_000L;
        String days = SeasonCommands.endsIn(now + Durations.days(4) + Durations.hours(2), now);
        check("season end: days and hours", days.equals("in 4 days 2 hours"));
        check("season end: no ISO timestamp", !days.contains("T") && !days.contains("Z") && !days.contains("-"));
        check("season end: under an hour", SeasonCommands.endsIn(now + Durations.minutes(12), now).equals("in 12 minutes"));
        check("season end: time already up", SeasonCommands.endsIn(now - 1, now).equals("at the next count"));
    }
}
