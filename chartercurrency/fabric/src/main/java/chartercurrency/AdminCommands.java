package chartercurrency;

import chartercurrency.core.Analytics;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import chartercurrency.core.CoinInput;
import chartercurrency.core.Currency;
import chartercurrency.core.Denomination;
import chartercurrency.core.CurrencyRegistry;
import chartercurrency.core.EconomyService;
import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import chartercurrency.core.ShopStarter;
import chartercurrency.core.TxResult;
import chartercurrency.core.Wallet;
import chartercurrency.dialog.DialogTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * {@code /chartercurrency}, operator only.
 *
 * <p>Everything here mints or destroys currency out of thin air, or changes what
 * things cost, which is why it is behind permission level 2 and why every call is
 * written to the transaction log with {@code [Economy/Admin]} and the operator's name.
 * When the total supply jumps overnight the first question is whether a person did it,
 * and this is what answers that.
 *
 * <p>{@code add} and {@code remove} are deliberately the same {@code deposit} and
 * {@code withdraw} the players use, not a privileged path that skips validation. An
 * admin cannot push an account negative, because no one can.
 */
public final class AdminCommands {

    private final EconomyService economy;
    private final CurrencyRegistry currencies;
    private final NameCache names;
    private final TransactionLog log;
    private final ShopCatalog catalog;
    private final ShopConfig shopConfig;

