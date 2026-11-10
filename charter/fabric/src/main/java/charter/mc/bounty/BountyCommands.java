package charter.mc.bounty;

import charter.api.Coin;
import charter.bounty.Bounties;
import charter.bounty.Bounty;
import charter.bounty.BountyBook;
import charter.bounty.actions.CancelBounty;
import charter.bounty.actions.PostBounty;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BookMod;
import charter.mc.cmd.Chat;
import charter.mc.cmd.Resolve;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;

import java.util.concurrent.CompletableFuture;

/**
 * The bounty board's commands.
 *
 * <pre>
 *   /bounty                               the open bounties
 *   /bounty post &lt;player&gt;                 the most you can post on them, and the fee
 *   /bounty post &lt;player&gt; &lt;sovereigns&gt;    posts it from your bank
 *   /bounty track &lt;player&gt;                a Hunter's Compass for the bounty on them
 *   /charter admin bounty list            every bounty, its poster and escrow, and the ledger
 *   /charter admin bounty cancel &lt;player&gt; takes it off; the poster gets the bounty back, not the fee
 * </pre>
 */
public final class BountyCommands {

    private BountyCommands() {
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("bounty")
                    .executes(BountyCommands::list)
                    .then(Commands.literal("post")
                            .then(Commands.argument("player", StringArgumentType.word()).suggests(BountyCommands::online)
                                    .executes(BountyCommands::preview)
                                    .then(Commands.argument("sovereigns", IntegerArgumentType.integer(1)).executes(BountyCommands::post))))
                    .then(Commands.literal("track")
                            .then(Commands.argument("player", StringArgumentType.word()).suggests(BountyCommands::wanted)
                                    .executes(BountyCommands::track))));
            // For the Bounty Board station block: the console opens the board's menu for the player who clicked.
            dispatcher.register(Commands.literal("charter")
                    .then(Commands.literal("bounty")
                            .requires(charter.mc.CharterPerms::admin)
                            .then(Commands.literal("open")
                                    .then(Commands.argument("player", StringArgumentType.word()).suggests(BountyCommands::online)
                                            .executes(BountyCommands::openFor)))));
            dispatcher.register(Commands.literal("charter")
                    .then(Commands.literal("admin")
                            .requires(charter.mc.CharterPerms::admin)
                            .then(Commands.literal("bounty")
                                    .requires(charter.mc.CharterPerms::admin)
                                    .then(Commands.literal("list").executes(BountyCommands::ledger))
                                    .then(Commands.literal("board")
                                            .then(Commands.literal("give").executes(BountyCommands::boardGive))
                                            .then(Commands.literal("add").executes(BountyCommands::boardAdd))
                                            .then(Commands.literal("remove").executes(BountyCommands::boardRemove))
                                            .then(Commands.literal("list").executes(BountyCommands::boardList)))
                                    .then(Commands.literal("cancel")
                                            .then(Commands.argument("player", StringArgumentType.word()).suggests(BountyCommands::wanted)
                                                    .executes(BountyCommands::cancel))))));
        });
    }

    private static CompletableFuture<Suggestions> online(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder);
    }

    private static CompletableFuture<Suggestions> wanted(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        if (!CharterServer.running()) return builder.buildFuture();
        CharterRuntime rt = CharterServer.runtime();
        return SharedSuggestionProvider.suggest(rt.state.bounties.open.stream().map(b -> rt.describe.player(b.target)), builder);
    }

    // ---- players ----

    private static int list(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        if (!rt.knobs.bountyEnabled) return fail(ctx, Text.get("bounty.shut"));
        BountyBook book = rt.state.bounties;
        if (book.open.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.list.empty")), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Chat.header(Text.get("bounty.list.head", "count", book.open.size())), false);
        long now = rt.clock.now();
        for (Bounty b : book.open) {
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.list.line", "player", rt.describe.player(b.target),
                    "amount", Coin.words(b.marks), "left", Chat.duration(Bounties.surviveLeft(b, rt.knobs)),
                    "days", Chat.duration(Bounties.windowLeft(b, rt.knobs, now))
            )), false);
        }
        return book.open.size();
    }

    private static int preview(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        if (!rt.knobs.bountyEnabled) return fail(ctx, Text.get("bounty.shut"));
        Resolve.Who who = Resolve.player(ctx, rt).orElse(null);
        if (who == null) return fail(ctx, Chat.reason(charter.bounty.BountyReasons.UNKNOWN));
        long most = Bounties.most(rt.state, rt.knobs, who.id());
        if (most < Math.max(1, rt.knobs.bountyMinMarks)) return fail(ctx, Text.get("bounty.preview.none", "player", who.name()));
        ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.preview", "player", who.name(), "most", Coin.words(most),
                "fee", rt.knobs.bountyFeePercent, "sovereigns", most / Coin.MARKS_PER_SOVEREIGN)), false);
        return 1;
    }

    private static int post(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        Resolve.Who who = Resolve.player(ctx, rt).orElse(null);
        if (who == null) return fail(ctx, Chat.reason(charter.bounty.BountyReasons.UNKNOWN));
        long marks = Coin.marks(IntegerArgumentType.getInteger(ctx, "sovereigns"));
        PlayerId me = new PlayerId(player.getUUID());
        Outcome outcome = rt.engine.run(new Actor.Player(me), new PostBounty(me, who.id(), marks));
        if (outcome instanceof Outcome.Refused(var reason)) return fail(ctx, Chat.reason(reason));
        long fee = Bounties.fee(rt.knobs, marks);
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("bounty.posted", "player", who.name(), "amount", Coin.words(marks),
                "fee", Coin.words(fee))), false);
        return 1;
    }

    private static int track(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        if (!rt.knobs.bountyEnabled) return fail(ctx, Text.get("bounty.shut"));
        Resolve.Who who = Resolve.player(ctx, rt).orElse(null);
        if (who == null || rt.state.bounties.on(who.id()).isEmpty()) return fail(ctx, Chat.reason(charter.bounty.BountyReasons.NONE));
        if (who.id().value().equals(player.getUUID())) return fail(ctx, Text.get("bounty.track.self"));
        var stack = BountyBoard.compass(who.id(), who.name());
        BountyBoard.point(ctx.getSource().getServer(), rt, player, stack, who.id());
        BookMod.giveOrDrop(player, stack);
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("bounty.track.given", "player", who.name())), false);
        return 1;
    }

    // ---- operators ----

    private static int ledger(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        BountyBook book = rt.state.bounties;
        ctx.getSource().sendSuccess(() -> Chat.header(Text.get("bounty.ledger.head", "on",
                rt.knobs.bountyEnabled ? Text.get("bounty.ledger.open") : Text.get("bounty.ledger.shut"))), false);
        ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.ledger.totals", "held", Coin.words(book.held()),
                "owed", Coin.words(book.owedTotal()), "posted", Coin.words(book.posted), "fees", Coin.words(book.fees),
                "paid", Coin.words(book.paid), "kept", Coin.words(book.kept), "refunded", Coin.words(book.refunded))), false);
        for (Bounty b : book.open) {
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.ledger.line", "player", rt.describe.player(b.target),
                    "poster", rt.describe.player(b.poster), "amount", Coin.words(b.marks),
                    "left", Chat.duration(Bounties.surviveLeft(b, rt.knobs)))), false);
        }
        for (BountyBook.Owed o : book.owed) {
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.ledger.owed", "player", rt.describe.player(o.player),
                    "amount", Coin.words(o.marks))), false);
        }
        return book.open.size();
    }

    private static int cancel(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        CharterRuntime rt = CharterServer.runtime();
        Resolve.Who who = Resolve.player(ctx, rt).orElse(null);
        if (who == null) return fail(ctx, Chat.reason(charter.bounty.BountyReasons.NONE));
        Outcome outcome = rt.engine.run(new Actor.Admin(ctx.getSource().getTextName()), new CancelBounty(who.id()));
        if (outcome instanceof Outcome.Refused(var reason)) return fail(ctx, Chat.reason(reason));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("bounty.ledger.cancelled", "player", who.name())), true);
        return 1;
    }

    // ---- the board ----

    private static int boardGive(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BookMod.giveOrDrop(player, BountyBoards.item());
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("bounty.board.given")), true);
        return 1;
    }

    private static net.minecraft.core.BlockPos lookedAt(ServerPlayer player) {
        var hit = player.pick(6.0, 0.0F, false);
        return hit instanceof net.minecraft.world.phys.BlockHitResult block && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? block.getBlockPos() : null;
    }

    private static int boardAdd(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        var pos = lookedAt(player);
        if (pos == null || !player.level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.LECTERN)) {
            return fail(ctx, Text.get("bounty.board.look_at"));
        }
        var spot = charter.mc.terminal.Terminals.spot(player.level(), pos);
        if (!BountyBoards.add(spot)) return fail(ctx, Text.get("bounty.board.taken"));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("bounty.board.placed", "x", spot.x(), "y", spot.y(), "z", spot.z())), true);
        return 1;
    }

    private static int boardRemove(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        var pos = lookedAt(player);
        if (pos == null || !BountyBoards.remove(charter.mc.terminal.Terminals.spot(player.level(), pos))) {
            return fail(ctx, Text.get("bounty.board.none_here"));
        }
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("bounty.board.removed")), true);
        return 1;
    }

    private static int boardList(CommandContext<CommandSourceStack> ctx) {
        var all = BountyBoards.book().all();
        ctx.getSource().sendSuccess(() -> Chat.header(Text.get("bounty.board.list_head", "count", all.size())), false);
        for (var t : all) {
            var s = t.spot();
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("bounty.board.list_line", "x", s.x(), "y", s.y(), "z", s.z(),
                    "dimension", s.dimension())), false);
        }
        return all.size();
    }

    /** {@code charter bounty open <player>}: the Bounty Board's menu for an online player; 0 if they are offline or the board is closed. */
    private static int openFor(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return fail(ctx, Text.get("teleport.not_running"));
        if (!CharterServer.runtime().knobs.bountyEnabled) return fail(ctx, Text.get("bounty.shut"));
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer player = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (player == null) return fail(ctx, Text.get("bounty.open_offline", "player", name));
        charter.mc.book.BountyPages.board(player, null);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }
}
