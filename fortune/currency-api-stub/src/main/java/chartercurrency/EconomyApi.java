package chartercurrency;

import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.EconomyService;

/** Compile time stub of Charter Currency's accessor. The real class answers at run time. */
public final class EconomyApi {

    private EconomyApi() {}

    /** Balances and transactions, or null if Charter Currency has not started. */
    public static EconomyService economy() {
        throw new UnsupportedOperationException("stub");
    }

    /** Takes coin from a player's bank for another mod and logs it with the reason. Added by Charter Currency 0.2. */
    public static chartercurrency.core.TxResult chargeExternal(java.util.UUID player, String playerName, long marks, String reason) {
        throw new UnsupportedOperationException("stub");
    }

    /** The item model a coin wears, or null. Added with the coin icons, 2026-11-05; older jars have no such method. */
    public static String coinModel(String itemId) {
        throw new UnsupportedOperationException("stub");
    }

    /** The currencies this server supports, or null. */
    public static CurrencyRegistry currencies() {
        throw new UnsupportedOperationException("stub");
    }
}
