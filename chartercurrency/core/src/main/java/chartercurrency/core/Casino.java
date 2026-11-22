package chartercurrency.core;

import java.util.UUID;

/**
 * The casino's money rules, with no Minecraft in sight (owner, 2026-11-22).
 *
 * <ul>
 *   <li>The cage sells and buys {@link CurrencyRegistry#CHIPS} at one Gold Sovereign (64 Marks) each, both ways.</li>
 *   <li>A bet is taken whole from Play chips when the player holds enough, otherwise whole from Chips.</li>
 *   <li>Play chips bet exactly as Chips do, but can never be cashed (owner, 2026-11-22: "the play chip is just
 *       currency that can only be used to bet"). A bet is spent whichever it came from, and whatever it returns,
 *       a win or a push, is paid in Chips.</li>
 * </ul>
 *
 * <p>Every step that moves two balances undoes the first if the second fails, so a buy or a cash either happens
 * whole or changes nothing.
 */
public final class Casino {

    private Casino() {}

    /** Marks of coin one chip costs at the cage, and pays back. Fixed: the rate is the owner's, not a setting. */
    public static final long MARKS_PER_CHIP = 64;

    /** A bet taken: which chips it came from and how many. */
    public record Bet(Currency currency, long chips) {
        public boolean play() {
            return currency.id().equals(CurrencyRegistry.PLAY_CHIPS.id());
        }
    }

    /** What a settled bet pays: Play chips back, and Chips. */
    public record Payout(long playBack, long chips) {
        public long total() {
            return playBack + chips;
        }
    }

    /** The Marks a number of chips costs, or -1 if it would overflow or is not positive. */
    public static long marksFor(long chips) {
        if (chips <= 0) return -1;
        try {
            return Math.multiplyExact(chips, MARKS_PER_CHIP);
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    /** Buys chips with banked coin. */
    public static TxResult buy(EconomyService economy, Currency coin, UUID player, long chips) {
        long marks = marksFor(chips);
        if (marks < 0) return new TxResult(TxStatus.INVALID_AMOUNT, CurrencyRegistry.CHIPS, chips, 0, 0);
        TxResult paid = economy.withdraw(player, coin, marks);
        if (!paid.ok()) return paid;
        TxResult got = economy.deposit(player, CurrencyRegistry.CHIPS, chips);
        if (!got.ok()) economy.deposit(player, coin, marks);
        return got;
    }

    /** Cashes chips back into banked coin. Play chips can never be cashed. */
    public static TxResult cash(EconomyService economy, Currency coin, UUID player, long chips) {
        long marks = marksFor(chips);
        if (marks < 0) return new TxResult(TxStatus.INVALID_AMOUNT, CurrencyRegistry.CHIPS, chips, 0, 0);
        TxResult taken = economy.withdraw(player, CurrencyRegistry.CHIPS, chips);
        if (!taken.ok()) return taken;
        TxResult got = economy.deposit(player, coin, marks);
        if (!got.ok()) economy.deposit(player, CurrencyRegistry.CHIPS, chips);
        return got;
    }

    /** Takes a bet: whole from Play chips when the player holds enough, else whole from Chips. Null if neither. */
    public static Bet stake(EconomyService economy, UUID player, long chips) {
        if (chips <= 0) return null;
        if (economy.getBalance(player, CurrencyRegistry.PLAY_CHIPS) >= chips
                && economy.withdraw(player, CurrencyRegistry.PLAY_CHIPS, chips).ok()) {
            return new Bet(CurrencyRegistry.PLAY_CHIPS, chips);
        }
        if (economy.withdraw(player, CurrencyRegistry.CHIPS, chips).ok()) {
            return new Bet(CurrencyRegistry.CHIPS, chips);
        }
        return null;
    }

    /** What a bet returns: always Chips, whichever chips paid it. A gross of 0 is a loss. */
    public static Payout split(Bet bet, long gross) {
        return new Payout(0, Math.max(0, gross));
    }

    /** Gives a bet back in the chips that paid it, for a hand that could not be finished. */
    public static boolean refund(EconomyService economy, UUID player, Bet bet) {
        if (bet.chips() <= 0) return true;
        return economy.deposit(player, bet.currency(), bet.chips()).ok();
    }

    /** Pays a settled bet. False only if a deposit was refused (an overflowing balance). */
    public static boolean settle(EconomyService economy, UUID player, Bet bet, long gross) {
        Payout p = split(bet, gross);
        boolean ok = true;
        if (p.playBack() > 0) ok &= economy.deposit(player, CurrencyRegistry.PLAY_CHIPS, p.playBack()).ok();
        if (p.chips() > 0) ok &= economy.deposit(player, CurrencyRegistry.CHIPS, p.chips()).ok();
        return ok;
    }
}
