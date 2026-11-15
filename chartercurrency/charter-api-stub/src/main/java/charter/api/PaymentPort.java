package charter.api;

/** Moves Marks for an organization. All methods are called on the server thread. */
public interface PaymentPort {
    /** Marks held, or 0 for an unknown organization. */
    long balance(String orgId);

    /** Takes exactly marks or nothing. Returns false (and changes nothing) if the balance is short. */
    boolean charge(String orgId, long marks, String reason);

    /** Adds marks (a fine, a deposit, plunder). */
    void credit(String orgId, long marks, String reason);

    /** Marks a player holds in their own wallet, or 0 when unknown (a copy of Charter's default). */
    default long balanceOfPlayer(java.util.UUID player) {
        return 0;
    }

    /** Takes exactly marks from a player's own wallet or nothing; false if short (a copy of Charter's default). */
    default boolean chargePlayer(java.util.UUID player, long marks, String reason) {
        return false;
    }

    /** True when {@link #creditPlayer} works (a copy of Charter's default). */
    default boolean paysPlayers() {
        return false;
    }

    /** Adds marks to a player's own wallet; true only if they arrived (a copy of Charter's default). */
    default boolean creditPlayer(java.util.UUID player, long marks, String reason) {
        return false;
    }

    /** Writes held balances to disk now (a copy of Charter's default). */
    default void flush() {
    }

    /** Writes now; true only when the balances really reached disk (a copy of Charter's default). */
    default boolean flushOk() {
        flush();
        return true;
    }

    /** A player's Valor, offline too. Empty when the money mod does not answer. */
    default java.util.OptionalLong valorOfPlayer(java.util.UUID player) {
        return java.util.OptionalLong.empty();
    }

    /** An organization's Renown to spend. Empty when the money mod does not answer. */
    default java.util.OptionalLong renownOf(String orgId) {
        return java.util.OptionalLong.empty();
    }

    /** An organization's Renown earned in all time, what {@code /renown top} ranks. */
    default java.util.OptionalLong renownLifetimeOf(String orgId) {
        return java.util.OptionalLong.empty();
    }

    /**
     * A player's last coin payments, newest first, at most {@code limit} (1 to 50). Each map holds {@code at}
     * (Long millis), {@code direction} ("in" or "out"), {@code kind}, {@code other}, {@code otherId} (String or
     * null), {@code marks} (Long, above 0) and {@code reason} (String or null). Completes off the server thread.
     */
    default java.util.concurrent.CompletableFuture<java.util.List<java.util.Map<String, Object>>> paymentsOfPlayer(
            java.util.UUID player, int limit) {
        return java.util.concurrent.CompletableFuture.completedFuture(java.util.List.of());
    }
}
