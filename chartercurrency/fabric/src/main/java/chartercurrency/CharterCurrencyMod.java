package chartercurrency;

import chartercurrency.core.CharterCurrency;
import chartercurrency.core.Currency;
import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.EarnService;
import chartercurrency.core.EconomyService;
import chartercurrency.core.LeaderboardService;
import chartercurrency.core.ManualKingdomSource;
import chartercurrency.core.MintService;
import chartercurrency.core.PlayerBook;
import chartercurrency.core.Pledge;
import chartercurrency.core.Treasury;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Charter Currency. The currency system for the Kingdoms server: Coin, Valor and Renown.
 *
 * <p>Server-side only -- vanilla clients need nothing installed. Nothing is added to a
 * synced registry, no packets are sent that a vanilla client cannot read, and both
 * currencies are ordinary vanilla items every client already has.
 *
 * <p>The shape is four layers, and they only ever point one way:
 *
 * <pre>
 *   commands  ->  EconomyService   ->  AccountStore
 *                 LeaderboardService
 *                 Shop
 *   (this jar)    (core module)        (this jar)
 * </pre>
 *
 * <p>The middle layer knows nothing about Minecraft, which is why the money rules,
 * the ranking rules and the purchase transaction are all under test in a module that
 * will not compile if someone imports the game into it. A future auction house is
 * another caller of {@code EconomyService}, not another place that understands JSON.
 */
public final class CharterCurrencyMod implements ModInitializer {

    public static final String MOD_ID = "chartercurrency";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    /** How often carried coin is checked for out-of-date lore ({@link CoinStacks#refresh}). */
    private static final int COIN_REFRESH_TICKS = 100;

    private JsonAccountStore store;
    private TransactionLog log;
    private CharterCurrency economy;
    private NameCache names;
    private LoginSnapshot loginSnapshot;
    private JsonStateFile<PlayerBook.File> playersFile;
    private JsonStateFile<Treasury.State> treasuryFile;
    private JsonStateFile<KingdomRuntime.File> kingdomsFile;
    private JsonStateFile<MintSites.File> minesFile;
    private JsonStateFile<BankSites.File> banksFile;
    private JsonStateFile<chartercurrency.core.Orders.State> ordersFile;
    private JsonStateFile<OrderBoards.File> boardsFile;
    private JsonStateFile<chartercurrency.core.SpawnBuyer.State> buyerFile;
    private JsonStateFile<SpawnTurnIns.Sites> buyerSitesFile;
    private JsonStateFile<chartercurrency.core.Rounds.State> roundsFile;
    private JsonStateFile<chartercurrency.core.KingdomTitles.State> titlesFile;
    private JsonStateFile<chartercurrency.core.MarketBook.State> marketFile;
    private JsonStateFile<chartercurrency.core.StatsBoard.State> statsFile;

    @Override
    public void onInitialize() {
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);

        EconomySettings settings = EconomySettings.load(configDir);
        CoinStacks.models = settings.coinModels;
        CurrencyRegistry currencies = CurrencyConfig.load(configDir);

        store = new JsonAccountStore(configDir);
        names = new NameCache(configDir);
        log = new TransactionLog(configDir, settings.transactionLogFile);
        economy = new CharterCurrency(store);

        // The leaderboard needs last-seen names for its tie-break only; identity is
        // always the UUID, so a rename moves the label and nothing else.
        LeaderboardService leaderboard = new LeaderboardService(economy, names::nameOf);

        ShopConfig shopConfig = new ShopConfig(configDir, currencies, settings);
        // The shop catalog itself is loaded on SERVER_STARTED, once registries exist.
        ResourceManagerHelper.get(PackType.SERVER_DATA).registerReloadListener(
                Identifier.fromNamespaceAndPath(MOD_ID, "suite_items"),
                SuiteItems.Loader::new);
        ShopCatalog catalog = new ShopCatalog();

