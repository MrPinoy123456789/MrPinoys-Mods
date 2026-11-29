package chartercurrency.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Who voted where and when, and the Vote Keys owed to players who were offline (owner, 2026-11-29). One vote a site
 * a player in any 24 hours is counted; another in that time pays nothing. Records are keyed by the player's UUID
 * ({@code uuid:<uuid>}) once the voted name resolves to an account, else by the name ({@code name:<lower case>},
 * a Bedrock dot kept), and a name record moves to the UUID when that player logs in. Plain data, saved by the
 * fabric side as {@code vote_state.json}.
 */
public final class VoteBook {

    public static final long DAY_MS = 24L * 60 * 60 * 1000;

    /** The saved shape. */
    public static final class State {
        /** Player key to site to the last counted vote (epoch ms). */
        public Map<String, Map<String, Long>> lastVote = new LinkedHashMap<>();
        /** Player key to Vote Keys owed, paid at the next login. */
        public Map<String, Integer> owed = new LinkedHashMap<>();
        /** Vote Crates staff placed, as "dimension x y z". */
        public List<String> crates = new ArrayList<>();
        /** Player key to the UTC day (epoch day) the all sites bonus was last paid. */
        public Map<String, Long> bonusDay = new LinkedHashMap<>();
        /** Player key to Valor owed for votes made while offline (owner, 2026-11-29: "10 valor per vote and keys"). */
        public Map<String, Long> owedValor = new LinkedHashMap<>();
    }

    private final State state;
    private final Runnable dirty;

    public VoteBook(State loaded, Runnable dirty) {
        this.state = loaded == null ? new State() : loaded;
        if (state.lastVote == null) state.lastVote = new LinkedHashMap<>();
        if (state.owed == null) state.owed = new LinkedHashMap<>();
        if (state.crates == null) state.crates = new ArrayList<>();
        if (state.bonusDay == null) state.bonusDay = new LinkedHashMap<>();
        if (state.owedValor == null) state.owedValor = new LinkedHashMap<>();
        this.dirty = dirty == null ? () -> { } : dirty;
    }

    // ---- who a vote is for ----

    public static String uuidKey(UUID id) {
        return "uuid:" + id;
    }

