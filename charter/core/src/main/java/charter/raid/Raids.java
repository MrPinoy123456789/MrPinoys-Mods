package charter.raid;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.guild.Guild;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.org.Organization;
import charter.org.PlayerRecord;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The rules of mercenary raids (docs/2026-11-07-mercenary-raids-study.md, owner decisions 2026-11-07): who may blow the
 * horn on whom, the caps on what leaves a chest, and how a raid ends. Defenders need not be online and there is no
 * notice by default; the shield, the cooldowns, the caps and the Writ are what keep it fair.
 *
 * <p>Coin moves only here: the Writ leaves the raider's wallet at the horn ({@link charter.raid.actions.StartRaid}) and
 * comes back on a clean escape, or goes to the kingdom's treasury on any other end. A refund a wallet refuses is kept
 * and tried again each pass, so it is neither lost nor paid twice.
 */
public final class Raids {

    /** Reasons passed to the payment port. */
    public static final String WRIT_REASON = "raid_writ";
    public static final String REFUND_REASON = "raid_writ_back";
    public static final String FORFEIT_REASON = "raid_writ_forfeit";

    /** How a raid ends. Only a clean escape, or a server stopping, keeps the loot and the Writ. */
    public enum End {
        ESCAPED("got away", true),
        CAUGHT("was killed", false),
        ARRESTED("was arrested", false),
        TRAPPED("ran out of time", false),
        LOGGED_OUT("logged out", false),
        FLED("vanished", false),
        STOPPED("kept the loot when the server closed", true);

        public final String words;
        public final boolean keeps;

        End(String words, boolean keeps) {
            this.words = words;
            this.keeps = keeps;
        }

        /** Whether the stolen items are taken back off the raider and dropped where they stand (a death drops them anyway). */
        public boolean dropsLoot() {
            return !keeps;
        }
    }

    private Raids() {
    }

    // ---- who may raid whom ----

    /** Wall milliseconds until this mercenary may raid, 0 when they may. */
    public static long tenureLeft(PlayerRecord record, Knobs knobs, long wall) {
        long need = Durations.hours(knobs.raidMinMercHours);
        if (need == 0) return 0;
        if (record.firstSeen <= 0 || record.mercSince <= 0) return need;
        return Math.max(0, Math.max(record.firstSeen, record.mercSince) + need - wall);
    }

    /** The kingdom whose land this is: the top of the claim owner's tree. */
    public static OrgId kingdomOf(CharterState state, OrgId owner) {
        return owner == null ? null : state.root(owner);
    }

    /** Why this mercenary may not blow the horn on this kingdom now, or null when they may. */
    public static Reason startProblem(CharterState state, Knobs knobs, long wall, PlayerId raider, OrgId kingdom) {
        if (!knobs.raidEnabled) return RaidReasons.SHUT;
        if (!Guild.mercenary(state, raider)) return RaidReasons.NOT_A_MERC;
        RaidBook book = state.raids;
        if (book.of(raider).isPresent()) return RaidReasons.ALREADY;
        Organization org = kingdom == null ? null : state.org(kingdom).orElse(null);
        if (org == null || !org.isTopLevel() || org.npc || org.adminKingdom) return RaidReasons.NOT_RAIDABLE;
        PlayerRecord record = state.player(raider);
        if (tenureLeft(record, knobs, wall) > 0) return RaidReasons.TOO_NEW;
        if (kingdom.equals(record.formerKingdom) && wall - record.mercSince < Durations.days(knobs.raidFormerMemberDays)) {
            return RaidReasons.FORMER_MEMBER;
        }
        long grace = Durations.days(knobs.raidNewKeepGraceDays);
        for (Core core : state.coresOf(kingdom)) {
            if (core.isKeep() && wall - core.placedAt < grace) return RaidReasons.NEW_KEEP;
        }
        if (book.shieldUntil(kingdom) > wall) return RaidReasons.SHIELDED;
        if (book.on(kingdom).isPresent()) return RaidReasons.BUSY_TARGET;
        Long last = book.lastRaid.get(raider);
        if (last != null && wall - last < Durations.hours(knobs.raidPerRaiderHours)) return RaidReasons.RESTING;
        long struck = book.lastStruck(raider, kingdom);
        if (struck > 0 && wall - struck < Durations.days(knobs.raidSameTargetDays)) return RaidReasons.SAME_TARGET;
        if (!(state.payment instanceof charter.api.NoPayment) && knobs.raidWritMarks > 0
                && state.payment.balanceOfPlayer(raider.value()) < knobs.raidWritMarks) return RaidReasons.NO_WRIT;
        return null;
    }

    // ---- the caps ----

