package charter.mc;

import charter.org.Guests;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** How a guest pass reads to players: its term ("for a day") and its rights ("doors, chests"). */
public final class GuestText {

    private GuestText() {
    }

    /** "for an hour", "for a day", "for a week", "until removed", or "for 3 days" for any other length an operator gave. */
    public static String term(long millis) {
        if (millis <= 0) return Text.get("guest.term.untimed");
        if (millis == Durations.hours(1)) return Text.get("guest.term.hour");
        if (millis == Durations.days(1)) return Text.get("guest.term.day");
        if (millis == Durations.days(7)) return Text.get("guest.term.week");
        return Text.get("guest.term.other", "time", charter.mc.cmd.Chat.duration(millis));
    }

    /** "doors, chests, farming, building" in that order, or "walking only" for a role with none. */
    public static String rights(Set<Guests.Right> rights) {
        if (rights.isEmpty()) return Text.get("guest.right.none");
        List<String> words = new ArrayList<>();
        for (Guests.Right r : Guests.Right.values()) if (rights.contains(r)) words.add(Text.get("guest.right." + r.key()));
        return String.join(", ", words);
    }

    /** What is left on a pass: "45 minutes left", or "until removed". */
    public static String left(Guests.Pass pass, long now) {
        if (pass.untimed()) return Text.get("guest.term.untimed");
        return Text.get("guest.left", "time", charter.mc.cmd.Chat.duration(Math.max(0, pass.until() - now)));
    }
}
