package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.EarnService;
import chartercurrency.core.KingdomNames;
import chartercurrency.core.KingdomSource;
import chartercurrency.core.Treasury;
import chartercurrency.core.Wallet;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The earn endpoint, the Renown commands and the Renown catalogue.
 *
 * <p>Every Valor and Renown award goes through {@code /chartercurrency earn}; Pocket
 * Dungeons reaches it through its {@code payoutCommand}. The rules are
 * {@link EarnService}, under test. Only the Lord of a kingdom (and ops) can spend its
 * Renown, and what a purchase does is whatever commands the catalogue entry lists.
 */
final class RenownCommands {

    private final Services s;
    private final TreasuryCommands treasuryCommands;

    RenownCommands(Services services, TreasuryCommands treasuryCommands) {
        this.s = services;
        this.treasuryCommands = treasuryCommands;
    }

    void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // earn, and the admin Renown adjustment, under the admin root
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("earn")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(playerNames(c.getSource()), b))
                                .then(Commands.argument("source", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                s.earn.config().sources().keySet(), b))
                                        .executes(ctx -> earn(ctx, 0, null))
                                        .then(Commands.argument("level", IntegerArgumentType.integer(0))
                                                .executes(ctx -> earn(ctx, IntegerArgumentType.getInteger(ctx, "level"), null))
                                                .then(Commands.argument("run", StringArgumentType.word())
                                                        .executes(ctx -> earn(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "level"),
                                                                StringArgumentType.getString(ctx, "run"))))))))
                .then(Commands.literal("renown")
                        .then(Commands.literal("add").then(renownTarget(true)))
                        .then(Commands.literal("earn").then(Commands.argument("kingdom", StringArgumentType.string())
                                .suggests(KingdomArgs.names(this::src, true))
                                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                        .then(Commands.argument("source", StringArgumentType.word())
                                                .executes(ctx -> earned(ctx, StringArgumentType.getString(ctx, "source")))))))
                        .then(Commands.literal("remove").then(renownTarget(false)))
                        .then(Commands.literal("rewards").executes(this::addRewards))
                        .then(Commands.literal("prizes").executes(this::prizes))
                        .then(Commands.literal("prize").then(Commands.literal("paid")
                                .then(Commands.argument("id", IntegerArgumentType.integer(1))
                                        .executes(ctx -> prizePaid(ctx, IntegerArgumentType.getInteger(ctx, "id"))))))));

        dispatcher.register(Commands.literal("renown")
                .executes(this::overview)
                .then(Commands.literal("catalog").executes(this::catalog))
                .then(Commands.literal("shop").executes(this::catalog))
                .then(Commands.literal("top").executes(this::top))
                .then(Commands.literal("ledger")
                        .executes(ctx -> treasuryCommands.showLedger(ctx.getSource(), "renown", 1, null))
                        .then(Commands.argument("options", StringArgumentType.greedyString())
                                .executes(this::ledger)))
                .then(Commands.literal("buy")
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        s.catalog.stream().map(Treasury.CatalogEntry::key).toList(), b))
                                .executes(ctx -> buy(ctx, ""))
                                .then(Commands.argument("options", StringArgumentType.greedyString())
                                        .executes(ctx -> buy(ctx, StringArgumentType.getString(ctx, "options")))))));
    }

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> renownTarget(boolean add) {
        return Commands.argument("kingdom", StringArgumentType.string())
                .suggests(KingdomArgs.names(this::src, true))
                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                        .executes(ctx -> adjust(ctx, add)));
    }

    private List<String> playerNames(CommandSourceStack source) {
        List<String> out = new ArrayList<>(source.getOnlinePlayerNames());
        for (String n : s.names.knownNames()) if (!out.contains(n)) out.add(n);
        return out;
    }

    private KingdomSource src() {
        return s.kingdoms.source();
    }

    // ---- /chartercurrency earn ---------------------------------------------

    /** Returns the Valor paid: 0 for +0 or a failure. Other mods read it; the line's wording is read too. */
    private int earn(CommandContext<CommandSourceStack> ctx, int level, String run) {
        CommandSourceStack source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "player");
        String sourceKey = StringArgumentType.getString(ctx, "source");

        ServerPlayer online = source.getServer().getPlayerList().getPlayerByName(name);
        Optional<UUID> id = online != null ? Optional.of(online.getUUID()) : s.names.resolve(name);
        if (id.isEmpty()) {
            source.sendFailure(Messages.bad("No player named '" + name + "' has been seen on this server."));
            return 0;
        }

        // The kingdom is asked at the moment of the award. If it cannot be answered,
        // nothing is awarded: Renown must not land in the wrong place.
        String kingdom;
        try {
            kingdom = src().kingdomOf(id.get()).orElse(null);
        } catch (RuntimeException e) {
            CharterCurrencyMod.LOG.warn("Kingdom lookup failed during an award", e);
            source.sendFailure(Messages.bad("The kingdom records cannot be reached. Nothing was awarded."));
            return 0;
        }

        String display = online != null ? online.getName().getString() : s.names.nameOf(id.get());
        EarnService.Result r = s.earn.award(id.get(), display, kingdom, sourceKey, level, run, s.settings.today());
        if (!r.ok()) {
            source.sendFailure(Messages.bad("Unknown earn source '" + sourceKey + "'. Try: "
                    + String.join(", ", s.earn.config().sources().keySet())));
            return 0;
        }

        String line = line(r, kingdom);
        if (online != null) online.sendSystemMessage(Messages.good(line));
        // A wild dungeon clear also counts toward a Kingdom Orders dungeon deed.
        if ("dungeon".equals(sourceKey) && s.orders != null) {
            try {
                s.orders.dungeonCleared(id.get(), display, kingdom, level);
            } catch (RuntimeException e) {
                CharterCurrencyMod.LOG.error("Kingdom Orders failed on a dungeon clear", e);
            }
        }
        source.sendSuccess(() -> Messages.good("Awarded " + display + ": " + line), true);
        s.log.tx(display + " earned " + r.valor() + " Valor from " + sourceKey
                + (level > 0 ? " level " + level : "") + (run != null ? " run " + run : "")
                + "; Renown " + r.renown() + " to " + r.renownTarget() + " (" + r.outcome() + ")",
                Analytics.Event.of(Analytics.VALOR_EARN).player(id.get(), display).kingdom(kingdom)
                        .currency("valor").amount(r.valor()).put("source", sourceKey)
                        .put("level", level).put("run", run).put("valorRaw", r.valorRaw())
                        .put("halved", r.halved()).put("hardCapped", r.hardCapped())
                        .put("renown", r.renown()).put("renownTo", r.renownTarget())
                        .put("outcome", String.valueOf(r.outcome())));
        // The result is the Valor paid, so a mod running this from the console reads the real amount without
        // parsing the line (Wild Dungeons, 2026-11-12). +0 and every failure return 0.
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, r.valor()));
    }

    /** The one line the player sees (SPEC 6.5). */
    static String line(EarnService.Result r, String kingdom) {
        boolean commons = r.outcome() == EarnService.RenownOutcome.CREDITED && kingdom == null;
        StringBuilder out = new StringBuilder("+" + Wallet.format(r.valor()) + " Valor");
        // Said out loud for the Commons: the same number on both halves read as the Valor going away.
        if (commons) out.append(", all yours");
        if (r.halved()) out.append(" (daily limit reached, half rate)");
        else if (r.hardCapped() && r.valor() == 0) out.append(" (daily limit reached)");
        out.append('.');
        switch (r.outcome()) {
            case CREDITED -> {
                if (kingdom == null) {
                    out.append(" ").append(Wallet.format(r.renown()))
                            .append(" Renown to the Commons (no kingdom).");
                } else {
                    out.append(" Your kingdom gained ").append(Wallet.format(r.renown())).append(" Renown.");
                }
            }
            case PROBATION -> out.append(" Renown starts counting for your kingdom in ")
                    .append(r.probationDaysLeft()).append(r.probationDaysLeft() == 1 ? " day." : " days.");
            default -> { }
        }
        return out.toString();
    }

    // ---- admin: renown add/remove ------------------------------------------

    private int adjust(CommandContext<CommandSourceStack> ctx, boolean add) {
        CommandSourceStack source = ctx.getSource();
        String typed = StringArgumentType.getString(ctx, "kingdom");
        Optional<String> org = KingdomNames.resolve(src(), typed, true);
        if (org.isEmpty()) {
            source.sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
            return 0;
        }
        long amount = LongArgumentType.getLong(ctx, "amount");
        // A staff add counts as earned, so it raises the /renown top ranking (owner, 2026-11-16). A remove
        // takes from the balance only, as spending does.
        boolean done = add
                ? s.treasury.creditRenown(org.get(), amount, "admin_add", source.getTextName(), "")
                : s.treasury.adjustRenown(org.get(), -amount, source.getTextName());
        if (!done) {
            source.sendFailure(Messages.bad(add ? "That would exceed the maximum."
                    : "That kingdom only has " + Wallet.format(s.treasury.renown(org.get())) + " Renown."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good((add ? "Added " : "Removed ") + Wallet.format(amount)
                + " Renown " + (add ? "to " : "from ") + KingdomNames.name(src(), org.get()) + ". Now "
                + Wallet.format(s.treasury.renown(org.get())) + " to spend."), true);
        if (add) {
            // The 2026-11-16 mix up: an add is not a buy.
            source.sendSuccess(() -> Messages.body("Nothing was bought. The Lord still buys in /renown shop."), false);
            RenownShop.arrived(s, source.getServer(), org.get(), amount, "from staff");
        }
        s.log.admin(source.getTextName() + (add ? " added " : " removed ") + amount + " Renown "
                + (add ? "to " : "from ") + KingdomNames.traced(src(), org.get()),
                Analytics.Event.of(Analytics.RENOWN_ADMIN).kingdom(org.get()).currency("renown")
                        .amount(amount).balanceAfter(s.treasury.renown(org.get()))
                        .put("delta", add ? amount : -amount).put("by", source.getTextName()));
        return 1;
    }

    // ---- admin: renown earn --------------------------------------------------

    /**
     * Renown a kingdom earned outside the earn endpoint, such as warfare's Pay the Turnout
     * ({@code battle_turnout}, {@code assault_turnout}). Unlike {@code add} it counts as earned, so it raises the
     * lifetime total that {@code /renown top} ranks. No per-player cap or probation: the caller already applies its own.
     */
    private int earned(CommandContext<CommandSourceStack> ctx, String reason) {
        CommandSourceStack source = ctx.getSource();
        String typed = StringArgumentType.getString(ctx, "kingdom");
        Optional<String> org = KingdomNames.resolve(src(), typed, true);
        if (org.isEmpty()) {
            source.sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
            return 0;
        }
        long amount = LongArgumentType.getLong(ctx, "amount");
        if (!s.treasury.creditRenown(org.get(), amount, "earned", source.getTextName(), reason)) {
            source.sendFailure(Messages.bad("That would exceed the maximum."));
            return 0;
        }
        source.sendSuccess(() -> Messages.good("Credited " + Wallet.format(amount) + " earned Renown to "
                + KingdomNames.name(src(), org.get()) + "."), true);
        RenownShop.arrived(s, source.getServer(), org.get(), amount,
                reason.toLowerCase(Locale.ROOT).contains("turnout") ? "for the fight" : "earned");
        s.log.admin(source.getTextName() + " credited " + amount + " earned Renown to "
                + KingdomNames.traced(src(), org.get()) + " (" + reason + ")",
                Analytics.Event.of(Analytics.RENOWN_ADMIN).kingdom(org.get()).currency("renown")
                        .amount(amount).balanceAfter(s.treasury.renown(org.get()))
                        .put("delta", amount).put("earned", true).put("reason", reason)
                        .put("by", source.getTextName()));
        return 1;
    }

    // ---- /renown ------------------------------------------------------------

    private int overview(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        String org = null;
        if (player != null) {
            try {
                org = src().kingdomOf(player.getUUID()).orElse(null);
            } catch (RuntimeException e) {
                source.sendFailure(Messages.bad("The kingdom records cannot be reached right now."));
                return 0;
            }
        }
        source.sendSuccess(Messages::rule, false);
        if (org == null) {
            source.sendSuccess(() -> Messages.title("RENOWN"), false);
            source.sendSuccess(() -> Messages.body("No kingdom, so Renown goes to the Commons ("
                    + Wallet.format(s.treasury.renown(Treasury.COMMONS)) + " so far). Valor stays yours."), false);
        } else {
            String id = org;
            source.sendSuccess(() -> Messages.title(KingdomNames.name(src(), id).toUpperCase(Locale.ROOT) + " RENOWN"), false);
            source.sendSuccess(() -> Messages.good(Wallet.format(s.treasury.renown(id)) + " Renown to spend"), false);
            source.sendSuccess(() -> Messages.body("Earned in all: " + Wallet.format(s.treasury.renownLifetime(id))
                    + " (this is what /renown top ranks)"), false);
            List<String> bought = new ArrayList<>();
            for (Treasury.CatalogEntry e : s.catalog) {
                int n = s.treasury.bought(id, e.key());
                if (n > 0) bought.add(e.name() + (n > 1 ? " x" + n : ""));
            }
            source.sendSuccess(() -> Messages.body("Bought: " + (bought.isEmpty() ? "nothing yet" : String.join(", ", bought))), false);
            List<String> honours = s.treasury.honours(id, s.catalog);
            if (!honours.isEmpty()) source.sendSuccess(() -> Messages.good("Honours: " + String.join(", ", honours)), false);
        }
        source.sendSuccess(() -> Messages.body("/renown shop   /renown top   /renown ledger"), false);
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    private int catalog(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        // A player gets the same screen as the shop's Renown tile (owner, 2026-11-16); the console keeps the list.
        if (player != null) {
            RenownShop.open(player);
            return 1;
        }
        String org = null;
        if (player != null) {
            try {
                org = src().kingdomOf(player.getUUID()).orElse(null);
            } catch (RuntimeException e) {
                // show the catalogue without ownership
            }
        }
        String id = org;
        source.sendSuccess(Messages::rule, false);
        source.sendSuccess(() -> Messages.title("RENOWN CATALOGUE"), false);
        long today = s.settings.today();
        for (Treasury.CatalogEntry e : s.catalog) {
            int n = id == null ? 0 : s.treasury.bought(id, e.key());
            long price = id == null ? e.cost() : s.treasury.priceFor(id, e);
            boolean affordable = id != null && s.treasury.renown(id) >= price;
            String state = n > 0 && !e.repeatable() ? "bought"
                    : e.maxBuys() > 0 && n >= e.maxBuys() ? "all " + e.maxBuys() + " bought"
                    : id != null && s.treasury.leftThisWeek(id, e, today) <= 0 ? "next week"
                    : (affordable ? "affordable" : "not yet");
            String count = e.maxBuys() > 0 && n > 0 && n < e.maxBuys() ? "  " + n + "/" + e.maxBuys() : "";
            source.sendSuccess(() -> Messages.body(e.key() + "  " + e.name() + "  " + Wallet.format(price)
                    + " Renown  [" + state + "]" + count), false);
            if (!e.description().isBlank()) source.sendSuccess(() -> Messages.helpLine("", e.description()), false);
            if (e.requires() != null && !e.requires().isBlank()) {
                source.sendSuccess(() -> Messages.helpLine("", "Needs " + e.requires()), false);
            }
        }
        source.sendSuccess(() -> Messages.body("The Lord buys in /renown shop or with /renown buy <key>"), false);
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    private int top(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<String> ids = new ArrayList<>(s.treasury.orgIds());
        ids.remove(Treasury.COMMONS);
        ids.removeIf(id -> s.treasury.renownLifetime(id) <= 0);
        ids.sort(Comparator.comparingLong((String id) -> s.treasury.renownLifetime(id)).reversed()
                .thenComparing(id -> id));
        source.sendSuccess(Messages::rule, false);
        source.sendSuccess(() -> Messages.title("RENOWN TOP"), false);
        String own = null;
        if (source.getPlayer() != null) {
            try {
                own = src().kingdomOf(source.getPlayer().getUUID()).orElse(null);
            } catch (RuntimeException e) {
                own = null;
            }
        }
        for (String line : topLines(ids, own)) source.sendSuccess(() -> Messages.body(line), false);
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    /**
     * The /renown top lines after the title (2026-11-16): ranked by Renown earned in all, labelled so, with the
     * viewer's own kingdom showing what it has to spend. Staff gifts count as earned; spending never lowers it.
     */
    List<String> topLines(List<String> ranked, String own) {
        List<String> out = new ArrayList<>();
        out.add("Ranked by Renown earned in all.");
        if (ranked.isEmpty()) out.add("No kingdom has earned Renown yet.");
        for (int i = 0; i < Math.min(10, ranked.size()); i++) {
            String id = ranked.get(i);
            List<String> honours = s.treasury.honours(id, s.catalog);
            out.add(String.format("%2d. %s  %s earned", i + 1, KingdomNames.name(src(), id),
                    Wallet.format(s.treasury.renownLifetime(id)))
                    + (id.equals(own) ? "  (" + Wallet.format(s.treasury.renown(id)) + " to spend)" : "")
                    + (honours.isEmpty() ? "" : "  " + String.join(" ", honours)));
        }
        if (own != null && !Treasury.COMMONS.equals(own) && !ranked.subList(0, Math.min(10, ranked.size())).contains(own)) {
            out.add(KingdomNames.name(src(), own) + ": " + Wallet.format(s.treasury.renownLifetime(own)) + " earned, "
                    + Wallet.format(s.treasury.renown(own)) + " to spend");
        }
        out.add("Staff gifts count. Spending doesn't lower it.");
        return out;
    }

    private int ledger(CommandContext<CommandSourceStack> ctx) {
        int page = 1;
        StringBuilder kingdom = new StringBuilder();
        for (String t : StringArgumentType.getString(ctx, "options").trim().split("\\s+")) {
            if (t.isEmpty()) continue;
            if (t.chars().allMatch(Character::isDigit)) page = Math.max(1, Integer.parseInt(t));
            else kingdom.append(kingdom.length() > 0 ? " " : "").append(t);
        }
        return treasuryCommands.showLedger(ctx.getSource(), "renown", page,
                kingdom.length() == 0 ? null : kingdom.toString());
    }

    // ---- /renown buy --------------------------------------------------------

    private int buy(CommandContext<CommandSourceStack> ctx, String options) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        boolean confirmed = false;
        StringBuilder kingdomWords = new StringBuilder();
        for (String t : options.trim().split("\\s+")) {
            if (t.isEmpty()) continue;
            if (t.equalsIgnoreCase("confirm")) confirmed = true;
            else kingdomWords.append(kingdomWords.length() > 0 ? " " : "").append(t);
        }
        String kingdomArg = kingdomWords.length() == 0 ? null : kingdomWords.toString();
        boolean op = TreasuryCommands.isOp(source);

        String key = StringArgumentType.getString(ctx, "key");
        Treasury.CatalogEntry entry = s.catalog.stream()
                .filter(e -> e.key().equalsIgnoreCase(key)).findFirst().orElse(null);
        if (entry == null) {
            source.sendFailure(Messages.bad("Nothing in the catalogue is called '" + key + "'. /renown catalog"));
            return 0;
        }

        // Which organization: the player's kingdom, or a named one for ops. Commons is
        // bought from by ops only.
        String org;
        if (kingdomArg != null) {
            if (!op) {
                source.sendFailure(Messages.bad("Only ops can name a kingdom here."));
                return 0;
            }
            Optional<String> found = KingdomNames.resolve(src(), kingdomArg, true);
            if (found.isEmpty()) {
                source.sendFailure(Messages.bad("No kingdom called '" + kingdomArg + "'."));
                return 0;
            }
            org = found.get();
        } else {
            try {
                org = src().kingdomOf(player.getUUID()).orElse(null);
            } catch (RuntimeException e) {
                source.sendFailure(Messages.bad("The kingdom records cannot be reached right now."));
                return 0;
            }
            if (org == null) {
                source.sendFailure(Messages.bad("You are not in a kingdom."));
                return 0;
            }
        }

        boolean allowed;
        if (Treasury.COMMONS.equals(org)) {
            allowed = op;
        } else {
            try {
                allowed = Treasury.mayWithdraw(src(), org, player.getUUID(), op);
            } catch (RuntimeException e) {
                source.sendFailure(Messages.bad("The kingdom records cannot be reached right now."));
                return 0;
            }
        }
        if (!allowed) {
            source.sendFailure(Messages.bad("Only your Lord can buy."));
            return 0;
        }

        if (!confirmed) {
            String notNow = checkRefusal(source.getServer(), entry, org, player.getName().getString());
            if (notNow != null) {
                source.sendFailure(Messages.bad(notNow));
                return 0;
            }
            long balance = s.treasury.renown(org);
            long price = s.treasury.priceFor(org, entry);
            source.sendSuccess(() -> Messages.good("Buy " + entry.name() + " for "
                    + Wallet.format(price) + " Renown? " + KingdomNames.name(src(), org)
                    + " has " + Wallet.format(balance) + "."), false);
            String command = "/renown buy " + entry.key() + " confirm" + (kingdomArg != null ? " " + kingdomArg : "");
            source.sendSuccess(() -> Component.literal("[ Confirm purchase ]")
                    .withStyle(style -> style.withColor(net.minecraft.ChatFormatting.GREEN)
                            .withBold(true)
                            .withClickEvent(new ClickEvent.RunCommand(command))
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal("Spend the Renown")))), false);
            return 1;
        }

        Outcome outcome = complete(source.getServer(), org, entry, player.getName().getString(), player.getUUID());
        if (!outcome.bought()) {
            source.sendFailure(Messages.bad(outcome.message()));
            return 0;
        }
        // The same lines the shop screen gives: to the buyer and the kingdom's online members (2026-11-16).
        RenownShop.announceBuy(s, source.getServer(), org, entry, outcome, player);
        return 1;
    }

    /** What a confirmed purchase came to: bought or not, the line for the Lord, and the purchase when it was made. */
    record Outcome(boolean bought, String message, Treasury.Purchase purchase) {}

    /**
     * A confirmed purchase, after the Lord's rights are settled: the entry's check (nothing spent on a 0), the spend
     * under the treasury lock, then the commands, refunded in full when an entry with {@code refundOnFail} has its
     * first command return 0 or throw.
     */
    Outcome complete(MinecraftServer server, String org, Treasury.CatalogEntry entry, String buyer, UUID buyerId) {
        String notNow = checkRefusal(server, entry, org, buyer);
        if (notNow != null) return new Outcome(false, notNow + " Nothing was spent.", null);
        long today = s.settings.today();
        Treasury.Purchase purchase = s.treasury.buy(org, entry, buyer, today);
        String refusal = switch (purchase.status()) {
            case INSUFFICIENT -> "Need " + Wallet.format(Math.max(0, purchase.price() - s.treasury.renown(org)))
                    + " more Renown for " + entry.name() + ".";
            case MAXED -> "All " + entry.maxBuys() + " " + entry.name() + " bought.";
            case WEEK_LIMIT -> entry.name() + " again next week.";
            case ALREADY_BOUGHT -> "Your kingdom already has " + entry.name() + ".";
            case REQUIRES_MISSING -> entry.name() + " needs " + RenownShop.nameOf(s, entry.requires()) + " first.";
            case UNKNOWN -> "That cannot be bought.";
            case OK -> null;
        };
        if (refusal != null) return new Outcome(false, refusal, purchase);
        // The spend reaches disk before the commands run (owner, 2026-11-15); if not, the Renown goes back.
        if (!s.saved("Renown " + entry.key() + " for " + org, buyerId)) {
            s.treasury.refund(org, entry, purchase, buyer, today);
            return new Outcome(false, Services.NOT_SAVED, purchase);
        }

        String refused = runCommands(server, entry, org, buyer);
        if (refused != null) {
            boolean back = s.treasury.refund(org, entry, purchase, buyer, today);
            String why = refused.isBlank() ? entry.name() + " can't be bought right now." : refused;
            s.log.tx(buyer + " was refused " + entry.key() + " for " + KingdomNames.traced(src(), org)
                    + (back ? ", " + purchase.price() + " Renown refunded" : ", REFUND FAILED") + ": " + why);
            if (!back) CharterCurrencyMod.LOG.error("RENOWN REFUND FAILED for {} bought by {} ({} Renown)",
                    entry.key(), buyer, purchase.price());
            return new Outcome(false, why + (back ? " Your Renown is back." : ""), purchase);
        }
        s.log.tx(buyLogLine(org, entry, purchase, buyer),
                Analytics.Event.of(Analytics.RENOWN_BUY).player(buyerId, buyer)
                        .kingdom(org).currency("renown").amount(purchase.price())
                        .balanceAfter(s.treasury.renown(org)).put("item", entry.key()));
        return new Outcome(true, "Bought " + entry.name() + " for " + Wallet.format(purchase.price()) + " Renown.",
                purchase);
    }

    /** The server log line for a Renown buy: kingdom, item, cost, buyer, balance after (2026-11-16). */
    String buyLogLine(String org, Treasury.CatalogEntry entry, Treasury.Purchase purchase, String buyer) {
        return "Renown buy: " + KingdomNames.traced(src(), org) + " bought " + entry.name() + " (" + entry.key()
                + ") for " + purchase.price() + " Renown, buyer " + buyer + ", " + s.treasury.renown(org)
                + " Renown left" + (purchase.prizeId() > 0 ? ", prize #" + purchase.prizeId() : "");
    }

    /** The entry's check refusal: null when it has no check or the check passed, else the line to show. */
    String checkRefusal(MinecraftServer server, Treasury.CatalogEntry entry, String org, String buyer) {
        if (entry.check() == null) return null;
        String refused = runOne(server, fill(entry.check(), org, buyer, s.treasury.bought(org, entry.key()) + 1));
        if (refused == null) return null;
        return refused.isBlank() ? entry.name() + " can't be bought right now." : refused;
    }

    /**
     * A catalogue command with its placeholders filled. {@code %step%} is this kingdom's buys of the entry counting
     * the one being made: owned + 1 in a check, and the same number in the commands after the spend.
     */
    private String fill(String raw, String org, String buyer, int step) {
        String cmd = raw.replace("%kingdom_name%", KingdomNames.name(src(), org)).replace("%kingdom%", org)
                .replace("%buyer%", buyer).replace("%step%", Integer.toString(step));
        return cmd.startsWith("/") ? cmd.substring(1) : cmd;
    }

    /**
     * Runs one command as the console, keeping its failure lines. Null when it returned more than 0; otherwise its
     * failure text, blank when it said nothing. A command that throws (a syntax error, an unknown command) counts
     * as a failure.
     */
    private static String runOne(MinecraftServer server, String cmd) {
        List<String> failures = new ArrayList<>();
        net.minecraft.commands.CommandSource sink = new net.minecraft.commands.CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                failures.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return false;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        try {
            int result = server.getCommands().getDispatcher().execute(cmd, server.createCommandSourceStack().withSource(sink));
            return result > 0 ? null : String.join(" ", failures).trim();
        } catch (Exception e) {
            CharterCurrencyMod.LOG.warn("Catalogue command threw: {} ({})", cmd, e.getMessage());
            return "";
        }
    }

    /**
     * Run the entry's commands as the console, with what they say kept. For an entry with {@code refundOnFail},
     * a first command that fails stops the rest and returns its failure text (blank when it said nothing), so the
     * caller can refund. Otherwise a failing command is logged loudly and the purchase stands: an admin can refund
     * with {@code renown add}. Null when the purchase stands.
     */
    String runCommands(MinecraftServer server, Treasury.CatalogEntry entry, String org, String buyer) {
        boolean first = true;
        int step = s.treasury.bought(org, entry.key());
        for (String raw : entry.commands()) {
            String cmd = fill(raw, org, buyer, step);
            boolean decides = first && entry.refundOnFail();
            first = false;
            String failed = runOne(server, cmd);
            if (failed == null) continue;
            if (decides) return failed;
            CharterCurrencyMod.LOG.error("CATALOGUE COMMAND FAILED for {} bought by {} (the purchase stands; "
                    + "refund with /chartercurrency renown add if needed): {} {}", entry.key(), buyer, cmd, failed);
        }
        return null;
    }

    // ---- /chartercurrency renown rewards | prizes | prize paid ----------------

    /** Adds the approved rewards a live catalogue lacks, writes the file and keeps everything else as it is. */
    private int addRewards(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        java.nio.file.Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                .resolve(CharterCurrencyMod.MOD_ID);
        List<Treasury.CatalogEntry> merged = new ArrayList<>(s.catalog);
        int added = 0;
        for (Treasury.CatalogEntry e : EarnConfigFile.rewards()) {
            if (merged.stream().anyMatch(m -> m.key().equalsIgnoreCase(e.key()))) continue;
            merged.add(e);
            added++;
        }
        if (added == 0) {
            source.sendSuccess(() -> Messages.body("The catalogue has every reward already."), false);
            return 1;
        }
        EarnConfigFile.saveCatalog(dir, merged);
        s.catalog = merged;
        int n = added;
        source.sendSuccess(() -> Messages.good("Added " + n + " rewards to renown_catalog.json. /renown catalog"), true);
        return 1;
    }

    private int prizes(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        List<Treasury.PrizeRow> open = s.treasury.openPrizes();
        source.sendSuccess(Messages::rule, false);
        source.sendSuccess(() -> Messages.title("PRIZES TO HAND OUT"), false);
        if (open.isEmpty()) source.sendSuccess(() -> Messages.body("None waiting."), false);
        for (Treasury.PrizeRow row : open) {
            String when = java.time.Instant.ofEpochMilli(row.prize().at).atZone(s.settings.zone()).toLocalDate().toString();
            source.sendSuccess(() -> Messages.body("#" + row.prize().id + "  " + KingdomNames.name(src(), row.orgId())
                    + "  by " + row.prize().buyer + "  " + when), false);
        }
        if (!open.isEmpty()) source.sendSuccess(() -> Messages.body("/chartercurrency renown prize paid <id>"), false);
        source.sendSuccess(Messages::rule, false);
        return 1;
    }

    private int prizePaid(CommandContext<CommandSourceStack> ctx, int id) {
        CommandSourceStack source = ctx.getSource();
        String staff = source.getTextName();
        boolean wasOpen = s.treasury.openPrizes().stream().anyMatch(r -> r.prize().id == id);
        Treasury.PrizeRow row = s.treasury.markPaid(id, staff);
        if (row == null) {
            source.sendFailure(Messages.bad("No prize #" + id + ". /chartercurrency renown prizes"));
            return 0;
        }
        if (!wasOpen) {
            source.sendFailure(Messages.bad("Prize #" + id + " was paid already, by " + row.prize().paidBy + "."));
            return 0;
        }
        s.log.admin(staff + " paid prize #" + id + " for " + KingdomNames.traced(src(), row.orgId()));
        source.sendSuccess(() -> Messages.good("Prize #" + id + " marked paid."), true);
        return 1;
    }
}
