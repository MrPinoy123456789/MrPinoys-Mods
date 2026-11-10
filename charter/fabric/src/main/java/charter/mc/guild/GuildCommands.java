package charter.mc.guild;

import charter.api.Coin;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.guild.GuildBook;
import charter.guild.HireContract;
import charter.guild.actions.CancelContract;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BookMod;
import charter.mc.cmd.Chat;
import charter.mc.terminal.TerminalBook;
import charter.mc.terminal.Terminals;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The operators' Guild tools, a separate {@code /charter admin} tree that Brigadier merges with the others.
 *
 * <pre>
 *   /charter admin guild board give      a board to carry; place it and it is registered
 *   /charter admin guild board add       the lectern you look at becomes a board
 *   /charter admin guild board remove    the board you look at stops being one (the block stays)
 *   /charter admin guild board list      every board
 *   /charter admin guild ledger          what escrow holds and what has moved
 *   /charter admin guild cancel &lt;id&gt;     takes a contract off the board, as its kingdom could
 * </pre>
 */
final class GuildCommands {

    private static final double REACH = 8;

    private GuildCommands() {
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("charter")
                        .then(Commands.literal("admin")
                                .requires(charter.mc.CharterPerms::admin)
                                .then(Commands.literal("guild")
                                        .requires(charter.mc.CharterPerms::admin)
                                        .then(Commands.literal("board")
                                                .then(Commands.literal("give").executes(GuildCommands::give))
                                                .then(Commands.literal("add").executes(GuildCommands::add)
                                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                                .executes(GuildCommands::addAt)))
                                                .then(Commands.literal("remove").executes(GuildCommands::remove)
                                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                                .executes(GuildCommands::removeAt)))
                                                .then(Commands.literal("list").executes(GuildCommands::list)))
                                        .then(Commands.literal("ledger").executes(GuildCommands::ledger))
                                        .then(Commands.literal("cancel")
                                                .then(Commands.argument("id", LongArgumentType.longArg(1)).executes(GuildCommands::cancel)))))));
    }

    private static int give(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BookMod.giveOrDrop(player, GuildBoards.item());
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("guild.board.given")), true);
        return 1;
    }

    private static BlockPos lookedAt(ServerPlayer player) {
        HitResult hit = player.pick(REACH, 0.0F, false);
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block.getBlockPos() : null;
    }

    private static int add(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BlockPos pos = lookedAt(player);
        if (pos == null || !player.level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.LECTERN)) {
            return fail(ctx, Text.get("guild.board.look_at"));
        }
        TerminalBook.Spot spot = Terminals.spot(player.level(), pos);
        if (!GuildBoards.add(spot)) return fail(ctx, Text.get("guild.board.taken"));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("guild.board.placed", "x", spot.x(), "y", spot.y(), "z", spot.z())), true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BlockPos pos = lookedAt(player);
        if (pos == null || !GuildBoards.remove(Terminals.spot(player.level(), pos))) return fail(ctx, Text.get("guild.board.none_here"));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("guild.board.removed")), true);
        return 1;
    }

    /**
     * {@code board add <x> <y> <z>}: registers the block there, in the source's dimension, as a Guild board, whatever
     * block it is. Places nothing and needs no player, for another mod's station block run from the console.
     */
    private static int addAt(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos");
        TerminalBook.Spot spot = Terminals.spot(ctx.getSource().getLevel(), pos);
        if (!GuildBoards.add(spot)) return fail(ctx, Text.get("guild.board.taken"));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("guild.board.placed", "x", spot.x(), "y", spot.y(), "z", spot.z())), true);
        return 1;
    }

    /** {@code board remove <x> <y> <z>}: unregisters the Guild board there. The block stays. */
    private static int removeAt(CommandContext<CommandSourceStack> ctx) {
        BlockPos pos = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos");
        if (!GuildBoards.remove(Terminals.spot(ctx.getSource().getLevel(), pos))) return fail(ctx, Text.get("guild.board.none_here"));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("guild.board.removed")), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        var all = GuildBoards.book().all();
        ctx.getSource().sendSuccess(() -> Chat.header(Text.get("guild.board.list_head", "count", all.size())), false);
        for (TerminalBook.Terminal t : all) {
            TerminalBook.Spot s = t.spot();
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("guild.board.list_line", "x", s.x(), "y", s.y(), "z", s.z(), "dimension", s.dimension())), false);
        }
        return all.size();
    }

    private static int ledger(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        GuildBook book = rt.state.guild;
        ctx.getSource().sendSuccess(() -> Chat.header(Text.get("guild.ledger.head", "on", rt.knobs.guildEnabled ? Text.get("guild.ledger.open") : Text.get("guild.ledger.shut"))), false);
        ctx.getSource().sendSuccess(() -> Chat.line(Text.get("guild.ledger.totals", "held", Coin.words(book.held()), "posted", Coin.words(book.posted),
                "paid", Coin.words(book.paidOut), "refunded", Coin.words(book.refunded), "fees", Coin.words(book.fees))), false);
        for (HireContract c : book.contracts) {
            long owed = c.assignments.stream().mapToLong(a -> a.owed).sum();
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("guild.ledger.line", "id", c.id, "kingdom", rt.describe.org(c.kingdom), "target", c.outposts() ? Text.get("guild.ledger.outposts") : rt.describe.org(c.target),
                    "held", Coin.words(c.escrow), "owed", Coin.words(owed), "signed", c.assignments.size(), "slots", c.slots)), false);
        }
        return book.contracts.size();
    }

    private static int cancel(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        long id = LongArgumentType.getLong(ctx, "id");
        HireContract c = rt.state.guild.contract(id).orElse(null);
        if (c == null) return fail(ctx, Text.get("guild.ledger.no_contract", "id", id));
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new CancelContract(c.kingdom, id));
        if (outcome instanceof Outcome.Refused(var reason)) return fail(ctx, charter.mc.ActAs.refusal(reason));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("guild.ledger.cancelled", "id", id)), true);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }
}
