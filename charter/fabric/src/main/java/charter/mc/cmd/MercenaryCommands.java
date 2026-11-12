package charter.mc.cmd;

import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/**
 * Staff turn new mercenaries on or off without a restart (owner, 2026-11-12). The {@code mercenaryChoiceEnabled}
 * knob in charter.json holds the lasting value; this changes it until the next restart.
 *
 * <pre>
 *   /charter admin mercenaries          is becoming a mercenary open, and how many are there
 *   /charter admin mercenaries on|off   open or close it until restart
 * </pre>
 */
public final class MercenaryCommands {

    private MercenaryCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("mercenaries")
                                .executes(c -> show(c))
                                .then(Commands.literal("on").executes(c -> set(c, true)))
                                .then(Commands.literal("off").executes(c -> set(c, false)))))));
    }

    private static long count(CharterRuntime rt) {
        return rt.state.allPlayers().stream().filter(p -> charter.guild.Guild.mercenary(rt.state, p.id)).count();
    }

    private static int show(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        long n = count(rt);
        String line = Text.get(rt.knobs.mercenaryChoiceEnabled ? "admin.mercs.open" : "admin.mercs.closed", "count", n);
        ctx.getSource().sendSuccess(() -> Chat.good(line), false);
        return (int) n;
    }

    private static int set(CommandContext<CommandSourceStack> ctx, boolean on) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        rt.knobs.mercenaryChoiceEnabled = on;
        rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get(on ? "admin.mercs.set_on" : "admin.mercs.set_off")), true);
        return 1;
    }
}
