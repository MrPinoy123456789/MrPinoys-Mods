package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.Casino;
import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.ExternalCharge;
import chartercurrency.core.TxResult;
import chartercurrency.core.TxStatus;
import java.util.UUID;
import chartercurrency.core.EconomyService;
import chartercurrency.core.LeaderboardService;
import chartercurrency.core.ShopCatalog;

/**
 * How another mod gets hold of the economy.
 *
 * <pre>
 *   EconomyService economy = EconomyApi.economy();
 *   economy.withdraw(player.getUUID(), CurrencyRegistry.DIAMOND, 5);
 * </pre>
 *
 * <p>A static accessor rather than dependency injection because the consumers are
 * separate jars that cannot be handed anything at construction time -- the same
 * pattern the wondrous item registry uses in this project.
 *
 * <p>Callers must be prepared for these to return null if Charter Currency is absent,
 * and should declare it as {@code suggests} rather than {@code depends} in their
 * {@code fabric.mod.json} if they want to degrade gracefully.
 */
public final class EconomyApi {

    private static volatile EconomyService economy;
    private static volatile LeaderboardService leaderboard;
    private static volatile CurrencyRegistry currencies;
    private static volatile ShopCatalog shop;

    private EconomyApi() {}

    /** Balances and transactions, or null if the mod is not loaded. */
    public static EconomyService economy() {
        return economy;
    }

    /** Rankings, or null. Use this rather than sorting balances yourself. */
    public static LeaderboardService leaderboard() {
        return leaderboard;
    }

    /** The currencies this server supports, or null. */
    public static CurrencyRegistry currencies() {
        return currencies;
    }

    /**
     * The item model a coin wears, for another mod's menu icon, or null: the item is no coin's,
     * the mod has not started, or {@code coins.models} is off. A marker-free nugget set to this
     * model looks like coin and still is not coin.
     */
    public static String coinModel(String itemId) {
        CurrencyRegistry registry = currencies;
        if (registry == null) return null;
        return CoinStacks.lookOf(itemId, registry.coin()).map(Object::toString).orElse(null);
    }

    /** The live shop catalog, or null. */
    public static ShopCatalog shop() {
        return shop;
    }

