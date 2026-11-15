package chartercurrency.core;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * The purchase transaction, section 18, with the inventory abstracted to two things:
 * a number saying how much room there is, and a callback that hands over the goods.
 *
 * <p>That abstraction is what lets the rollback path be tested. The dangerous case in
 * a shop is not the happy path, it is the purchase that charges a player and then
 * fails to deliver -- and that case is almost impossible to provoke deliberately
 * inside a running server. Here it is a callback that returns false.
 *
 * <p>The ordering is the spec's, and the reason for it is that money is recoverable
 * and items are not: the charge happens last of the two irreversible steps, after
 * space has already been proven, and if delivery still fails the money goes back.
 *
 * <p>A command listing turns part of that round. A console command cannot be taken back
 * and cannot be tried without doing it, so it runs after the charge and before any item,
 * and a command that fails or throws gives the whole price back. The limit counter moves
 * only on a purchase that stands, so a refund does not use one up.
 */
public final class Shop {

    private Shop() {}

    /** Hands the goods over. Returns false if the items could not be given. */
    @FunctionalInterface
    public interface Delivery {
        boolean give(String itemId, int quantity);
    }

    /** Runs an expanded command as the server. Returns false if it did not work. */
    @FunctionalInterface
    public interface CommandRunner {
        boolean run(String command);
    }

    public enum PurchaseStatus {
        OK,
        /** The entry is disabled, malformed, or does not exist. */
        UNAVAILABLE,
        /** The player cannot afford at least one line of the price. */
        INSUFFICIENT_FUNDS,
        /** The purchase would not fit in the player's inventory. */
        INSUFFICIENT_SPACE,
        /** Charged, delivery failed, money returned. Should never happen. */
        DELIVERY_FAILED,
        /** Charged, the command failed or threw, money returned in full. */
        COMMAND_FAILED,
        /** The player has bought all this listing allows today or this week. */
        LIMIT_REACHED,
        /** The player already holds what this listing grants. */
        ALREADY_OWNED,
        /** The player does not hold the node this listing requires. */
        NOT_FOR_YOU,
        /** Charged, the charge could not be saved, money returned before anything was handed over. */
        NOT_SAVED
    }

    /**
     * @param status  what happened
     * @param entry   the entry attempted
     * @param charge  the result of the debit, or null if it never got that far
     */
    public record PurchaseResult(PurchaseStatus status, ShopEntry entry, TxResult charge) {
        public boolean ok() {
            return status == PurchaseStatus.OK;
        }
    }

    /**
     * Buy one lot of a listing with no command and no limits. A command listing needs the
     * full form: with no runner it is simply unavailable, never charged.
     *
     * @param freeCapacity how many of the item the player's inventory can accept
     */
    public static PurchaseResult buy(EconomyService economy, UUID player, ShopEntry entry,
                                     long freeCapacity, Delivery delivery) {
        return buy(economy, player, "", entry, freeCapacity, delivery, null, null, 0, null);
    }

    /** {@link #buy(EconomyService, UUID, String, ShopEntry, long, Delivery, CommandRunner, ShopLimits, long, Predicate)} with nothing to ask about nodes. */
    public static PurchaseResult buy(EconomyService economy, UUID player, String playerName,
                                     ShopEntry entry, long freeCapacity, Delivery delivery,
                                     CommandRunner runner, ShopLimits limits, long today) {
        return buy(economy, player, playerName, entry, freeCapacity, delivery, runner, limits, today, null);
    }

    /**
     * Buy one lot of {@code entry}.
     *
     * @param playerName   fills {@code %player%} in a command template
     * @param freeCapacity how many of the item the player's inventory can accept
     * @param runner       runs a command listing's command; null refuses such a listing
     * @param limits       per player limits, or null for none
     * @param today        the day number the limits count in
     * @param holds        whether this player holds a permission node; null refuses a
     *                     listing that has to ask, rather than selling it unchecked
     */
    public static PurchaseResult buy(EconomyService economy, UUID player, String playerName,
                                     ShopEntry entry, long freeCapacity, Delivery delivery,
                                     CommandRunner runner, ShopLimits limits, long today,
                                     Predicate<String> holds) {
        return buy(economy, player, playerName, entry, freeCapacity, delivery, runner, limits, today, holds, null);
    }

