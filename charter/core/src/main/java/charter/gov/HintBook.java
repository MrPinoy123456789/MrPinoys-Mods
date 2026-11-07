package charter.gov;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * One player's world hint marks and the rules for when a hint may show (docs/2026-11-04-world-hints-and-primer-tab.md).
 * A hint is one action bar line the first time a player is in the situation a mechanic applies: their first death, the
 * first step into another kingdom's keep, the first raider camp nearby. The laws: learned beats shown (doing the thing
 * marks it learned even if the line never fired), one hint a minute across every hint, a hint shows three times at most
 * and thirty seconds apart, and it yields to a fight and to a siege. Pure, so it is tested without a server; Foundry
 * keeps its own copy of the same shape for the race hints, and nothing crosses between the two.
 *
 * <p>Marks that are not hints are kept here too, for the Primer page: {@code keep_left} once the player has walked out
 * of their own keep and {@code keep_return} once they have come back, which writes the Primer's keep section. Only
 * {@code learned} and {@code shown} are saved; the tick clocks start over each run.
 */
public final class HintBook {
    /** How many times a hint shows before it gives up for good. */
    public static final int MAX_SHOWN = 3;
    /** Ticks between two shows of the same hint (thirty seconds). */
    public static final long GAP = 600;
    /** Ticks between any two hints for one player (a minute). */
    public static final long EVERY = 1200;
    /** The longest line, so a phone's action bar does not wrap. */
    public static final int LINE_MAX = 60;
    /** The longest Primer section, so a Bedrock form page is never cut. */
    public static final int SECTION_MAX = 200;

    // the hint ids
    public static final String DEATH = "death";
    public static final String FOREIGN_KEEP = "foreign_keep";
    public static final String CAMP = "camp";
    public static final String LODESTONE = "lodestone";
    public static final String NEXUS = "nexus";
    public static final String SOVEREIGN = "sovereign";
    public static final String OUTPOST = "outpost";
    public static final String WAR = "war";
    public static final String CHRONICLE = "chronicle";
    // marks that are not hints
    public static final String KEEP_LEFT = "keep_left";
    public static final String KEEP_RETURN = "keep_return";

    /** Every hint id, in the order an operator sees them. */
    public static final List<String> HINTS = List.of(DEATH, FOREIGN_KEEP, CAMP, LODESTONE, NEXUS, SOVEREIGN, OUTPOST, WAR, CHRONICLE);
    /** The ids that are marks and not hints. */
    public static final Set<String> MARKS = Set.of(KEEP_LEFT, KEEP_RETURN);

    /** The Primer sections, by name, and the marks that write each: the first learned one fills the section. */
    public static final String SECTION_KEEP = "keep";
    public static final String SECTION_WILD = "wild";
    public static final String SECTION_WAR = "war";
    public static final String SECTION_CHRONICLE = "chronicle";
    public static final List<String> SECTIONS = List.of(SECTION_KEEP, SECTION_WILD, SECTION_WAR, SECTION_CHRONICLE);

    public record Mark(boolean learned, int shown) {
        public static final Mark NONE = new Mark(false, 0);
    }

    private final Map<String, Mark> marks = new TreeMap<>();
    private final Map<String, Long> lastShown = new LinkedHashMap<>();
    private long lastAny = Long.MIN_VALUE;
    private long every = EVERY;
    private long gap = GAP;

    public HintBook() {}

    /** A shorter cadence, for tests that cannot wait a minute between lines. */
    public void cadence(long everyTicks, long gapTicks) {
        every = Math.max(0, everyTicks);
        gap = Math.max(0, gapTicks);
    }

    public Mark mark(String id) {
        return marks.getOrDefault(id, Mark.NONE);
    }

    public Map<String, Mark> marks() {
        return Map.copyOf(marks);
    }

    public boolean learned(String id) {
        return mark(id).learned();
    }

    /** Marks the hint learned; true when that is new. A learned hint never shows again. */
    public boolean learn(String id) {
        Mark m = mark(id);
        if (m.learned()) return false;
        marks.put(id, new Mark(true, m.shown()));
        return true;
    }

    /**
     * Whether the hint shows this tick, recording it when it does. {@code busy} is a fight or a siege on the keep the
     * player stands in: the hint yields and keeps its chances.
     */
    public boolean show(String id, long now, boolean busy) {
        Mark m = mark(id);
        if (busy || m.learned() || m.shown() >= MAX_SHOWN) return false;
        if (lastAny != Long.MIN_VALUE && now - lastAny < every) return false;
        Long last = lastShown.get(id);
        if (last != null && now - last < gap) return false;
        marks.put(id, new Mark(false, m.shown() + 1));
        lastShown.put(id, now);
        lastAny = now;
        return true;
    }

    /** True while the hint may still show one day: not learned and not yet shown three times. */
    public boolean live(String id) {
        Mark m = mark(id);
        return !m.learned() && m.shown() < MAX_SHOWN;
    }

    /** Which Primer section a learned mark writes, or null when it writes none. */
    public static String sectionOf(String id) {
        return switch (id) {
            case KEEP_RETURN -> SECTION_KEEP;
            case CAMP, OUTPOST -> SECTION_WILD;
            case WAR -> SECTION_WAR;
            case CHRONICLE -> SECTION_CHRONICLE;
            default -> null;
        };
    }

    /** Whether a Primer section is written, from the marks. */
    public boolean written(String section) {
        return switch (section) {
            case SECTION_KEEP -> learned(KEEP_RETURN);
            case SECTION_WILD -> learned(CAMP) || learned(OUTPOST);
            case SECTION_WAR -> learned(WAR);
            case SECTION_CHRONICLE -> learned(CHRONICLE);
            default -> false;
        };
    }

    /** The sections written, in order. */
    public List<String> writtenSections() {
        List<String> out = new ArrayList<>();
        for (String s : SECTIONS) if (written(s)) out.add(s);
        return out;
    }

    /** Puts a saved mark back, for the store. */
    public void restore(String id, boolean learned, int shown) {
        marks.put(id, new Mark(learned, Math.max(0, Math.min(MAX_SHOWN, shown))));
    }

    /** Forgets one hint, or every mark when {@code id} is null. */
    public void reset(String id) {
        if (id == null) {
            marks.clear();
            lastShown.clear();
            lastAny = Long.MIN_VALUE;
        } else {
            marks.remove(id);
            lastShown.remove(id);
        }
    }

    public boolean isEmpty() {
        return marks.isEmpty();
    }
}
