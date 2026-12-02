package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.EarnService;
import chartercurrency.core.EconomyService;
import chartercurrency.core.LeaderboardService;
import chartercurrency.core.MintService;
import chartercurrency.core.Pledge;
import chartercurrency.core.PlayerBook;
import chartercurrency.core.ShopLimits;
import chartercurrency.core.Treasury;

/** The wired-up services, handed to the command classes instead of long constructors. */
final class Services {

    /** Set once the mod has started; the Charter entrypoint classes read it. */
    static volatile Services current;

    final EconomySettings settings;
    final CurrencyRegistry currencies;
    final EconomyService economy;
    final LeaderboardService leaderboard;
    final NameCache names;
    final TransactionLog log;
    final Treasury treasury;
    final PlayerBook book;
    final MintService mint;
    final KingdomRuntime kingdoms;
    final MintSites sites;
    final ShopLimits shopLimits;
    /** Who struck at the Mint in the last hour, for the strike then pay mark on a {@code /pay} line. */
    final chartercurrency.core.StrikeWatch strikes = new chartercurrency.core.StrikeWatch();
    EarnService earn;
    /** Valor pledges; set once the mod has wired it, null before. */
    Pledge pledge;
    /** Analytics lines and snapshots; set once the mod has wired it, null before. */
    AnalyticsRecorder analytics;
    /** Every Valor paid in, per player (owner, 2026-11-26). */
    volatile chartercurrency.core.LifetimeValor lifetimeValor;
    volatile LifetimeValorTag valorTag;
    /** Voting and the Vote Crate (owner, 2026-11-29). */
    volatile Votes votes;
    /** Kingdom titles over members' names (owner, 2026-12-02). */
    volatile KingdomTitleLabels titleLabels;
    /** Player shops and the market (owner, 2026-11-30). */
    volatile Market market;
    /** The stats sidebar (owner, 2026-11-30). */
    volatile StatsSidebar stats;
    /** The Banks; set once the mod has wired them, null before. */
    BankSites banks;
    BankStation station;
    /** Weekly Kingdom Orders; set once the mod has wired them, null before. */
    KingdomOrders orders;
    /** Spawn turn-ins: stacks sold for Sovereigns (owner, 2026-11-13). */
    SpawnTurnIns turnIns;
    /** Ender chest tabs bought with Valor (owner, 2026-11-14). */
    EnderTabs enderTabs;
    /** The Renown commands, for the Renown shop screen's buy (2026-11-16). Null before the mod wires it. */
    RenownCommands renown;
    /** Server rounds bought with Valor (owner, 2026-11-14). */
    ServerRounds rounds;
    /**
     * Writes balances, treasuries and player records (Mint and shop limit counts) to disk now. Called after anything that hands out goods
     * (withdraw, shop delivery, treasury give, a stake), because the 15 second debounce is only
     * safe when the money moved before the goods (EC-6), and at the end of every deposit, after
     * {@link #saveInventory} (N3). Never null.
     */
    volatile Runnable flushMoney = () -> { };
    /**
     * As {@link #flushMoney}, and true only when balances, treasuries and player records all reached disk. False
     * until the mod wires it. Charter's duel escrow asks this after it takes a stake. Never null.
     */
    volatile java.util.function.BooleanSupplier flushMoneyOk = () -> false;
    /**
     * Writes one player's file (their inventory) to disk now, through the game's own save. Tests swap it to watch
     * the order. Never null.
     */
    volatile java.util.function.Consumer<net.minecraft.server.level.ServerPlayer> savePlayer = player -> { };

    /**
     * Call after a deposit has taken the coins (or ingots) out of the inventory and before it credits a bank or a
     * treasury (review N3). The accounts file is written from its own timer, so a credit made first could reach
     * disk before the inventory did, and a hard crash would hand back the coins and keep the balance. Saving the
     * player first means a crash can only lose the deposit.
     */
    /** What a player hears when a coin move was undone because it could not be saved. */
    static final String NOT_SAVED = "Couldn't save that, so nothing was taken. Try again soon.";

    /**
     * Writes the money now, before goods change hands (owner, 2026-11-15: "fix currency saves"). False when the
     * files could not be written: the caller undoes its move and tells the player {@link #NOT_SAVED}. A failed
     * write leaves nothing new on disk, so the undo in memory matches the file. Logs loudly on false.
     */
    boolean saved(String what, java.util.UUID player) {
        boolean ok;
        try {
            ok = flushMoneyOk.getAsBoolean();
        } catch (RuntimeException e) {
            CharterCurrencyMod.LOG.error("Money flush threw", e);
            ok = false;
        }
        if (!ok) CharterCurrencyMod.LOG.error("MONEY NOT SAVED, undone: {} for {}", what, player);
        return ok;
    }

    /** One red line to a player if they are online. */
    void tell(java.util.UUID player, String line) {
        net.minecraft.server.MinecraftServer server = SaveAlarm.server;
        if (server == null || player == null) return;
        net.minecraft.server.level.ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) online.sendSystemMessage(Messages.bad(line));
    }

    void saveInventory(net.minecraft.server.level.ServerPlayer player) {
        try {
            savePlayer.accept(player);
        } catch (RuntimeException e) {
            CharterCurrencyMod.LOG.error("Could not save {} before a deposit", player.getName().getString(), e);
        }
    }
    volatile java.util.List<Treasury.CatalogEntry> catalog = java.util.List.of();

    Services(EconomySettings settings, CurrencyRegistry currencies, EconomyService economy,
             LeaderboardService leaderboard, NameCache names, TransactionLog log, Treasury treasury,
             PlayerBook book, MintService mint, KingdomRuntime kingdoms, MintSites sites) {
        this.settings = settings;
        this.currencies = currencies;
        this.economy = economy;
        this.leaderboard = leaderboard;
        this.names = names;
        this.log = log;
        this.treasury = treasury;
        this.book = book;
        this.mint = mint;
        this.kingdoms = kingdoms;
        this.sites = sites;
        this.shopLimits = new ShopLimits(book);
    }

    Currency coin() {
        return currencies.coin();
    }

    Currency valor() {
        return currencies.byId("valor").orElse(CurrencyRegistry.VALOR);
    }
}