    /**
     * Why taking these items would break a cap, or null when they fit. {@code counts} and {@code stacks} are by ledger key
     * ({@link #keyOf}), so a coin and a plain nugget of the same metal are told apart.
     */
    public static Reason wouldBreak(Raid raid, Knobs knobs, long wall, Map<String, Long> counts, Map<String, Integer> stacks) {
        if (!raid.open(wall)) return RaidReasons.NOT_OPEN;
        long coin = raid.coinMarks;
        long power = raid.power;
        Map<String, Long> after = new java.util.LinkedHashMap<>(raid.taken);
        Map<String, Integer> sizes = new java.util.LinkedHashMap<>(raid.stacks);
        for (Map.Entry<String, Long> e : counts.entrySet()) {
            String key = e.getKey();
            long n = e.getValue();
            if (n <= 0) continue;
            String id = itemOf(key);
            if (RaidLoot.boxed(id)) return RaidReasons.BOXED;
            coin += RaidLoot.marksEach(id, coinOf(key)) * n;
            power += (long) RaidLoot.powerEach(id) * n;
            after.merge(key, n, Long::sum);
            sizes.putIfAbsent(key, stacks.getOrDefault(key, 64));
        }
        if (coin > knobs.raidMaxCoinMarks) return RaidReasons.FULL_COIN;
        if (power > knobs.raidMaxPowerItems) return RaidReasons.FULL_POWER;
        if (RaidLoot.slots(after, sizes) > knobs.raidMaxSlots) return RaidReasons.FULL_SLOTS;
        return null;
    }

    /** Adds items that passed {@link #wouldBreak} to the raid's ledger, by ledger key. Saved with the world: no coin moves. */
    public static void take(Raid raid, Map<String, Long> counts, Map<String, Integer> stacks) {
        for (Map.Entry<String, Long> e : counts.entrySet()) {
            String key = e.getKey();
            long n = e.getValue();
            if (n <= 0) continue;
            String id = itemOf(key);
            raid.taken.merge(key, n, Long::sum);
            raid.stacks.putIfAbsent(key, stacks.getOrDefault(key, 64));
            raid.coinMarks += RaidLoot.marksEach(id, coinOf(key)) * n;
            raid.power += (int) (RaidLoot.powerEach(id) * n);
        }
    }

    /** A coin is ledgered apart from a plain nugget of its metal: {@code minecraft:gold_nugget#gold}. */
    public static String keyOf(String itemId, String coinDenomination) {
        return coinDenomination == null ? itemId : itemId + "#" + coinDenomination;
    }

    /** The item id of a ledger key. */
    public static String itemOf(String key) {
        int hash = key.indexOf('#');
        return hash < 0 ? key : key.substring(0, hash);
    }

    /** The coin denomination of a ledger key, or null for a plain item. */
    public static String coinOf(String key) {
        int hash = key.indexOf('#');
        return hash < 0 ? null : key.substring(hash + 1);
    }

    // ---- the end ----

    /** Ends a raid: the shield goes up, the Writ is settled, Honour moves. The host drops the loot first when it must. */
    public static List<HistoryEvent> end(CharterState state, Knobs knobs, Raid raid, End how, long wall) {
        RaidBook book = state.raids;
        if (!book.raids.remove(raid)) return List.of();
        long shieldHours = raid.tookAnything() ? knobs.raidShieldHours : knobs.raidEmptyShieldHours;
        book.shield(raid.kingdom, Math.max(book.shieldUntil(raid.kingdom), wall + Durations.hours(shieldHours)));
        if (raid.writ > 0) {
            if (how.keeps) {
                if (!state.payment.creditPlayer(raid.raider.value(), raid.writ, REFUND_REASON)) {
                    book.owed.add(new RaidBook.Owed(raid.raider, raid.writ));
                }
            } else {
                state.payment.credit(raid.kingdom.toString(), raid.writ, FORFEIT_REASON);
            }
        }
        if (!how.keeps && knobs.raidHonourOnCapture != 0) {
            PlayerRecord record = state.player(raid.raider);
            record.honour = Math.max(0, record.honour + knobs.raidHonourOnCapture);
        }
        book.touched();
        return List.of(new RaidEvents.RaidEnded(wall, raid.id, raid.raider, raid.kingdom, how.words, how.keeps, raid.slots(),
                raid.coinMarks, raid.power, raid.writ));
    }

    /**
     * The sim's raid pass: Writ refunds owed are tried again, and a raid long past its window that the host never saw end
     * (no position to judge it by) ends as run out of time, so a raid cannot hang forever.
     */
    public static List<HistoryEvent> pass(CharterState state, Knobs knobs, long wall) {
        RaidBook book = state.raids;
        for (RaidBook.Owed o : List.copyOf(book.owed)) {
            if (state.payment.creditPlayer(o.raider().value(), o.marks(), REFUND_REASON)) {
                book.owed.remove(o);
                book.touched();
            }
        }
        List<HistoryEvent> events = new ArrayList<>();
        for (Raid raid : List.copyOf(book.raids)) {
            if (wall >= raid.endsAt + Durations.minutes(5)) events.addAll(end(state, knobs, raid, End.TRAPPED, wall));
        }
        return events;
    }
}
