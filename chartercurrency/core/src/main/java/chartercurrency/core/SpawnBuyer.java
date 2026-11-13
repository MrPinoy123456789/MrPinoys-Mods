package chartercurrency.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Spawn turn-ins (owner, 2026-11-13): a fixed list of items the server buys at spawn, one full stack at a time, for
 * Sovereigns paid straight into the seller's account. No rotation, no kingdom, no Valor or Renown. Each player has
 * {@link Settings#perDay} turn-ins a day, across every item, or for each item when {@link Settings#perItem} is set.
 *
 * <p>Pure rules and the day's counts. The game side takes the stack, pays and draws the menu.
 */
public final class SpawnBuyer {

    /** A turn-in is always one full stack. */
    public static final int STACK = 64;

    /** One item the buyer takes: a stack of {@code item} pays {@code sovereigns}. */
    public record Item(String key, String item, String label, long sovereigns) {
        public Item {
            key = key == null ? "" : key.toLowerCase(Locale.ROOT);
            sovereigns = Math.max(0, sovereigns);
        }
    }

    /** {@code buyer.json}. */
    public record Settings(int perDay, boolean perItem, List<Item> items) {
        public Settings {
            perDay = Math.max(0, perDay);
            items = items == null ? List.of() : List.copyOf(items);
        }

        /** The owner's ask: iron (iron farms), and five more nobody can buy in the shop. 4 turn-ins a day in all. */
        public static Settings defaults() {
            return new Settings(4, false, List.of(
                    new Item("iron", "minecraft:iron_ingot", "Iron ingots", 25),
                    new Item("steak", "minecraft:cooked_beef", "Steak", 20),
                    new Item("coal", "minecraft:coal", "Coal", 15),
                    new Item("bones", "minecraft:bone", "Bones", 15),
                    new Item("wheat", "minecraft:wheat", "Wheat", 10),
                    new Item("pumpkins", "minecraft:pumpkin", "Pumpkins", 10)));
        }
    }

    /** The day's counts, saved: per player UUID, turn-ins today by item key. */
    public static final class State {
        public long day = Long.MIN_VALUE;
        public Map<String, Map<String, Integer>> sold = new LinkedHashMap<>();

        public State() {}
    }

    private final Object lock = new Object();
    private final State state;
    private final Runnable onChange;
    private volatile Settings settings;

    public SpawnBuyer(State initial, Settings settings, Runnable onChange) {
        this.state = initial == null ? new State() : initial;
        if (state.sold == null) state.sold = new LinkedHashMap<>();
        this.settings = settings == null ? Settings.defaults() : settings;
        this.onChange = onChange == null ? () -> { } : onChange;
    }

    public Settings settings() {
        return settings;
    }

    public void configure(Settings settings) {
        this.settings = settings == null ? Settings.defaults() : settings;
    }

    /** Turn-ins this player has left today for this item (all items count together unless {@code perItem}). */
    public int left(String player, String key, long day) {
        Settings cfg = settings;
        synchronized (lock) {
            roll(day);
            Map<String, Integer> mine = state.sold.get(player.toLowerCase(Locale.ROOT));
            int used = 0;
            if (mine != null) {
                if (cfg.perItem()) used = mine.getOrDefault(key.toLowerCase(Locale.ROOT), 0);
                else for (int n : mine.values()) used += n;
            }
            return Math.max(0, cfg.perDay() - used);
        }
    }

    /** Counts one turn-in, when one is left. False when the day's turn-ins are used up. */
    public boolean take(String player, String key, long day) {
        synchronized (lock) {
            if (left(player, key, day) <= 0) return false;
            state.sold.computeIfAbsent(player.toLowerCase(Locale.ROOT), p -> new LinkedHashMap<>())
                    .merge(key.toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        onChange.run();
        return true;
    }

    /** Gives back a turn-in counted for a sale that then failed to pay. */
    public void undo(String player, String key, long day) {
        synchronized (lock) {
            if (state.day != day) return;
            Map<String, Integer> mine = state.sold.get(player.toLowerCase(Locale.ROOT));
            if (mine == null) return;
            mine.computeIfPresent(key.toLowerCase(Locale.ROOT), (k, n) -> n > 1 ? n - 1 : null);
        }
        onChange.run();
    }

    private void roll(long day) {
        if (state.day == day) return;
        state.day = day;
        state.sold.clear();
    }

    /** The JSON-able state, under the lock. */
    public <T> T locked(java.util.function.Function<State, T> action) {
        synchronized (lock) {
            return action.apply(state);
        }
    }
}
