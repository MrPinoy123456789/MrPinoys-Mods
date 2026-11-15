package chartercurrency;

import chartercurrency.core.Currency;
import chartercurrency.core.EarnService;
import chartercurrency.core.MintService;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.Treasury;
import chartercurrency.core.Wallet;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * {@code /chartercurrency stats} and {@code /chartercurrency reload}.
 *
 * <p>Stats read the same state the rest of the mod writes: banked balances, kingdom
 * treasuries, the rolling daily totals in {@code players.json}. Coin carried in
 * inventories is not counted anywhere and the output says so.
 */
final class StatsCommands {

    private final Services s;
    private final java.nio.file.Path configDir;
    private final ShopConfig shopConfig;
    private final ShopCatalog catalog;

    StatsCommands(Services services, java.nio.file.Path configDir, ShopConfig shopConfig, ShopCatalog catalog) {
        this.s = services;
        this.configDir = configDir;
        this.shopConfig = shopConfig;
        this.catalog = catalog;
    }

    void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("stats").executes(this::stats)
                        .then(Commands.literal("history").executes(ctx -> history(ctx, 7))
                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 60))
                                        .executes(ctx -> history(ctx, IntegerArgumentType.getInteger(ctx, "days"))))))
                .then(Commands.literal("reload").executes(this::reload)));
    }

    /** The coin supply: every banked balance plus every kingdom treasury. */
    long coinSupply() {
        long banked = s.economy.totalSupply(s.coin());
        long treasuries = s.treasury.totalSupply();
        return banked > Long.MAX_VALUE - treasuries ? Long.MAX_VALUE : banked + treasuries;
    }

    private int stats(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Currency coin = s.coin();
        long today = s.settings.today();

        source.sendSuccess(Messages::rule, false);
        source.sendSuccess(() -> Messages.title("CHARTER CURRENCY STATS"), false);

        long banked = s.economy.totalSupply(coin);
        long treasuries = s.treasury.totalSupply();
        source.sendSuccess(() -> Messages.body("Coin supply: " + coin.describe(banked + treasuries)
                + " (banked " + coin.describe(banked) + ", kingdom treasuries "
                + coin.describe(treasuries) + "). Coin carried in inventories is not counted."), false);
        source.sendSuccess(() -> Messages.body("Minted: " + coin.describe(s.book.stat(MintService.STAT_MINTED, today, 1))
                + " today, " + coin.describe(s.book.stat(MintService.STAT_MINTED, today, 7)) + " this week."), false);
        source.sendSuccess(() -> Messages.body("Mint tax: collected "
                + coin.describe(s.book.stat(MintService.STAT_TAX_PAID, today, 1)) + " today ("
                + coin.describe(s.book.stat(MintService.STAT_TAX_PAID, today, 7)) + " this week), destroyed "
                + coin.describe(s.book.stat(MintService.STAT_TAX_DESTROYED, today, 1)) + " today ("
                + coin.describe(s.book.stat(MintService.STAT_TAX_DESTROYED, today, 7)) + " this week)."), false);

        Currency valor = s.currencies.byId("valor").orElse(null);
        if (valor != null) {
            source.sendSuccess(() -> Messages.body("Valor in accounts: "
                    + Wallet.format(s.economy.totalSupply(valor))), false);
        }
        for (EarnService.Source src : s.earn.config().sources().values()) {
            long earned = s.book.stat("valor-" + src.key(), today, 1);
            if (earned > 0) {
                source.sendSuccess(() -> Messages.body("  Valor today from " + src.key() + ": "
                        + Wallet.format(earned)), false);
            }
        }

        for (String from : s.book.incomeSources()) {
            String key = chartercurrency.core.PlayerBook.incomeStat(from);
            long day = s.book.stat(key, today, 1);
            long week = s.book.stat(key, today, 7);
            if (week > 0) {
                source.sendSuccess(() -> Messages.body("  Coin from " + from + ": " + coin.describe(day)
                        + " today, " + coin.describe(week) + " this week."), false);
            }
        }

        List<String> ids = new ArrayList<>(s.treasury.orgIds());
        ids.sort(Comparator.naturalOrder());
        source.sendSuccess(() -> Messages.body("Kingdoms:"), false);
        if (ids.isEmpty()) source.sendSuccess(() -> Messages.body("  nothing recorded yet"), false);
        for (String id : ids) {
            String name = Treasury.COMMONS.equals(id) ? "Commons" : s.kingdoms.source().displayName(id);
            source.sendSuccess(() -> Messages.body("  " + name + ": Renown " + Wallet.format(s.treasury.renown(id))
                    + " (earned " + Wallet.format(s.treasury.renownLifetime(id)) + "), treasury "
                    + coin.describe(s.treasury.balance(id)) + ", tax collected "
                    + coin.describe(s.treasury.taxCollected(id))), false);
        }
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    /**
     * {@code /chartercurrency stats history [days]}: the last snapshot lines from
     * {@code analytics/snapshots.jsonl}, two lines each. Coin is quoted in Gold Sovereigns.
     */
    private int history(CommandContext<CommandSourceStack> ctx, int count) {
        CommandSourceStack source = ctx.getSource();
        if (s.analytics == null) {
            source.sendFailure(Messages.bad("Analytics is not running."));
            return 0;
        }
        List<JsonObject> lines;
        try {
            lines = s.analytics.history(count);
        } catch (java.io.IOException | RuntimeException e) {
            CharterCurrencyMod.LOG.warn("Could not read the analytics snapshots", e);
            source.sendFailure(Messages.bad("Could not read analytics/snapshots.jsonl; see the server log."));
            return 0;
        }
        source.sendSuccess(Messages::rule, false);
        source.sendSuccess(() -> Messages.title("CHARTER CURRENCY HISTORY"), false);
        if (lines.isEmpty()) {
            String why = s.analytics.enabled() ? "No snapshot yet. One is taken at startup and at each new day."
                    : "No snapshot yet, and analytics is off in settings.json.";
            source.sendSuccess(() -> Messages.body(why), false);
        }
        source.sendSuccess(() -> Messages.body("Coin in Gold Sovereigns. Carried coin counts online players only."), false);
        for (JsonObject line : lines) {
            String day = text(line, "day") + ("startup".equals(text(line, "reason")) ? ", at startup" : ", end of day");
            JsonObject coin = line.getAsJsonObject("coin");
            JsonObject today = line.getAsJsonObject("today");
            JsonObject conc = line.getAsJsonObject("concentration");
            JsonObject valor = line.getAsJsonObject("valor");
            String first = day + ": " + coin(num(coin, "counted")) + " counted. Banked " + coin(num(coin, "banked"))
                    + ", treasuries " + coin(num(coin, "treasuries")) + ", carried by " + num(coin, "onlinePlayers")
                    + " online " + coin(num(coin, "carriedOnline")) + ".";
            long sales = 0;
            JsonObject shop = line.getAsJsonObject("shop");
            if (shop != null) {
                for (var e : shop.entrySet()) sales += num(e.getValue().getAsJsonObject(), "purchases");
            }
            double share = conc == null || !conc.has("topShare") ? 0 : conc.get("topShare").getAsDouble();
            double gini = conc == null || !conc.has("gini") ? 0 : conc.get("gini").getAsDouble();
            String second = "  Minted " + coin(num(today, "minted")) + ", destroyed " + coin(num(today, "destroyed"))
                    + ", tax " + coin(num(today, "taxCollected")) + ". " + num(line, "accounts") + " accounts; top 10 hold "
                    + String.format(java.util.Locale.ROOT, "%.1f", share * 100) + "%, Gini "
                    + String.format(java.util.Locale.ROOT, "%.2f", gini) + ". Shop: " + sales + " sales. Valor earned "
                    + Wallet.format(num(valor, "earned")) + ".";
            source.sendSuccess(() -> Messages.body(first), false);
            source.sendSuccess(() -> Messages.body(second), false);
        }
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    /** Marks as {@code 1,234.5 Sovereigns}. */
    private static String coin(long marks) {
        return Wallet.sovereignWords(marks);
    }

    private static long num(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : 0;
    }

    private static String text(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "?";
    }

    /** Reload everything except accounts.json and the coin denominations. */
    private int reload(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        try {
            EconomySettings fresh = EconomySettings.load(configDir);
            s.settings.timezone = fresh.timezone;
            s.settings.mint = fresh.mint;
            s.settings.coinModels = fresh.coinModels;
            s.settings.analyticsEnabled = fresh.analyticsEnabled;
            if (s.analytics != null) s.analytics.setEnabled(fresh.analyticsEnabled);
            CoinStacks.models = fresh.coinModels;
            s.settings.shop.confirmAt = fresh.shop.confirmAt;
            s.settings.shop.commandRoots = fresh.shop.commandRoots;
            s.settings.pledgeWeeklyCap = fresh.pledgeWeeklyCap;
            s.mint.setRules(fresh.mint);

            s.earn.setConfig(EarnConfigFile.loadEarn(configDir, s.earn.config()));
            s.catalog = EarnConfigFile.loadCatalog(configDir, s.catalog);

            catalog.clear();
            for (ShopEntry entry : shopConfig.load(source.getServer().registryAccess()).all()) {
                catalog.put(entry);
            }
        } catch (RuntimeException e) {
            CharterCurrencyMod.LOG.error("Reload failed", e);
            source.sendFailure(Messages.bad("Reload failed; see the server log. Nothing was half applied "
                    + "that was not already in memory."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good("Reloaded settings, earn.json, renown_catalog.json and the shop. "
                + "currencies.json needs a restart."), true);
        s.log.admin(source.getTextName() + " reloaded the configuration");
        return 1;
    }
}