        // State beyond balances. Each file is written atomically and refuses to load
        // over a file it cannot read, because Renown and treasuries are money too.
        playersFile = new JsonStateFile<>(configDir, "players.json", PlayerBook.File.class);
        PlayerBook book = new PlayerBook(playersFile.load(), playersFile::markDirty);
        playersFile.bind(() -> book.locked(JsonStateFile::toJson));

        treasuryFile = new JsonStateFile<>(configDir, "kingdoms_state.json", Treasury.State.class);
        Treasury treasury = new Treasury(treasuryFile.load(), treasuryFile::markDirty,
                System::currentTimeMillis);
        treasuryFile.bind(() -> treasury.locked(JsonStateFile::toJson));

        kingdomsFile = new JsonStateFile<>(configDir, "kingdoms.json", KingdomRuntime.File.class);
        ManualKingdomSource manual = new ManualKingdomSource(kingdomsFile.load().kingdoms,
                kingdomsFile::markDirty);
        kingdomsFile.bind(() -> {
            KingdomRuntime.File snapshot = new KingdomRuntime.File();
            snapshot.kingdoms = manual.snapshot();
            return JsonStateFile.toJson(snapshot);
        });
        KingdomRuntime kingdoms = new KingdomRuntime(manual);
        // Members of the kingdoms in leaderboards.hideKingdoms (by id or name) never rank on the wealth boards.
        // Asked live through the kingdom source, so joining or leaving the kingdom takes effect at once.
        // Read from the live settings each time, so /chartercurrency reload changes it without a restart.
        leaderboard.hideWhen(player -> {
            java.util.List<String> hide = settings.hideKingdoms;
            if (hide.isEmpty()) return false;
            return kingdoms.source().kingdomOf(player).map(id -> {
                String name = String.valueOf(kingdoms.source().displayName(id));
                for (String k : hide) if (k.equalsIgnoreCase(id) || k.equalsIgnoreCase(name)) return true;
                return false;
            }).orElse(false);
        });

        minesFile = new JsonStateFile<>(configDir, "mints.json", MintSites.File.class);
        MintSites sites = new MintSites(minesFile.load(), minesFile::markDirty);
        minesFile.bind(sites::json);

