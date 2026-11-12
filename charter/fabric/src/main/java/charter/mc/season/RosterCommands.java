package charter.mc.season;

import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Resolve;
import charter.season.Roster;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Staff exceptions to the war roster (owner, 2026-11-12):
 *
 * <pre>
 *   /charter admin roster                    who is allowed and who is benched
 *   /charter admin roster check &lt;player&gt;     when they may fight
 *   /charter admin roster allow &lt;player&gt;     fights whatever their days (a merge, a fix, a mercenary folded in)
 *   /charter admin roster deny &lt;player&gt;      never fights, in any kingdom, until cleared
 *   /charter admin roster clear &lt;player&gt;     back to the plain rule
 * </pre>
 *
 * Each change is announced to operators and the server log.
 */
public final class RosterCommands {

    private RosterCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("roster")
                                .executes(RosterCommands::list)
                                .then(player("check", RosterCommands::check))
                                .then(player("allow", ctx -> change(ctx, "allow")))
                                .then(player("deny", ctx -> change(ctx, "deny")))
                                .then(player("clear", ctx -> change(ctx, "clear")))))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> player(String name,
            com.mojang.brigadier.Command<CommandSourceStack> run) {
        return Commands.literal(name).then(Commands.argument("player", StringArgumentType.string())
                .suggests(RosterCommands::online).executes(run));
    }

    private static CompletableFuture<Suggestions> online(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) builder.suggest(p.getPlainTextName());
        return builder.buildFuture();
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        say(ctx, Text.get("roster.admin.head", "days", rt.knobs.warMemberDays,
                "allowed", rt.state.season.rosterAllow.size(), "denied", rt.state.season.rosterDeny.size()), ChatFormatting.GOLD);
        for (PlayerId id : rt.state.season.rosterAllow) say(ctx, Text.get("roster.admin.allowed", "player", name(rt, id)), ChatFormatting.GREEN);
        for (PlayerId id : rt.state.season.rosterDeny) say(ctx, Text.get("roster.admin.denied", "player", name(rt, id)), ChatFormatting.RED);
        return 1;
    }

    private static int check(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        Optional<Resolve.Who> who = Resolve.player(ctx, rt);
        if (who.isEmpty()) return fail(ctx, Text.get("roster.admin.no_player", "player", StringArgumentType.getString(ctx, "player")));
        PlayerId id = who.get().id();
        long left = Roster.left(rt.state, rt.knobs, rt.clock.now(), id);
        String line;
        if (rt.state.season.rosterDeny.contains(id)) line = Text.get("roster.admin.check_denied", "player", who.get().name());
        else if (rt.state.membership(id).isEmpty()) line = Text.get("roster.admin.check_none", "player", who.get().name());
        else if (left == 0) line = Text.get("roster.admin.check_fights", "player", who.get().name());
        else line = Text.get("roster.admin.check_wait", "player", who.get().name(), "time", Roster.shortTime(left));
        say(ctx, line, ChatFormatting.YELLOW);
        return 1;
    }

    private static int change(CommandContext<CommandSourceStack> ctx, String how) {
        CharterRuntime rt = rt();
        Optional<Resolve.Who> who = Resolve.player(ctx, rt);
        if (who.isEmpty()) return fail(ctx, Text.get("roster.admin.no_player", "player", StringArgumentType.getString(ctx, "player")));
        PlayerId id = who.get().id();
        var book = rt.state.season;
        book.rosterAllow.remove(id);
        book.rosterDeny.remove(id);
        if (how.equals("allow")) book.rosterAllow.add(id);
        if (how.equals("deny")) book.rosterDeny.add(id);
        book.touched();
        rt.save();
        String line = Text.get("roster.admin." + how, "player", who.get().name());
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static String name(CharterRuntime rt, PlayerId id) {
        return rt.state.knownPlayer(id).map(p -> p.name.isEmpty() ? id.value().toString() : p.name).orElse(id.value().toString());
    }

    private static void say(CommandContext<CommandSourceStack> ctx, String line, ChatFormatting colour) {
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(colour), false);
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String line) {
        ctx.getSource().sendFailure(Component.literal(line));
        return 0;
    }
}
