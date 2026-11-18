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
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Kingdom Orders commands. Staff, under {@code /chartercurrency orders}: remembering boards, a look at a kingdom's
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
                                                .executes(this::boardAdd)
                                                // Boards are universal: a kingdom typed out of habit is accepted
                                                // and ignored.
                                                .then(kingdom().executes(this::boardAdd))))
                                // Foundry's on_place for a board a Lord places (owner, 2026-11-18).
                                .then(Commands.literal("place")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .then(Commands.argument("player", StringArgumentType.word())
                                                        .executes(this::boardPlace))))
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
                + ". " + o.boards.all().size() + " boards known (any " + String.join(", ", o.timing().boardBlocks())
                + " works), " + o.orders.kingdomsWithBoards().size()
                + " drawn this week. Valor cap " + cfg.valorWeeklyCap() + " a week. Each kingdom's Renown this week"
                + " is paid at the reset."), false);
        return 1;
    }

    private int reload(CommandContext<CommandSourceStack> ctx) {
        try {
            s.orders.reload(s.orders.readConfig());
        } catch (RuntimeException e) {
            ctx.getSource().sendFailure(Messages.bad("orders.json refused, old settings kept: " + e.getMessage()));
            return 0;
        }
        boolean on = s.orders.enabled();
        ctx.getSource().sendSuccess(() -> Messages.good("Reloaded orders.json. Kingdom Orders are " + (on ? "on" : "off")
                + ", " + s.orders.orders.pool().size() + " orders in the pool."), true);
        s.log.admin(ctx.getSource().getTextName() + " reloaded orders.json (" + (on ? "on" : "off") + ")");
        return 1;
    }

    /**
     * Remembers a board here so its sign shows before anyone clicks it. Any block can be made a board this way;
     * a {@code boardBlocks} block is a board without it. It serves every kingdom. A board known already returns
     * 1 too: Foundry can run this as a board's on_place, and a 0 there would take the board back out.
     */
    private int boardAdd(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String at = xyz(pos);
        if (level.getBlockState(pos).isAir()) {
            ctx.getSource().sendFailure(Messages.bad("Nothing stands at " + at + "."));
            return 0;
        }
        String block = MintSites.blockId(level.getBlockState(pos));
        if (!s.orders.boards.add(level, pos, null, block)) {
            ctx.getSource().sendSuccess(() -> Messages.body("The block at " + at + " is a board already."), false);
            return 1;
        }
        ctx.getSource().sendSuccess(() -> Messages.good("Order Board at " + at + " (" + block
                + "). It serves every kingdom."), true);
        s.log.admin(ctx.getSource().getTextName() + " added an Order Board at " + OrderBoards.key(level, pos));
        return 1;
    }

    /**
     * A board a player placed: remembered at once, with their kingdom when it stands on that kingdom's land. Always 1
     * while a block stands, so the placing never fails on it.
     */
    private int boardPlace(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        String name = StringArgumentType.getString(ctx, "player");
        if (level.getBlockState(pos).isAir()) {
            ctx.getSource().sendFailure(Messages.bad("Nothing stands at " + xyz(pos) + "."));
            return 0;
        }
        String block = MintSites.blockId(level.getBlockState(pos));
        ServerPlayer player = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (player == null) {
            // A UUID works too (tests; mock players share one name and stand only in their level).
            try {
                Player byId = level.getPlayerByUUID(UUID.fromString(name));
                if (byId instanceof ServerPlayer sp) player = sp;
            } catch (IllegalArgumentException notUuid) {
                // A name nobody online has: the board still serves every kingdom.
            }
        }
        String kingdom = player == null ? null : s.orders.ownLand(player, level, pos);
        s.orders.boards.add(level, pos, kingdom, block);
        String where = kingdom == null ? "no kingdom's land" : kingdom;
        try {
            if (kingdom != null) where = KingdomNames.name(s.kingdoms.source(), kingdom);
        } catch (RuntimeException ignored) {
            // The org id says it well enough.
        }
        String said = where;
        ctx.getSource().sendSuccess(() -> Messages.good("Order Board at " + xyz(pos) + " placed by " + name
                + " (" + said + ")."), false);
        s.log.admin(name + " placed an Order Board at " + OrderBoards.key(level, pos)
                + (kingdom == null ? "" : " for " + kingdom));
        return 1;
    }

    private int boardRemove(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
        if (!s.orders.forget(level, pos)) {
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
            String line = "  " + e.getKey() + "  (" + e.getValue().block + ")"
                    + (e.getValue().kingdom == null ? "" : "  " + e.getValue().kingdom);
            ctx.getSource().sendSuccess(() -> Messages.body(line), false);
        }
        return 1;
    }

    private int show(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = kingdomArg(ctx);
        if (org.isEmpty()) return 0;
        return showBoard(ctx.getSource(), org.get(), null);
    }

    private int showBoard(CommandSourceStack source, String kingdom, String viewer) {
        if (!s.orders.enabled()) {
            source.sendFailure(Messages.bad("Kingdom Orders are off."));
            return 0;
        }
        Optional<Orders.Board> board = s.orders.board(kingdom);
        source.sendSuccess(() -> s.orders.text(kingdom, board.orElse(null), false, viewer), false);
        return 1;
    }

    private int redraw(CommandContext<CommandSourceStack> ctx) {
        Optional<String> org = kingdomArg(ctx);
        if (org.isEmpty()) return 0;
        boolean had = s.orders.redraw(org.get());
        String name = KingdomNames.name(s.kingdoms.source(), org.get());
        ctx.getSource().sendSuccess(() -> Messages.good(had ? "Drew " + name + "'s board again; this week's progress is kept."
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
        if (online != null) online.sendSystemMessage(KingdomOrders.handInLine("Supply Crates", g,
                s.orders.orders.peek(org.get()).map(b -> Orders.pointsOf(b.orders.get(g.index()))).orElse(0L),
                KingdomNames.name(s.kingdoms.source(), org.get()), s.orders.payDay()), true);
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
            ctx.getSource().sendSuccess(() -> Messages.body(KingdomOrders.NO_KINGDOM), false);
            return 0;
        }
        if (!s.orders.enabled()) {
            ctx.getSource().sendFailure(Messages.bad("The Order Board is closed for now."));
            return 0;
        }
        s.orders.seen(player);
        int shown = showBoard(ctx.getSource(), kingdom.get(), player.getUUID().toString());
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