        MintService mintService = new MintService(book, treasury, settings.mint);
        Services services = new Services(settings, currencies, economy, leaderboard, names, log,
                treasury, book, mintService, kingdoms, sites);
        Services.current = services;
        AnalyticsRecorder analytics = new AnalyticsRecorder(configDir, services, settings.analyticsEnabled);
        services.analytics = analytics;
        log.analytics = analytics;
        services.flushMoney = () -> {
            store.flushNow();
            treasuryFile.flushNow();
            // Mint day counts and shop limit counts live here; without it a crash kept the
            // purchase and forgot the count (review N3).
            playersFile.flushNow();
        };
        services.flushMoneyOk = () -> {
            // Every file is written even when one fails.
            boolean ok = store.flushNowOk();
            ok &= treasuryFile.flushNowOk();
            ok &= playersFile.flushNowOk();
            return ok;
        };
        services.savePlayer = player -> ((chartercurrency.mixin.PlayerListSaver) player.level().getServer()
                .getPlayerList()).chartercurrency$save(player);
        MintListener mintListener = new MintListener(services);
        mintListener.register();
        banksFile = new JsonStateFile<>(configDir, "banks.json", BankSites.File.class);
        BankSites bankSites = new BankSites(banksFile.load(), banksFile::markDirty);
        banksFile.bind(bankSites::json);
        services.banks = bankSites;
        services.station = new BankStation(services, bankSites, mintListener);
        services.station.register();
        new CoinBankClick(services).register();
        TreasuryCommands treasuryCommands = new TreasuryCommands(services, mintListener);
        KingdomAdminCommands kingdomAdmin = new KingdomAdminCommands(services, treasuryCommands);
        services.earn = new EarnService(book, economy, treasury,
                currencies.byId("valor").orElse(CurrencyRegistry.VALOR),
                EarnConfigFile.loadEarn(configDir, EarnConfigFile.defaultsEarn()),
                System::currentTimeMillis);
        services.catalog = EarnConfigFile.loadCatalog(configDir, EarnConfigFile.defaultsCatalog());
        services.pledge = new Pledge(book, economy, treasury, services.valor(), System::currentTimeMillis,
                () -> settings.pledgeWeeklyCap, () -> services.earn.config().probationDays());
        // Weekly Kingdom Orders (owner, 2026-11-12). Off until orders.json says "enabled": true.
        ordersFile = new JsonStateFile<>(configDir, "orders_state.json", chartercurrency.core.Orders.State.class);
        OrdersConfigFile.Loaded ordersConfig = OrdersConfigFile.load(configDir);
        chartercurrency.core.Orders ordersCore = new chartercurrency.core.Orders(ordersFile.load(),
                ordersConfig.settings(), ordersConfig.pool(), ordersFile::markDirty);
        ordersFile.bind(() -> ordersCore.locked(JsonStateFile::toJson));
        boardsFile = new JsonStateFile<>(configDir, "order_boards.json", OrderBoards.File.class);
        OrderBoards orderBoards = new OrderBoards(boardsFile.load(), boardsFile::markDirty);
        boardsFile.bind(orderBoards::json);
        services.orders = new KingdomOrders(services, configDir, ordersCore, orderBoards, ordersConfig.timing());
        services.orders.register();
        OrdersCommands ordersCommands = new OrdersCommands(services);
        // Spawn turn-ins (owner, 2026-11-13): a full stack for Sovereigns, a few a day.
        buyerFile = new JsonStateFile<>(configDir, "buyer_state.json", chartercurrency.core.SpawnBuyer.State.class);
        chartercurrency.core.SpawnBuyer buyerCore = new chartercurrency.core.SpawnBuyer(buyerFile.load(),
                SpawnTurnIns.load(configDir), buyerFile::markDirty);
        buyerFile.bind(() -> buyerCore.locked(JsonStateFile::toJson));
        buyerSitesFile = new JsonStateFile<>(configDir, "buyer_sites.json", SpawnTurnIns.Sites.class);
        services.turnIns = new SpawnTurnIns(services, configDir, catalog, buyerCore, buyerSitesFile.load(),
                buyerSitesFile::markDirty, buyerFile::flushNow);
        buyerSitesFile.bind(services.turnIns::json);
        services.turnIns.register();
        // Ender chest tabs (owner, 2026-11-14): extra pages kept in the player's own save file.
        services.enderTabs = new EnderTabs(services, catalog);
        services.enderTabs.register();
        // Server rounds (owner, 2026-11-14): a shared effect for everyone online, bought with Valor.
        roundsFile = new JsonStateFile<>(configDir, "rounds_state.json", chartercurrency.core.Rounds.State.class);
        chartercurrency.core.Rounds roundsCore = new chartercurrency.core.Rounds(roundsFile.load(),
                ServerRounds.load(configDir), roundsFile::markDirty);
        roundsFile.bind(() -> roundsCore.locked(JsonStateFile::toJson));
        services.rounds = new ServerRounds(services, configDir, roundsCore, roundsFile::flushNow);
        services.rounds.register();
        RenownCommands renownCommands = new RenownCommands(services, treasuryCommands);
        services.renown = renownCommands;
        StatsCommands statsCommands = new StatsCommands(services, configDir, shopConfig, catalog);

        loginSnapshot = new LoginSnapshot(leaderboard, currencies, names, settings);

