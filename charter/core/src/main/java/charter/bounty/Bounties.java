package charter.bounty;

import charter.api.Coin;
import charter.config.Knobs;
import charter.history.HistoryEvent;
import charter.id.PlayerId;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The rules of the bounty board (docs/2026-11-08-bounty-system.md): the cap, a claim, survival, running out, and coin
 * that has to wait for a bank. Nobody chooses these changes, so the kill hook and the host's tick call them and record the
 * events as the system's.
 *
 * <p>Escrow leaves only here. Whatever is owed and refused by a bank goes on {@link BountyBook#owed} and is tried again
 * every pass, so a payment is neither lost nor made twice. {@link #balanced} says the ledger adds up.
 */
public final class Bounties {

    /** Reasons passed to the payment port. */
    public static final String POST_REASON = "bounty_post";
    public static final String CLAIM_REASON = "bounty_claim";
    public static final String PAY_REASON = "bounty_pay";
    public static final String KEPT_REASON = "bounty_kept";
    public static final String REFUND_REASON = "bounty_refund";

    /** What an owed payment is for. */
    public static final String KIND_HUNTER = "hunter";
    public static final String KIND_KEPT = "kept";
    public static final String KIND_REFUND = "refund";

    private Bounties() {
    }

    // ---- questions ----

    /**
     * The most anyone may post on this player now: {@code bountyCapPercent} of their own bank, rounded down to a whole
     * Sovereign. A kingdom vault never counts.
     */
    public static long most(CharterState state, Knobs knobs, PlayerId target) {
        long raw = share(state.payment.balanceOfPlayer(target.value()), knobs.bountyCapPercent);
        return raw - raw % Coin.MARKS_PER_SOVEREIGN;
    }

    /** What a claim may take from the target right now: the cap share of their bank, to the Mark. */
    public static long claimable(CharterState state, Knobs knobs, PlayerId target) {
        return share(state.payment.balanceOfPlayer(target.value()), knobs.bountyCapPercent);
    }

    private static long share(long bank, int percent) {
        if (bank <= 0 || percent <= 0) return 0;
        int p = Math.min(100, percent);
        return bank / 100 * p + bank % 100 * p / 100;
    }

    /** The posting fee on a bounty of this size, rounded up to the next Mark. */
    public static long fee(Knobs knobs, long marks) {
        if (marks <= 0 || knobs.bountyFeePercent <= 0) return 0;
        int p = Math.min(100, knobs.bountyFeePercent);
        long whole = marks / 100 * p;
        long rest = marks % 100 * p;
        return whole + rest / 100 + (rest % 100 == 0 ? 0 : 1);
    }

    /** Wall milliseconds before a new bounty may go on this player, 0 when it may. */
    public static long coolingLeft(BountyBook book, Knobs knobs, PlayerId target, long wall) {
        Long at = book.claimedAt.get(target);
        return at == null ? 0 : Math.max(0, at + Durations.days(knobs.bountyCooldownDays) - wall);
    }

    /** Wall milliseconds left before this bounty runs out. */
    public static long windowLeft(Bounty b, Knobs knobs, long wall) {
        return Math.max(0, b.postedAt + Durations.days(knobs.bountyWindowDays) + b.restMillis - wall);
    }

    /** Active milliseconds the target still needs to survive this bounty. */
    public static long surviveLeft(Bounty b, Knobs knobs) {
        return Math.max(0, Durations.minutes(knobs.bountySurviveMinutes) - b.activeMillis);
    }

    /** True when every Mark that came in is held, owed or delivered. */
    public static boolean balanced(BountyBook book) {
        for (Bounty b : book.open) {
            if (b.marks < 0 || b.activeMillis < 0) return false;
        }
        for (BountyBook.Owed o : book.owed) {
            if (o.marks <= 0) return false;
        }
        return book.posted + book.taken == book.held() + book.owedTotal() + book.paid + book.kept + book.refunded;
    }

    /**
     * The middle of the {@code grid} square a block coordinate lies in: what the Hunter's Compass points at, so it shows
     * the way and never the doorway.
     */
    public static int rough(int coordinate, int grid) {
        int g = Math.max(1, grid);
        return Math.floorDiv(coordinate, g) * g + g / 2;
    }

    // ---- a claim ----

    /**
     * A player killed a player. Claims the bounty on the victim when there is one, the board is open, and the victim holds
     * coin: the target pays the hunter the lesser of the bounty and the cap share of their bank, and the poster gets the
     * whole escrow back. A target with no coin pays nothing and the bounty stays up. The host has already ruled out an idle
     * victim and a death at no player's hand.
     */
    public static List<HistoryEvent> kill(CharterState state, Knobs knobs, long wall, PlayerId killer, PlayerId victim) {
        if (!knobs.bountyEnabled || killer == null || killer.equals(victim)) return List.of();
        // A kingdom mate's kill or capture claims nothing (owner, 2026-11-13): the bounty stands, no claim is used up.
        if (sameKingdom(state, killer, victim)) return List.of();
        // The war week's rest day: nobody collects a head (normal PvP goes on).
        if (charter.season.WarWeek.restDay(knobs, wall)) return List.of();
        BountyBook book = state.bounties;
        Bounty b = book.on(victim).orElse(null);
        if (b == null) return List.of();
        long pay = Math.min(b.marks, claimable(state, knobs, victim));
        if (pay <= 0 || !state.payment.chargePlayer(victim.value(), pay, CLAIM_REASON)) return List.of();
        book.taken += pay;
        deliver(state, killer, pay, KIND_HUNTER);
        long back = b.marks;
        b.marks = 0;
        book.open.remove(b);
        deliver(state, b.poster, back, KIND_REFUND);
        book.claimedAt.put(victim, wall);
        book.touched();
        return List.of(new BountyEvents.BountyClaimed(wall, b.id, victim, killer, b.poster, pay, back));
    }

    /**
     * Whether the two belong to the same kingdom, compared at the top: then the one cannot collect a bounty on the other.
     * With friendly fire on, mates could otherwise clear an enemy's bounty between them and keep the coin in the kingdom.
     */
    public static boolean sameKingdom(CharterState state, PlayerId a, PlayerId b) {
        var ma = state.membership(a);
        var mb = state.membership(b);
        return ma.isPresent() && mb.isPresent() && state.root(ma.get().org()).equals(state.root(mb.get().org()));
    }

    // ---- the pass ----

    /**
     * Adds {@code dt} of active time to the bounties on these players (online, not idle, outside the spawn safe zone), then
     * ends the bounties whose target lived out the clock or whose window closed, and delivers what is owed. Runs with the
     * board switched off too, so coin always finds its way home; only the survival clock stops while it is shut.
     */
    public static List<HistoryEvent> tick(CharterState state, Knobs knobs, long wall, Set<PlayerId> active, long dt) {
        BountyBook book = state.bounties;
        List<HistoryEvent> events = new ArrayList<>();
        if (!book.owed.isEmpty()) settle(state);
        if (!book.claimedAt.isEmpty() && book.claimedAt.values().removeIf(at -> wall - at >= Durations.days(knobs.bountyCooldownDays))) {
            book.touched();
        }
        if (book.open.isEmpty()) return events;
        long need = Durations.minutes(knobs.bountySurviveMinutes);
        boolean rest = charter.season.WarWeek.restDay(knobs, wall);
        for (Bounty b : List.copyOf(book.open)) {
            if (rest) {
                // The rest day stops both clocks: the target's survival and the bounty's window.
                if (dt > 0) {
                    b.restMillis += dt;
                    book.touched();
                }
                continue;
            }
            if (knobs.bountyEnabled && dt > 0 && active.contains(b.target)) {
                b.activeMillis += dt;
                book.touched();
            }
            if (knobs.bountyEnabled && b.activeMillis >= need) {
                long kept = b.marks / 2;
                long back = b.marks - kept;
                end(state, b);
                deliver(state, b.target, kept, KIND_KEPT);
                deliver(state, b.poster, back, KIND_REFUND);
                events.add(new BountyEvents.BountySurvived(wall, b.id, b.target, b.poster, kept, back));
            } else if (windowLeft(b, knobs, wall) == 0) {
                long back = b.marks;
                end(state, b);
                deliver(state, b.poster, back, KIND_REFUND);
                events.add(new BountyEvents.BountyExpired(wall, b.id, b.target, b.poster, back));
            }
        }
        return events;
    }

    /** An operator takes the bounty off: the poster gets the whole escrow back. The fee stays gone. */
    public static List<HistoryEvent> cancel(CharterState state, Bounty b, long wall) {
        long back = b.marks;
        end(state, b);
        deliver(state, b.poster, back, KIND_REFUND);
        return List.of(new BountyEvents.BountyCancelled(wall, b.id, b.target, b.poster, back));
    }

    private static void end(CharterState state, Bounty b) {
        b.marks = 0;
        state.bounties.open.remove(b);
        state.bounties.touched();
    }

    /** Pays a player now, or puts it on the owed list when their bank will not take it. Escrow has already let go of it. */
    private static void deliver(CharterState state, PlayerId to, long marks, String kind) {
        if (marks <= 0) return;
        BountyBook book = state.bounties;
        book.touched();
        if (state.payment.creditPlayer(to.value(), marks, reasonFor(kind))) count(book, marks, kind);
        else book.owed.add(new BountyBook.Owed(to, marks, kind));
    }

    /** Tries every owed payment again, in order. */
    private static void settle(CharterState state) {
        BountyBook book = state.bounties;
        for (BountyBook.Owed o : List.copyOf(book.owed)) {
            if (!state.payment.creditPlayer(o.player.value(), o.marks, reasonFor(o.kind))) continue;
            book.owed.remove(o);
            count(book, o.marks, o.kind);
            book.touched();
        }
    }

    private static void count(BountyBook book, long marks, String kind) {
        switch (kind) {
            case KIND_HUNTER -> book.paid += marks;
            case KIND_KEPT -> book.kept += marks;
            default -> book.refunded += marks;
        }
    }

    private static String reasonFor(String kind) {
        return switch (kind) {
            case KIND_HUNTER -> PAY_REASON;
            case KIND_KEPT -> KEPT_REASON;
            default -> REFUND_REASON;
        };
    }
}
