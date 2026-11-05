package charter.mc.land;

import java.util.HashMap;
import java.util.Map;

/**
 * Keeps protection refusals readable: one line per shooter and place per minute, so a dispenser farm cannot flood the
 * server log. The hits held back are counted and named on the next line for that shooter and place.
 */
public final class RefusalLog {

    /** One line per shooter and place in this window. */
    public static final long WINDOW_MILLIS = 60_000L;
    private static final int TIDY_ABOVE = 1024;

    private static final class Seen {
        long lastLine;
        int heldBack;
    }

    private final Map<String, Seen> seen = new HashMap<>();

    /** How many hits were held back since the last line, when this one should be logged; -1 to stay quiet. */
    public int admit(String key, long now) {
        Seen entry = seen.get(key);
        if (entry != null && now - entry.lastLine < WINDOW_MILLIS) {
            entry.heldBack++;
            return -1;
        }
        if (entry == null) {
            if (seen.size() >= TIDY_ABOVE) seen.values().removeIf(old -> now - old.lastLine >= WINDOW_MILLIS);
            entry = new Seen();
            seen.put(key, entry);
        }
        int heldBack = entry.heldBack;
        entry.lastLine = now;
        entry.heldBack = 0;
        return heldBack;
    }
}
