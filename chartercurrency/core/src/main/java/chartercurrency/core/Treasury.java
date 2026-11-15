package chartercurrency.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Kingdom (organization) coin, held in Marks, under the same rules as player balances:
 * never negative, never partly executed, every movement in a ledger.
 *
 * <p>This class only holds and moves money. Who may spend it is a rights question that
 * Charter owns; {@link #mayWithdraw} is the one permission check, and widening it later
 * changes that method and nothing else.
 *
 * <p>Thread safe. State is plain data ({@link State}) so the fabric side can write it
 * as JSON under {@link #locked}.
 */
public final class Treasury {

    /** How many ledger entries each organization keeps in memory and on disk. */
    public static final int LEDGER_LIMIT = 500;

    /** One line of an organization's ledger, coin or otherwise (Renown shares it). */
    public static final class Entry {
        public long at;
        /** {@code coin} or {@code renown}. */
        public String currency;
        public String kind;
        /** Signed change in the currency's own unit. */
        public long delta;
        public long balanceAfter;
        public String actor;
        public String note;

        public Entry() {}
    }

    /** One organization's stored state. */
    public static final class Org {
        public long treasury;
        public long taxCollected;
        public long renown;
        public long renownLifetime;
        /** The week {@code pledgedThisWeek} was counted in, and the Renown pledged in it. */
        public long pledgeWeek;
        public long pledgedThisWeek;
        /** Catalogue key to times bought. */
        public Map<String, Integer> bought = new java.util.LinkedHashMap<>();
        /** Catalogue key to the week its {@link #boughtThisWeek} count belongs to, for a weekly limit. */
        public Map<String, Long> buyWeek = new java.util.LinkedHashMap<>();
        public Map<String, Integer> boughtThisWeek = new java.util.LinkedHashMap<>();
        /** Tournament prizes this kingdom sponsored, paid and not. */
        public List<Prize> prizes = new ArrayList<>();
        public List<Entry> ledger = new ArrayList<>();
    }

    /** A tournament prize a kingdom sponsored with Renown. Staff hand it out and mark it paid. */
    public static final class Prize {
        public int id;
        public long at;
        public String key;
        public String buyer;
        public boolean paid;
        public String paidBy;
        public long paidAt;

        public Prize() {}
    }

    /** A prize with the kingdom it belongs to. */
    public record PrizeRow(String orgId, Prize prize) {}

    /** The file shape of {@code kingdoms_state.json}. */
    public static final class State {
        public Map<String, Org> orgs = new TreeMap<>();
        /** The last prize id handed out; ids are unique across kingdoms. */
        public int lastPrize;
    }

    private final State state;
    private final Runnable onChange;
    private final java.util.function.LongSupplier clock;
    private final Object lock = new Object();

    public Treasury(State initial, Runnable onChange, java.util.function.LongSupplier clock) {
        this.state = initial == null ? new State() : initial;
        if (this.state.orgs == null) this.state.orgs = new TreeMap<>();
        for (Org org : this.state.orgs.values()) {
            if (org.ledger == null) org.ledger = new ArrayList<>();
            if (org.bought == null) org.bought = new java.util.LinkedHashMap<>();
            if (org.buyWeek == null) org.buyWeek = new java.util.LinkedHashMap<>();
            if (org.boughtThisWeek == null) org.boughtThisWeek = new java.util.LinkedHashMap<>();
            if (org.prizes == null) org.prizes = new ArrayList<>();
        }
        this.onChange = onChange;
        this.clock = clock;
    }

    public Treasury() {
        this(new State(), () -> { }, System::currentTimeMillis);
    }

    /** Run something against the state while holding the lock (serialisation). */
    public <T> T locked(java.util.function.Function<State, T> action) {
        synchronized (lock) {
            return action.apply(state);
        }
    }

    // ---- permission ---------------------------------------------------------

    /** Only a Lord of the organization (either one, when it has two), or an op, may take coin out. */
    public static boolean mayWithdraw(KingdomSource kingdoms, String orgId, UUID player, boolean op) {
        if (op) return true;
        if (kingdoms == null || orgId == null || player == null) return false;
        return kingdoms.lordsOf(orgId).contains(player);
    }

    /**
     * May this player take {@code marks} of coin out of the treasury? An op always may. When
     * Charter governs spending the answer is no for everyone else: the one door is Charter's
     * Withdraw. Otherwise the player needs a spend right whose limit covers the amount.
     */
    public static boolean mayWithdrawCoin(KingdomSource kingdoms, String orgId, UUID player, boolean op,
                                          long marks) {
        if (op) return true;
        if (kingdoms == null || orgId == null || player == null) return false;
        if (kingdoms.governsSpending()) return false;
        java.util.OptionalLong limit = kingdoms.spendLimit(orgId, player);
        return limit.isPresent() && marks <= limit.getAsLong();
    }

    // ---- reads --------------------------------------------------------------

    public long balance(String orgId) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            return org == null ? 0L : org.treasury;
        }
    }

    public long taxCollected(String orgId) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            return org == null ? 0L : org.taxCollected;
        }
    }

    /** Sum of every treasury, saturating. Counted in the coin supply. */
    public long totalSupply() {
        synchronized (lock) {
            long sum = 0;
            for (Org org : state.orgs.values()) {
                if (sum > Long.MAX_VALUE - org.treasury) return Long.MAX_VALUE;
                sum += org.treasury;
            }
            return sum;
        }
    }

    /** Organization ids that hold or have held anything. */
    public List<String> orgIds() {
        synchronized (lock) {
            return List.copyOf(state.orgs.keySet());
        }
    }

    /** Newest first, optionally only one currency ({@code coin} or {@code renown}). */
    public List<Entry> ledger(String orgId, String currencyFilter) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            List<Entry> out = new ArrayList<>();
            if (org == null) return out;
            for (int i = org.ledger.size() - 1; i >= 0; i--) {
                Entry e = org.ledger.get(i);
                if (currencyFilter == null || currencyFilter.equalsIgnoreCase(e.currency)) out.add(e);
            }
            return out;
        }
    }

    // ---- writes -------------------------------------------------------------

    /** Add Marks (a deposit, the Mint tax's destination, an admin top-up). */
    public boolean credit(String orgId, long marks, String kind, String actor, String note) {
        if (marks <= 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = org(orgId);
            if (org.treasury > Long.MAX_VALUE - marks) return false;
            org.treasury += marks;
            append(org, "coin", kind, marks, org.treasury, actor, note);
        }
        onChange.run();
        return true;
    }

    /** Take exactly {@code marks} or nothing. False if the balance is short. */
    public boolean charge(String orgId, long marks, String kind, String actor, String note) {
        if (marks <= 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            if (org == null || org.treasury < marks) return false;
            org.treasury -= marks;
            append(org, "coin", kind, -marks, org.treasury, actor, note);
        }
        onChange.run();
        return true;
    }

    /** Mint tax: a credit that also counts toward the organization's lifetime tax. */
    public boolean collectTax(String orgId, long marks, String actor) {
        if (marks <= 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = org(orgId);
            if (org.treasury > Long.MAX_VALUE - marks) return false;
            org.treasury += marks;
            org.taxCollected += marks;
            append(org, "coin", "mint_tax", marks, org.treasury, actor, "Mint tax");
        }
        onChange.run();
        return true;
    }

    /** Append a non-coin ledger line (Renown shares the ledger). */
    public void record(String orgId, String currency, String kind, long delta, long balanceAfter,
                       String actor, String note) {
        synchronized (lock) {
            append(org(orgId), currency, kind, delta, balanceAfter, actor, note);
        }
        onChange.run();
    }

    // ---- Renown -------------------------------------------------------------

    /** The ledger id for Renown earned by players who are in no kingdom. */
    public static final String COMMONS = "commons";

    /**
     * One thing a kingdom can buy with Renown (renown_catalog.json).
     *
     * @param maxBuys      for a repeatable entry, how many times in all; 0 is no limit
     * @param costGrowth   the price is {@code cost} times this for every earlier purchase (2 doubles it); 1 keeps
     *                     one price
     * @param perWeek      how many times a week; 0 is no limit
     * @param honour       a short word shown beside the kingdom on {@code /renown top} once bought; null for none
     * @param prize        a purchase writes a prize line staff hand out and mark paid
     * @param refundOnFail when the first command fails, the Renown goes back and the purchase is undone. For a
     *                     command that decides whether the kingdom may have it (Charter's immunity and land)
     * @param check        a command run before anything is spent, which changes nothing; a 0 refuses the purchase.
     *                     Null for none
     */
    public record CatalogEntry(String key, String name, String description, long cost,
                               boolean repeatable, String requires, List<String> commands,
                               int maxBuys, int costGrowth, int perWeek, String honour, boolean prize,
                               boolean refundOnFail, String check) {
        public CatalogEntry {
            commands = commands == null ? List.of() : List.copyOf(commands);
            maxBuys = Math.max(0, maxBuys);
            costGrowth = Math.max(1, costGrowth);
            perWeek = Math.max(0, perWeek);
            honour = honour == null || honour.isBlank() ? null : honour.trim();
            check = check == null || check.isBlank() ? null : check.trim();
        }

        /** An entry with every field but a check. */
        public CatalogEntry(String key, String name, String description, long cost,
                            boolean repeatable, String requires, List<String> commands,
                            int maxBuys, int costGrowth, int perWeek, String honour, boolean prize,
                            boolean refundOnFail) {
            this(key, name, description, cost, repeatable, requires, commands, maxBuys, costGrowth, perWeek, honour,
                    prize, refundOnFail, null);
        }

        /** An entry as the catalogue had them before limits, growth and honours. */
        public CatalogEntry(String key, String name, String description, long cost,
                            boolean repeatable, String requires, List<String> commands) {
            this(key, name, description, cost, repeatable, requires, commands, 0, 1, 0, null, false, false, null);
        }

        /** The price after {@code bought} earlier purchases, saturating at {@link Long#MAX_VALUE}. */
        public long priceAfter(int bought) {
            long price = cost;
            for (int i = 0; i < bought && costGrowth > 1; i++) {
                if (price > Long.MAX_VALUE / costGrowth) return Long.MAX_VALUE;
                price *= costGrowth;
            }
            return price;
        }
    }

    public enum BuyStatus { OK, INSUFFICIENT, ALREADY_BOUGHT, REQUIRES_MISSING, UNKNOWN, MAXED, WEEK_LIMIT }

    /** What a purchase did: its status, the Renown it took (or would take) and a prize id (0 for none). */
    public record Purchase(BuyStatus status, long price, int prizeId) {}

    public long renown(String orgId) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            return org == null ? 0L : org.renown;
        }
    }

    public long renownLifetime(String orgId) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            return org == null ? 0L : org.renownLifetime;
        }
    }

    /** How many times a catalogue key has been bought. */
    public int bought(String orgId, String key) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            return org == null ? 0 : org.bought.getOrDefault(key, 0);
        }
    }

    /** Renown earned by play: counts toward lifetime. */
    public boolean creditRenown(String orgId, long amount, String kind, String actor, String note) {
        if (amount <= 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = org(orgId);
            if (org.renown > Long.MAX_VALUE - amount || org.renownLifetime > Long.MAX_VALUE - amount) return false;
            org.renown += amount;
            org.renownLifetime += amount;
            append(org, "renown", kind, amount, org.renown, actor, note);
        }
        onChange.run();
        return true;
    }

    /**
     * Admin adjustment. An add is not "earned" (a refund must not inflate the lifetime
     * ranking); a remove that would go negative is refused.
     */
    public boolean adjustRenown(String orgId, long delta, String actor) {
        if (delta == 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = org(orgId);
            if (delta < 0 && org.renown < -delta) return false;
            if (delta > 0 && org.renown > Long.MAX_VALUE - delta) return false;
            org.renown += delta;
            append(org, "renown", delta > 0 ? "admin_add" : "admin_remove", delta, org.renown, actor, "");
        }
        onChange.run();
        return true;
    }

    /** Renown a kingdom can still take from pledges in a week. */
    public long pledgeRoom(String orgId, long week, long cap) {
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            long used = org == null || org.pledgeWeek != week ? 0 : org.pledgedThisWeek;
            return Math.max(0, cap - used);
        }
    }

    /**
     * Renown a member pledged. The cap check and the credit are one step under the lock.
     * All or nothing, and like an admin add it does not count as earned, so a pledge
     * cannot move a kingdom up the lifetime ranking.
     *
     * @return false if the week does not have room for the whole amount
     */
    public boolean pledgeRenown(String orgId, long amount, long week, long cap, String actor) {
        if (amount <= 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = org(orgId);
            if (org.pledgeWeek != week) {
                org.pledgeWeek = week;
                org.pledgedThisWeek = 0;
            }
            if (amount > cap - org.pledgedThisWeek || org.renown > Long.MAX_VALUE - amount) return false;
            org.pledgedThisWeek += amount;
            org.renown += amount;
            append(org, "renown", "pledge", amount, org.renown, actor, "Valor pledge");
        }
        onChange.run();
        return true;
    }

    /** Undo a pledge that could not be saved: the Renown and the week's count come back off. */
    public boolean unpledgeRenown(String orgId, long amount, long week, String actor) {
        if (amount <= 0 || orgId == null || orgId.isBlank()) return false;
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            if (org == null || org.renown < amount) return false;
            org.renown -= amount;
            if (org.pledgeWeek == week) org.pledgedThisWeek = Math.max(0, org.pledgedThisWeek - amount);
            append(org, "renown", "pledge_undone", -amount, org.renown, actor, "not saved");
        }
        onChange.run();
        return true;
    }

    /**
     * Spend Renown on a catalogue entry: balance, once-only and prerequisite checks and
     * the deduction happen under one lock, so concurrent buys can never overspend.
     */
    public BuyStatus buy(String orgId, CatalogEntry entry, String actor) {
        return buy(orgId, entry, actor, Math.floorDiv(clock.getAsLong(), 86_400_000L)).status();
    }

    /**
     * As {@link #buy(String, CatalogEntry, String)}, with the limits a catalogue entry can carry: a ceiling on
     * buys, a price that grows with each one, a weekly limit (weeks as {@link ShopLimits#week}) and a prize line.
     * {@code today} is the epoch day in the server's zone.
     */
    public Purchase buy(String orgId, CatalogEntry entry, String actor, long today) {
        if (entry == null || orgId == null || orgId.isBlank()) return new Purchase(BuyStatus.UNKNOWN, 0, 0);
        Purchase result;
        synchronized (lock) {
            Org org = org(orgId);
            int have = org.bought.getOrDefault(entry.key(), 0);
            long week = ShopLimits.week(today);
            int thisWeek = weekCount(org, entry.key(), week);
            long price = entry.priceAfter(have);
            if (!entry.repeatable() && have > 0) {
                result = new Purchase(BuyStatus.ALREADY_BOUGHT, 0, 0);
            } else if (entry.maxBuys() > 0 && have >= entry.maxBuys()) {
                result = new Purchase(BuyStatus.MAXED, 0, 0);
            } else if (entry.requires() != null && !entry.requires().isBlank()
                    && org.bought.getOrDefault(entry.requires(), 0) <= 0) {
                result = new Purchase(BuyStatus.REQUIRES_MISSING, 0, 0);
            } else if (entry.perWeek() > 0 && thisWeek >= entry.perWeek()) {
                result = new Purchase(BuyStatus.WEEK_LIMIT, 0, 0);
            } else if (org.renown < price) {
                result = new Purchase(BuyStatus.INSUFFICIENT, price, 0);
            } else {
                org.renown -= price;
                org.bought.merge(entry.key(), 1, Integer::sum);
                org.buyWeek.put(entry.key(), week);
                org.boughtThisWeek.put(entry.key(), thisWeek + 1);
                int prizeId = 0;
                if (entry.prize()) {
                    Prize p = new Prize();
                    p.id = prizeId = ++state.lastPrize;
                    p.at = clock.getAsLong();
                    p.key = entry.key();
                    p.buyer = actor;
                    org.prizes.add(p);
                }
                append(org, "renown", "purchase", -price, org.renown, actor, entry.key());
                result = new Purchase(BuyStatus.OK, price, prizeId);
            }
        }
        if (result.status() == BuyStatus.OK) onChange.run();
        return result;
    }

    /**
     * Undo a purchase whose command refused it: the Renown back, one fewer bought (and this week), and its prize
     * line gone. The ledger keeps both lines. False if there is nothing to undo.
     */
    public boolean refund(String orgId, CatalogEntry entry, Purchase purchase, String actor, long today) {
        if (entry == null || purchase == null || purchase.status() != BuyStatus.OK || orgId == null) return false;
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            if (org == null || org.bought.getOrDefault(entry.key(), 0) <= 0) return false;
            if (org.renown > Long.MAX_VALUE - purchase.price()) return false;
            org.renown += purchase.price();
            int left = org.bought.get(entry.key()) - 1;
            if (left <= 0) org.bought.remove(entry.key());
            else org.bought.put(entry.key(), left);
            int thisWeek = weekCount(org, entry.key(), ShopLimits.week(today));
            if (thisWeek > 0) org.boughtThisWeek.put(entry.key(), thisWeek - 1);
            if (purchase.prizeId() > 0) org.prizes.removeIf(p -> p.id == purchase.prizeId());
            append(org, "renown", "refund", purchase.price(), org.renown, actor, entry.key());
        }
        onChange.run();
        return true;
    }

    /** How many more times a kingdom can buy the entry this week; {@link Integer#MAX_VALUE} with no limit. */
    public int leftThisWeek(String orgId, CatalogEntry entry, long today) {
        if (entry.perWeek() <= 0) return Integer.MAX_VALUE;
        synchronized (lock) {
            Org org = state.orgs.get(key(orgId));
            int used = org == null ? 0 : weekCount(org, entry.key(), ShopLimits.week(today));
            return Math.max(0, entry.perWeek() - used);
        }
    }

    /** The price the kingdom would pay for the entry now. */
    public long priceFor(String orgId, CatalogEntry entry) {
        return entry.priceAfter(bought(orgId, entry.key()));
    }

    /** The honours a kingdom holds, in catalogue order. */
    public List<String> honours(String orgId, List<CatalogEntry> catalog) {
        List<String> out = new ArrayList<>();
        for (CatalogEntry e : catalog) if (e.honour() != null && bought(orgId, e.key()) > 0) out.add(e.honour());
        return out;
    }

    /** Every prize not yet paid, oldest first. */
    public List<PrizeRow> openPrizes() {
        List<PrizeRow> out = new ArrayList<>();
        synchronized (lock) {
            for (Map.Entry<String, Org> e : state.orgs.entrySet()) {
                for (Prize p : e.getValue().prizes) if (!p.paid) out.add(new PrizeRow(e.getKey(), p));
            }
        }
        out.sort(java.util.Comparator.comparingInt(r -> r.prize().id));
        return out;
    }

    /** Mark a prize handed out. Null when there is no such prize; the row, already paid, when it was paid before. */
    public PrizeRow markPaid(int id, String staff) {
        PrizeRow row = null;
        boolean changed = false;
        synchronized (lock) {
            for (Map.Entry<String, Org> e : state.orgs.entrySet()) {
                for (Prize p : e.getValue().prizes) {
                    if (p.id != id) continue;
                    if (!p.paid) {
                        p.paid = true;
                        p.paidBy = staff;
                        p.paidAt = clock.getAsLong();
                        changed = true;
                    }
                    row = new PrizeRow(e.getKey(), p);
                }
            }
        }
        if (changed) onChange.run();
        return row;
    }

    private static int weekCount(Org org, String key, long week) {
        Long at = org.buyWeek.get(key);
        return at != null && at == week ? org.boughtThisWeek.getOrDefault(key, 0) : 0;
    }

    // ---- internals ----------------------------------------------------------

    private Org org(String orgId) {
        return state.orgs.computeIfAbsent(key(orgId), k -> new Org());
    }

    private void append(Org org, String currency, String kind, long delta, long after,
                        String actor, String note) {
        Entry e = new Entry();
        e.at = clock.getAsLong();
        e.currency = currency;
        e.kind = kind;
        e.delta = delta;
        e.balanceAfter = after;
        e.actor = actor;
        e.note = note;
        org.ledger.add(e);
        while (org.ledger.size() > LEDGER_LIMIT) org.ledger.remove(0);
    }

    private static String key(String orgId) {
        return orgId == null ? "" : orgId.toLowerCase(Locale.ROOT);
    }
}
