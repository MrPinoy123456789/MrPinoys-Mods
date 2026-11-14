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
 * Weekly Kingdom Orders (owner, 2026-11-12, docs/2026-11-12-weekly-kingdom-orders.md; per player since 2026-11-13):
 * each kingdom's board lists six orders a week. Every member does each order on their own: bringing the order's
 * {@code perMember} (over as many visits as they like) is their turn-in, and completing it pays them the order's
 * {@code share} of Valor (10 easy, 25 hard) and earns the kingdom the order's {@code points} (4 easy, 8 hard). After
 * that the order is done for them this week. There is no kingdom-wide amount to fill. At the weekly reset each
 * kingdom point is 1 Renown, so 10 members doing all six come to 400.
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
     * reset). Left out of orders.json, points follow the share: {@link #defaultPoints}.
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
            points = points < 0 ? defaultPoints(share) : points;
        }
    }

    /**
     * Kingdom points a turn-in earns when orders.json does not say: they follow the Valor (owner, 2026-11-13: easy is
     * 10 Valor and 4 Renown, hard is 20 Valor and 8 Renown), so 2 for every 5 Valor.
     */
    public static long defaultPoints(long share) {
        return Math.max(0, share) * 2 / 5;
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
        /**
         * The counting rule this state was written under: 0 for files from before per-player orders (everything
         * brought counted), 2 for per-player turn-ins. Old weeks are converted once, at load.
         */
        public int rule = 0;
        /** Written by an earlier build that drew a redrawn board later; read only so its points are still paid. */
        public Map<String, Board> redrawn = new LinkedHashMap<>();
        /**
         * Per kingdom, player and block: blocks placed less broken, and the most that ever stood. A place earns credit
         * only above that mark, so breaking and placing the same blocks never counts twice (review 2, item 7).
         */
        public Map<String, Placed> placed = new LinkedHashMap<>();

        public State() {}
    }

    public static final class Board {
        public String kingdom;
        public long week;
        public int active;
        public List<Order> orders = new ArrayList<>();
        public boolean done;
        /**
         * Points banked outside the per-player count: a board from before per-player orders keeps the points the
         * old rule gave for goods already brought (review A2, 2026-11-13), and a redraw keeps the points of orders
         * the new board no longer has. Paid as Renown at the reset with the rest.
         */
        public long legacyPoints;
        /** The owner switched the old week's points off (orders.json keepOldWeekPoints false): kept, not counted. */
        public boolean legacyOff;
        /**
         * Orders a redraw took off this board, kept for the week with who brought what and the Valor paid: their
         * turn-ins still count, and if the key comes back its progress comes back (review 2, item 5).
         */
        public List<Order> retired = new ArrayList<>();
        /**
         * From the week of the switch: the old rule's points of a player part way through an order, by
         * {@code order key|player}. Counted while they are part way; once their turn-in is done, only what it was above
         * the turn-in, so the kingdom's figure never drops and nothing counts twice (review 3, item 3).
         */
        public Map<String, Long> partials = new LinkedHashMap<>();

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
        /**
         * For an order with no points saved: the points of the pool entry with its key, worked out at load and never
         * written, so a rollback to an older build finds the order as it left it (review 2, item 4).
         */
        public transient long resolvedPoints = -1;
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

    public static final class Placed {
        public long net;
        public long high;

        public Placed() {}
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
        if (state.redrawn == null) state.redrawn = new LinkedHashMap<>();
        if (state.placed == null) state.placed = new LinkedHashMap<>();
        for (Board b : state.boards.values()) {
            if (b == null) continue;
            if (b.retired == null) b.retired = new ArrayList<>();
            if (b.partials == null) b.partials = new LinkedHashMap<>();
        }
        backfillPoints();
        convertOldWeek(oldRulePoints());
    }

    /**
     * What each current board banks from the old rule (everything brought, 4 or 8 a turn-in by slot): for each player,
     * only the excess of their old figure over one turn-in's points, so a turn-in done or still to come never counts
     * twice (review 2, item 6).
     */
    private Map<String, Long> oldRulePoints() {
        Map<String, Long> out = new LinkedHashMap<>();
        synchronized (lock) {
            if (state.rule >= 2) return out;
            for (Map.Entry<String, Board> e : state.boards.entrySet()) {
                Board b = e.getValue();
                if (b == null || b.week != state.week) continue;
                long sum = 0;
                for (Order o : b.orders) {
                    if (o.perMember <= 0) continue;
                    long old = o.points >= 0 ? o.points : ("crop".equals(o.slot) || "food".equals(o.slot) ? 4 : 8);
                    long turnIn = pointsOf(o);
                    for (Map.Entry<String, Long> p : o.by.entrySet()) {
                        long was = Math.multiplyExact(p.getValue(), old) / o.perMember;
                        if (p.getValue() >= o.perMember) {
                            sum += Math.max(0, was - turnIn);
                        } else if (was > 0) {
                            if (b.partials == null) b.partials = new LinkedHashMap<>();
                            b.partials.put(o.key + "|" + p.getKey(), was);
                        }
                    }
                }
                out.put(e.getKey(), sum);
            }
        }
        return out;
    }

    /**
     * The week a pre-per-player file was written in keeps the points the old rule gave for what was already brought:
     * each board banks the difference, so no kingdom's figure goes down at the switch. Done once.
     */
    private void convertOldWeek(Map<String, Long> legacy) {
        boolean changed = false;
        synchronized (lock) {
            if (state.rule >= 2) return;
            for (Map.Entry<String, Long> e : legacy.entrySet()) {
                Board b = state.boards.get(e.getKey());
                if (b != null) b.legacyPoints = Math.max(0, e.getValue());
            }
            state.rule = 2;
            changed = true;
        }
        if (changed) onChange.run();
    }

    /**
     * Whether a board from before per-player orders keeps its old points (orders.json {@code keepOldWeekPoints}, on
     * unless the owner says no). Off stops counting them; they are kept, so turning it on again counts them again
     * (review 2, item 2).
     */
    public void keepOldWeekPoints(boolean keep) {
        boolean changed = false;
        synchronized (lock) {
            for (Board b : state.boards.values()) {
                if (b != null && b.legacyOff == keep) {
                    b.legacyOff = !keep;
                    changed = true;
                }
            }
        }
        if (changed) onChange.run();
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
        backfillPoints();
    }

    /**
     * An order saved before points existed takes the points of the pool entry with its key (the live orders.json),
     * else what its Valor gives. Only the points: the Valor an order was drawn with stays until the reset.
     */
    private void backfillPoints() {
        synchronized (lock) {
            for (Board b : state.boards.values()) {
                if (b == null) continue;
                List<Order> all = new ArrayList<>(b.orders);
                if (b.retired != null) all.addAll(b.retired);
                for (Order o : all) {
                    if (o.points >= 0) continue;
                    long pts = defaultPoints(o.share);
                    for (PoolEntry e : pool) if (e.key().equals(o.key)) pts = e.points();
                    o.resolvedPoints = pts;
                }
            }
        }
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
            List<Board> paying = new ArrayList<>(state.boards.values());
            // A board an earlier build left waiting after a redraw is paid too (review 2, item 1).
            if (state.redrawn != null) paying.addAll(state.redrawn.values());
            for (Board b : paying) {
                if (b == null || b.week != state.week) continue;
                long renown = points(b);
                if (renown > 0) state.renownDue.merge(b.kingdom, renown, Long::sum);
            }
            state.week = week;
            state.boards.clear();
            state.valorThisWeek.clear();
            if (state.redrawn != null) state.redrawn.clear();
            if (state.placed != null) state.placed.clear();
        }
        onChange.run();
        return true;
    }

    /** A board's points: each completed turn-in earns its order's points. */
    public static long points(Board b) {
        long sum = b.legacyOff ? 0 : Math.max(0, b.legacyPoints);
        for (Order o : b.orders) sum += points(o);
        if (b.retired != null) for (Order o : b.retired) sum += points(o);
        if (!b.legacyOff && b.partials != null) {
            for (Map.Entry<String, Long> e : b.partials.entrySet()) {
                int bar = e.getKey().indexOf('|');
                String key = e.getKey().substring(0, bar);
                String player = e.getKey().substring(bar + 1);
                Order o = null;
                for (Order x : b.orders) if (key.equals(x.key)) o = x;
                if (o == null && b.retired != null) for (Order x : b.retired) if (key.equals(x.key)) o = x;
                boolean done = o != null && turnInDone(o, player);
                sum += done ? Math.max(0, e.getValue() - pointsOf(o)) : e.getValue();
            }
        }
        return sum;
    }

    /** An order's points: its points for each member who completed their turn-in. */
    public static long points(Order o) {
        long done = 0;
        for (long brought : o.by.values()) if (brought >= o.perMember) done++;
        return Math.multiplyExact(done, pointsOf(o));
    }

    /** How many members have completed their turn-in on the order. */
    public static int doneCount(Order o) {
        int done = 0;
        for (long brought : o.by.values()) if (brought >= o.perMember) done++;
        return done;
    }

    /** An order's points a turn-in. Orders drawn before points existed (no value saved) take the slot's default. */
    public static long pointsOf(Order o) {
        if (o.points >= 0) return o.points;
        return o.resolvedPoints >= 0 ? o.resolvedPoints : defaultPoints(o.share);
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
        return find(kingdom, null, matches);
    }

    /**
     * The first order matching that this player has not done yet, else the first matching (so the answer says it is
     * done). Two orders on the same item both stay reachable (review A6).
     */
    public int find(String kingdom, String player, Predicate<Order> matches) {
        String k = norm(kingdom);
        synchronized (lock) {
            Board b = state.boards.get(k);
            if (b == null || b.week != state.week) return -1;
            int first = -1;
            for (int i = 0; i < b.orders.size(); i++) {
                Order o = b.orders.get(i);
                if (!matches.test(o)) continue;
                if (player == null || !turnInDone(o, player)) return i;
                if (first < 0) first = i;
            }
            return first;
        }
    }

    /**
     * A player brings up to {@code offered} toward their own turn-in on order {@code index}. Takes only what their
     * turn-in still needs. Completing it pays the order's share of Valor (less any Valor this player was already paid
     * on this order, so nothing is paid twice), capped per week, and from then on the order is done for them
     * ({@link Status#FILLED}). The kingdom's points come from completed turn-ins, counted at the reset.
     * {@code filled} in the answer is this player's turn-in completing now; {@code left} what their turn-in needs.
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
            long mine = o.by.getOrDefault(p, 0L);
            long room = o.perMember - mine;
            if (room <= 0) return new Given(Status.FILLED, index, 0, 0, false, 0, false, false, 0);
            long take = Math.min(offered, room);
            mine += take;
            o.by.put(p, mine);
            o.have += take;

            boolean doneNow = mine >= o.perMember;
            long pay = 0;
            long due = 0;
            if (doneNow) {
                long settled = o.settled.getOrDefault(p, 0L);
                due = Math.max(0, o.share - settled);
                o.settled.put(p, Math.max(o.share, settled));
                long week = state.valorThisWeek.getOrDefault(p, 0L);
                pay = Math.min(due, Math.max(0, cfg.valorWeeklyCap() - week));
                state.valorThisWeek.put(p, week + pay);
                // Some member of the kingdom has done this order: what the season point counts (once an order).
                o.filled = true;
            }
            out = new Given(Status.OK, index, take, pay, pay < due, 0, doneNow, false, o.perMember - mine);
        }
        onChange.run();
        return out;
    }

    /**
     * A placed block taken back down: the player's turn-in loses it again, so breaking and placing the same block
     * counts once. A completed turn-in stays completed: its Valor and points are already counted.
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
            if (mine >= o.perMember || mine <= 0) return false;
            long back = Math.min(count, mine);
            o.by.put(p, mine - back);
            o.have = Math.max(0, o.have - back);
        }
        onChange.run();
        return true;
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
    /**
     * Draws a kingdom's board again at once (a changed pool), keeping everything done this week (review 2, items 1
     * and 5): an order that stays keeps who brought what and the Valor paid; one that leaves is kept aside and still
     * counts, and comes back with its progress if its key returns. A player part way through an order whose turn-in
     * got smaller is never marked done without being paid: they bring one more. False when there is no board.
     */
    public boolean redraw(String kingdom, long now, Predicate<String> holdsOutpost) {
        String k = norm(kingdom);
        Board old;
        synchronized (lock) {
            old = state.boards.get(k);
        }
        if (old == null) return false;
        if (old.week != state.week) {
            synchronized (lock) {
                state.boards.remove(k);
            }
            onChange.run();
            return true;
        }
        Board drawn = draw(k, state.week, activeMembers(k, now), holdsOutpost != null && holdsOutpost.test(k));
        if (drawn.orders.isEmpty()) return false;
        synchronized (lock) {
            Board current = state.boards.get(k);
            if (current != null && current.week == state.week) carry(current, drawn);
            state.boards.put(k, drawn);
        }
        backfillPoints();
        onChange.run();
        return true;
    }

    /** Carries a board's week into its redrawn board. */
    private static void carry(Board old, Board drawn) {
        drawn.legacyPoints = old.legacyPoints;
        drawn.legacyOff = old.legacyOff;
        if (old.partials != null) drawn.partials.putAll(old.partials);
        List<Order> all = new ArrayList<>(old.orders);
        if (old.retired != null) all.addAll(old.retired);
        for (Order o : all) {
            Order same = null;
            for (Order n : drawn.orders) if (n.key != null && n.key.equals(o.key)) same = n;
            if (same == null) {
                drawn.retired.add(o);
                continue;
            }
            long have = 0;
            for (Map.Entry<String, Long> e : o.by.entrySet()) {
                boolean wasDone = e.getValue() >= o.perMember;
                long by = wasDone ? Math.max(e.getValue(), same.perMember) : Math.min(e.getValue(), same.perMember - 1L);
                same.by.put(e.getKey(), by);
                have += by;
            }
            same.settled.putAll(o.settled);
            same.have = have;
            same.filled = o.filled;
            same.effortSent = o.effortSent;
        }
    }

    // ---- placed blocks ----------------------------------------------------------------------

    /**
     * A block placed toward a "place" order: true when it is new, above the most of this block this player has had
     * standing this week. Breaking and placing the same blocks never earns twice, on one order or on two.
     */
    public boolean placeCredit(String kingdom, String player, String block) {
        String key = norm(kingdom) + "|" + player.toLowerCase(Locale.ROOT) + "|" + block;
        boolean credit;
        synchronized (lock) {
            Placed pl = state.placed.computeIfAbsent(key, x -> new Placed());
            pl.net++;
            credit = pl.net > pl.high;
            if (credit) pl.high = pl.net;
        }
        onChange.run();
        return credit;
    }

    /** A block of a "place" order broken: one fewer standing. Progress already earned stays. */
    public void breakDebit(String kingdom, String player, String block) {
        String key = norm(kingdom) + "|" + player.toLowerCase(Locale.ROOT) + "|" + block;
        synchronized (lock) {
            Placed pl = state.placed.get(key);
            if (pl == null) return;
            // Never below 0: clearing old blocks or other people's must not lock a builder out (review 3, item 2).
            pl.net = Math.max(0, pl.net - 1);
        }
        onChange.run();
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
        c.legacyPoints = b.legacyPoints;
        c.legacyOff = b.legacyOff;
        c.retired = b.retired == null ? new ArrayList<>() : new ArrayList<>(b.retired);
        c.partials = b.partials == null ? new LinkedHashMap<>() : new LinkedHashMap<>(b.partials);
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
            // What players are shown must use the same points as what is paid (review 3, item 1).
            x.resolvedPoints = o.resolvedPoints;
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
        p.add(item("iron", "ore", "minecraft:iron_ingot", 8, 10, "Iron ingots"));
        p.add(item("copper", "ore", "minecraft:copper_ingot", 16, 10, "Copper ingots"));
        p.add(item("coal", "ore", "minecraft:coal", 16, 10, "Coal"));
        p.add(item("redstone", "ore", "minecraft:redstone", 16, 10, "Redstone"));
        p.add(item("lapis", "ore", "minecraft:lapis_lazuli", 8, 20, "Lapis"));
        p.add(new PoolEntry("healing", "craft", ITEM, "minecraft:potion", "minecraft:healing", 2, 20,
                0, "Potions of Healing", 1));
        p.add(new PoolEntry("swiftness", "craft", ITEM, "minecraft:potion", "minecraft:swiftness", 2, 20,
                0, "Potions of Swiftness", 1));
        p.add(item("bookshelves", "craft", "minecraft:bookshelf", 4, 20, "Bookshelves"));
        p.add(item("lanterns", "craft", "minecraft:lantern", 4, 10, "Lanterns"));
        p.add(item("arrows", "craft", "minecraft:arrow", 16, 10, "Arrows"));
        // Building blocks are handed in like any goods (owner, 2026-11-13: "'placing' is a dumb task").
        p.add(item("build_stone_bricks", "build", "minecraft:stone_bricks", 64, 10, "Stone bricks"));
        p.add(item("build_oak_planks", "build", "minecraft:oak_planks", 64, 10, "Oak planks"));
        p.add(item("build_cobblestone", "build", "minecraft:cobblestone", 64, 10, "Cobblestone"));
        // Any wild clear counts (owner, 2026-11-12). "minLevel" on this entry in orders.json raises the bar.
        p.add(new PoolEntry("dungeon_clears", "deed", DUNGEON, null, null, 1, 20, 0,
                "Clear wild dungeons", 1));
        p.add(new PoolEntry("supply_crates", "deed", OUTPOST_SUPPLY, null, null, 1, 20, 0,
                "Deliver Supply Crates", 1));
        return p;
    }

    private static PoolEntry item(String key, String slot, String id, int perMember, long share, String label) {
        return new PoolEntry(key, slot, ITEM, id, null, perMember, share, 0, label, 1);
    }


    static String norm(String kingdom) {
        return kingdom == null ? "" : kingdom.toLowerCase(Locale.ROOT);
    }
}
