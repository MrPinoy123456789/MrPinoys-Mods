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

    /**
     * One item the buyer takes: a stack of {@code item} pays {@code sovereigns}. {@code stacksPerTurnIn} stacks of it
     * make one turn-in (owner, 2026-11-13: wheat pays half and may be sold twice as often, so 2), 1 for most.
     */
    public record Item(String key, String item, String label, long sovereigns, int stacksPerTurnIn) {
        public Item(String key, String item, String label, long sovereigns) {
            this(key, item, label, sovereigns, 1);
        }

        public Item {
            key = key == null ? "" : key.toLowerCase(Locale.ROOT);
            sovereigns = Math.max(0, sovereigns);
            stacksPerTurnIn = Math.max(1, stacksPerTurnIn);
        }
    }

    /** {@code buyer.json}. */
    public record Settings(int perDay, boolean perItem, List<Item> items) {
        public Settings {
            perDay = Math.max(0, perDay);
            items = items == null ? List.of() : List.copyOf(items);
        }

        /**
         * The owner's numbers (2026-11-13): diamonds pay most, iron for the iron farms, and cheap farm goods sold
         * more often (a coal stack is a quarter of a turn-in, wheat and pumpkins an eighth). 4 turn-ins a day in all.
         */
        public static Settings defaults() {
            return new Settings(4, false, List.of(
                    new Item("diamonds", "minecraft:diamond", "Diamonds", 1600),
                    new Item("iron", "minecraft:iron_ingot", "Iron ingots", 100),
                    new Item("copper", "minecraft:copper_ingot", "Copper ingots", 50),
                    new Item("coal", "minecraft:coal", "Coal", 40, 4),
                    new Item("wheat", "minecraft:wheat", "Wheat", 20, 8),
                    new Item("pumpkins", "minecraft:pumpkin", "Pumpkins", 20, 8)));
        }

        /** The stacks of this key that make one turn-in; 1 for a key no longer listed. */
        int stacksPerTurnIn(String key) {
            for (Item i : items) if (i.key().equals(key)) return i.stacksPerTurnIn();
            return 1;
        }

        /** The least common multiple of every item's stacks per turn-in: the day is counted in these parts. */
        long parts() {
            long l = 1;
            for (Item i : items) l = lcm(l, i.stacksPerTurnIn());
            return l;
        }

        private static long lcm(long a, long b) {
            long x = a, y = b;
            while (y != 0) {
                long t = x % y;
                x = y;
                y = t;
            }
            return a / x * b;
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

    /**
     * Stacks of this item this player may still sell today, a whole number. A stack uses 1/{@code stacksPerTurnIn}
     * of a turn-in, so two wheat then three iron is fine and the day is full at {@code perDay} turn-ins' worth. With
     * {@code perItem} each item has {@code perDay} turn-ins of its own.
     */
    public int left(String player, String key, long day) {
        Settings cfg = settings;
        String k = key.toLowerCase(Locale.ROOT);
        int per = cfg.stacksPerTurnIn(k);
        synchronized (lock) {
            roll(day);
            Map<String, Integer> mine = state.sold.get(player.toLowerCase(Locale.ROOT));
            if (cfg.perItem()) {
                int used = mine == null ? 0 : mine.getOrDefault(k, 0);
                return Math.max(0, cfg.perDay() * per - used);
            }
            // Counted in parts so mixes stay whole: with wheat at 2, a wheat stack is 1 part and the rest 2.
            long parts = cfg.parts();
            long used = 0;
            if (mine != null) {
                for (Map.Entry<String, Integer> e : mine.entrySet()) {
                    used += (long) e.getValue() * (parts / cfg.stacksPerTurnIn(e.getKey()));
                }
            }
            long room = (long) cfg.perDay() * parts - used;
            return (int) Math.max(0, room / (parts / per));
        }
    }

    /** Stacks of this item the player has sold today. */
    public int sold(String player, String key, long day) {
        synchronized (lock) {
            roll(day);
            Map<String, Integer> mine = state.sold.get(player.toLowerCase(Locale.ROOT));
            return mine == null ? 0 : mine.getOrDefault(key.toLowerCase(Locale.ROOT), 0);
        }
    }

    /** The most stacks of this item a player can sell in a day: {@code perDay} turn-ins of it. */
    public int limit(String key) {
        Settings cfg = settings;
        return cfg.perDay() * cfg.stacksPerTurnIn(key.toLowerCase(Locale.ROOT));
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
