package chartercurrency.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Kingdom titles (owner, 2026-12-02): a short line of honour, like "Innkeepers of the Realm", shown in gold above the
 * name of every member of the kingdom that holds it. Kept by kingdom id, set and cleared by staff with
 * {@code /chartercurrency title}, saved in {@code kingdom_titles.json}. No title is built in.
 */
public final class KingdomTitles {

    /** The longest title, in characters: a name tag line, not a paragraph. */
    public static final int MAX_LENGTH = 40;

    /** Saved as {@code kingdom_titles.json}: kingdom id to title. */
    public static final class State {
        public Map<String, String> titles = new LinkedHashMap<>();
    }

    private final State state;
    private final Runnable dirty;

    public KingdomTitles(State state, Runnable dirty) {
        this.state = state == null ? new State() : state;
        if (this.state.titles == null) this.state.titles = new LinkedHashMap<>();
        this.dirty = dirty == null ? () -> { } : dirty;
    }

    /** What a title may say: the text trimmed, or why it is refused. */
    public static String problem(String text) {
        if (text == null || text.isBlank()) return "Write the title after the kingdom.";
        String t = text.trim();
        if (t.length() > MAX_LENGTH) return "Keep it to " + MAX_LENGTH + " characters.";
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '§' || Character.isISOControl(c)) return "Plain text only, no colour codes.";
        }
        return null;
    }

    /**
     * Drops every loaded title that {@link #problem} refuses (a hand edit with a colour code, or too long) and trims
     * the rest. Returns the kingdom ids dropped, for a warning.
     */
    public static List<String> sanitize(State state) {
        List<String> dropped = new ArrayList<>();
        if (state == null || state.titles == null) return dropped;
        for (var it = state.titles.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getKey() == null || e.getKey().isBlank() || problem(e.getValue()) != null) {
                dropped.add(String.valueOf(e.getKey()));
                it.remove();
            } else {
                e.setValue(e.getValue().trim());
            }
        }
        return dropped;
    }

    /** Sets a kingdom's title; the caller has checked {@link #problem}. Returns the old title, if any. */
    public synchronized Optional<String> set(String kingdomId, String text) {
        String old = state.titles.put(kingdomId, text.trim());
        dirty.run();
        return Optional.ofNullable(old);
    }

    /** Clears a kingdom's title; true when it had one. */
    public synchronized boolean clear(String kingdomId) {
        boolean had = state.titles.remove(kingdomId) != null;
        if (had) dirty.run();
        return had;
    }

    public synchronized Optional<String> of(String kingdomId) {
        return kingdomId == null ? Optional.empty() : Optional.ofNullable(state.titles.get(kingdomId));
    }

    /** Every title, by kingdom id. */
    public synchronized Map<String, String> all() {
        return new TreeMap<>(state.titles);
    }

    /** Runs {@code f} on the state, under the lock, for saving. */
    public synchronized <T> T locked(Function<State, T> f) {
        return f.apply(state);
    }
}
