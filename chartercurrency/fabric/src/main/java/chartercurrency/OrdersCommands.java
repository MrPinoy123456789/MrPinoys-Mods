package chartercurrency;

import chartercurrency.core.KingdomNames;
import chartercurrency.core.Orders;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Kingdom Orders commands. Staff, under {@code /chartercurrency orders}: binding boards, a look at a kingdom's
 * board, a redraw, a reload, and {@code progress}, the line Charter runs for each Supply Crate delivered.
 * Everyone: {@code /orders}, the player's own kingdom's board in chat.
 */
final class OrdersCommands {

    private final Services s;

    OrdersCommands(Services services) {
        this.s = services;
    }

    void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("orders")
                        .executes(this::status)
                        .then(Commands.literal("reload").executes(this::reload))
                        .then(Commands.literal("board")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .then(kingdom().executes(this::boardAdd))))
                                .then(Commands.literal("remove")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(this::boardRemove)))
                                .then(Commands.literal("list").executes(this::boardList)))
                        .then(Commands.literal("show").then(kingdom().executes(this::show)))
                        .then(Commands.literal("redraw").then(kingdom().executes(this::redraw)))
                        .then(Commands.literal("progress")
                                .then(kingdom()
                                        .then(Commands.argument("kind", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                        List.of(Orders.OUTPOST_SUPPLY, Orders.DUNGEON), b))
                                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1000))
                                                        .then(Commands.argument("player", StringArgumentType.word())
                                                                .executes(this::progress))))))));
        dispatcher.register(Commands.literal("orders").executes(this::mine));
    }

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> kingdom() {
        return Commands.argument("kingdom", StringArgumentType.string())
                .suggests(KingdomArgs.names(() -> s.kingdoms.source(), false));
    }

    private Optional<String> kingdomArg(CommandContext<CommandSourceStack> ctx) {
        String typed = StringArgumentType.getString(ctx, "kingdom");
        Optional<String> org = KingdomNames.resolve(s.kingdoms.source(), typed, false);
        if (org.isEmpty()) ctx.getSource().sendFailure(Messages.bad("No kingdom called '" + typed + "'."));
        return org;
    }

    private int status(CommandContext<CommandSourceStack> ctx) {
        KingdomOrders o = s.orders;
        Orders.Settings cfg = o.orders.settings();
        ctx.getSource().sendSuccess(() -> Messages.title("Kingdom Orders"), false);
        ctx.getSource().sendSuccess(() -> Messages.body((cfg.enabled() ? "On" : "Off (orders.json enabled)")
                + ". " + o.boards.all().size() + " boards bound, " + o.orders.kingdomsWithBoards().size()
                + " drawn this week. Valor cap " + cfg.valorWeeklyCap() + " a week, " + cfg.renownPerOrder()
                + " Renown an order, " + cfg.renownBoardBonus() + " for a full board."), false);
        return 1;
    }

    private int reload(CommandContext<CommandSourceStack> ctx) {
        s.orders.reload();
        boolean on = s.orders.enabled();
        ctx.getSource().sendSuccess(() -> Messages.good("Reloaded orders.json. Kingdom Orders are " + (on ? "on" : "off")
                + ", " + s.orders.orders.pool().size() + " orders in the pool."), true);
        s.log.admin(ctx.getSource().getTextName() + " reloaded orders.json (" + (on ? "on" : "off") + ")");
        return 1;
    }

    private int boardAdd(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = kingdomArg(ctx);
        if (org.isEmpty()) return 0;
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = xyz(pos);
        if (level.getBlockState(pos).isAir()) {
            ctx.getSource().sendFailure(Messages.bad("Nothing stands at " + at + "."));
            return 0;
        }
        String block = MintSites.blockId(level.getBlockState(pos));
        if (!s.orders.boards.add(level, pos, org.get(), block)) {
            ctx.getSource().sendFailure(Messages.bad("The block at " + at + " is that kingdom's board already."));
            return 0;
        }
        String name = KingdomNames.name(s.kingdoms.source(), org.get());
        ctx.getSource().sendSuccess(() -> Messages.good("Bound " + name + "'s Order Board at " + at + " (" + block + ")."), true);
        s.log.admin(ctx.getSource().getTextName() + " bound an Order Board for "
                + KingdomNames.traced(s.kingdoms.source(), org.get()) + " at " + OrderBoards.key(level, pos));
        return 1;
    }

    private int boardRemove(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        if (!s.orders.boards.remove(OrderBoards.key(level, pos))) {
            ctx.getSource().sendFailure(Messages.bad("There is no Order Board at " + xyz(pos) + "."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("Removed the Order Board at " + xyz(pos) + "."), true);
        s.log.admin(ctx.getSource().getTextName() + " removed an Order Board at " + OrderBoards.key(level, pos));
        return 1;
    }

    private int boardList(CommandContext<CommandSourceStack> ctx) {
        Map<String, OrderBoards.Site> all = s.orders.boards.all();
        ctx.getSource().sendSuccess(() -> Messages.title("Order Boards: " + all.size()), false);
        for (Map.Entry<String, OrderBoards.Site> e : all.entrySet()) {
            String line = "  " + e.getKey() + "  " + KingdomNames.name(s.kingdoms.source(), e.getValue().kingdom)
                    + " (" + e.getValue().block + ")";
            ctx.getSource().sendSuccess(() -> Messages.body(line), false);
        }
        return 1;
    }

    private int show(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = kingdomArg(ctx);
        if (org.isEmpty()) return 0;
        return showBoard(ctx.getSource(), org.get());
    }

    private int showBoard(CommandSourceStack source, String kingdom) {
        if (!s.orders.enabled()) {
            source.sendFailure(Messages.bad("Kingdom Orders are off."));
            return 0;
        }
        Optional<Orders.Board> board = s.orders.board(kingdom);
        source.sendSuccess(() -> s.orders.text(kingdom, board.orElse(null)), false);
        return 1;
    }

    private int redraw(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = kingdomArg(ctx);
        if (org.isEmpty()) return 0;
        boolean had = s.orders.orders.redraw(org.get());
        String name = KingdomNames.name(s.kingdoms.source(), org.get());
        ctx.getSource().sendSuccess(() -> Messages.good(had ? "Threw away " + name + "'s board; the next look draws it again."
                : name + " had no board this week."), true);
        if (had) s.log.admin(ctx.getSource().getTextName() + " redrew the order board of "
                + KingdomNames.traced(s.kingdoms.source(), org.get()));
        return had ? 1 : 0;
    }

    /** The line Charter runs on each Supply Crate put in an outpost store. 1 when something counted, else 0. */
    private int progress(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = kingdomArg(ctx);
        if (org.isEmpty()) return 0;
        String kind = StringArgumentType.getString(ctx, "kind");
        int count = IntegerArgumentType.getInteger(ctx, "count");
        String who = StringArgumentType.getString(ctx, "player");
        ServerPlayer online = ctx.getSource().getServer().getPlayerList().getPlayerByName(who);
        Optional<UUID> id = online != null ? Optional.of(online.getUUID()) : uuidOrName(who);
        if (id.isEmpty()) {
            ctx.getSource().sendFailure(Messages.bad("No player named '" + who + "' has been seen on this server."));
            return 0;
        }
        String name = online != null ? online.getName().getString() : s.names.nameOf(id.get());
        Orders.Given g = s.orders.progress(org.get(), kind, count, id.get(), name);
        if (g.status() != Orders.Status.OK) {
            ctx.getSource().sendSuccess(() -> Messages.body("Nothing counted: " + g.status().name().toLowerCase(java.util.Locale.ROOT) + "."), false);
            return 0;
        }
        if (online != null) online.sendSystemMessage(KingdomOrders.handInLine("Supply Crates", g), true);
        ctx.getSource().sendSuccess(() -> Messages.good("Counted " + g.taken() + " toward " + kind + "; " + g.left()
                + " to go, +" + g.valor() + " Valor to " + name + "."), false);
        return 1;
    }

    private int mine(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Messages.bad("Only a player has a kingdom."));
            return 0;
        }
        Optional<String> kingdom;
        try {
            kingdom = s.kingdoms.source().kingdomOf(player.getUUID());
        } catch (RuntimeException e) {
            ctx.getSource().sendFailure(Messages.bad("The kingdom records cannot be reached right now."));
            return 0;
        }
        if (kingdom.isEmpty()) {
            ctx.getSource().sendFailure(Messages.bad("Join a kingdom to fill its orders."));
            return 0;
        }
        if (!s.orders.enabled()) {
            ctx.getSource().sendFailure(Messages.bad("The Order Board is closed for now."));
            return 0;
        }
        s.orders.seen(player);
        int shown = showBoard(ctx.getSource(), kingdom.get());
        long valor = s.orders.orders.valorThisWeek(player.getUUID().toString());
        long cap = s.orders.orders.settings().valorWeeklyCap();
        ctx.getSource().sendSuccess(() -> Messages.body(valor + "/" + cap + " Valor from orders this week."), false);
        return shown;
    }

    private Optional<UUID> uuidOrName(String who) {
        try {
            return Optional.of(UUID.fromString(who));
        } catch (IllegalArgumentException notUuid) {
            return s.names.resolve(who);
        }
    }

    private static String xyz(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }
}