    public static String nameKey(String name) {
        return "name:" + (name == null ? "" : name.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * The account a voted name means. A name with Floodgate's "." (or "*") is that Bedrock account as typed. A plain
     * name is the Java account of that name when there is one; only when there is none, and the Bedrock account
     * ".name" exists, is it that Bedrock player (who typed their name without the dot).
     */
    public static String account(String voted, Predicate<String> exists) {
        String name = voted == null ? "" : voted.trim();
        if (name.isEmpty() || name.startsWith(".") || name.startsWith("*")) return name;
        if (exists.test(name)) return name;
        if (exists.test("." + name)) return "." + name;
        return name;
    }

    // ---- the 24 hour rule ----

    /** Counts a vote: true when it is the first from this site for this player in 24 hours. */
    public synchronized boolean count(String player, String site, long now) {
        if (player == null || player.isEmpty()) return false;
        Map<String, Long> sites = state.lastVote.computeIfAbsent(player, x -> new LinkedHashMap<>());
        Long last = sites.get(site);
        if (last != null && now - last < DAY_MS) return false;
        sites.put(site, now);
        dirty.run();
        return true;
    }

    /** Ms until this player may vote on this site again; 0 when they may now. */
    public synchronized long waitLeft(String player, String site, long now) {
        Map<String, Long> sites = state.lastVote.get(player);
        Long last = sites == null ? null : sites.get(site);
        if (last == null) return 0;
        return Math.max(0, last + DAY_MS - now);
    }

    public boolean votedToday(String player, String site, long now) {
        return waitLeft(player, site, now) > 0;
    }

    /** True when every one of these sites has a counted vote from this player in the last 24 hours. */
    public boolean votedAll(String player, List<String> sites, long now) {
        for (String site : sites) if (!votedToday(player, site, now)) return false;
        return true;
    }

    /** How many of these sites this player has a counted vote on in this UTC day. */
    public synchronized int doneToday(String player, List<String> sites, long now) {
        Map<String, Long> votes = state.lastVote.get(player);
        if (votes == null) return 0;
        long today = Math.floorDiv(now, DAY_MS);
        int n = 0;
        for (String site : sites) {
            Long last = votes.get(site);
            if (last != null && Math.floorDiv(last, DAY_MS) == today) n++;
        }
        return n;
    }

    /**
     * The all sites bonus (owner, 2026-11-29): true once a UTC day, when this player has voted on every one of these
     * sites that day. Never with fewer than two sites. Marks it paid.
     */
    public synchronized boolean bonusDue(String player, List<String> sites, long now) {
        if (sites.size() < 2 || doneToday(player, sites, now) < sites.size()) return false;
        long today = Math.floorDiv(now, DAY_MS);
        if (Long.valueOf(today).equals(state.bonusDay.get(player))) return false;
        state.bonusDay.put(player, today);
        dirty.run();
        return true;
    }

    /**
     * At login: what was kept under the player's name moves to their UUID, keeping the later vote of each site,
     * so a name record and a UUID record never give two windows.
     */
    public synchronized void adopt(String fromName, String toUuid) {
        boolean changed = false;
        Map<String, Long> from = state.lastVote.remove(fromName);
        if (from != null) {
            Map<String, Long> to = state.lastVote.computeIfAbsent(toUuid, x -> new LinkedHashMap<>());
            from.forEach((site, at) -> to.merge(site, at, Math::max));
            changed = true;
        }
        Integer owed = state.owed.remove(fromName);
        if (owed != null) {
            state.owed.merge(toUuid, owed, Integer::sum);
            changed = true;
        }
        Long valor = state.owedValor.remove(fromName);
        if (valor != null) {
            state.owedValor.merge(toUuid, valor, Long::sum);
            changed = true;
        }
        Long bonus = state.bonusDay.remove(fromName);
        if (bonus != null) {
            state.bonusDay.merge(toUuid, bonus, Math::max);
            changed = true;
        }
        if (changed) dirty.run();
    }

    // ---- keys owed ----

    /** Keys for a player who is offline, paid at their next login. */
    public synchronized void owe(String player, int keys) {
        if (player == null || player.isEmpty() || keys <= 0) return;
        state.owed.merge(player, keys, Integer::sum);
        dirty.run();
    }

    /** The keys owed to this player, now taken off the book. */
    public synchronized int takeOwed(String player) {
        Integer n = state.owed.remove(player);
        if (n == null) return 0;
        dirty.run();
        return n;
    }

    public synchronized int owed(String player) {
        return state.owed.getOrDefault(player, 0);
    }

    public synchronized boolean knows(String player) {
        return state.lastVote.containsKey(player) || state.owed.containsKey(player) || state.owedValor.containsKey(player);
    }

    /** Valor for a player who is offline, paid with their keys at the next login. */
    public synchronized void oweValor(String player, long valor) {
        if (player == null || player.isEmpty() || valor <= 0) return;
        state.owedValor.merge(player, valor, Long::sum);
        dirty.run();
    }

    /** The Valor owed to this player, now taken off the book. */
    public synchronized long takeOwedValor(String player) {
        Long n = state.owedValor.remove(player);
        if (n == null) return 0;
        dirty.run();
        return n;
    }

    public synchronized long owedValor(String player) {
        return state.owedValor.getOrDefault(player, 0L);
    }

    /** The saved shape, written while the lock is held so a half changed state is never saved. */
    public synchronized <T> T locked(Function<State, T> write) {
        return write.apply(state);
    }

    // ---- crates ----

    public synchronized boolean addCrate(String at) {
        if (state.crates.contains(at)) return false;
        state.crates.add(at);
        dirty.run();
        return true;
    }

    public synchronized boolean removeCrate(String at) {
        boolean was = state.crates.remove(at);
        if (was) dirty.run();
        return was;
    }

    public synchronized boolean isCrate(String at) {
        return state.crates.contains(at);
    }

    public synchronized List<String> crates() {
        return List.copyOf(state.crates);
    }

    // ---- the crate ----

    /**
     * One crate prize, with its weight as its share. One kind each: whole Gold Sovereigns, Valor, an item and a count,
     * an enchanted book ({@code enchantment} at a level from {@code minLevel} to {@code maxLevel}), or one random
     * trimmed armour piece ({@code armour} "diamond" or "netherite"). {@code announce} tells the whole server.
     */
    public record Prize(int weight, long sovereigns, long valor, String item, int count, String name,
                        String enchantment, int minLevel, int maxLevel, String armour, boolean announce) {

        public Prize(int weight, long sovereigns, long valor, String item, int count, String name) {
            this(weight, sovereigns, valor, item, count, name, null, 0, 0, null, false);
        }

        public boolean isBook() {
            return enchantment != null && !enchantment.isBlank();
        }

        public boolean isArmour() {
            return armour != null && !armour.isBlank();
        }

        /** A level from min to max, both included; never below 1. */
        public int level(Random random) {
            int lo = Math.max(1, minLevel);
            int hi = Math.max(lo, maxLevel);
            return lo + random.nextInt(hi - lo + 1);
        }
    }

    /** A weighted pick; null for an empty or weightless table. */
    public static Prize pick(List<Prize> table, Random random) {
        int total = 0;
        for (Prize p : table) total += Math.max(0, p.weight());
        if (total <= 0) return null;
        int roll = random.nextInt(total);
        for (Prize p : table) {
            roll -= Math.max(0, p.weight());
            if (roll < 0) return p;
        }
        return null;
    }

    /** Keys as stacks of at most 64. */
    public static List<Integer> stacks(int keys) {
        List<Integer> out = new ArrayList<>();
        for (int left = Math.max(0, keys); left > 0; left -= 64) out.add(Math.min(64, left));
        return out;
    }
}
