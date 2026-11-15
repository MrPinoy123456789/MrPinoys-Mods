package charter.api;

/**
 * Moves Marks for an organization. All methods are called on the server thread. The organization id is
 * the string form of Charter's {@code OrgId} ({@code "org:" + uuid}); every organization of the tree
 * (kingdom, sub-faction, outpost owner) may hold a balance.
 */
public interface PaymentPort {
    /** Marks held, or 0 for an unknown organization. */
    long balance(String orgId);

    /** Takes exactly marks or nothing. Returns false (and changes nothing) if the balance is short. */
    boolean charge(String orgId, long marks, String reason);

    /** Adds marks (a fine, a deposit, plunder). */
    void credit(String orgId, long marks, String reason);

    /**
     * Marks a player holds in their own wallet, or 0 when unknown. A provider that keeps player wallets overrides this;
     * the default says there are none, so Charter treats the player as having no coin (a custody fine is then refused).
     */
    /** A player's Valor, or empty when the provider does not answer. A real 0 is {@code OptionalLong.of(0)}. */
    default java.util.OptionalLong valorOfPlayer(java.util.UUID player) {
        return java.util.OptionalLong.empty();
    }

    /** A kingdom's Renown now, by the same org id string as {@link #balance}; empty when the provider does not answer. */
    default java.util.OptionalLong renownOf(String orgId) {
        return java.util.OptionalLong.empty();
    }

    /** A kingdom's Renown over all time; empty when the provider does not answer. */
    default java.util.OptionalLong renownLifetimeOf(String orgId) {
        return java.util.OptionalLong.empty();
    }

    /**
     * A player's latest payments, newest first, at most {@code limit} (1 to 50). Each map: at (Long millis), direction
     * ("in" or "out"), kind, other, otherId, marks (Long, positive), reason. Completes off the server thread; empty when
     * the provider keeps no history.
     */
    default java.util.concurrent.CompletableFuture<java.util.List<java.util.Map<String, Object>>> paymentsOfPlayer(java.util.UUID player, int limit) {
        return java.util.concurrent.CompletableFuture.completedFuture(java.util.List.of());
    }

    default long balanceOfPlayer(java.util.UUID player) {
        return 0;
    }

    /**
     * Takes exactly marks from a player's own wallet or nothing; false (and nothing changes) if short or if the provider
     * keeps no player wallets, which is the default. Used for custody fines, which Charter then credits to the fining
     * faction with {@link #credit}.
     */
    default boolean chargePlayer(java.util.UUID player, long marks, String reason) {
        return false;
    }

    /** True when {@link #creditPlayer} works. Charter refuses to hold a mercenary contract when it does not. */
    default boolean paysPlayers() {
        return false;
    }

    /**
     * Adds marks to a player's own wallet, online or not. True only if they arrived: the Mercenary Guild keeps the coin in
     * escrow and tries again on false. The default says there are no wallets.
     */
    default boolean creditPlayer(java.util.UUID player, long marks, String reason) {
        return false;
    }

    /**
     * Writes held balances to disk now. Charter calls it just before it saves an escrow change, so a crash cannot leave
     * the two files disagreeing about where a contract's coin is for longer than the gap between the two writes.
     */
    default void flush() {
    }

    /**
     * As {@link #flush}, and whether the write worked. A provider that cannot tell says true, as before; a currency mod
     * that can (its store write throwing or not) overrides this so a failed bank write stops a duel stake from being held.
     */
    default boolean flushOk() {
        flush();
        return true;
    }
}