        // Lifetime Valor under every name (owner, 2026-11-26). Every Valor deposit counts; refunds, sets and
        // removals go through other methods and do not.
        chartercurrency.core.LifetimeValor lifetime = new chartercurrency.core.LifetimeValor(book);
        services.lifetimeValor = lifetime;
        LifetimeValorTag valorTag = new LifetimeValorTag(services, lifetime);
        services.valorTag = valorTag;
        lifetime.onChange((id, total) -> valorTag.changed(id));
        economy.onDeposit((id, currency, amount) -> {
            if (!"valor".equals(currency.id())) return;
            try {
                lifetime.earned(id, amount);
            } catch (RuntimeException e) {
                LOG.error("Lifetime Valor could not count {} Valor for {}", amount, id, e);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> valorTag.left(handler.getPlayer()));

        // Voting (owner, 2026-11-29): off until vote.json says enabled.
        Votes votes = new Votes(services, configDir, new java.util.Random());
        services.votes = votes;

        // Kingdom titles over names (owner, 2026-12-02): none built in, set with /chartercurrency title.
        titlesFile = new JsonStateFile<>(configDir, "kingdom_titles.json", chartercurrency.core.KingdomTitles.State.class);
        // Only cosmetic, not money: a file that cannot be read starts empty instead of stopping the server.
        chartercurrency.core.KingdomTitles.State titlesState;
        try {
            titlesState = titlesFile.load();
        } catch (RuntimeException bad) {
            LOG.warn("kingdom_titles.json could not be read; no kingdom holds a title until it is set again", bad);
            titlesState = new chartercurrency.core.KingdomTitles.State();
        }
        chartercurrency.core.KingdomTitles kingdomTitles =
                new chartercurrency.core.KingdomTitles(titlesState, titlesFile::markDirty);
        titlesFile.bind(() -> kingdomTitles.locked(JsonStateFile::toJson));
        KingdomTitleLabels titleLabels = new KingdomTitleLabels(services, kingdomTitles);
        services.titleLabels = titleLabels;
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> titleLabels.left(handler.getPlayer()));
        // After placeNewPlayer, so the label rides a player the world already holds.
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.JOIN.register(titleLabels::joined);
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register(
                (oldPlayer, newPlayer, alive) -> titleLabels.respawned(newPlayer));
        votes.register();

        // Player shops (owner, 2026-11-30): plots in the market dimension, chest shops, /market.
        marketFile = new JsonStateFile<>(configDir, "market.json", chartercurrency.core.MarketBook.State.class);
        chartercurrency.core.MarketBook marketBook = new chartercurrency.core.MarketBook(marketFile.load(), marketFile::markDirty);
        marketFile.bind(() -> marketBook.locked(JsonStateFile::toJson));
        Market market = new Market(services, marketBook, marketFile::flushNow);
        services.market = market;
        market.register();

        // The stats sidebar (owner, 2026-11-30): on for everyone, /stats turns it off and on, saved.
        statsFile = new JsonStateFile<>(configDir, "stats_sidebar.json", chartercurrency.core.StatsBoard.State.class);
        // Only a preference, not money: a file that cannot be read starts empty (everyone on) instead of stopping the
        // server, and the next save replaces it.
        chartercurrency.core.StatsBoard.State statsState;
        try {
            statsState = statsFile.load();
        } catch (RuntimeException bad) {
            LOG.warn("stats_sidebar.json could not be read; the stats sidebar starts on for everyone", bad);
            statsState = new chartercurrency.core.StatsBoard.State();
        }
        chartercurrency.core.StatsBoard statsBoard = new chartercurrency.core.StatsBoard(statsState, statsFile::markDirty);
        statsFile.bind(() -> statsBoard.locked(JsonStateFile::toJson));
        StatsSidebar stats = new StatsSidebar(services, statsBoard);
        services.stats = stats;
        stats.icons = StatsIcons.installIfPresent();
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> stats.left(handler.getPlayer()));

