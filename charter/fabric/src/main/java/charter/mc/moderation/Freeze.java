package charter.mc.moderation;

import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterPerms;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.Cues;
import charter.mc.cmd.Chat;
import charter.mc.cmd.Resolve;
import charter.org.PlayerRecord;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Staff freeze (owner, 2026-11-13): {@code /freeze <player>} holds a player where they stand until {@code /unfreeze
 * <player>}; {@code /freeze list} shows who is frozen. Also under {@code /charter admin freeze|unfreeze} for the
 * Discord bot. Staff only ({@code charter.admin}, ops by default). Saved with the player, so it outlasts a relog and a
 * restart; offline players by name.
 *
 * <p>A frozen player is held on the spot they were frozen (or logged in) on: moving, jumping, flying, riding and being
 * pushed are undone every tick. They cannot break, place, use items or blocks, attack, open anything, drop or pick up,
 * or run any command but chat and private messages. They take no damage and deal none. Freezing clears a combat tag,
 * so logging out frozen leaves no combat body. Nothing else: no timer, no reason, no teleport.
 */
public final class Freeze {

    /** Commands a frozen player may still run: talking. */
    private static final Set<String> ALLOWED = Set.of("msg", "tell", "w", "r", "reply", "me", "teammsg", "tm");
    private static final double SLACK = 0.25;

    /** Where each frozen online player is held. */
    private static final Map<UUID, Vec3> SPOT = new HashMap<>();
    private static final Map<UUID, Long> REMINDED = new HashMap<>();
    private static boolean placingBack;

