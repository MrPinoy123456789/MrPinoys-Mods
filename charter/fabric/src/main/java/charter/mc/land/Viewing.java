package charter.mc.land;

import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Build viewing (owner, 2026-11-14: "toggle all keeps to have the spawn protection and no damage so that we can have build
 * contest viewings"). While it is on, every kingdom's keep plot (the same chunks the keep gate guards) is spawn land for
 * {@link SpawnRules}: nobody is hurt there and nobody builds, breaks or opens anything, except the keep's own members, who
 * keep their usual rights in their own keep, and its guests, who keep their pass rights. Closed keeps let everyone walk in.
 *
 * <p>One switch for the whole server, {@code /charter admin viewing on|off}. It is saved in {@code viewing.json} in the
 * Charter folder, so it stays on across a restart until staff turn it off, and staff are reminded when they log in.
 */
public final class Viewing {

    private static final String FILE = "viewing.json";
    private static boolean on;

    private Viewing() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(Viewing::load);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> remind(handler.player));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("viewing")
                                .executes(Viewing::show)
                                .then(Commands.literal("on").executes(c -> set(c, true)))
                                .then(Commands.literal("off").executes(c -> set(c, false)))))));
    }

    /** Whether build viewing is switched on (it protects nothing while the spawn rules are off). */
    public static boolean on() {
        return on;
    }

    /** Switches it in memory only and marks the spawn land for rebuilding. Tests use this; the command also saves. */
    public static void setOn(boolean value) {
        on = value;
        SpawnRules.refresh();
    }

    static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve(FILE);
    }

    /** Reads the saved switch at server start; no file means off. */
    public static void load(MinecraftServer server) {
        boolean value = false;
        try {
            Path path = file(server);
            if (Files.exists(path)) value = Files.readString(path, StandardCharsets.UTF_8).contains("true");
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.warn("Build viewing could not be read: {}", e.toString());
        }
        setOn(value);
    }

    /** Switches it and saves the switch, so a restart keeps it. */
    public static void save(MinecraftServer server, boolean value) {
        setOn(value);
        try {
            Path path = file(server);
            Files.createDirectories(path.getParent());
            Files.writeString(path, "{ \"on\": " + value + " }\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            CharterMod.LOG.warn("Build viewing could not be saved: {}", e.toString());
        }
    }

    private static String status() {
        CharterRuntime rt = CharterServer.runtime();
        String line = Text.get(on ? "viewing.status_on" : "viewing.status_off");
        if (on && (!rt.knobs.spawnRulesEnabled || rt.knobs.spawnRules == null)) line += " " + Text.get("viewing.no_spawn_rules");
        return line;
    }

    private static int show(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        String line = status();
        ctx.getSource().sendSuccess(() -> Chat.good(line), false);
        return on ? 1 : 0;
    }

    private static int set(CommandContext<CommandSourceStack> ctx, boolean value) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        MinecraftServer server = ctx.getSource().getServer();
        if (value != on) {
            save(server, value);
            rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
            server.getPlayerList().broadcastSystemMessage(Component.literal(Text.get(value ? "viewing.started" : "viewing.ended"))
                    .withStyle(ChatFormatting.GOLD), false);
        }
        String line = status();
        ctx.getSource().sendSuccess(() -> Chat.good(line), true);
        return 1;
    }

    /** Staff who log in while it is on are told, so it is not left on by accident. */
    private static void remind(ServerPlayer player) {
        if (!on || !CharterServer.running() || !charter.mc.CharterPerms.admin(player)) return;
        player.sendSystemMessage(Component.literal(Text.get("viewing.reminder")).withStyle(ChatFormatting.GOLD));
    }
}