        EconomyService service = economy;
        EconomyApi.Holder.set(service, leaderboard, currencies, catalog);

        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            EconomyCommands economyCommands =
                    new EconomyCommands(service, leaderboard, currencies, names, log, settings);
            economyCommands.attach(services);
            economyCommands.register(dispatcher);
            renownCommands.register(dispatcher);
            ordersCommands.register(dispatcher);
            services.turnIns.registerCommands(dispatcher);
            services.enderTabs.registerCommands(dispatcher);
            services.rounds.registerCommands(dispatcher);
            votes.registerCommands(dispatcher);
            titleLabels.registerCommands(dispatcher);
            market.registerCommands(dispatcher);
            stats.registerCommands(dispatcher);
            new PledgeCommands(services).register(dispatcher);
            statsCommands.register(dispatcher);
            new ShopCommands(service, catalog, log, settings).register(dispatcher);
            new AdminCommands(service, currencies, names, log, catalog, shopConfig)
                    .register(dispatcher);
            new ShopkeeperCommands().register(dispatcher);
            treasuryCommands.register(dispatcher);
            kingdomAdmin.register(dispatcher);
        });

        ShopkeeperInteraction.register(service, catalog, log, settings);
        ShopkeeperAnchor.register();

        // Dialog buttons arrive as bare packets with none of the wiring the sgui menus
        // are handed at construction, so the shop's screens get their services once here.
        ShopDialogs.init(service, catalog, shopConfig, currencies, log, settings);

        // Every join refreshes the name cache. This is what makes /pay work for
        // offline players: a UUID the server has seen is a UUID it can be paid at.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            boolean known = names.knows(player.getUUID());
            names.see(player.getUUID(), player.getName().getString());
            loginSnapshot.onJoin(player, known, server.getTickCount());
            services.orders.seen(player);
            services.rounds.joined(player);
            valorTag.changed(player.getUUID());
            votes.joined(player);
            market.joined(player);
            stats.joined(player);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            loginSnapshot.tick(server, server.getTickCount());
            analytics.tick(server);
            services.orders.tick(server);
            services.turnIns.tick(server);
            services.rounds.tick(server);
            votes.tick(server);
            titleLabels.tick(server);
            valorTag.tick(server);
            market.tick(server);
            stats.tick(server);
            // Coin from an older release (other lore) would not stack with new coin, so
            // carried coin is brought up to date every few seconds. Unchanged stacks cost
            // one comparison each.
            if (server.getTickCount() % COIN_REFRESH_TICKS == 0) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    var inv = p.getInventory();
                    for (int i = 0; i < inv.getContainerSize(); i++) {
                        CoinStacks.refresh(inv.getItem(i), currencies.coin());
                    }
                }
            }
        });

        // Flush before the process leaves. The debounce window means an unclean kill
        // can cost a few seconds of transactions; a clean stop costs nothing.
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            SaveAlarm.server = null;
            valorTag.stopping();
            votes.stopping();
            titleLabels.stopping();
            stats.stopping();
            LOG.info("Flushing economy before shutdown");
            economy.shutdown();
            store.close();
            log.close();
            analytics.close();
            playersFile.close();
            treasuryFile.close();
            kingdomsFile.close();
            minesFile.close();
            banksFile.close();
            services.orders.forgetDisplays();
            services.turnIns.forgetDisplays();
            ordersFile.close();
            boardsFile.close();
            buyerFile.close();
            buyerSitesFile.close();
            services.rounds.forget();
            roundsFile.close();
            titlesFile.close();
            marketFile.close();
            statsFile.close();
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            SaveAlarm.server = server;
            for (ShopEntry entry : shopConfig.load(server.registryAccess()).all()) {
                catalog.put(entry);
            }
            for (Currency currency : currencies.all()) {
                LOG.info("  {}: {} accounts, {} banked in total",
                        currency.displayName(),
                        leaderboard.participants(currency),
                        economy.totalSupply(currency));
            }
            LOG.info("  Kingdom treasuries: {} Marks held across {} organizations (coin supply {} Marks in all)",
                    treasury.totalSupply(), treasury.orgIds().size(), statsCommands.coinSupply());
            LOG.info("Charter Currency ready: {} shop entries, kingdoms from {}",
                    catalog.size(), kingdoms.activeName());
            analytics.started(server);
            valorTag.started(server);
            votes.started(server);
            titleLabels.started(server);
            // The shop is loaded now, so a turn-in the shop undersells can be named.
            services.turnIns.reload(server);
        });

        LOG.info("Charter Currency initialised (server-side only)");
    }
}
