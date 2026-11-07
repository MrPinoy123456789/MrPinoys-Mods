package charter.mc.hints;

import charter.gov.HintBook;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.cmd.Resolve;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The operators' hint commands, so a new player's first hour can be replayed from the console, and the one-off
 * command that puts a Primer lectern in every keep founded before lecterns existed.
 *
 * <pre>
 *   /charter hints &lt;player&gt;                   the player's marks, one line each
 *   /charter hints reset &lt;player&gt; [id]        forget one hint, or all of them
 *   /charter admin primer-lecterns            a Primer lectern beside every keep's Nexus that has none
 * </pre>
 */
public final class HintCommands {

    private HintCommands() {
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("charter").then(Commands.literal("hints")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .then(Commands.literal("reset")
                            .then(Commands.argument("player", StringArgumentType.string())
                                    .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                    .executes(ctx -> reset(ctx, null))
                                    .then(Commands.argument("id", StringArgumentType.word())
                                            .suggests((c, b) -> SharedSuggestionProvider.suggest(ids(), b))
                                            .executes(ctx -> reset(ctx, StringArgumentType.getString(ctx, "id"))))))
                    .then(Commands.argument("player", StringArgumentType.string())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                            .executes(HintCommands::list))));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .then(Commands.literal("primer-lecterns").executes(HintCommands::lecterns))));
        });
    }

    private static List<String> ids() {
        List<String> out = new ArrayList<>(HintBook.HINTS);
        out.addAll(HintBook.MARKS);
        return out;
    }

    private static boolean running(CommandContext<CommandSourceStack> ctx) {
        if (CharterServer.running()) return true;
        ctx.getSource().sendFailure(Chat.bad(Text.get("book.not_running")));
        return false;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        if (!running(ctx)) return 0;
        CharterRuntime rt = CharterServer.runtime();
        Optional<Resolve.Who> who = Resolve.player(ctx, rt);
        if (who.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player"))));
            return 0;
        }
        List<String> lines = Hints.describe(who.get().id().value());
        ctx.getSource().sendSuccess(() -> Chat.header(Text.get("hints.header", "name", who.get().name())), false);
        if (lines.isEmpty()) ctx.getSource().sendSuccess(() -> Chat.line(Text.get("hints.none")), false);
        for (String line : lines) ctx.getSource().sendSuccess(() -> Chat.line(line), false);
        return Math.max(1, lines.size());
    }

    private static int reset(CommandContext<CommandSourceStack> ctx, String id) {
        if (!running(ctx)) return 0;
        CharterRuntime rt = CharterServer.runtime();
        Optional<Resolve.Who> who = Resolve.player(ctx, rt);
        if (who.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("land.admin.no_player", "name", StringArgumentType.getString(ctx, "player"))));
            return 0;
        }
        if (id != null && !ids().contains(id)) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("hints.unknown", "id", id)));
            return 0;
        }
        Hints.reset(who.get().id().value(), id);
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        String done = Text.get(id == null ? "hints.reset_all" : "hints.reset_one", "name", who.get().name(), "id", id == null ? "" : id);
        ctx.getSource().sendSuccess(() -> Chat.good(done), true);
        return 1;
    }

    private static int lecterns(CommandContext<CommandSourceStack> ctx) {
        if (!running(ctx)) return 0;
        CharterRuntime rt = CharterServer.runtime();
        int[] n = PrimerLecterns.backfill(ctx.getSource().getServer(), rt);
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        String done = Text.get("admin.primer_lecterns.done", "placed", n[0], "skipped", n[1]);
        ctx.getSource().sendSuccess(() -> Chat.good(done), true);
        return n[0];
    }
}
