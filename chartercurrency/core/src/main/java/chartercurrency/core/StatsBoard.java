package chartercurrency.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * The stats sidebar (owner, 2026-11-30): what each line says, and who turned it off. On for everyone until they
 * type {@code /stats}; the choice is saved. The lines, top to bottom:
 *
 * <pre>
 * Stats
 * ------
 * Sovereigns 2,261
 * Valor 215/500
 * Renown 4,300
 * World PvP rating 120
 * --------
 * </pre>
 *
 * Each line's plain text is also its score name, so a client that ignores the coloured display text (Bedrock
 * through Geyser) still shows the words. The two rules differ in length so the names stay unique. Valor is what is
 * left to spend over all ever earned (owner, 2026-11-30). Each value line has an icon (a coin, a star, a crown, crossed
 * swords), a glyph of this mod's font; it is never part of the plain text, so a client without the pack loses nothing.
 */
public final class StatsBoard {

    public static final String TITLE = "Stats";
    public static final String TOP_RULE = "------";
    public static final String BOTTOM_RULE = "--------";
    public static final String NONE = "-";

    /** The font holding the icons, and its four glyphs in line order. */
    public static final String FONT = "chartercurrency:stats";
    public static final char COIN = '\uE100';
    public static final char STAR = '\uE101';
    public static final char CROWN = '\uE102';
    public static final char SWORDS = '\uE103';

    /**
     * One line: {@code label} then {@code value}; a rule has no value. {@code colour} is the value's colour,
     * {@code icon} the glyph before the label (0 for none).
     */
    public record Line(String label, String value, String colour, char icon) {
        public String text() {
            return value == null ? label : label + " " + value;
        }
    }

    /**
     * The six lines. {@code marks} is the banked coin, shown as whole Sovereigns; {@code valor} the Valor left to
     * spend and {@code valorEver} all Valor ever earned (never shown below what is left); {@code renown} is the
     * kingdom's, null with no kingdom; {@code elo} is the world PvP rating, null when there is none for the player.
     */
    public static List<Line> lines(long marks, long valor, long valorEver, Long renown, Integer elo) {
        List<Line> out = new ArrayList<>(6);
        out.add(new Line(TOP_RULE, null, "dark_gray", (char) 0));
        out.add(new Line("Sovereigns", Wallet.shortNumber(Math.max(0, marks) / Wallet.MARKS_PER_SOVEREIGN), "gold", COIN));
        out.add(new Line("Valor", Wallet.shortNumber(valor) + "/" + Wallet.shortNumber(Math.max(valor, valorEver)),
                "light_purple", STAR));
        out.add(new Line("Renown", renown == null ? NONE : Wallet.shortNumber(renown), "aqua", CROWN));
        out.add(new Line("World PvP rating", elo == null ? NONE : Wallet.shortNumber(elo), "yellow", SWORDS));
        out.add(new Line(BOTTOM_RULE, null, "dark_gray", (char) 0));
        return out;
    }

    /** Saved as {@code stats_sidebar.json}: the players who turned the sidebar off. */
    public static final class State {
        public List<String> off = new ArrayList<>();
    }

    private final Set<UUID> off = new HashSet<>();
    private final Runnable dirty;

    public StatsBoard(State state, Runnable dirty) {
        this.dirty = dirty == null ? () -> { } : dirty;
        if (state != null && state.off != null) {
            for (String id : state.off) {
                try {
                    off.add(UUID.fromString(id));
                } catch (IllegalArgumentException bad) {
                    // a hand edit; skip it
                }
            }
        }
    }

    public synchronized boolean shown(UUID player) {
        return !off.contains(player);
    }

    /** Flips the player's choice; returns true when the sidebar is now on. */
    public synchronized boolean toggle(UUID player) {
        boolean nowOn = !off.add(player);
        if (nowOn) off.remove(player);
        dirty.run();
        return nowOn;
    }

    /** Runs {@code f} on a snapshot of the saved state, under the lock. */
    public synchronized <T> T locked(Function<State, T> f) {
        State state = new State();
        for (UUID id : off) state.off.add(id.toString());
        state.off.sort(null);
        return f.apply(state);
    }
}