    public AdminCommands(EconomyService economy, CurrencyRegistry currencies, NameCache names,
                         TransactionLog log, ShopCatalog catalog, ShopConfig shopConfig) {
        this.economy = economy;
        this.currencies = currencies;
        this.names = names;
        this.log = log;
        this.catalog = catalog;
        this.shopConfig = shopConfig;
    }

    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                // 26.x replaced integer op levels with a permission system.
                // Commands.hasPermission(...) builds the Predicate<CommandSourceStack>
                // that .requires() wants, and LEVEL_GAMEMASTERS is what used to be
                // op level 2 -- the same gate vanilla puts on /gamemode and /give.
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("help").executes(ctx -> {
                    CommandSourceStack source = ctx.getSource();
                    source.sendSuccess(Messages::rule, false);
                    source.sendSuccess(() -> Messages.title("CHARTER CURRENCY ADMIN"), false);
                    source.sendSuccess(Messages::blank, false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency balance <player>", "Check a player's balances"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency set <player> <amount> <coin|valor|marks>", "Set a balance (coin is whole Sovereigns)"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency add <player> <amount> <coin|valor|marks>", "Add to a balance"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency remove <player> <amount> <coin|valor|marks>", "Remove from a balance"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency fine <player> <Sovereigns> [kingdom]", "Fine a player; the kingdom gets it"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency earn <player> <source> [level] [run]", "Award Valor and Renown"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency income <player> <amount> <coin|marks> <source>", "Pay earned coin, counted by source"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency renown add|remove <kingdom|commons> <amount>", "Adjust Renown"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency renown earn <kingdom> <amount> <source>", "Renown earned, counts on /renown top"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency treasury add|remove <kingdom> <Sovereigns> [marks]", "Adjust a treasury"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency treasury pay|give <kingdom> <player> <Sovereigns> [marks]", "Spend a treasury"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency kingdom list|create|remove|set|lord", "Manual kingdoms (without Charter)"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency mint bind|unbind [x y z]|list", "Mint blocks"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency stats", "Supply and activity"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency reload", "Reload configuration"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop edit", "Edit the shop in a menu"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop list", "List all shop entries"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop reload", "Reload shop.json"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop restock", "Add the starter stock; reprice untouched starter entries"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop examples", "Add the Valor reward examples, all disabled"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop add <key> <item> <qty> <price> <currency>", "Add a shop entry"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop remove <key>", "Remove a shop entry"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop setprice <key> <price> <currency>", "Set an entry's price"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop setquantity <key> <qty>", "Set an entry's quantity"), false);
                    source.sendSuccess(() -> Messages.helpLine("/chartercurrency shop enable|disable <key>", "Toggle an entry"), false);
                    source.sendSuccess(Messages::rule, false);
                    return 1;
                }))
                .then(Commands.literal("balance")
                        .then(playerArg().executes(this::balance)))
                .then(Commands.literal("payments")
                        .then(playerArg().executes(ctx -> payments(ctx, 10))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, PaymentLookup.MAX_LINES))
                                        .executes(ctx -> payments(ctx, IntegerArgumentType.getInteger(ctx, "count"))))))
                .then(Commands.literal("set")
                        .then(playerArg().then(amountArg().then(currencyArg()
                                .executes(ctx -> apply(ctx, Op.SET))))))
                .then(Commands.literal("add")
                        .then(playerArg().then(amountArg().then(currencyArg()
                                .executes(ctx -> apply(ctx, Op.ADD))))))
                .then(Commands.literal("remove")
                        .then(playerArg().then(amountArg().then(currencyArg()
                                .executes(ctx -> apply(ctx, Op.REMOVE))))))
                // Earned coin from another mod (Wild Dungeons pays a clear this way): the same deposit as add, but
                // counted as income by source in the stats, the day's snapshot and the player's payments.
                .then(Commands.literal("income")
                        .then(playerArg().then(amountArg().then(currencyArg()
                                .then(Commands.argument("source", StringArgumentType.word())
                                        .executes(this::income))))))
                // Diagnostic only -- see DIALOGS_SPEC.md Part 3 and dialog/DialogTest.
                // Remove once the real dialogs it is de-risking are built.
                .then(Commands.literal("dialogtest").executes(this::dialogTest))
                .then(Commands.literal("shop")
                        .then(Commands.literal("edit").executes(this::shopEdit))
                        .then(Commands.literal("list").executes(this::shopList))
                        .then(Commands.literal("reload").executes(this::shopReload))
                        .then(Commands.literal("restock").executes(this::shopRestock))
                        .then(Commands.literal("examples").executes(this::shopExamples))
                        .then(Commands.literal("remove")
                                .then(entryArg().executes(this::shopRemove)))
                        .then(Commands.literal("enable")
                                .then(entryArg().executes(ctx -> shopToggle(ctx, true))))
                        .then(Commands.literal("disable")
                                .then(entryArg().executes(ctx -> shopToggle(ctx, false))))
                        .then(Commands.literal("setprice")
                                .then(entryArg()
                                        .then(Commands.argument("price", LongArgumentType.longArg(1))
                                                .then(currencyArg().executes(this::shopSetPrice)))))
                        .then(Commands.literal("setquantity")
                                .then(entryArg()
                                        .then(Commands.argument("quantity", IntegerArgumentType.integer(1))
                                                .executes(this::shopSetQuantity))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("key", StringArgumentType.word())
                                        .then(Commands.argument("item", StringArgumentType.string())
                                                .then(Commands.argument("quantity", IntegerArgumentType.integer(1))
                                                        .then(Commands.argument("price", LongArgumentType.longArg(1))
                                                                .then(currencyArg()
                                                                        .executes(this::shopAdd)))))))));
    }

    private enum Op { SET, ADD, REMOVE }

    private RequiredArgumentBuilder<CommandSourceStack, String> playerArg() {
        return Commands.argument("player", StringArgumentType.word()).suggests(knownPlayers());
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> amountArg() {
        return Commands.argument("amount", StringArgumentType.word());
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> currencyArg() {
        return Commands.argument("currency", StringArgumentType.word())
                .suggests((ctx, builder) ->
                        SharedSuggestionProvider.suggest(currencies.suggestions(), builder));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> entryArg() {
        return Commands.argument("entry", StringArgumentType.word())
                .suggests((ctx, builder) -> {
                    List<String> keys = new ArrayList<>();
                    for (ShopEntry entry : catalog.all()) keys.add(entry.key());
                    return SharedSuggestionProvider.suggest(keys, builder);
                });
    }

    // ---- /chartercurrency balance <player> ------------------------------------

    private int balance(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Optional<UUID> target = resolve(source, StringArgumentType.getString(ctx, "player"));
        if (target.isEmpty()) return 0;

        UUID id = target.get();
        String display = names.nameOf(id);
        source.sendSuccess(() -> Messages.body(display + "'s balances:"), false);
        for (Currency currency : currencies.all()) {
            long balance = economy.getBalance(id, currency);
            source.sendSuccess(() -> Messages.body("  ")
                    .append(Messages.balanceLine(currency, balance)), false);
        }
        return 1;
    }

    // ---- /chartercurrency payments <player> [count] ---------------------------

    /**
     * A player's last payments in and out, newest first, read from the analytics files off the server thread and
     * shown back on it. Staff only, like the rest of {@code /chartercurrency}.
     */
    private int payments(CommandContext<CommandSourceStack> ctx, int count) {
        CommandSourceStack source = ctx.getSource();
        Optional<UUID> target = resolve(source, StringArgumentType.getString(ctx, "player"));
        if (target.isEmpty()) return 0;
        Services s = Services.current;
        if (s == null || s.analytics == null || !s.analytics.enabled()) {
            source.sendFailure(Messages.bad("Analytics is off, so there is no payment history."));
            return 0;
        }
        UUID id = target.get();
        String display = names.nameOf(id);
        Currency coin = currencies.coin();
        java.time.ZoneId zone = s.settings.zone();
        net.minecraft.server.MinecraftServer server = source.getServer();
        PaymentLookup.lookup(s.analytics.directory(), java.time.LocalDate.ofEpochDay(s.settings.today()), id, count)
                .whenComplete((lines, error) -> server.execute(() -> {
                    if (error != null || lines == null) {
                        source.sendFailure(Messages.bad("Could not read the payment history."));
                        return;
                    }
                    source.sendSuccess(() -> Messages.body(display + "'s payments, newest first:"), false);
                    if (lines.isEmpty()) {
                        source.sendSuccess(() -> Messages.body("  None in the last " + PaymentLookup.MAX_DAYS + " days."), false);
                    }
                    java.time.format.DateTimeFormatter when = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm");
                    for (chartercurrency.core.PaymentHistory.Line l : lines) {
                        boolean in = chartercurrency.core.PaymentHistory.IN.equals(l.direction());
                        String other = l.kind().startsWith("treasury") && l.otherId() != null
                                ? chartercurrency.core.KingdomNames.name(s.kingdoms.source(), l.otherId()) : l.other();
                        String text = "  " + when.format(java.time.Instant.ofEpochMilli(l.at()).atZone(zone))
                                + "  " + (in ? "+" : "-") + coin.describe(l.marks())
                                + (in ? " from " : " to ") + other + " (" + l.kind() + ")";
                        source.sendSuccess(() -> in ? Messages.good(text) : Messages.bad(text), false);
                    }
                }));
        return 1;
    }

    // ---- set / add / remove -------------------------------------------------

    private int apply(CommandContext<CommandSourceStack> ctx, Op op) {
        CommandSourceStack source = ctx.getSource();
        Optional<UUID> target = resolve(source, StringArgumentType.getString(ctx, "player"));
        if (target.isEmpty()) return 0;
        Optional<Currency> maybeCurrency = resolveCurrency(ctx);
        if (maybeCurrency.isEmpty()) return 0;

        UUID id = target.get();
        Currency currency = maybeCurrency.get();
        String display = names.nameOf(id);
        String raw = StringArgumentType.getString(ctx, "amount");

        long amount;
        if (op == Op.SET) {
            // set 0 is meaningful -- it is how you clear an account -- so it does not
            // go through the positive-amounts-only parser the others use.
            try {
                amount = Long.parseLong(raw);
            } catch (NumberFormatException e) {
                source.sendFailure(Messages.bad("'" + raw + "' is not a number."));
                return 0;
            }
            if (amount < 0) {
                source.sendFailure(Messages.bad("Balance cannot be negative."));
                return 0;
            }
        } else {
            OptionalLong parsed = EconomyCommands.parseAmount(source, raw);
            if (parsed.isEmpty()) return 0;
            amount = parsed.getAsLong();
        }
        // Coin is typed as players type it (owner, 2026-11-07): a bare number, or the word coin, is whole
        // Sovereigns, and a coin word names its own coin, so a script that means Marks says "marks". Valor is 1 a unit.
        Denomination named = currencies.resolveWord(StringArgumentType.getString(ctx, "currency"))
                .map(CurrencyRegistry.Word::denomination).orElse(null);
        amount = CoinInput.marks(amount, currency, named);
        if (amount < 0) {
            source.sendFailure(Messages.bad("That would exceed the maximum balance."));
            return 0;
        }

        long before = economy.getBalance(id, currency);
        TxResult result = switch (op) {
            case SET -> economy.set(id, currency, amount);
            case ADD -> economy.deposit(id, currency, amount);
            case REMOVE -> economy.withdraw(id, currency, amount);
        };

        if (!result.ok()) {
            source.sendFailure(Messages.bad(switch (result.status()) {
                case INSUFFICIENT_FUNDS -> display + " only has "
                        + currency.describe(result.actorBalance()) + ".";
                case OVERFLOW -> "That would exceed the maximum balance.";
                default -> "That is not a valid amount.";
            }));
            return 0;
        }

        long typed = amount;
        String verb = switch (op) {
            case SET -> "set " + display + "'s " + currency.id() + " balance to " + currency.describe(typed);
            case ADD -> "added " + currency.describe(typed) + " to " + display;
            case REMOVE -> "removed " + currency.describe(typed) + " from " + display;
        };

        long finalBalance = result.actorBalance();
        source.sendSuccess(() -> Messages.good(capitalise(verb) + ".")
                .append(Messages.body(" Balance: "))
                .append(Messages.amount(currency, finalBalance)), true);

        // The operator's name, not "an admin" -- on a server with several operators
        // "who did this" is the entire point of the line.
        log.admin(source.getTextName() + " " + verb + " (balance " + finalBalance + ")",
                Analytics.Event.of(Analytics.ADMIN_BALANCE).player(id, display).currency(currency.id())
                        .amount(amount).balanceAfter(finalBalance)
                        .put("op", op.name().toLowerCase(java.util.Locale.ROOT))
                        .put("delta", finalBalance - before).put("by", source.getTextName()));

        ServerPlayer online = source.getServer().getPlayerList().getPlayer(id);
        if (online != null) {
            online.sendSystemMessage(Messages.body("An administrator adjusted your "
                    + currency.displayName() + " balance."));
            online.sendSystemMessage(Messages.balanceLine(currency, finalBalance));
        }
        return 1;
    }

    // ---- /chartercurrency income -----------------------------------------------

    private static final java.util.regex.Pattern SOURCE = java.util.regex.Pattern.compile("[a-z0-9_]{1,32}");

    int income(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Services s = Services.current;
        String from = StringArgumentType.getString(ctx, "source").toLowerCase(java.util.Locale.ROOT);
        if (!SOURCE.matcher(from).matches()) {
            source.sendFailure(Messages.bad("Source is one word: letters, numbers and _."));
            return 0;
        }
        Optional<UUID> target = resolve(source, StringArgumentType.getString(ctx, "player"));
        if (target.isEmpty()) return 0;
        Optional<Currency> maybeCurrency = resolveCurrency(ctx);
        if (maybeCurrency.isEmpty()) return 0;
        Currency currency = maybeCurrency.get();
        if (s == null || !currency.id().equals(s.coin().id())) {
            source.sendFailure(Messages.bad("Income is paid in coin. Valor goes through /chartercurrency earn."));
            return 0;
        }
        OptionalLong parsed = EconomyCommands.parseAmount(source, StringArgumentType.getString(ctx, "amount"));
        if (parsed.isEmpty()) return 0;
        Denomination named = currencies.resolveWord(StringArgumentType.getString(ctx, "currency"))
                .map(CurrencyRegistry.Word::denomination).orElse(null);
        long marks = CoinInput.marks(parsed.getAsLong(), currency, named);
        if (marks < 0) {
            source.sendFailure(Messages.bad("That would exceed the maximum balance."));
            return 0;
        }

        UUID id = target.get();
        String display = names.nameOf(id);
        TxResult result = economy.deposit(id, currency, marks);
        if (!result.ok()) {
            source.sendFailure(Messages.bad(result.status() == chartercurrency.core.TxStatus.OVERFLOW
                    ? "That would exceed the maximum balance." : "That is not a valid amount."));
            return 0;
        }
        long balance = result.actorBalance();
        s.book.addIncome(from, s.settings.today(), marks);
        log.tx(display + " earned " + currency.describe(marks) + " from " + from + " (balance " + balance + ")",
                Analytics.Event.of(Analytics.INCOME).player(id, display).currency(Analytics.COIN)
                        .amount(marks).balanceAfter(balance).put("source", from).put("by", source.getTextName()));
        s.flushMoney.run();

        source.sendSuccess(() -> Messages.good("Paid " + currency.describe(marks) + " to " + display
                + " (" + from + ").").append(Messages.body(" Balance: ")).append(Messages.amount(currency, balance)),
                false);
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(id);
        if (online != null) online.sendSystemMessage(Messages.good("+" + currency.describe(marks) + " to your bank."));
        return 1;
    }

    // ---- /chartercurrency dialogtest -------------------------------------------

    /**
     * Opens {@link DialogTest}: one of every unconfirmed input control, wired to print
     * whatever the client actually submits. See {@code DIALOGS_SPEC.md} Part 3.
     */
    private int dialogTest(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Messages.bad("The dialog test needs a screen -- run it as a player."));
            return 0;
        }
        DialogTest.open(player);
        return 1;
    }

    // ---- /chartercurrency shop ------------------------------------------------

    /**
     * The whole of {@code shop.json} as a menu. Needs a player, because it is a screen --
     * console keeps the chat commands below, which do the same things through the same
     * catalog and the same {@link ShopConfig#save}.
     */
    private int shopEdit(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Messages.bad("The shop editor is a screen -- run it as a player."));
            source.sendFailure(Messages.body("From console, use /chartercurrency shop list."));
            return 0;
        }
        ShopAdminMenu.open(player, catalog, shopConfig, currencies, log);
        return 1;
    }

    private int shopList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (catalog.size() == 0) {
            source.sendSuccess(() -> Messages.body("The shop is empty."), false);
            return 1;
        }
        for (ShopEntry entry : catalog.all()) {
            String state = !entry.enabled() ? " [disabled]" : entry.isValid() ? "" : " [INVALID]";
            String goods = entry.hasItem() ? entry.quantity() + "x " + entry.itemId()
                    : "runs " + entry.details().command();
            source.sendSuccess(() -> Messages.body(entry.key() + ": " + goods + " for " + entry.describePrice()
                    + " (" + entry.category() + ")" + state), false);
        }
        return 1;
    }

    private int shopReload(CommandContext<CommandSourceStack> ctx) {
        ConfigReload.Line line = ConfigReload.shop(shopConfig, catalog, ctx.getSource().registryAccess());
        if (!line.ok()) {
            ctx.getSource().sendFailure(Messages.bad(line.text()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good(line.text()), true);
        log.admin(ctx.getSource().getTextName() + " reloaded the shop config: " + line.detail());
        return 1;
    }

    private int shopExamples(CommandContext<CommandSourceStack> ctx) {
        int added = ShopStarter.addRewardExamples(catalog);
        if (added > 0) shopConfig.save(catalog);
        ctx.getSource().sendSuccess(() -> Messages.good("Added " + added + " Valor reward examples, all disabled. "
                + "Set a price, then /chartercurrency shop enable <key>."), true);
        log.admin(ctx.getSource().getTextName() + " added " + added + " shop reward examples");
        return 1;
    }

    private int shopRestock(CommandContext<CommandSourceStack> ctx) {
        ShopStarter.Restock done = ShopStarter.restock(catalog);
        if (done.added() + done.updated() > 0) shopConfig.save(catalog);
        ctx.getSource().sendSuccess(() -> Messages.good("Restocked: " + done.added() + " added, "
                + done.updated() + " repriced, " + done.kept() + " left as you set them ("
                + catalog.size() + " entries)."), true);
        log.admin(ctx.getSource().getTextName() + " restocked the shop: " + done.added() + " added, "
                + done.updated() + " repriced, " + done.kept() + " kept");
        return 1;
    }

    private int shopAdd(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Optional<Currency> currency = resolveCurrency(ctx);
        if (currency.isEmpty()) return 0;

        String key = StringArgumentType.getString(ctx, "key").toLowerCase(java.util.Locale.ROOT);
        String itemId = StringArgumentType.getString(ctx, "item");
        int quantity = IntegerArgumentType.getInteger(ctx, "quantity");
        long price = LongArgumentType.getLong(ctx, "price");

        if (SuiteItems.isSuiteItemId(itemId)) {
            String suiteId = SuiteItems.idFrom(itemId);
            if (SuiteItems.baseItem(suiteId).isEmpty()) {
                source.sendFailure(Messages.bad("No such suite item: " + itemId));
                return 0;
            }
        } else if (ItemBank.resolve(itemId).isEmpty()) {
            source.sendFailure(Messages.bad("No such item: " + itemId));
            return 0;
        }

        catalog.put(ShopEntry.of(key, itemId, quantity, currency.get(), price, "Goods"));
        shopConfig.save(catalog);
        source.sendSuccess(() -> Messages.good("Added " + key + ": " + quantity + "x "
                + itemId + " for " + currency.get().describe(price) + "."), true);
        log.admin(source.getTextName() + " added shop entry " + key);
        return 1;
    }

    private int shopRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String key = StringArgumentType.getString(ctx, "entry");
        if (!catalog.remove(key)) {
            source.sendFailure(Messages.bad("No shop entry called '" + key + "'."));
            return 0;
        }
        shopConfig.save(catalog);
        source.sendSuccess(() -> Messages.good("Removed shop entry " + key + "."), true);
        log.admin(source.getTextName() + " removed shop entry " + key);
        return 1;
    }

    private int shopSetPrice(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Optional<ShopEntry> found = requireEntry(ctx);
        if (found.isEmpty()) return 0;
        Optional<Currency> currency = resolveCurrency(ctx);
        if (currency.isEmpty()) return 0;

        ShopEntry entry = found.get();
        long price = LongArgumentType.getLong(ctx, "price");
        // Replaces the whole price rather than editing one line of it. A command that
        // edits one currency of a compound price needs a way to remove a line too,
        // and that is a config-file job, not a chat-command job.
        Map<Currency, Long> newPrice = new LinkedHashMap<>();
        newPrice.put(currency.get(), price);
        catalog.put(entry.withPrice(newPrice));
        shopConfig.save(catalog);

        source.sendSuccess(() -> Messages.good(entry.key() + " now costs "
                + currency.get().describe(price) + "."), true);
        log.admin(source.getTextName() + " set " + entry.key() + " price to "
                + price + " " + currency.get().id());
        return 1;
    }

    private int shopSetQuantity(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Optional<ShopEntry> found = requireEntry(ctx);
        if (found.isEmpty()) return 0;

        ShopEntry entry = found.get();
        int quantity = IntegerArgumentType.getInteger(ctx, "quantity");
        catalog.put(entry.withQuantity(quantity));
        shopConfig.save(catalog);

        source.sendSuccess(() -> Messages.good(entry.key() + " now grants "
                + quantity + "x " + entry.itemId() + "."), true);
        log.admin(source.getTextName() + " set " + entry.key() + " quantity to " + quantity);
        return 1;
    }

    private int shopToggle(CommandContext<CommandSourceStack> ctx, boolean enabled) {
        CommandSourceStack source = ctx.getSource();
        Optional<ShopEntry> found = requireEntry(ctx);
        if (found.isEmpty()) return 0;

        ShopEntry entry = found.get();
        catalog.put(entry.withEnabled(enabled));
        shopConfig.save(catalog);

        source.sendSuccess(() -> Messages.good(entry.key() + " is now "
                + (enabled ? "enabled" : "disabled") + "."), true);
        log.admin(source.getTextName() + (enabled ? " enabled " : " disabled ") + entry.key());
        return 1;
    }

    // ---- helpers -------------------------------------------------------------

    private Optional<ShopEntry> requireEntry(CommandContext<CommandSourceStack> ctx) {
        String key = StringArgumentType.getString(ctx, "entry");
        Optional<ShopEntry> found = catalog.find(key);
        if (found.isEmpty()) {
            ctx.getSource().sendFailure(Messages.bad("No shop entry called '" + key + "'."));
        }
        return found;
    }

    private Optional<Currency> resolveCurrency(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "currency");
        Optional<Currency> currency = currencies.resolve(raw);
        if (currency.isEmpty()) {
            ctx.getSource().sendFailure(Messages.bad("Unknown currency '" + raw + "'."));
        }
        return currency;
    }

    private Optional<UUID> resolve(CommandSourceStack source, String name) {
        ServerPlayer online = source.getServer().getPlayerList().getPlayerByName(name);
        if (online != null) return Optional.of(online.getUUID());

        Optional<UUID> cached = names.resolve(name);
        if (cached.isEmpty()) {
            source.sendFailure(Messages.bad("No player named '" + name
                    + "' has been seen on this server."));
        }
        return cached;
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private SuggestionProvider<CommandSourceStack> knownPlayers() {
        return (ctx, builder) -> {
            List<String> options = new ArrayList<>(ctx.getSource().getOnlinePlayerNames());
            for (String name : names.knownNames()) {
                if (!options.contains(name)) options.add(name);
            }
            return SharedSuggestionProvider.suggest(options, builder);
        };
    }
}