    private Freeze() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(commands(Commands.literal("freeze"), true));
            dispatcher.register(commands(Commands.literal("unfreeze"), false));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin").requires(CharterPerms::admin)
                    .then(commands(Commands.literal("freeze"), true))
                    .then(commands(Commands.literal("unfreeze"), false))));
        });
        ServerTickEvents.END_SERVER_TICK.register(Freeze::tend);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> joined(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            SPOT.remove(handler.player.getUUID());
            REMINDED.remove(handler.player.getUUID());
        });
        UseItemCallback.EVENT.register((player, level, hand) -> refuse(player));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> refuse(player));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> refuse(player));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> refuse(player));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> refuse(player));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> refuse(player) == InteractionResult.PASS);
        // Cannot be hurt, cannot hurt: nobody gets a frozen player killed, and a frozen player harms nobody.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer p && frozen(p)) return false;
            return !(source.getEntity() instanceof ServerPlayer attacker && frozen(attacker));
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> commands(LiteralArgumentBuilder<CommandSourceStack> root, boolean freeze) {
        root.requires(CharterPerms::admin);
        if (freeze) root.then(Commands.literal("list").executes(Freeze::list));
        return root.then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                .executes(c -> freeze ? freeze(c) : unfreeze(c)));
    }

    // ---- questions ----

    public static boolean frozen(PlayerId player) {
        if (!CharterServer.running()) return false;
        return CharterServer.runtime().state.knownPlayer(player).map(r -> r.frozenBy != null && !r.frozenBy.isEmpty()).orElse(false);
    }

    public static boolean frozen(ServerPlayer player) {
        return frozen(new PlayerId(player.getUUID()));
    }

    /** Talking still works while frozen; nothing else does. */
    public static boolean mayRun(String command) {
        String text = command.strip();
        if (text.startsWith("/")) text = text.substring(1);
        int space = text.indexOf(' ');
        return ALLOWED.contains((space < 0 ? text : text.substring(0, space)).toLowerCase(Locale.ROOT));
    }

    /** One short line on the action bar, at most every two seconds. */
    public static void remind(ServerPlayer player) {
        long now = System.currentTimeMillis();
        Long last = REMINDED.get(player.getUUID());
        if (last != null && now - last < 2000) return;
        REMINDED.put(player.getUUID(), now);
        Cues.actionBar(player, Text.get("freeze.remind"), ChatFormatting.AQUA);
    }

    private static InteractionResult refuse(Player player) {
        if (!(player instanceof ServerPlayer sp) || !frozen(sp)) return InteractionResult.PASS;
        remind(sp);
        return InteractionResult.FAIL;
    }

    /** Behind the drop mixin: the item goes back into the inventory. Never on death. */
    public static boolean refusesDrop(ServerPlayer player, ItemStack stack) {
        if (placingBack || stack.isEmpty() || !player.isAlive() || !frozen(player)) return false;
        placingBack = true;
        try {
            player.getInventory().placeItemBackInInventory(stack, net.minecraft.util.Prediction.SERVER_ONLY);
        } finally {
            placingBack = false;
        }
        remind(player);
        return true;
    }

    // ---- holding ----

    /** Starts holding an online player where they stand. */
    private static void hold(ServerPlayer player) {
        if (player.isPassenger()) player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        player.closeContainer();
        player.setDeltaMovement(Vec3.ZERO);
        charter.mc.combat.CombatLog.untag(player);
        SPOT.put(player.getUUID(), player.position());
    }

    private static void joined(ServerPlayer player) {
        if (!frozen(player)) return;
        hold(player);
        player.sendSystemMessage(Component.literal(Text.get("freeze.still")).withStyle(ChatFormatting.AQUA));
    }

    /** Every tick: frozen players back on their spot. Public for tests. */
    public static void tend(MinecraftServer server) {
        if (!CharterServer.running()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!frozen(p)) {
                SPOT.remove(p.getUUID());
                continue;
            }
            Vec3 at = SPOT.get(p.getUUID());
            if (at == null) {
                hold(p);
                continue;
            }
            if (p.isPassenger()) p.stopRiding();
            if (p.isFallFlying()) p.stopFallFlying();
            if (p.position().distanceToSqr(at) > SLACK * SLACK) {
                p.teleportTo((ServerLevel) p.level(), at.x, at.y, at.z, Set.of(), p.getYRot(), p.getXRot(), true);
                p.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    // ---- staff ----

    /** Freezes a player; null when done, else the line why not. Offline players by name or UUID. */
    public static String freeze(MinecraftServer server, CharterRuntime rt, String raw, String by) {
        var who = Resolve.player(server, rt, raw);
        if (who.isEmpty()) return Text.get("freeze.no_player", "name", raw);
        PlayerRecord record = rt.state.player(who.get().id());
        if (record.frozenBy != null && !record.frozenBy.isEmpty()) return Text.get("freeze.already", "player", who.get().name());
        record.frozenBy = by;
        record.frozenAt = rt.clock.now();
        ServerPlayer online = who.get().online();
        if (online != null) {
            hold(online);
            online.sendSystemMessage(Component.literal(Text.get("freeze.you")).withStyle(ChatFormatting.AQUA));
        }
        CharterMod.LOG.info("Charter: {} froze {} ({})", by, who.get().name(), who.get().id().value());
        return null;
    }

    /** Unfreezes a player; null when done, else the line why not. */
    public static String unfreeze(MinecraftServer server, CharterRuntime rt, String raw, String by) {
        var who = Resolve.player(server, rt, raw);
        if (who.isEmpty()) return Text.get("freeze.no_player", "name", raw);
        PlayerRecord record = rt.state.knownPlayer(who.get().id()).orElse(null);
        if (record == null || record.frozenBy == null || record.frozenBy.isEmpty()) return Text.get("freeze.not", "player", who.get().name());
        record.frozenBy = "";
        record.frozenAt = 0;
        SPOT.remove(who.get().id().value());
        ServerPlayer online = who.get().online();
        if (online != null) online.sendSystemMessage(Component.literal(Text.get("freeze.released")).withStyle(ChatFormatting.GREEN));
        CharterMod.LOG.info("Charter: {} unfroze {} ({})", by, who.get().name(), who.get().id().value());
        return null;
    }

    private static int freeze(CommandContext<CommandSourceStack> ctx) {
        return run(ctx, true);
    }

    private static int unfreeze(CommandContext<CommandSourceStack> ctx) {
        return run(ctx, false);
    }

    private static int run(CommandContext<CommandSourceStack> ctx, boolean freeze) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        String raw = StringArgumentType.getString(ctx, "player");
        String by = ctx.getSource().getTextName();
        String problem = freeze ? freeze(ctx.getSource().getServer(), rt, raw, by) : unfreeze(ctx.getSource().getServer(), rt, raw, by);
        if (problem != null) {
            ctx.getSource().sendFailure(Chat.bad(problem));
            return 0;
        }
        rt.siegeLog.admin(rt.clock.now(), by, ctx.getInput());
        String name = Resolve.player(ctx.getSource().getServer(), rt, raw).map(w -> w.name()).orElse(raw);
        String line = Text.get(freeze ? "freeze.done" : "freeze.undone", "player", name);
        ctx.getSource().sendSuccess(() -> Chat.good(line), true);
        return 1;
    }

    /** Everyone frozen now, with who froze them. */
    public static List<String> frozenList(CharterRuntime rt) {
        List<String> out = new ArrayList<>();
        for (PlayerRecord r : rt.state.allPlayers()) {
            if (r.frozenBy == null || r.frozenBy.isEmpty()) continue;
            out.add(Text.get("freeze.entry", "player", r.name == null || r.name.isEmpty() ? r.id.value().toString() : r.name, "by", r.frozenBy));
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running()) return 0;
        List<String> names = frozenList(CharterServer.runtime());
        String line = names.isEmpty() ? Text.get("freeze.list_none") : Text.get("freeze.list", "list", String.join(", ", names));
        ctx.getSource().sendSuccess(() -> Chat.line(line), false);
        return names.size();
    }
}
