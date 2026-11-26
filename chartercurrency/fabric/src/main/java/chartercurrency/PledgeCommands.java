package chartercurrency;

import chartercurrency.core.Analytics;
import chartercurrency.core.Pledge;
import chartercurrency.core.Wallet;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.UUID;

/**
 * {@code /valor}: a player's own Valor, and the pledge that turns it into their kingdom's
 * Renown. The rules are {@link Pledge}, under test.
 *
 * <p>{@code /valor pledge} charges. {@code /valor admin pledge} does not: it is what a shop
 * listing runs, and the listing has already taken the price. It answers 0 on any refusal,
 * which is what gives the buyer their Valor back.
 *
 * <p>The kingdoms have to be Charter's. The manual stand-in is a test bench, and Renown
 * written to it would mean nothing.
 */
final class PledgeCommands {

    private final Services s;

    PledgeCommands(Services services) {
        this.s = services;
    }

    void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("valor")
                .executes(this::overview)
                .then(Commands.literal("pledge")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(ctx -> pledge(ctx, false))
                                .then(Commands.literal("confirm").executes(ctx -> pledge(ctx, true)))))
                .then(Commands.literal("admin")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("pledge")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                                .executes(this::credit))))));
    }

    /** The player's kingdom. Empty when the question could not be answered at all. */
    private Optional<Optional<String>> kingdomOf(UUID player) {
        try {
            return Optional.of(s.kingdoms.source().kingdomOf(player));
        } catch (RuntimeException e) {
            CharterCurrencyMod.LOG.warn("Kingdom lookup failed during a pledge", e);
            return Optional.empty();
        }
    }

    private int overview(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        long balance = s.economy.getBalance(player.getUUID(), s.valor());
        source.sendSuccess(() -> Messages.body("Valor: " + Wallet.format(balance)), false);
        if (s.lifetimeValor != null) {
            long life = s.lifetimeValor.of(player.getUUID());
            source.sendSuccess(() -> Messages.body("Earned all time: " + Wallet.format(life) + " V"), false);
        }

        String kingdom = s.kingdoms.manualActive() ? null
                : kingdomOf(player.getUUID()).flatMap(k -> k).orElse(null);
        if (kingdom != null && s.settings.pledgeWeeklyCap > 0) {
            long room = s.pledge.roomLeft(kingdom, s.settings.today());
            source.sendSuccess(() -> Messages.body(s.kingdoms.source().displayName(kingdom) + " can take "
                    + Wallet.format(room) + " more Renown from pledges this week."), false);
            source.sendSuccess(() -> Messages.helpLine("/valor pledge <amount>",
                    "Turn your Valor into your kingdom's Renown, one for one"), false);
        }
        source.sendSuccess(() -> Messages.helpLine("/shop", "See what Valor buys"), false);
        return 1;
    }

    private int pledge(CommandContext<CommandSourceStack> ctx, boolean confirmed) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        long amount = LongArgumentType.getLong(ctx, "amount");
        String kingdom;
        if (s.kingdoms.manualActive()) {
            source.sendFailure(Messages.bad(noKingdoms()));
            return 0;
        }
        Optional<Optional<String>> found = kingdomOf(player.getUUID());
        if (found.isEmpty()) {
            source.sendFailure(Messages.bad("The kingdom records cannot be reached. Nothing was pledged."));
            return 0;
        }
        kingdom = found.get().orElse(null);
        long today = s.settings.today();

        // Only ask about a pledge that would go through, as the shop does.
        Pledge.Result checked = s.pledge.check(player.getUUID(), kingdom, amount, today);
        if (!checked.ok()) {
            source.sendFailure(Messages.bad(refusal(checked)));
            return 0;
        }
        long threshold = s.settings.shop.confirmAt("valor");
        if (!confirmed && threshold > 0 && amount >= threshold) {
            prompt(source, kingdom, amount);
            return 0;
        }

        String name = player.getName().getString();
        Pledge.Result result = s.pledge.pledge(player.getUUID(), name, kingdom, amount, today);
        if (!result.ok()) {
            source.sendFailure(Messages.bad(refusal(result)));
            return 0;
        }
        // Valor and Renown sit in two files: a crash with only the Renown written would keep both (2026-11-15).
        if (!s.saved("pledge", player.getUUID())) {
            s.treasury.unpledgeRenown(kingdom, amount, chartercurrency.core.ShopLimits.week(today), name);
            s.economy.refund(player.getUUID(), java.util.Map.of(s.valor(), amount));
            source.sendFailure(Messages.bad(Services.NOT_SAVED));
            return 0;
        }
        record(player.getUUID(), name, kingdom, amount, "command");
        source.sendSuccess(() -> Messages.good("You pledged " + Wallet.format(amount) + " Valor. "
                + s.kingdoms.source().displayName(kingdom) + " gained " + Wallet.format(amount) + " Renown."), false);
        return 1;
    }

    /**
     * The chat prompt. The typed form is in the words as well as on the button: a Bedrock
     * player cannot click a chat line.
     */
    private void prompt(CommandSourceStack source, String kingdom, long amount) {
        String command = "/valor pledge " + amount + " confirm";
        source.sendSuccess(() -> Messages.body("Pledge " + Wallet.format(amount) + " Valor to "
                + s.kingdoms.source().displayName(kingdom) + "? It cannot be taken back."), false);
        source.sendSuccess(() -> Component.literal("[ Confirm pledge ]")
                .withStyle(style -> style.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand(command))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Spend the Valor")))), false);
        source.sendSuccess(() -> Messages.body("Or type " + command), false);
    }

    /** Console side of a shop listing. The player already paid, so this only credits. */
    private int credit(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String typed = StringArgumentType.getString(ctx, "player");
        long amount = LongArgumentType.getLong(ctx, "amount");

        ServerPlayer online = source.getServer().getPlayerList().getPlayerByName(typed);
        Optional<UUID> id = online != null ? Optional.of(online.getUUID()) : parseUuid(typed).or(() -> s.names.resolve(typed));
        if (id.isEmpty()) {
            source.sendFailure(Messages.bad("No player named '" + typed + "' has been seen on this server."));
            return 0;
        }
        if (online == null) online = source.getServer().getPlayerList().getPlayer(id.get());
        ServerPlayer player = online;

        String why;
        if (s.kingdoms.manualActive()) {
            why = noKingdoms();
        } else {
            Optional<Optional<String>> found = kingdomOf(id.get());
            if (found.isEmpty()) {
                why = "The kingdom records cannot be reached. Nothing was pledged.";
            } else {
                String kingdom = found.get().orElse(null);
                String name = player != null ? player.getName().getString() : s.names.nameOf(id.get());
                Pledge.Result result = s.pledge.credit(id.get(), name, kingdom, amount, s.settings.today());
                if (result.ok()) {
                    record(id.get(), name, kingdom, amount, "shop");
                    if (player != null) {
                        player.sendSystemMessage(Messages.good(s.kingdoms.source().displayName(kingdom)
                                + " gained " + Wallet.format(amount) + " Renown from your pledge."));
                    }
                    return 1;
                }
                why = refusal(result);
            }
        }
        if (player != null) player.sendSystemMessage(Messages.bad(why));
        source.sendFailure(Messages.bad(why));
        return 0;
    }

    private static Optional<UUID> parseUuid(String typed) {
        try {
            return Optional.of(UUID.fromString(typed));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private void record(UUID id, String name, String kingdom, long amount, String via) {
        s.flushMoney.run();
        s.log.tx(name + " pledged " + amount + " Valor to " + chartercurrency.core.KingdomNames.traced(s.kingdoms.source(), kingdom) + " as Renown (" + via + ")",
                Analytics.Event.of(Analytics.VALOR_PLEDGE).player(id, name).kingdom(kingdom)
                        .currency("valor").amount(amount).balanceAfter(s.economy.getBalance(id, s.valor()))
                        .put("renownAfter", s.treasury.renown(kingdom)).put("via", via));
    }

    private static String noKingdoms() {
        return "Kingdoms are not running on this server, so there is nowhere to pledge.";
    }

    private String refusal(Pledge.Result r) {
        return switch (r.status()) {
            case CLOSED -> "Pledging is closed on this server.";
            case NO_KINGDOM -> "You are not in a kingdom, so there is nowhere to pledge.";
            case BAD_AMOUNT -> "Pledge at least 1 Valor.";
            case PROBATION -> "New members wait before pledging. Yours opens in " + r.probationDaysLeft()
                    + (r.probationDaysLeft() == 1 ? " day." : " days.");
            case WEEK_FULL -> r.roomLeft() > 0
                    ? "Your kingdom can take only " + Wallet.format(r.roomLeft()) + " more Renown from pledges this week."
                    : "Your kingdom has taken all the pledges it can this week.";
            case NOT_ENOUGH_VALOR -> "You do not have that much Valor.";
            case OK -> "";
        };
    }
}