    /**
     * Takes marks of coin from a player's bank for another mod, and records it: a line in
     * transactions.log and an analytics event, with the reason, then flushes the account file.
     * This is what keeps supply snapshots balanced when Fortune stakes coin. Returns the
     * withdrawal result; a failure changes and logs nothing.
     */
    public static TxResult chargeExternal(UUID player, String playerName, long marks, String reason) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null) {
            return new TxResult(TxStatus.INVALID_AMOUNT, null, marks, 0, 0);
        }
        TxResult result = service.withdraw(player, s.coin(), marks);
        if (!result.ok()) return result;
        // On disk before the caller hands anything over (owner, 2026-11-15); if not, the coin goes back.
        if (!s.saved("external charge " + reason, player)) {
            service.refund(player, java.util.Map.of(s.coin(), marks));
            s.tell(player, Services.NOT_SAVED);
            return new TxResult(TxStatus.INVALID_AMOUNT, null, marks, 0, 0);
        }
        String name = playerName == null || playerName.isBlank() ? s.names.nameOf(player) : playerName;
        s.log.tx(ExternalCharge.line(name, marks, reason),
                Analytics.Event.of(Analytics.EXTERNAL_CHARGE).player(player, name)
                        .currency(Analytics.COIN).amount(marks).balanceAfter(result.actorBalance())
                        .put("reason", reason));
        return result;
    }

    /**
     * Puts marks of coin in a player's bank for another mod (a Fortune Ticket's Sovereigns, bought with coin), and
     * records it: a line in transactions.log and an analytics event with the reason, then flushes the account file.
     * A failure changes and logs nothing.
     */
    public static TxResult creditExternal(UUID player, String playerName, long marks, String reason) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null) {
            return new TxResult(TxStatus.INVALID_AMOUNT, null, marks, 0, 0);
        }
        TxResult result = service.deposit(player, s.coin(), marks);
        if (!result.ok()) return result;
        String name = playerName == null || playerName.isBlank() ? s.names.nameOf(player) : playerName;
        s.log.tx(ExternalCharge.creditLine(name, marks, reason),
                Analytics.Event.of(Analytics.EXTERNAL_CREDIT).player(player, name)
                        .currency(Analytics.COIN).amount(marks).balanceAfter(result.actorBalance())
                        .put("reason", reason));
        s.flushMoney.run();
        return result;
    }

    // ---- the casino (owner, 2026-11-22) -------------------------------------

    /** A player's Chips, or their Play chips when {@code play}. 0 if Charter Currency is absent. */
    public static long casinoBalance(UUID player, boolean play) {
        EconomyService service = economy;
        if (service == null) return 0;
        return service.getBalance(player, play ? CurrencyRegistry.PLAY_CHIPS : CurrencyRegistry.CHIPS);
    }

    /**
     * The cage: buys Chips with banked coin at one Sovereign each. Logged and flushed. A failure changes nothing:
     * INSUFFICIENT_FUNDS means the bank is short.
     */
    public static TxResult casinoBuy(UUID player, String playerName, long chips) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null) return new TxResult(TxStatus.INVALID_AMOUNT, null, chips, 0, 0);
        TxResult result = Casino.buy(service, s.coin(), player, chips);
        if (!result.ok()) return result;
        String name = nameOf(s, player, playerName);
        long marks = Casino.marksFor(chips);
        s.log.tx(name + " bought " + chips + " Chips for " + marks + " Marks at the cage",
                Analytics.Event.of(Analytics.CASINO_BUY).player(player, name)
                        .currency(Analytics.COIN).amount(marks).put("chips", chips));
        s.flushMoney.run();
        return result;
    }

    /** The cage: cashes Chips back into banked coin at one Sovereign each. Play chips are never cashed. */
    public static TxResult casinoCash(UUID player, String playerName, long chips) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null) return new TxResult(TxStatus.INVALID_AMOUNT, null, chips, 0, 0);
        TxResult result = Casino.cash(service, s.coin(), player, chips);
        if (!result.ok()) return result;
        String name = nameOf(s, player, playerName);
        long marks = Casino.marksFor(chips);
        s.log.tx(name + " cashed " + chips + " Chips for " + marks + " Marks at the cage",
                Analytics.Event.of(Analytics.CASINO_CASH).player(player, name)
                        .currency(Analytics.COIN).amount(marks).put("chips", chips));
        s.flushMoney.run();
        return result;
    }

    /**
     * Takes a bet for another mod: whole from Play chips when the player holds enough, else whole from Chips.
     * Returns the currency id it came from ({@code playchips} or {@code chips}), or null when the player cannot
     * cover it. Logged and flushed.
     */
    public static String casinoStake(UUID player, String playerName, long chips, String reason) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null) return null;
        Casino.Bet bet = Casino.stake(service, player, chips);
        if (bet == null) return null;
        s.log.tx(nameOf(s, player, playerName) + " bet " + chips + " " + bet.currency().displayName()
                + " on " + reason);
        s.flushMoney.run();
        return bet.currency().id();
    }

    /**
     * Pays a settled bet for another mod. {@code gross} is the whole return (0 for a loss, the stake for a push),
     * always in Chips, whichever chips paid the bet. Logged and flushed.
     */
    public static boolean casinoSettle(UUID player, String playerName, String stakeCurrencyId, long stake,
                                       long gross, String reason) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null || stake <= 0) return false;
        Casino.Bet bet = new Casino.Bet(CurrencyRegistry.PLAY_CHIPS.id().equals(stakeCurrencyId)
                ? CurrencyRegistry.PLAY_CHIPS : CurrencyRegistry.CHIPS, stake);
        if (gross <= 0) return true;
        boolean ok = Casino.settle(service, player, bet, gross);
        Casino.Payout p = Casino.split(bet, gross);
        s.log.tx(nameOf(s, player, playerName) + " was paid " + p.chips() + " Chips on " + reason);
        s.flushMoney.run();
        return ok;
    }

    /** Gives an unfinished bet back in the chips that paid it ({@code chips} or {@code playchips}). Logged and flushed. */
    public static boolean casinoRefund(UUID player, String playerName, String stakeCurrencyId, long stake, String reason) {
        EconomyService service = economy;
        Services s = Services.current;
        if (service == null || s == null || stake <= 0) return false;
        Casino.Bet bet = new Casino.Bet(CurrencyRegistry.PLAY_CHIPS.id().equals(stakeCurrencyId)
                ? CurrencyRegistry.PLAY_CHIPS : CurrencyRegistry.CHIPS, stake);
        boolean ok = Casino.refund(service, player, bet);
        s.log.tx(nameOf(s, player, playerName) + " got " + stake + " " + bet.currency().displayName() + " back on " + reason);
        s.flushMoney.run();
        return ok;
    }

    private static String nameOf(Services s, UUID player, String playerName) {
        return playerName == null || playerName.isBlank() ? s.names.nameOf(player) : playerName;
    }

    /** The same, naming the player from the name cache. */
    public static TxResult chargeExternal(UUID player, long marks, String reason) {
        return chargeExternal(player, null, marks, reason);
    }

    /** Set once, during Charter Currency's own initialisation. */
    public static final class Holder {
        private Holder() {}

        public static void set(EconomyService economyService, LeaderboardService leaderboardService,
                               CurrencyRegistry currencyRegistry, ShopCatalog catalog) {
            if (economy != null) {
                throw new IllegalStateException("EconomyApi already initialised");
            }
            economy = economyService;
            leaderboard = leaderboardService;
            currencies = currencyRegistry;
            shop = catalog;
        }
    }
}
