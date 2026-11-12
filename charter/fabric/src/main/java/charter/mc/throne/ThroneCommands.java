package charter.mc.throne;

import charter.engine.Reason;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.Organization;
import charter.season.SeasonBook;
import charter.season.Thrones;
import charter.time.Durations;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Staff commands for throne challenges:
 *
 * <pre>
 *   /charter admin throne                                   what is running, and the last few ended
 *   /charter admin throne start "&lt;kingdom&gt;" "&lt;rebels&gt;"     locks every member of the rebels (and anyone added later)
 *   /charter admin throne end "&lt;rebels&gt;"                     ends it and releases everyone it locked
 * </pre>
 *
 * The staff beef war between the two ending in a result (won, forfeit, draw, void) also ends it.
 */
final class ThroneCommands {

    private ThroneCommands() {
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("throne")
                                .executes(ThroneCommands::status)
                                .then(Commands.literal("start")
                                        .then(Commands.argument("kingdom", StringArgumentType.string()).suggests(charter.mc.cmd.Resolve::factions)
                                                .then(Commands.argument("rebels", StringArgumentType.string()).suggests(charter.mc.cmd.Resolve::factions)
                                                        .executes(ThroneCommands::start))))
                                .then(Commands.literal("end")
                                        .then(Commands.argument("rebels", StringArgumentType.string()).suggests(charter.mc.cmd.Resolve::factions)
                                                .executes(ThroneCommands::end)))))));
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static Optional<Organization> org(CommandContext<CommandSourceStack> ctx, String arg) {
        String name = StringArgumentType.getString(ctx, arg);
        Optional<Organization> found = charter.mc.cmd.Resolve.faction(rt(), name);
        if (found.isEmpty()) fail(ctx, Text.get("land.admin.no_faction", "name", name));
        return found;
    }

    private static int start(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        Optional<Organization> kingdom = org(ctx, "kingdom");
        if (kingdom.isEmpty()) return 0;
        Optional<Organization> rebels = org(ctx, "rebels");
        if (rebels.isEmpty()) return 0;
        Reason problem = Thrones.startProblem(rt.state, kingdom.get().id, rebels.get().id);
        if (problem != null) return fail(ctx, problem.text());
        var throne = Thrones.start(rt.state, rt.clock.now(), kingdom.get().id, rebels.get().id);
        // The war roster: who fights this challenge is fixed now, so nobody brought in later can.
        charter.season.Roster.takeThroneRoster(rt.state, rt.knobs, throne);
        rt.save();
        int locked = 0;
        for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) {
            if (ThroneLock.tend(p)) locked++;
        }
        int n = locked;
        ctx.getSource().sendSuccess(() -> Component.literal(Text.get("throne.admin.started", "rebels", rebels.get().name(),
                "kingdom", kingdom.get().name(), "online", n)).withStyle(ChatFormatting.GREEN), true);
        int roster = throne.roster.size();
        ctx.getSource().sendSuccess(() -> Component.literal(Text.get("throne.admin.roster", "count", roster)).withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    private static int end(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        Optional<Organization> rebels = org(ctx, "rebels");
        if (rebels.isEmpty()) return 0;
        SeasonBook.Throne t = Thrones.end(rt.state, rt.clock.now(), rebels.get().id, "staff");
        if (t == null) return fail(ctx, Thrones.NONE.text());
        rt.save();
        for (ServerPlayer p : ctx.getSource().getServer().getPlayerList().getPlayers()) ThroneLock.tend(p);
        ctx.getSource().sendSuccess(() -> Component.literal(Text.get("throne.admin.ended", "rebels", rebels.get().name(),
                "count", t.locked.size())).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        var running = Thrones.running(rt.state);
        StringBuilder out = new StringBuilder();
        if (running.isEmpty()) out.append(Text.get("throne.admin.none"));
        for (SeasonBook.Throne t : running) {
            if (!out.isEmpty()) out.append('\n');
            long days = (now - t.startedAt) / Durations.days(1);
            out.append(Text.get("throne.admin.running", "rebels", rt.describe.org(t.rebels), "kingdom", rt.describe.org(t.kingdom),
                    "days", days, "count", t.locked.size()));
        }
        var ended = rt.state.season.thrones.stream().filter(t -> t.endedAt != 0).toList();
        for (SeasonBook.Throne t : ended.subList(Math.max(0, ended.size() - 3), ended.size())) {
            long waiting = t.locked.stream().filter(p -> !ThroneLock.held(p.value()).isEmpty()).count();
            out.append('\n').append(Text.get("throne.admin.ended_line", "rebels", rt.describe.org(t.rebels),
                    "kingdom", rt.describe.org(t.kingdom), "by", t.endedBy, "waiting", waiting));
        }
        String text = out.toString();
        ctx.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Component.literal(text).withStyle(ChatFormatting.RED));
        return 0;
    }
}
