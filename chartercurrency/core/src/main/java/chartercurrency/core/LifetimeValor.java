package chartercurrency.core;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Lifetime Valor (owner, 2026-11-26: "No ranks, simply show lifetime valour in purple with "V" instead of the full
 * word valor"): every Valor a player is paid in, never lowered. Kept in the player's record in {@code players.json}.
 *
 * <p>What counts is every Valor deposit: earning ({@code chartercurrency earn}, dungeon clears and the other earn
 * sources) and an admin {@code chartercurrency add}, which is also how other mods and events grant Valor. What does
 * not: spending, a refund of a purchase or a pledge (those give back Valor already counted), an admin {@code set}
 * or {@code remove}. Valor cannot be paid between players.
 */
public final class LifetimeValor {

    private final PlayerBook book;
    private volatile BiConsumer<UUID, Long> onChange = (id, total) -> { };

    public LifetimeValor(PlayerBook book) {
        this.book = book;
    }

    /** Called with the player and their new total after every change. */
    public void onChange(BiConsumer<UUID, Long> listener) {
        this.onChange = listener == null ? (id, total) -> { } : listener;
    }

    /** Valor paid in. Saturates rather than wrapping. */
    public void earned(UUID player, long amount) {
        if (player == null || amount <= 0) return;
        long total;
        synchronized (book.monitor()) {
            PlayerBook.Player p = book.player(player);
            p.lifetimeValor = p.lifetimeValor > Long.MAX_VALUE - amount ? Long.MAX_VALUE : p.lifetimeValor + amount;
            total = p.lifetimeValor;
        }
        book.changed();
        onChange.accept(player, total);
    }

    public long of(UUID player) {
        if (player == null) return 0;
        return book.locked(f -> {
            PlayerBook.Player p = f.players.get(player.toString());
            return p == null ? 0L : p.lifetimeValor;
        });
    }

    public boolean seeded() {
        return book.locked(f -> f.lifetimeValorSeeded);
    }

    /** {@link #seed(Map, boolean)}, marking it done. */
    public int seed(Map<UUID, Long> seeds) {
        return seed(seeds, true);
    }

    /**
     * Seeds every player: each total becomes at least its seed. Once marked done, later calls do nothing; a pass
     * over history that did not read cleanly is not marked, so the next start tries again (raising is safe to
     * repeat). Returns how many players were raised.
     */
    public int seed(Map<UUID, Long> seeds, boolean done) {
        Map<UUID, Long> raised = new HashMap<>();
        synchronized (book.monitor()) {
            if (book.locked(f -> f.lifetimeValorSeeded)) return 0;
            for (Map.Entry<UUID, Long> e : seeds.entrySet()) {
                if (e.getKey() == null || e.getValue() == null || e.getValue() <= 0) continue;
                PlayerBook.Player p = book.player(e.getKey());
                if (e.getValue() > p.lifetimeValor) {
                    p.lifetimeValor = e.getValue();
                    raised.put(e.getKey(), p.lifetimeValor);
                }
            }
            if (done) book.locked(f -> f.lifetimeValorSeeded = true);
        }
        book.changed();
        raised.forEach(onChange);
        return raised.size();
    }

    /**
     * Works out seeds from history. Per player, the larger of: the Valor their event lines show coming in
     * ({@code valor_earn}, and admin adds of Valor), and their Valor balance now plus what the lines show them
     * spending (Valor shop purchases that went through, and pledges). The second covers Valor earned before the lines
     * began, as far as it was not spent before then too.
     */
    public static final class Backfill {
        private final Map<UUID, Long> earned = new HashMap<>();
        private final Map<UUID, Long> spent = new HashMap<>();
        public long lines;
        /** History files (or the folder) that could not be read: the seed is then not marked done. */
        public int unreadable;

        /** One event line, parsed into plain maps, strings and numbers. */
        public void add(Map<String, Object> event) {
            lines++;
            UUID id = uuid(event.get("player"));
            if (id == null) return;
            String type = String.valueOf(event.get("type"));
            switch (type) {
                case Analytics.VALOR_EARN -> earned.merge(id, num(event.get("amount")), Long::sum);
                case Analytics.ADMIN_BALANCE -> {
                    if ("valor".equals(event.get("currency")) && "add".equals(event.get("op"))) {
                        earned.merge(id, num(event.get("amount")), Long::sum);
                    }
                }
                // Only a purchase that went through has this line; a refunded one has only shop_refund.
                case Analytics.SHOP_PURCHASE -> spent.merge(id, valorIn(event.get("price")), Long::sum);
                // A shop pledge (via "shop") is also a shop_purchase line, already counted there.
                case Analytics.VALOR_PLEDGE -> {
                    if (!"shop".equals(event.get("via"))) spent.merge(id, num(event.get("amount")), Long::sum);
                }
                default -> { }
            }
        }

        /** The seeds, given each player's Valor balance now. */
        public Map<UUID, Long> seeds(Map<UUID, Long> balances) {
            Map<UUID, Long> out = new HashMap<>();
            java.util.Set<UUID> all = new java.util.HashSet<>(balances.keySet());
            all.addAll(earned.keySet());
            all.addAll(spent.keySet());
            for (UUID id : all) {
                long bal = Math.max(0, balances.getOrDefault(id, 0L));
                long viaSpend = bal + Math.max(0, spent.getOrDefault(id, 0L));
                long seed = Math.max(Math.max(0, earned.getOrDefault(id, 0L)), viaSpend);
                if (seed > 0) out.put(id, seed);
            }
            return out;
        }

        private static long valorIn(Object price) {
            if (price instanceof Map<?, ?> m) return num(m.get("valor"));
            return 0;
        }

        private static long num(Object o) {
            return o instanceof Number n ? Math.max(0, n.longValue()) : 0;
        }

        private static UUID uuid(Object o) {
            if (o == null) return null;
            try {
                return UUID.fromString(o.toString());
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }
}
