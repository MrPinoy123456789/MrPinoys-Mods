package chartercurrency.core;

import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * A voluntary pledge: a player turns their Valor into their kingdom's Renown, one for one.
 *
 * <p>This is not a currency exchange, and it lives outside {@link EconomyService} on
 * purpose: Valor leaves one account and Renown is written to one ledger, and nothing ever
 * goes the other way.
 *
 * <p>The Valor being pledged already made its Renown when it was earned, so a pledge
 * counts it twice. That is the point of the weekly cap: it bounds the second count per
 * kingdom, however many members it has. The cap, earn time Renown and the player's daily
 * Renown cap do not touch each other. Earned Renown neither fills the week nor is held
 * back by it, and a pledge uses none of the player's daily cap.
 *
 * <p>Pledged Renown is spendable balance and does not count toward lifetime Renown, so
 * {@code /renown top} still ranks what kingdoms earned by play. The probation rule still
 * applies: a player who has just arrived cannot carry a hoard of Valor in with them.
 */
public final class Pledge {

    public enum Status {
        OK,
        /** {@code pledge.weeklyCap} is 0. */
        CLOSED,
        NO_KINGDOM,
        BAD_AMOUNT,
        /** The player has not been in the kingdom for the probation days. */
        PROBATION,
        /** The kingdom has less room left this week than this pledge. */
        WEEK_FULL,
        NOT_ENOUGH_VALOR
    }

    /**
     * @param status   what happened
     * @param amount   the amount asked for
     * @param roomLeft Renown the kingdom can still take this week, after this pledge
     * @param probationDaysLeft whole days left, when {@code status} is PROBATION
     */
    public record Result(Status status, long amount, long roomLeft, int probationDaysLeft) {
        public boolean ok() {
            return status == Status.OK;
        }
    }

    private static final long DAY_MS = 86_400_000L;

    private final PlayerBook book;
    private final EconomyService economy;
    private final Treasury treasury;
    private final Currency valor;
    private final LongSupplier clock;
    private final LongSupplier weeklyCap;
    private final IntSupplier probationDays;

    public Pledge(PlayerBook book, EconomyService economy, Treasury treasury, Currency valor,
                  LongSupplier clock, LongSupplier weeklyCap, IntSupplier probationDays) {
        this.book = book;
        this.economy = economy;
        this.treasury = treasury;
        this.valor = valor;
        this.clock = clock;
        this.weeklyCap = weeklyCap;
        this.probationDays = probationDays;
    }

    /** Renown a kingdom can still take this week. */
    public long roomLeft(String kingdomId, long today) {
        return treasury.pledgeRoom(kingdomId, ShopLimits.week(today), weeklyCap.getAsLong());
    }

    /** What {@link #pledge} would answer, with nothing changed but the probation clock. */
    public Result check(UUID player, String kingdomId, long amount, long today) {
        Result refused = refusal(player, kingdomId, amount, today);
        if (refused != null) return refused;
        if (economy.getBalance(player, valor) < amount) {
            return new Result(Status.NOT_ENOUGH_VALOR, amount, roomLeft(kingdomId, today), 0);
        }
        return new Result(Status.OK, amount, roomLeft(kingdomId, today) - amount, 0);
    }

    /** Take the player's Valor and credit their kingdom, all or nothing. */
    public Result pledge(UUID player, String playerName, String kingdomId, long amount, long today) {
        Result checked = check(player, kingdomId, amount, today);
        if (!checked.ok()) return checked;
        if (!economy.withdraw(player, valor, amount).ok()) {
            return new Result(Status.NOT_ENOUGH_VALOR, amount, roomLeft(kingdomId, today), 0);
        }
        if (!treasury.pledgeRenown(kingdomId, amount, ShopLimits.week(today), weeklyCap.getAsLong(), playerName)) {
            economy.refund(player, Map.of(valor, amount));
            return new Result(Status.WEEK_FULL, amount, roomLeft(kingdomId, today), 0);
        }
        return new Result(Status.OK, amount, roomLeft(kingdomId, today), 0);
    }

    /**
     * Credit a kingdom for Valor already paid, which is how a shop listing pledges: the
     * listing took the price, so charging here would take it twice. A refusal leaves it
     * to the shop to give the price back.
     */
    public Result credit(UUID player, String playerName, String kingdomId, long amount, long today) {
        Result refused = refusal(player, kingdomId, amount, today);
        if (refused != null) return refused;
        if (!treasury.pledgeRenown(kingdomId, amount, ShopLimits.week(today), weeklyCap.getAsLong(), playerName)) {
            return new Result(Status.WEEK_FULL, amount, roomLeft(kingdomId, today), 0);
        }
        return new Result(Status.OK, amount, roomLeft(kingdomId, today), 0);
    }

    /** Every refusal that does not depend on who is paying, or null when there is none. */
    private Result refusal(UUID player, String kingdomId, long amount, long today) {
        if (weeklyCap.getAsLong() <= 0) return new Result(Status.CLOSED, amount, 0, 0);
        if (kingdomId == null || kingdomId.isBlank()) return new Result(Status.NO_KINGDOM, amount, 0, 0);
        if (amount <= 0) return new Result(Status.BAD_AMOUNT, amount, roomLeft(kingdomId, today), 0);

        int left = probationLeft(player, kingdomId);
        if (left > 0) return new Result(Status.PROBATION, amount, roomLeft(kingdomId, today), left);

        long room = roomLeft(kingdomId, today);
        if (amount > room) return new Result(Status.WEEK_FULL, amount, room, 0);
        return null;
    }

    /** Whole days until this player's Renown counts for this kingdom; 0 when it does. */
    private int probationLeft(UUID player, String kingdomId) {
        long now = clock.getAsLong();
        long probationMs = (long) probationDays.getAsInt() * DAY_MS;
        int left;
        synchronized (book.monitor()) {
            PlayerBook.Player p = book.player(player);
            PlayerBook.seenIn(p, kingdomId, now);
            long served = now - p.kingdomSince;
            left = served >= probationMs ? 0
                    : (int) Math.max(1, (probationMs - served + DAY_MS - 1) / DAY_MS);
        }
        book.changed();
        return left;
    }
}
