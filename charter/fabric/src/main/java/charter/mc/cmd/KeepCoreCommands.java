package charter.mc.cmd;

import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.land.KeepCore;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.List;

/**
 * Keeps whose Nexus was moved before the core chunk followed it (owner, 2026-11-11; Faeloria first):
 *
 * <pre>
 *   /charter admin keeps cores        list every keep whose Nexus stands in its plot but outside its core chunk
 *   /charter admin keeps cores fix    move each one's core chunk to its Nexus; the land stays as it is
 * </pre>
 *
 * The result is the number found (or moved).
 */
public final class KeepCoreCommands {

    private KeepCoreCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("keeps")
                                .then(Commands.literal("cores")
                                        .executes(c -> cores(c, false))
                                        .then(Commands.literal("fix").executes(c -> cores(c, true))))))));
    }

    private static int cores(CommandContext<CommandSourceStack> ctx, boolean fix) {
        if (!CharterServer.running()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("book.not_running")));
            return 0;
        }
        CharterRuntime rt = CharterServer.runtime();
        List<KeepCore.Stray> strays = KeepCore.strays(rt);
        if (strays.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.cores.none")), false);
            return 0;
        }
        for (KeepCore.Stray s : strays) {
            String line = Text.get("admin.cores.line", "kingdom", rt.describe.org(s.keep().owner),
                    "from", s.core().x() + ", " + s.core().z(), "to", s.nexus().x() + ", " + s.nexus().z());
            ctx.getSource().sendSuccess(() -> Chat.line(line), false);
        }
        int n = strays.size();
        if (!fix) {
            ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.cores.found", "count", n)), false);
            return n;
        }
        int moved = KeepCore.fixStrays(rt);
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("admin.cores.fixed", "count", moved)), true);
        return moved;
    }
}
