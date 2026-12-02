package charter.mc.land;

import charter.id.OrgId;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.cmd.Resolve;
import charter.org.Organization;
import com.mojang.brigadier.arguments.StringArgumentType;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Keep protection against outsiders, one mode per kingdom (owner, 2026-11-19: "a simple to use system that allows me and
 * admins to change the protection on keeps to outsiders quickly and easily", "separate one per kingdom").
 *
 * <ul>
 *   <li><b>protected</b>: as always. The keep gate turns strangers back.</li>
 *   <li><b>invasion</b>: "enemy players can enter and pvp but can't break blocks". The keep gate lets every outsider in
 *   and they may use the kingdom's doors, but nothing else: no building, breaking or chests (owner: "when kingdom is
 *   invaded, chests are locked, doors are not").</li>
 *   <li><b>viewing</b>: build viewing for this kingdom's keep alone, the same rules as {@link Viewing}: anyone walks in,
 *   nobody is hurt, outsiders touch nothing, doors included (owner: "everything is locked so hosts will have to open
 *   doors"). The kingdom's own members keep their rights, and its guests keep their pass rights.</li>
 * </ul>
 *
 * <p>Set with {@code /charter admin keeps <kingdom> protected|invasion|viewing}; saved in {@code keepmodes.json}, so it
 * holds across a restart, and staff are reminded at login while any keep is not protected.
 */
public final class KeepModes {

    public enum Mode {
        PROTECTED, INVASION, VIEWING;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final String FILE = "keepmodes.json";
    private static final Map<OrgId, Mode> MODES = new HashMap<>();

    private KeepModes() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(KeepModes::load);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> remind(handler.player));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            var kingdom = Commands.argument("kingdom", StringArgumentType.string()).suggests(Resolve::factions)
                    .executes(KeepModes::showOne);
            for (Mode mode : Mode.values()) kingdom.then(Commands.literal(mode.key()).executes(c -> set(c, mode)));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                    .requires(charter.mc.CharterPerms::admin)
                    .then(Commands.literal("keeps").executes(KeepModes::list).then(kingdom))));
        });
    }

    // ---- lookups ----

    /** The mode of this kingdom's keep (any org: its top kingdom answers). */
    public static Mode of(CharterRuntime rt, OrgId org) {
        return MODES.getOrDefault(rt.state.root(org), Mode.PROTECTED);
    }

    /** Whether this kingdom's keep is open for viewing on its own. */
    static boolean viewing(OrgId kingdom) {
        return MODES.get(kingdom) == Mode.VIEWING;
    }

    static boolean anyViewing() {
        return MODES.containsValue(Mode.VIEWING);
    }

    /** Sets a kingdom's mode in memory only and marks the spawn land for rebuilding. Tests use this; the command saves. */
    public static void setMode(CharterRuntime rt, OrgId org, Mode mode) {
        OrgId kingdom = rt.state.root(org);
        if (mode == Mode.PROTECTED) MODES.remove(kingdom);
        else MODES.put(kingdom, mode);
        SpawnRules.refresh();
    }

    /** Every keep back to protected, in memory only; for tests. */
    public static void clearForTest() {
        MODES.clear();
        SpawnRules.refresh();
    }

    // ---- the file ----

    static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve(FILE);
    }

    /** Reads the saved modes at server start: one {@code "<kingdom id>": "<mode>"} line each. No file means all protected. */
    public static void load(MinecraftServer server) {
        MODES.clear();
        try {
            Path path = file(server);
            if (Files.exists(path)) {
                var json = com.google.gson.JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
                for (var e : json.entrySet()) {
                    try {
                        Mode mode = Mode.valueOf(e.getValue().getAsString().toUpperCase(Locale.ROOT));
                        if (mode != Mode.PROTECTED) MODES.put(new OrgId(UUID.fromString(e.getKey())), mode);
                    } catch (RuntimeException skip) {
                        CharterMod.LOG.warn("Keep modes: skipped {} in {}", e.getKey(), FILE);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.warn("Keep modes could not be read, every keep is protected: {}", e.toString());
        }
        SpawnRules.refresh();
    }

    public static boolean save(MinecraftServer server) {
        var json = new com.google.gson.JsonObject();
        MODES.forEach((org, mode) -> json.addProperty(org.value().toString(), mode.key()));
        try {
            Path path = file(server);
            Files.createDirectories(path.getParent());
            Files.writeString(path, json + "\n", StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            CharterMod.LOG.warn("Keep modes could not be saved: {}", e.toString());
            return false;
        }
    }

    // ---- commands ----

    private static String nameOf(CharterRuntime rt, OrgId kingdom) {
        return rt.state.org(kingdom).map(Organization::name).orElse(kingdom.toString());
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        List<String> lines = new ArrayList<>();
        MODES.forEach((org, mode) -> {
            if (rt.state.org(org).map(Organization::exists).orElse(false)) {
                lines.add(Text.get("keeps.row", "kingdom", nameOf(rt, org), "mode", Text.get("keeps.mode." + mode.key())));
            }
        });
        lines.sort(String.CASE_INSENSITIVE_ORDER);
        if (lines.isEmpty()) lines.add(Text.get("keeps.all_protected"));
        ctx.getSource().sendSuccess(() -> Chat.good(String.join("\n", lines)), false);
        return 1;
    }

    private static Organization kingdom(CommandContext<CommandSourceStack> ctx, CharterRuntime rt) {
        return Resolve.faction(rt, StringArgumentType.getString(ctx, "kingdom"))
                .flatMap(o -> rt.state.org(rt.state.root(o.id))).orElse(null);
    }

    private static int showOne(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        Organization k = kingdom(ctx, rt);
        if (k == null) return unknown(ctx);
        String line = Text.get("keeps.row", "kingdom", k.name(), "mode", Text.get("keeps.mode." + of(rt, k.id).key()));
        ctx.getSource().sendSuccess(() -> Chat.good(line), false);
        return 1;
    }

    private static int unknown(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendFailure(Chat.bad(Text.get("keeps.unknown", "name", StringArgumentType.getString(ctx, "kingdom"))));
        return 0;
    }

    private static int set(CommandContext<CommandSourceStack> ctx, Mode mode) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        Organization k = kingdom(ctx, rt);
        if (k == null) return unknown(ctx);
        MinecraftServer server = ctx.getSource().getServer();
        if (of(rt, k.id) != mode) {
            setMode(rt, k.id, mode);
            rt.siegeLog.admin(rt.clock.now(), ctx.getSource().getTextName(), ctx.getInput());
            if (!save(server)) ctx.getSource().sendFailure(Chat.bad(Text.get("keeps.not_saved")));
            server.getPlayerList().broadcastSystemMessage(Component.literal(Text.get("keeps.now." + mode.key(), "kingdom", k.name()))
                    .withStyle(ChatFormatting.GOLD), false);
        }
        String line = Text.get("keeps.row", "kingdom", k.name(), "mode", Text.get("keeps.mode." + mode.key()));
        ctx.getSource().sendSuccess(() -> Chat.good(line), true);
        return 1;
    }

    /** Staff who log in while a keep is not protected are told, so it is not left open by accident. */
    private static void remind(ServerPlayer player) {
        if (MODES.isEmpty() || !CharterServer.running() || !charter.mc.CharterPerms.admin(player)) return;
        player.sendSystemMessage(Component.literal(Text.get("keeps.reminder")).withStyle(ChatFormatting.GOLD));
    }
}
