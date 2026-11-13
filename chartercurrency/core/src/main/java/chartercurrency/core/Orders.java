package chartercurrency.core;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Weekly Kingdom Orders (owner, 2026-11-12, docs/2026-11-12-weekly-kingdom-orders.md): each kingdom's board asks
 * for goods and deeds once a week. Each member has their own turn-in on each order: bringing the order's
 * {@code perMember} pays them its share of Valor once (owner, 2026-11-13: 10 for easy things, 25 for hard), pro rata
 * below that. A player may keep bringing past their turn-in so the order gets finished (one player can complete it),
 * for no more Valor. Everything brought earns the kingdom points: each order is worth {@link PoolEntry#points} a
 * turn-in (4 for easy things, 8 for hard), so 16 wheat on a 16 wheat order is 4 points, and 10 members doing all six
 * orders come to 400. At the weekly reset each point is 1 Renown (owner, 2026-11-13: what the board shows is what
 * is paid). That replaced the Renown once paid the moment an order or a board filled.
 *
 * <p>Pure rules and state. The game side decides which order a held item or a deed belongs to, pays the Valor
 * through the earn endpoint and the Renown through the treasury, and draws the board.
 *
 * <p>Sizing: an order asks for {@code perMember x shares}, where shares is the kingdom's active members held
 * between {@link Settings#minActive} and {@link Settings#maxActive}. A turn-in pays {@link PoolEntry#share} Valor,
 * so one member's turn-in on every order pays the same in a small kingdom as in a big one. Renown is flat.
 */
public final class Orders {

    public static final long DAY_MS = 86_400_000L;

    /** What an order counts. */
    public static final String ITEM = "item";
    public static final String PLACE = "place";
    public static final String DUNGEON = "dungeon";
    public static final String OUTPOST_SUPPLY = "outpost_supply";

    /** One line a board can draw. {@code target} is an item or block id; {@code potion} narrows a potion item. */
    /**
     * {@code share} is the Valor a turn-in pays the player; {@code points} what it earns the kingdom (Renown at the
     * reset). Left out of orders.json, points come from the slot: {@link #defaultPoints}.
     */
    public record PoolEntry(String key, String slot, String kind, String target, String potion, int perMember,
                            long share, int minLevel, String label, int weight, long points) {
        public PoolEntry(String key, String slot, String kind, String target, String potion, int perMember,
                         long share, int minLevel, String label, int weight) {
            this(key, slot, kind, target, potion, perMember, share, minLevel, label, weight, -1);
        }

        public PoolEntry {
            kind = kind == null ? ITEM : kind.toLowerCase(Locale.ROOT);
            perMember = Math.max(1, perMember);
            share = Math.max(0, share);
            weight = Math.max(1, weight);
            points = points < 0 ? defaultPoints(slot) : points;
        }
    }

    /** Kingdom points a turn-in earns when orders.json does not say: 4 for crops and food, 8 for the rest. */
    public static long defaultPoints(String slot) {
        return "crop".equals(slot) || "food".equals(slot) ? 4 : 8;
    }

    /** {@code orders.json} settings. */
    /**
     * {@code renownPerOrder} and {@code renownBoardBonus} are kept so old orders.json files read, and are no longer
     * paid: Renown comes from the week's points at the reset, 1 a point.
     */
    public record Settings(boolean enabled, int activeDays, int minDaysInKingdom, int minActive, int maxActive,
                           long renownPerOrder, long renownBoardBonus, long valorWeeklyCap, double maxShareOfOrder,
                           int crateMax, boolean shoutOut, boolean dungeonDeeds, List<String> slots) {
        public Settings {
            activeDays = Math.max(1, activeDays);
            minDaysInKingdom = Math.max(0, minDaysInKingdom);
            minActive = Math.max(1, minActive);
            maxActive = Math.max(minActive, maxActive);
            renownPerOrder = Math.max(0, renownPerOrder);
            renownBoardBonus = Math.max(0, renownBoardBonus);
            valorWeeklyCap = Math.max(0, valorWeeklyCap);
            maxShareOfOrder = maxShareOfOrder <= 0 || maxShareOfOrder > 1 ? 1.0 : maxShareOfOrder;
            crateMax = Math.max(0, crateMax);
            slots = slots == null ? List.of() : List.copyOf(slots);
        }

        /** The owner's numbers (2026-11-12) and the recommended defaults, switched off. */
        public static Settings defaults() {
            return new Settings(false, 7, 3, 3, 12, 50, 100, 150, 1.0, 14, true, true,
                    List.of("crop", "food", "ore", "craft", "build", "deed"));
        }
    }

    // ---- state (written by the game side as JSON) ------------------------------------------

    public static final class State {
        /** The week the boards belong to: the epoch day of its first day. */
        public long week = Long.MIN_VALUE;
        public Map<String, Board> boards = new LinkedHashMap<>();
        /** Per player UUID: their kingdom as last seen, since when, and when they were last online. */
        public Map<String, Seen> seen = new LinkedHashMap<>();
        /** Per player UUID: Valor paid by orders this week. */
        public Map<String, Long> valorThisWeek = new LinkedHashMap<>();
        /**
         * Per kingdom: Renown earned by last week's points, set at the reset and cleared once the game side has
         * paid it, so a restart between the two still pays it.
         */
        public Map<String, Long> renownDue = new LinkedHashMap<>();

        public State() {}
    }

    public static final class Board {
        public String kingdom;
        public long week;
        public int active;
        public List<Order> orders = new ArrayList<>();
        public boolean done;

        public Board() {}
    }

    public static final class Order {
        public String key;
        public String slot;
        public String kind;
        public String target;
        public String potion;
        public String label;
        public int minLevel;
        public int perMember;
        public int shares;
        public long share;
        /** Kingdom points a turn-in earns; -1 on an order saved before points existed. */
        public long points = -1;
        public long need;
        public long have;
        /** Per player UUID: what they brought. */
        public Map<String, Long> by = new LinkedHashMap<>();
        /** Per player UUID: Valor already settled for what they brought (paid, or lost to the weekly cap). */
        public Map<String, Long> settled = new LinkedHashMap<>();
        public boolean filled;
        /** The on-filled command (season points) has run for this order; never again this week. */
        public boolean effortSent;

        public Order() {}

        public long left() {
            return Math.max(0, need - have);
        }
    }

    public static final class Seen {
        public String kingdom = "";
        public long since;
        public long last;

        public Seen() {}
    }

    public enum Status { OK, OFF, NO_BOARD, NO_ORDER, FILLED, HALF_LIMIT, NOTHING }

    /**
     * What one hand-in did. {@code taken} items or deeds counted, {@code valor} to pay the player now,
     * {@code renown} to credit the kingdom now, {@code filled} this order just filled, {@code boardDone} the whole
     * board just filled.
     */
    public record Given(Status status, int index, long taken, long valor, boolean valorCapped, long renown,
                        boolean filled, boolean boardDone, long left) {
        static Given of(Status s) {
            return new Given(s, -1, 0, 0, false, 0, false, false, 0);
        }
    }

    private final Object lock = new Object();
    private final State state;
    private final Runnable onChange;
    private volatile Settings settings;
    private volatile List<PoolEntry> pool;

    public Orders(State initial, Settings settings, List<PoolEntry> pool, Runnable onChange) {
        this.state = initial == null ? new State() : initial;
        if (state.boards == null) state.boards = new LinkedHashMap<>();
        if (state.seen == null) state.seen = new LinkedHashMap<>();
        if (state.valorThisWeek == null) state.valorThisWeek = new LinkedHashMap<>();
        this.settings = settings == null ? Settings.defaults() : settings;
        this.pool = pool == null ? List.of() : List.copyOf(pool);
        this.onChange = onChange == null ? () -> { } : onChange;
    }

    public Settings settings() {
        return settings;
    }

    public List<PoolEntry> pool() {
        return pool;
    }

    /** Takes new settings and pool (a reload). Boards already drawn this week keep their orders. */
    public void configure(Settings settings, List<PoolEntry> pool) {
        this.settings = settings == null ? Settings.defaults() : settings;
        this.pool = pool == null ? List.of() : List.copyOf(pool);
    }

    /** JSON-able state, under the lock. */
    public <T> T locked(Function<State, T> action) {
        synchronized (lock) {
            return action.apply(state);
        }
    }

    // ---- the week ---------------------------------------------------------------------------

    /** The week {@code now} falls in: the epoch day of the most recent {@code start} day in {@code zone}. */
    public static long weekOf(Instant now, ZoneId zone, DayOfWeek start) {
        LocalDate d = LocalDate.ofInstant(now, zone);
        return d.with(TemporalAdjusters.previousOrSame(start)).toEpochDay();
    }

    /** Starts a new week when {@code week} has moved on: every board and every weekly Valor count is cleared. */
    public boolean roll(long week) {
        synchronized (lock) {
            if (state.week == week) return false;
            // The week's points become Renown owed before its boards are thrown away.
            if (state.renownDue == null) state.renownDue = new LinkedHashMap<>();
            for (Board b : state.boards.values()) {
                if (b.week != state.week) continue;
                long renown = points(b);
                if (renown > 0) state.renownDue.merge(b.kingdom, renown, Long::sum);
            }
            state.week = week;
            state.boards.clear();
            state.valorThisWeek.clear();
        }
        onChange.run();
        return true;
    }

    /** A board's points: everything brought toward each order, at that order's points a turn-in. */
    public static long points(Board b) {
        long sum = 0;
        for (Order o : b.orders) sum += points(o);
        return sum;
    }

    /** An order's points: what was brought toward it, its points for each {@code perMember}, in whole points. */
    public static long points(Order o) {
        if (o.perMember <= 0) return 0;
        return Math.multiplyExact(o.have, pointsOf(o)) / o.perMember;
    }

    /** An order's points a turn-in. Orders drawn before points existed (no value saved) take the slot's default. */
    static long pointsOf(Order o) {
        return o.points >= 0 ? o.points : defaultPoints(o.slot);
    }

    /** A kingdom's points this week so far, 0 with no board. */
    public long pointsThisWeek(String kingdom) {
        synchronized (lock) {
            Board b = state.boards.get(norm(kingdom));
            return b == null || b.week != state.week ? 0 : points(b);
        }
    }

    /** Renown owed from past weeks, per kingdom, without clearing it. */
    public Map<String, Long> renownDue() {
        synchronized (lock) {
            return state.renownDue == null ? Map.of() : new LinkedHashMap<>(state.renownDue);
        }
    }

    /** Marks a kingdom's owed Renown as paid. */
    public void paid(String kingdom) {
        synchronized (lock) {
            if (state.renownDue == null || state.renownDue.remove(norm(kingdom)) == null) return;
        }
        onChange.run();
    }

    public long week() {
        synchronized (lock) {
            return state.week;
        }
    }

    // ---- who is active ----------------------------------------------------------------------

    /**
     * Records a player online now. {@code memberSince} is the kingdom's own join time when known (Charter), else
     * null and the first time this player is seen in this kingdom is used.
     */
    public void see(String player, String kingdom, long now, Long memberSince) {
        String k = norm(kingdom);
        synchronized (lock) {
            Seen s = state.seen.computeIfAbsent(player.toLowerCase(Locale.ROOT), x -> new Seen());
            if (!k.equals(s.kingdom)) {
                s.kingdom = k;
                s.since = memberSince != null ? memberSince : now;
            } else if (memberSince != null && memberSince > 0) {
                s.since = memberSince;
            }
            s.last = now;
        }
        onChange.run();
    }

    /** Members seen in the last {@code activeDays} who have been in the kingdom {@code minDaysInKingdom} or more. */
    public int activeMembers(String kingdom, long now) {
        String k = norm(kingdom);
        Settings cfg = settings;
        long seenAfter = now - cfg.activeDays() * DAY_MS;
        long joinedBefore = now - cfg.minDaysInKingdom() * DAY_MS;
        int n = 0;
        synchronized (lock) {
            for (Seen s : state.seen.values()) {
                if (k.equals(s.kingdom) && s.last >= seenAfter && s.since <= joinedBefore) n++;
            }
        }
        return n;
    }

    /** {@link #activeMembers} held between the floor and the cap: the shares each order is sized for. */
    public int shares(int active) {
        Settings cfg = settings;
        return Math.max(cfg.minActive(), Math.min(cfg.maxActive(), active));
    }

    // ---- drawing a board --------------------------------------------------------------------

    /**
     * This week's board for a kingdom, drawn the first time it is asked for. {@code holdsOutpost} decides whether a
     * Supply Crate order may be drawn. Empty when orders are off or the pool has nothing.
     */
    public Optional<Board> board(String kingdom, long now, Predicate<String> holdsOutpost) {
        if (!settings.enabled() || kingdom == null || kingdom.isBlank()) return Optional.empty();
        String k = norm(kingdom);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b != null && b.week == state.week) return Optional.of(b);
        }
        int active = activeMembers(k, now);
        Board drawn = draw(k, state.week, active, holdsOutpost != null && holdsOutpost.test(k));
        if (drawn.orders.isEmpty()) return Optional.empty();
        synchronized (lock) {
            Board raced = state.boards.get(k);
            if (raced != null && raced.week == state.week) return Optional.of(raced);
            state.boards.put(k, drawn);
        }
        onChange.run();
        return Optional.of(drawn);
    }

    /** The board as drawn, without storing it. Seeded by kingdom and week, so a redraw is the same board. */
    Board draw(String kingdom, long week, int active, boolean holdsOutpost) {
        Settings cfg = settings;
        Board b = new Board();
        b.kingdom = kingdom;
        b.week = week;
        b.active = active;
        int shares = shares(active);
        Random random = new Random(31L * kingdom.hashCode() + week);
        List<String> used = new ArrayList<>();
        for (String slot : cfg.slots()) {
            List<PoolEntry> choices = new ArrayList<>();
            for (PoolEntry e : pool) {
                if (!slot.equalsIgnoreCase(e.slot()) || used.contains(e.key())) continue;
                if (OUTPOST_SUPPLY.equals(e.kind()) && (!holdsOutpost || cfg.crateMax() <= 0)) continue;
                if (DUNGEON.equals(e.kind()) && !cfg.dungeonDeeds()) continue;
                choices.add(e);
            }
            // A Supply Crate order comes first for a kingdom holding an outpost: feeding it is the point.
            PoolEntry pick = null;
            for (PoolEntry e : choices) if (OUTPOST_SUPPLY.equals(e.kind())) pick = e;
            if (pick == null) pick = weighted(choices, random);
            if (pick == null) continue;
            used.add(pick.key());
            Order o = new Order();
            o.key = pick.key();
            o.slot = pick.slot();
            o.kind = pick.kind();
            o.target = pick.target();
            o.potion = pick.potion();
            o.label = pick.label();
            o.minLevel = pick.minLevel();
            o.perMember = pick.perMember();
            o.shares = shares;
            o.share = pick.share();
            o.points = pick.points();
            long need = (long) pick.perMember() * shares;
            if (OUTPOST_SUPPLY.equals(pick.kind())) need = Math.min(need, cfg.crateMax());
            o.need = Math.max(1, need);
            b.orders.add(o);
        }
        return b;
    }

    private static PoolEntry weighted(List<PoolEntry> choices, Random random) {
        if (choices.isEmpty()) return null;
        int total = 0;
        for (PoolEntry e : choices) total += e.weight();
        int roll = random.nextInt(total);
        for (PoolEntry e : choices) {
            roll -= e.weight();
            if (roll < 0) return e;
        }
        return choices.get(choices.size() - 1);
    }

    // ---- handing in -------------------------------------------------------------------------

    /** The first open order on a kingdom's board this week that takes {@code kind} and matches. */
    public int find(String kingdom, Predicate<Order> matches) {
        String k = norm(kingdom);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week) return -1;
            int firstFilled = -1;
            for (int i = 0; i < b.orders.size(); i++) {
                Order o = b.orders.get(i);
                if (!matches.test(o)) continue;
                if (!o.filled) return i;
                if (firstFilled < 0) firstFilled = i;
            }
            return firstFilled;
        }
    }

    /**
     * A player brings up to {@code offered} toward order {@code index} on their kingdom's board. Takes only what the
     * order still needs and what this player may still bring under the half rule; pays Valor by share, capped per
     * week; pays the kingdom's Renown when the order, then the board, fills.
     */
    public Given give(String kingdom, int index, String player, long offered) {
        Settings cfg = settings;
        if (!cfg.enabled()) return Given.of(Status.OFF);
        if (offered <= 0) return Given.of(Status.NOTHING);
        String k = norm(kingdom);
        String p = player.toLowerCase(Locale.ROOT);
        Given out;
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week) return Given.of(Status.NO_BOARD);
            if (index < 0 || index >= b.orders.size()) return Given.of(Status.NO_ORDER);
            Order o = b.orders.get(index);
            if (o.filled) return new Given(Status.FILLED, index, 0, 0, false, 0, false, false, 0);
            long mine = o.by.getOrDefault(p, 0L);
            long allowed = (long) Math.ceil(o.need * cfg.maxShareOfOrder());
            long room = Math.min(o.left(), allowed - mine);
            if (room <= 0) return new Given(Status.HALF_LIMIT, index, 0, 0, false, 0, false, false, o.left());
            long take = Math.min(offered, room);
            mine += take;
            o.by.put(p, mine);
            o.have += take;

            long earned = valorFor(mine, o);
            long due = Math.max(0, earned - o.settled.getOrDefault(p, 0L));
            o.settled.put(p, Math.max(earned, o.settled.getOrDefault(p, 0L)));
            long week = state.valorThisWeek.getOrDefault(p, 0L);
            long pay = Math.min(due, Math.max(0, cfg.valorWeeklyCap() - week));
            state.valorThisWeek.put(p, week + pay);

            // No Renown here: the kingdom's points pay it at the weekly reset.
            long renown = 0;
            boolean filledNow = false;
            boolean doneNow = false;
            if (o.have >= o.need) {
                o.filled = true;
                filledNow = true;
                boolean all = true;
                for (Order x : b.orders) all &= x.filled;
                if (all && !b.done) {
                    b.done = true;
                    doneNow = true;
                }
            }
            out = new Given(Status.OK, index, take, pay, pay < due, renown, filledNow, doneNow, o.left());
        }
        onChange.run();
        return out;
    }

    /**
     * A placed block taken back down: the build order loses it again, so breaking and placing the same block
     * counts once. Valor already settled is not taken back, and is not paid twice when the block goes back up.
     */
    public boolean takeBack(String kingdom, int index, String player, long count) {
        if (count <= 0) return false;
        String k = norm(kingdom);
        String p = player.toLowerCase(Locale.ROOT);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week || index < 0 || index >= b.orders.size()) return false;
            Order o = b.orders.get(index);
            long mine = o.by.getOrDefault(p, 0L);
            if (o.filled || mine <= 0) return false;
            long back = Math.min(count, mine);
            o.by.put(p, mine - back);
            o.have = Math.max(0, o.have - back);
        }
        onChange.run();
        return true;
    }

    /**
     * Valor for bringing {@code brought} toward an order: the player's own turn-in is {@code perMember} and pays one
     * share, pro rata below it. Bringing more finishes the order but pays no more.
     */
    static long valorFor(long brought, Order o) {
        if (o.perMember <= 0) return 0;
        return Math.multiplyExact(Math.min(brought, (long) o.perMember), o.share) / o.perMember;
    }

    /** True when this player has brought their own turn-in on the order. */
    public static boolean turnInDone(Order o, String player) {
        return player != null && o.by.getOrDefault(player.toLowerCase(Locale.ROOT), 0L) >= o.perMember;
    }

    /** What this player has brought toward the order. */
    public static long broughtBy(Order o, String player) {
        return player == null ? 0 : o.by.getOrDefault(player.toLowerCase(Locale.ROOT), 0L);
    }

    /**
     * Marks the on-filled command as run for a filled order. True only the first time, so the command runs once
     * per order per week whatever reloads or restarts happen.
     */
    public boolean markEffort(String kingdom, int index) {
        String k = norm(kingdom);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week || index < 0 || index >= b.orders.size()) return false;
            Order o = b.orders.get(index);
            if (!o.filled || o.effortSent) return false;
            o.effortSent = true;
        }
        onChange.run();
        return true;
    }

    /** Orders a kingdom has filled this week. */
    public int filledCount(String kingdom) {
        String k = norm(kingdom);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week) return 0;
            int n = 0;
            for (Order o : b.orders) if (o.filled) n++;
            return n;
        }
    }

    /** A copy of a kingdom's board this week, for display. */
    public Optional<Board> peek(String kingdom) {
        String k = norm(kingdom);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week) return Optional.empty();
            return Optional.of(copy(b));
        }
    }

    /** Throws this week's board away, so the next look draws it again (staff, after a pool change). */
    public boolean redraw(String kingdom) {
        boolean removed;
        synchronized (lock) {
            removed = state.boards.remove(norm(kingdom)) != null;
        }
        if (removed) onChange.run();
        return removed;
    }

    public long valorThisWeek(String player) {
        synchronized (lock) {
            return state.valorThisWeek.getOrDefault(player.toLowerCase(Locale.ROOT), 0L);
        }
    }

    public Collection<String> kingdomsWithBoards() {
        synchronized (lock) {
            return List.copyOf(state.boards.keySet());
        }
    }

    private static Board copy(Board b) {
        Board c = new Board();
        c.kingdom = b.kingdom;
        c.week = b.week;
        c.active = b.active;
        c.done = b.done;
        for (Order o : b.orders) {
            Order x = new Order();
            x.key = o.key;
            x.slot = o.slot;
            x.kind = o.kind;
            x.target = o.target;
            x.potion = o.potion;
            x.label = o.label;
            x.minLevel = o.minLevel;
            x.perMember = o.perMember;
            x.shares = o.shares;
            x.share = o.share;
            x.points = o.points;
            x.need = o.need;
            x.have = o.have;
            x.by = new LinkedHashMap<>(o.by);
            x.settled = new LinkedHashMap<>(o.settled);
            x.filled = o.filled;
            x.effortSent = o.effortSent;
            c.orders.add(x);
        }
        return c;
    }

    // ---- pool rules -------------------------------------------------------------------------

    /**
     * Why a pool entry is refused, or null when it is fine. Gold and anything made with it is never asked for
     * (the gold farm ban), the same rule as the Fortune ticket table.
     */
    public static String refusal(PoolEntry e) {
        if (e.key() == null || e.key().isBlank()) return "has no key";
        if (e.slot() == null || e.slot().isBlank()) return "has no slot";
        switch (e.kind()) {
            case ITEM, PLACE -> {
                if (e.target() == null || e.target().isBlank()) return "names no item";
                if (goldBearing(e.target())) return "asks for gold";
            }
            case DUNGEON, OUTPOST_SUPPLY -> { }
            default -> {
                return "has an unknown kind '" + e.kind() + "'";
            }
        }
        return null;
    }

    /** Gold, golden anything, glistering melons: never on a board. */
    public static boolean goldBearing(String id) {
        String path = id.toLowerCase(Locale.ROOT);
        int colon = path.indexOf(':');
        if (colon >= 0) path = path.substring(colon + 1);
        return path.contains("gold") || path.contains("glistering");
    }

    /** The shipped pool: light asks (dailyquests rule, 4 to 16 a member), no gold, common ores only. */
    public static List<PoolEntry> defaultPool() {
        List<PoolEntry> p = new ArrayList<>();
        p.add(item("wheat", "crop", "minecraft:wheat", 16, 10, "Wheat"));
        p.add(item("carrots", "crop", "minecraft:carrot", 16, 10, "Carrots"));
        p.add(item("potatoes", "crop", "minecraft:potato", 16, 10, "Potatoes"));
        p.add(item("pumpkins", "crop", "minecraft:pumpkin", 8, 10, "Pumpkins"));
        p.add(item("sugar_cane", "crop", "minecraft:sugar_cane", 16, 10, "Sugar cane"));
        p.add(item("kelp", "crop", "minecraft:kelp", 16, 10, "Kelp"));
        p.add(item("bread", "food", "minecraft:bread", 8, 10, "Bread"));
        p.add(item("baked_potatoes", "food", "minecraft:baked_potato", 8, 10, "Baked potatoes"));
        p.add(item("cooked_cod", "food", "minecraft:cooked_cod", 8, 10, "Cooked cod"));
        p.add(item("cooked_beef", "food", "minecraft:cooked_beef", 8, 10, "Steak"));
        p.add(item("iron", "ore", "minecraft:iron_ingot", 8, 25, "Iron ingots"));
        p.add(item("copper", "ore", "minecraft:copper_ingot", 16, 25, "Copper ingots"));
        p.add(item("coal", "ore", "minecraft:coal", 16, 25, "Coal"));
        p.add(item("redstone", "ore", "minecraft:redstone", 16, 25, "Redstone"));
        p.add(item("lapis", "ore", "minecraft:lapis_lazuli", 8, 25, "Lapis"));
        p.add(new PoolEntry("healing", "craft", ITEM, "minecraft:potion", "minecraft:healing", 2, 25,
                0, "Potions of Healing", 1));
        p.add(new PoolEntry("swiftness", "craft", ITEM, "minecraft:potion", "minecraft:swiftness", 2, 25,
                0, "Potions of Swiftness", 1));
        p.add(item("bookshelves", "craft", "minecraft:bookshelf", 4, 25, "Bookshelves"));
        p.add(item("lanterns", "craft", "minecraft:lantern", 4, 25, "Lanterns"));
        p.add(item("arrows", "craft", "minecraft:arrow", 16, 25, "Arrows"));
        p.add(place("build_stone_bricks", "minecraft:stone_bricks", 64, "Place stone bricks"));
        p.add(place("build_oak_planks", "minecraft:oak_planks", 64, "Place oak planks"));
        p.add(place("build_cobblestone", "minecraft:cobblestone", 64, "Place cobblestone"));
        // Any wild clear counts (owner, 2026-11-12). "minLevel" on this entry in orders.json raises the bar.
        p.add(new PoolEntry("dungeon_clears", "deed", DUNGEON, null, null, 1, 25, 0,
                "Clear wild dungeons", 1));
        p.add(new PoolEntry("supply_crates", "deed", OUTPOST_SUPPLY, null, null, 1, 25, 0,
                "Deliver Supply Crates", 1));
        p.add(place("deed_stone_bricks", "minecraft:stone_bricks", 64, "Place stone bricks", "deed"));
        return p;
    }

    private static PoolEntry item(String key, String slot, String id, int perMember, long share, String label) {
        return new PoolEntry(key, slot, ITEM, id, null, perMember, share, 0, label, 1);
    }

    private static PoolEntry place(String key, String id, int perMember, String label) {
        return place(key, id, perMember, label, "build");
    }

    private static PoolEntry place(String key, String id, int perMember, String label, String slot) {
        return new PoolEntry(key, slot, PLACE, id, null, perMember, 25, 0, label, 1);
    }

    static String norm(String kingdom) {
        return kingdom == null ? "" : kingdom.toLowerCase(Locale.ROOT);
    }
}
