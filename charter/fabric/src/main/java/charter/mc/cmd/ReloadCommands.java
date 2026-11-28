package charter.mc.cmd;

import charter.config.Knobs;
import charter.mc.CharterConfig;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.discord.DiscordBridge;
import charter.mc.discord.DiscordConfig;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code /charter admin reload} (owner, 2026-11-15: "knobs that allow us to tweak the server live without needing to
 * restart"). Re-reads charter.json, en_us.json and discord.json from {@code config/charter}. Every file is checked first;
 * if any is refused nothing changes and staff are told why. Otherwise each changed knob is copied into the one live
 * {@link Knobs} the whole mod reads, so it takes effect at once, except the knobs in {@link #RESTART}, which are read once
 * at start or shape saved land: those are left as they are and listed as waiting for a restart.
 */
public final class ReloadCommands {

    /**
     * Knobs a live reload leaves alone. {@code profile} only picks defaults when the file is read. {@code timeScale} may
     * have been set live by {@code /charter admin time scale}, and the file would undo that mid-siege.
     * {@code keepRadiusChunks} and {@code seasonPlotRadius} are written into every keep's and outpost's claims when they
     * are placed: changed live, the gate, sieges and gap checks would use the new size against plots of the old one.
     */
    /** Knobs whose values are secrets: a reload says they changed, never what to. */
    static final Set<String> SECRET = Set.of("mineskinApiKey");
    static final Set<String> RESTART = Set.of("profile", "timeScale", "keepRadiusChunks", "seasonPlotRadius");
    /** Where the duel arena is: changed mid duel, both duellists would be "outside" it (audit 2026-11-15, 6). */
    static final Set<String> ARENA = Set.of("duelPit", "duelDimension", "duelRedGate", "duelRedStart", "duelBlueGate", "duelBlueStart",
            "duelsEnabled");

    private static final Gson GSON = new Gson();
    private static final int SHOWN = 14;

    private ReloadCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("reload").executes(ReloadCommands::reload)))));
    }

    /** What a reload did, for the command and for tests. */
    public record Result(boolean refused, List<String> lines) {
    }

    private static int reload(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        Result result = run(FabricLoader.getInstance().getConfigDir().resolve(CharterMod.MOD_ID), rt.knobs);
        List<String> all = result.lines();
        for (int i = 0; i < Math.min(SHOWN, all.size()); i++) {
            String line = all.get(i);
            boolean first = i == 0;
            ChatFormatting colour = first ? (result.refused() ? ChatFormatting.RED : ChatFormatting.GREEN) : ChatFormatting.GRAY;
            ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(colour), first);
        }
        if (all.size() > SHOWN) {
            String more = Text.get("admin.reload.more", "count", all.size() - SHOWN);
            ctx.getSource().sendSuccess(() -> Component.literal(more).withStyle(ChatFormatting.GRAY), false);
        }
        if (!result.refused()) {
            rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
            // devTools and playerFounding hide commands: send each player the command list again so it matches.
            var server = ctx.getSource().getServer();
            for (var player : server.getPlayerList().getPlayers()) server.getCommands().sendCommands(player);
        }
        for (String line : result.lines()) CharterMod.LOG.info("reload: {}", line);
        return result.refused() ? 0 : 1;
    }

    /** Checks every file, then applies them all, or none. */
    public static Result run(Path dir, Knobs live) {
        List<String> refused = new ArrayList<>();
        CharterConfig.Checked knobs = CharterConfig.check(dir);
        refused.addAll(knobs.refused());
        Map<String, String> text = null;
        try {
            text = Text.check(dir);
        } catch (IOException | RuntimeException e) {
            refused.add(Text.FILE_NAME + " does not read: " + e.getMessage());
        }
        DiscordConfig discord = null;
        try {
            discord = DiscordConfig.check(dir);
        } catch (IOException | RuntimeException e) {
            refused.add(DiscordConfig.FILE_NAME + ": " + e.getMessage());
        }
        if (!refused.isEmpty()) {
            List<String> lines = new ArrayList<>();
            lines.add(Text.get("admin.reload.refused"));
            lines.addAll(refused);
            return new Result(true, lines);
        }

        List<String> changed = new ArrayList<>();
        List<String> restart = new ArrayList<>();
        List<String> held = new ArrayList<>();
        applyKnobs(knobs.knobs(), live, changed, restart, held);
        // Two knobs are copied into objects made at start; hand them the new values.
        if (CharterServer.running() && CharterServer.runtime().knobs == live) {
            CharterRuntime rt = CharterServer.runtime();
            rt.mail.setKept(live.offlineMessagesKept);
            rt.siegeLog.setEnabled(live.siegeLog);
            if (changed.stream().anyMatch(c -> c.startsWith("siegeLogRetentionDays:"))) rt.siegeLog.prune(rt.clock.now(), live.siegeLogRetentionDays);
        }
        List<String> words = Text.replace(text);
        if (!words.isEmpty()) {
            changed.add(Text.get("admin.reload.text", "count", words.size(), "keys",
                    String.join(", ", words.subList(0, Math.min(5, words.size()))) + (words.size() > 5 ? ", ..." : "")));
        }
        DiscordBridge.Reloaded d = DiscordBridge.reload(discord);
        changed.addAll(d.changed());
        restart.addAll(d.restart());
        charter.mc.land.SpawnRules.refresh();
        // A Frontier switched on here is stamped now, so the first join there does not read it as reset.
        if (CharterServer.running() && CharterServer.runtime().knobs == live) charter.mc.Frontier.born(CharterServer.server(), CharterServer.runtime());

        List<String> lines = new ArrayList<>();
        lines.add(changed.isEmpty() ? Text.get("admin.reload.none") : Text.get("admin.reload.done", "count", changed.size()));
        if (!restart.isEmpty()) lines.add(Text.get("admin.reload.restart", "keys", String.join(", ", restart)));
        if (!held.isEmpty()) lines.add(Text.get("admin.reload.duel_on", "keys", String.join(", ", held)));
        // The protection switch is set by command too, so say plainly when charter.json just flipped it back.
        if (changed.stream().anyMatch(c -> c.startsWith("dropKeepProtection:"))) {
            lines.add(Text.get(live.dropKeepProtection ? "admin.reload.protection_off" : "admin.reload.protection_on"));
        }
        lines.addAll(changed);
        for (String note : knobs.notes()) lines.add(note);
        return new Result(false, lines);
    }

    /** Copies each changed knob into the live set, unless it waits for a restart. */
    static void applyKnobs(Knobs fresh, Knobs live, List<String> changed, List<String> restart) {
        applyKnobs(fresh, live, changed, restart, new ArrayList<>());
    }

    /** As above; the arena knobs are kept as they are while a duel is counting down or being fought, and listed in {@code held}. */
    static void applyKnobs(Knobs fresh, Knobs live, List<String> changed, List<String> restart, List<String> held) {
        boolean duelOn = charter.mc.duel.Duels.underway();
        for (Field field : Knobs.class.getFields()) {
            int mods = field.getModifiers();
            if (Modifier.isStatic(mods) || Modifier.isFinal(mods)) continue;
            try {
                Object was = field.get(live);
                Object now = field.get(fresh);
                JsonElement a = GSON.toJsonTree(was);
                JsonElement b = GSON.toJsonTree(now);
                if (a.equals(b)) continue;
                if (RESTART.contains(field.getName())) {
                    restart.add(field.getName());
                    continue;
                }
                if (duelOn && ARENA.contains(field.getName())) {
                    held.add(field.getName());
                    continue;
                }
                field.set(live, now);
                changed.add(SECRET.contains(field.getName()) ? field.getName() + ": changed"
                        : field.getName() + ": " + shortly(a) + " to " + shortly(b));
            } catch (ReflectiveOperationException | RuntimeException e) {
                restart.add(field.getName());
            }
        }
    }

    private static String shortly(JsonElement value) {
        String s = value.isJsonPrimitive() ? value.getAsJsonPrimitive().getAsString() : value.toString();
        return s.length() > 40 ? s.substring(0, 37) + "..." : s;
    }
}