    /**
     * As above. {@code saved}, when given, writes the charge to disk after the money is taken and before the command
     * or the goods: false refunds and answers {@link PurchaseStatus#NOT_SAVED}, so a crash can never keep both.
     */
    public static PurchaseResult buy(EconomyService economy, UUID player, String playerName,
                                     ShopEntry entry, long freeCapacity, Delivery delivery,
                                     CommandRunner runner, ShopLimits limits, long today,
                                     Predicate<String> holds, java.util.function.BooleanSupplier saved) {
        if (entry == null || !entry.enabled() || !entry.isValid()) {
            return new PurchaseResult(PurchaseStatus.UNAVAILABLE, entry, null);
        }

        // Before the money. The owned check comes first: someone who has it should hear that.
        PurchaseStatus gate = gate(entry, holds);
        if (gate != null) return new PurchaseResult(gate, entry, null);

        // Before the money, for the same reason as space below.
        if (limits != null && limits.left(player, entry, today) <= 0) {
            return new PurchaseResult(PurchaseStatus.LIMIT_REACHED, entry, null);
        }

        String command = null;
        if (entry.hasCommand()) {
            command = ShopCommand.expand(entry.details().command(), playerName, player).orElse(null);
            if (command == null || runner == null) {
                return new PurchaseResult(PurchaseStatus.UNAVAILABLE, entry, null);
            }
        }

        // Space before money. Checking the other way round means a player with a full
        // inventory watches their balance drop and bounce back, which looks exactly
        // like a bug even when the refund is perfect.
        if (entry.hasItem() && freeCapacity < entry.quantity()) {
            return new PurchaseResult(PurchaseStatus.INSUFFICIENT_SPACE, entry, null);
        }

        TxResult charge = economy.charge(player, entry.price());
        if (!charge.ok()) {
            PurchaseStatus status = charge.status() == TxStatus.INSUFFICIENT_FUNDS
                    ? PurchaseStatus.INSUFFICIENT_FUNDS
                    : PurchaseStatus.UNAVAILABLE;
            return new PurchaseResult(status, entry, charge);
        }

        if (saved != null && !saved.getAsBoolean()) {
            economy.refund(player, entry.price());
            return new PurchaseResult(PurchaseStatus.NOT_SAVED, entry, charge);
        }

        if (command != null) {
            boolean ran;
            try {
                ran = runner.run(command);
            } catch (RuntimeException e) {
                // Unlike a throwing delivery this is not rethrown: a command is config
                // the player cannot fix, and the answer to them is the same refund.
                ran = false;
            }
            if (!ran) {
                economy.refund(player, entry.price());
                return new PurchaseResult(PurchaseStatus.COMMAND_FAILED, entry, charge);
            }
        }

        if (entry.hasItem()) {
            boolean delivered;
            try {
                delivered = delivery.give(entry.itemId(), entry.quantity());
            } catch (RuntimeException e) {
                // A throwing delivery is still a failed delivery. Letting this propagate
                // would leave the player charged with nothing to show for it.
                economy.refund(player, entry.price());
                throw e;
            }

            if (!delivered) {
                economy.refund(player, entry.price());
                return new PurchaseResult(PurchaseStatus.DELIVERY_FAILED, entry, charge);
            }
        }

        if (limits != null) limits.record(player, entry, today);
        return new PurchaseResult(PurchaseStatus.OK, entry, charge);
    }

    /** What the listing's permission nodes say about this player, or null when they may buy. */
    public static PurchaseStatus gate(ShopEntry entry, Predicate<String> holds) {
        ShopEntry.Details d = entry.details();
        if (d.ownedNode() == null && d.requiresNode() == null) return null;
        if (holds == null) return PurchaseStatus.UNAVAILABLE;
        if (d.ownedNode() != null && holds.test(d.ownedNode())) return PurchaseStatus.ALREADY_OWNED;
        if (d.requiresNode() != null && !holds.test(d.requiresNode())) return PurchaseStatus.NOT_FOR_YOU;
        return null;
    }
}
