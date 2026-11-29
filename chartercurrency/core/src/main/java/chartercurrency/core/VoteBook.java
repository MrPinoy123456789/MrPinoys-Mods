package chartercurrency.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Who voted where and when, and the Vote Keys owed to players who were offline (owner, 2026-11-29). One vote a site
 * a player in any 24 hours is counted; another in that time pays nothing. Players are keyed by name, as the lists
 * send it: lower case, with a leading "." or "*" (Floodgate's Bedrock prefix) taken off, so a Bedrock voter who types
 * their name without the dot still matches. Plain data, saved by the fabric side as {@code vote_state.json}.
 */
public final class VoteBook {

    public static final long DAY_MS = 24L * 60 * 60 * 1000;

    /** The saved shape. */
    public static final class State {
        /** Name to site to the last counted vote (epoch ms). */
        public Map<String, Map<String, Long>> lastVote = new LinkedHashMap<>();
        /** Name to Vote Keys owed, paid at the next login. */
        public Map<String, Integer> owed = new LinkedHashMap<>();
        /** Vote Crates staff placed, as "dimension x y z". */
        public List<String> crates = new java.util.ArrayList<>();
        /** Name to the UTC day (epoch day) the all sites bonus was last paid. */
        public Map<String, Long> bonusDay = new LinkedHashMap<>();
    }

    private final State state;
    private final Runnable dirty;

    public VoteBook(State loaded, Runnable dirty) {
        this.state = loaded == null ? new State() : loaded;
        if (state.lastVote == null) state.lastVote = new LinkedHashMap<>();
        if (state.owed == null) state.owed = new LinkedHashMap<>();
        if (state.crates == null) state.crates = new java.util.ArrayList<>();
        if (state.bonusDay == null) state.bonusDay = new LinkedHashMap<>();
        this.dirty = dirty == null ? () -> { } : dirty;
    }

    public static String key(String name) {
        String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        while (n.startsWith(".") || n.startsWith("*")) n = n.substring(1);
        return n;
    }

    /** Counts a vote: true when it is the first from this site for this player in 24 hours. */
    public synchronized boolean count(String name, String site, long now) {
        String k = key(name);
        if (k.isEmpty()) return false;
        Map<String, Long> sites = state.lastVote.computeIfAbsent(k, x -> new LinkedHashMap<>());
        Long last = sites.get(site);
        if (last != null && now - last < DAY_MS) return false;
        sites.put(site, now);
        dirty.run();
        return true;
    }

    /** Ms until this player may vote on this site again; 0 when they may now. */
    public synchronized long waitLeft(String name, String site, long now) {
        Map<String, Long> sites = state.lastVote.get(key(name));
        Long last = sites == null ? null : sites.get(site);
        if (last == null) return 0;
        return Math.max(0, last + DAY_MS - now);
    }

    public boolean votedToday(String name, String site, long now) {
        return waitLeft(name, site, now) > 0;
    }

    /** True when every one of these sites has a counted vote from this player in the last 24 hours. */
    public boolean votedAll(String name, List<String> sites, long now) {
        for (String site : sites) if (!votedToday(name, site, now)) return false;
        return true;
    }

    /** How many of these sites this player has a counted vote on in this UTC day. */
    public synchronized int doneToday(String name, List<String> sites, long now) {
        Map<String, Long> votes = state.lastVote.get(key(name));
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
    public synchronized boolean bonusDue(String name, List<String> sites, long now) {
        if (sites.size() < 2 || doneToday(name, sites, now) < sites.size()) return false;
        long today = Math.floorDiv(now, DAY_MS);
        String k = key(name);
        if (Long.valueOf(today).equals(state.bonusDay.get(k))) return false;
        state.bonusDay.put(k, today);
        dirty.run();
        return true;
    }

    /** A key for a player who is offline, paid at their next login. */
    public synchronized void owe(String name, int keys) {
        String k = key(name);
        if (k.isEmpty() || keys <= 0) return;
        state.owed.merge(k, keys, Integer::sum);
        dirty.run();
    }

    /** The keys owed to this player, now taken off the book. */
    public synchronized int takeOwed(String name) {
        Integer n = state.owed.remove(key(name));
        if (n == null) return 0;
        dirty.run();
        return n;
    }

    public synchronized int owed(String name) {
        return state.owed.getOrDefault(key(name), 0);
    }

    /** Puts keys back after a payout that failed, so none are lost. */
    public void giveBack(String name, int keys) {
        owe(name, keys);
    }

    public synchronized State locked() {
        return state;
    }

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

    /** One crate prize: whole Gold Sovereigns, Valor, or an item and a count. Weight is its share. */
    public record Prize(int weight, long sovereigns, long valor, String item, int count, String name) {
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
}
