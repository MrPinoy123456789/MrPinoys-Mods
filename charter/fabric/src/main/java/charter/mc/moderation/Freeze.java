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
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.Event;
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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Staff freeze (owner, 2026-11-13): {@code /freeze <player>} holds a player where they stand until {@code /unfreeze
 * <player>}; {@code /frozen} lists who is frozen. Also under {@code /charter admin freeze|unfreeze|frozen} for the
 * Discord bot. Staff only ({@code charter.admin}, ops by default). Saved with the player at once, so it outlasts a
 * relog and a restart; offline players by name (a name two known players share needs the UUID).
 *
 * <p>The spot: where they stand, or the ground below if they were in the air (over the void, where they are). A move
 * the server makes (a staff /tp, a portal, a cell, a keep or battlefield push, a respawn) moves the spot with them; the
 * player's own movement is undone every tick, fall distance with it. They cannot break, place, use items or blocks,
 * attack, open anything, draw a bow, drop or pick up, or run any command but chat and private messages; staff who are
 * frozen may still run /freeze, /unfreeze, /frozen and /charter. They take and deal no damage, cannot be downed,
 * captured, arrested or charged with escape, and freezing ends any down or carry and clears a combat tag, so logging
 * out frozen leaves no combat body. The use and attack refusals answer first, ahead of every other handler.
 */
public final class Freeze {

    /** The event phase the refusals answer in: ahead of every other Charter phase and the default one. */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "freeze");

    /** Commands a frozen player may still run: talking. */
    private static final Set<String> ALLOWED = Set.of("msg", "tell", "w", "r", "reply", "me", "teammsg", "tm");
    /** And a frozen staff member: what it takes to undo a freeze. */
    private static final Set<String> STAFF_ALLOWED = Set.of("freeze", "unfreeze", "frozen");
    private static final double SLACK = 0.25;

    /** Where a frozen online player is held: the level and the spot. */
    record Spot(ResourceKey<Level> level, Vec3 pos) {
    }

    private static final Map<UUID, Spot> SPOT = new HashMap<>();

    /**
     * A short hold Charter puts on itself, not staff's: a downed Juggernaut fighter frozen a few seconds before playing on
     * (owner, 2026-11-26: "you get frozen for 10 seconds"). The same rules as a staff freeze while it lasts, and the
     * lines to show, but nothing is saved: it ends by its clock (a logout and back within it is still held) or a restart.
     */
    private record Timed(long until, String remindKey, String releasedKey) {
    }

    private static final Map<UUID, Timed> TIMED = new HashMap<>();
    private static final Map<UUID, Long> REMINDED = new HashMap<>();
    private static boolean placingBack;
    /** Set while Freeze itself puts a player back, so that teleport does not move the spot. */
    private static boolean snapping;

    private Freeze() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(commands(Commands.literal("freeze"), true));
            dispatcher.register(commands(Commands.literal("unfreeze"), false));
            dispatcher.register(Commands.literal("frozen").requires(CharterPerms::admin).executes(Freeze::list));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin").requires(CharterPerms::admin)
                    .then(commands(Commands.literal("freeze"), true))
                    .then(commands(Commands.literal("unfreeze"), false))
                    .then(Commands.literal("frozen").executes(Freeze::list))));
        });
        ServerTickEvents.END_SERVER_TICK.register(Freeze::tend);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> joined(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            // A short hold is kept by its clock: logging out does not skip it.
            SPOT.remove(handler.player.getUUID());
            REMINDED.remove(handler.player.getUUID());
        });
        // A respawn (only /kill reaches a frozen player) holds them where they come back.
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> SPOT.remove(newPlayer.getUUID()));

        UseItemCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        UseItemCallback.EVENT.addPhaseOrdering(PHASE, charter.mc.raid.RaidWorld.USE_PHASE);
        UseItemCallback.EVENT.register(PHASE, (player, level, hand) -> refuse(player));
        UseBlockCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        UseBlockCallback.EVENT.addPhaseOrdering(PHASE, charter.mc.hints.PrimerLecterns.PHASE);
        UseBlockCallback.EVENT.register(PHASE, (player, level, hand, hit) -> refuse(player));
        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, charter.mc.land.Guard.ENTITY_PHASE);
        UseEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> refuse(player));
        AttackBlockCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        AttackBlockCallback.EVENT.register(PHASE, (player, level, hand, pos, direction) -> refuse(player));
        AttackEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        AttackEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> refuse(player));
        PlayerBlockBreakEvents.BEFORE.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        PlayerBlockBreakEvents.BEFORE.register(PHASE, (level, player, pos, state, entity) -> refuse(player) == InteractionResult.PASS);
        // Cannot be hurt, cannot hurt: nobody gets a frozen player killed, and a frozen player harms nobody.
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.addPhaseOrdering(PHASE, charter.mc.combat.Capture.PHASE);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(PHASE, (entity, source, amount) -> !involved(entity, source));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> commands(LiteralArgumentBuilder<CommandSourceStack> root, boolean freeze) {
        root.requires(CharterPerms::admin);
        return root.then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                .executes(c -> run(c, freeze)));
    }

    // ---- questions ----

    public static boolean frozen(PlayerId player) {
        if (!CharterServer.running()) return false;
        Timed t = TIMED.get(player.value());
        if (t != null && System.currentTimeMillis() < t.until()) return true;
        return CharterServer.runtime().state.knownPlayer(player).map(r -> r.frozenBy != null && !r.frozenBy.isEmpty()).orElse(false);
    }

    public static boolean frozen(ServerPlayer player) {
        return frozen(new PlayerId(player.getUUID()));
    }

    /** Whether a frozen player is the one hurt or the one hurting. */
    public static boolean involved(net.minecraft.world.entity.Entity hurt, net.minecraft.world.damagesource.DamageSource source) {
        if (hurt instanceof ServerPlayer p && frozen(p)) return true;
        return source.getEntity() instanceof ServerPlayer attacker && frozen(attacker);
    }

    /** Talking still works while frozen; nothing else does. */
    public static boolean mayRun(String command) {
        return ALLOWED.contains(root(command));
    }

    /** A frozen staff member may still undo a freeze, theirs or anyone's. */
    public static boolean staffMayRun(ServerPlayer player, String command) {
        String text = command.strip().toLowerCase(Locale.ROOT);
        if (text.startsWith("/")) text = text.substring(1);
        boolean admin = text.startsWith("charter admin ") || text.equals("charter admin");
        return (STAFF_ALLOWED.contains(root(command)) || admin) && CharterPerms.admin(player);
    }

    private static String root(String command) {
        String text = command.strip();
        if (text.startsWith("/")) text = text.substring(1);
        int space = text.indexOf(' ');
        return (space < 0 ? text : text.substring(0, space)).toLowerCase(Locale.ROOT);
    }

    /** One short line on the action bar, at most every two seconds. */
    public static void remind(ServerPlayer player) {
        long now = System.currentTimeMillis();
        Long last = REMINDED.get(player.getUUID());
        if (last != null && now - last < 2000) return;
        REMINDED.put(player.getUUID(), now);
        Timed t = TIMED.get(player.getUUID());
        Cues.actionBar(player, Text.get(t != null && now < t.until() ? t.remindKey() : "freeze.remind"), ChatFormatting.AQUA);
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

    /** How far below a player in the air Freeze looks for ground to set them on. */
    static final int GROUND_DEPTH = 16;

    /**
     * Where to hold a player: where they stand, or the ground or water below when in the air. Over lava, over a drop
     * deeper than {@link #GROUND_DEPTH}, or over the void: where they are (they float, fall distance cleared).
     */
    static Vec3 ground(ServerPlayer p) {
        if (p.onGround() || p.isInWater() || p.isInLava() || p.isPassenger()) return p.position();
        ServerLevel level = p.level();
        BlockPos.MutableBlockPos at = BlockPos.containing(p.getX(), p.getY() + 0.01, p.getZ()).mutable();
        int floor = Math.max(level.getMinY(), at.getY() - GROUND_DEPTH - 1);
        while (at.getY() > floor) {
            at.move(Direction.DOWN);
            BlockState state = level.getBlockState(at);
            if (state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return p.position();
            VoxelShape shape = state.getCollisionShape(level, at);
            if (!shape.isEmpty()) return new Vec3(p.getX(), at.getY() + shape.max(Direction.Axis.Y), p.getZ());
            if (!state.getFluidState().isEmpty()) return new Vec3(p.getX(), at.getY() + 1, p.getZ());
        }
        return p.position();
    }

    /** Behind the pearl mixin: a frozen player's pearl moves nobody. */
    public static boolean refusesPearl(net.minecraft.world.entity.Entity owner) {
        return owner instanceof ServerPlayer p && frozen(p);
    }

    private static void still(ServerPlayer player) {
        if (player.isPassenger()) player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        if (player.isUsingItem()) player.stopUsingItem();
        player.resetFallDistance();
    }

    private static void put(ServerPlayer player, ServerLevel level, Vec3 to) {
        snapping = true;
        try {
            player.teleportTo(level, to.x, to.y, to.z, Set.of(), player.getYRot(), player.getXRot(), true);
        } finally {
            snapping = false;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    /** Starts holding an online player: ends any down or carry, clears the combat tag, settles them on the ground. */
    static void hold(ServerPlayer player) {
        charter.mc.combat.Capture.release(player);
        still(player);
        player.closeContainer();
        player.setDeltaMovement(Vec3.ZERO);
        charter.mc.combat.CombatLog.untag(player);
        Vec3 at = ground(player);
        if (at.distanceToSqr(player.position()) > 0.0001) put(player, player.level(), at);
        SPOT.put(player.getUUID(), new Spot(player.level().dimension(), at));
    }

    /**
     * Behind the teleport mixin: the server moved a frozen player (staff, a portal, a cell, a keep or battlefield
     * push), so they are held where they now are. Freeze's own put back does not count.
     */
    public static void movedByServer(ServerPlayer player) {
        if (snapping || !CharterServer.running() || !frozen(player)) return;
        SPOT.put(player.getUUID(), new Spot(player.level().dimension(), player.position()));
        player.resetFallDistance();
    }

    private static void joined(ServerPlayer player) {
        if (!frozen(player)) {
            // Unfrozen while away with an execution owed: it runs now.
            PlayerRecord owed = CharterServer.running() ? CharterServer.runtime().state.knownPlayer(new PlayerId(player.getUUID())).orElse(null) : null;
            if (owed != null && owed.executionOwed) charter.mc.justice.Executions.carryOutOwed(owed);
            return;
        }
        hold(player);
        player.sendSystemMessage(Component.literal(Text.get("freeze.still")).withStyle(ChatFormatting.AQUA));
    }

    /**
     * Holds an online player for {@code millis}, then lets them go with {@code releasedKey} on the action bar. Ends any
     * down or carry, as a staff freeze does. A longer staff freeze, saved with the player, is untouched.
     */
    public static void holdFor(ServerPlayer player, long millis, String remindKey, String releasedKey) {
        TIMED.put(player.getUUID(), new Timed(System.currentTimeMillis() + millis, remindKey, releasedKey));
        hold(player);
        REMINDED.remove(player.getUUID());
        remind(player);
    }

    /** Ends a short hold now (a staff freeze stays). */
    public static void endHold(ServerPlayer player) {
        if (TIMED.remove(player.getUUID()) != null && !frozen(player)) SPOT.remove(player.getUUID());
    }

    /** Whether this player is on a short hold now. */
    public static boolean heldFor(ServerPlayer player) {
        Timed t = TIMED.get(player.getUUID());
        return t != null && System.currentTimeMillis() < t.until();
    }

    /** For tests: ends a short hold now, as its clock would. */
    public static void endHoldForTest(ServerPlayer player) {
        Timed t = TIMED.get(player.getUUID());
        if (t != null) TIMED.put(player.getUUID(), new Timed(0, t.remindKey(), t.releasedKey()));
    }

    /** Every tick: frozen players back on their spot. Public for tests. */
    public static void tend(MinecraftServer server) {
        if (!CharterServer.running()) return;
        if (!TIMED.isEmpty()) {
            long now = System.currentTimeMillis();
            for (var e : List.copyOf(TIMED.entrySet())) {
                if (now < e.getValue().until()) continue;
                TIMED.remove(e.getKey());
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                if (p == null || frozen(p)) continue;
                SPOT.remove(e.getKey());
                p.resetFallDistance();
                p.setDeltaMovement(Vec3.ZERO);
                // Held in the air (over lava or a long drop): a few seconds of slow falling to come down, as an unfreeze.
                if (!p.onGround() && !p.isInWater() && !p.isPassenger()) {
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 200, 0));
                }
                Cues.actionBar(p, Text.get(e.getValue().releasedKey()), ChatFormatting.GREEN);
                // An execution that came due during the hold runs now (or waits again, in the arena).
                PlayerRecord owed = CharterServer.runtime().state.knownPlayer(new PlayerId(p.getUUID())).orElse(null);
                if (owed != null && owed.executionOwed) charter.mc.justice.Executions.carryOutOwed(owed);
            }
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!frozen(p)) {
                SPOT.remove(p.getUUID());
                continue;
            }
            Spot at = SPOT.get(p.getUUID());
            // No spot yet, or one in another world than the player is now in: hold them where they are.
            if (at == null || !at.level().equals(p.level().dimension())) {
                hold(p);
                continue;
            }
            still(p);
            if (p.position().distanceToSqr(at.pos()) > SLACK * SLACK) put(p, p.level(), at.pos());
        }
    }

    // ---- staff ----

    /** The player a staff command names: online by name or UUID, else a known player by UUID or by a name only one has. */
    static Optional<Resolve.Who> find(MinecraftServer server, CharterRuntime rt, String raw, String[] why) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(raw);
        UUID uuid = null;
        try {
            uuid = UUID.fromString(raw);
        } catch (IllegalArgumentException notUuid) {
            // a name
        }
        if (online == null && uuid == null) {
            long same = rt.state.allPlayers().stream().filter(r -> r.name != null && r.name.equalsIgnoreCase(raw)).count();
            if (same > 1) {
                why[0] = Text.get("freeze.many", "name", raw);
                return Optional.empty();
            }
        }
        Optional<Resolve.Who> who = Resolve.player(server, rt, raw);
        if (who.isEmpty()) why[0] = Text.get("freeze.no_player", "name", raw);
        return who;
    }

    /** Freezes a player; null when done, else the line why not. */
    public static String freeze(MinecraftServer server, CharterRuntime rt, Resolve.Who who, String by) {
        PlayerRecord record = rt.state.player(who.id());
        if (record.frozenBy != null && !record.frozenBy.isEmpty()) return Text.get("freeze.already", "player", who.name());
        record.frozenBy = by;
        record.frozenAt = rt.clock.now();
        rt.save();
        ServerPlayer online = who.online();
        if (online != null) {
            hold(online);
            online.sendSystemMessage(Component.literal(Text.get("freeze.you")).withStyle(ChatFormatting.AQUA));
        }
        CharterMod.LOG.info("Charter: {} froze {} ({})", by, who.name(), who.id().value());
        return null;
    }

    /** Unfreezes a player; null when done, else the line why not. */
    public static String unfreeze(MinecraftServer server, CharterRuntime rt, Resolve.Who who, String by) {
        PlayerRecord record = rt.state.knownPlayer(who.id()).orElse(null);
        if (record == null || record.frozenBy == null || record.frozenBy.isEmpty()) return Text.get("freeze.not", "player", who.name());
        record.frozenBy = "";
        record.frozenAt = 0;
        rt.save();
        SPOT.remove(who.id().value());
        ServerPlayer online = who.online();
        if (online != null) {
            online.resetFallDistance();
            online.setDeltaMovement(Vec3.ZERO);
            // Held in the air (over lava or a long drop): a few seconds of slow falling to come down.
            if (!online.onGround() && !online.isInWater() && !online.isPassenger()) {
                online.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 200, 0));
            }
            online.sendSystemMessage(Component.literal(Text.get("freeze.released")).withStyle(ChatFormatting.GREEN));
        }
        // An execution that came due while frozen runs now (or at their next login, if they are away).
        if (record.executionOwed && online != null) charter.mc.justice.Executions.carryOutOwed(record);
        CharterMod.LOG.info("Charter: {} unfroze {} ({})", by, who.name(), who.id().value());
        return null;
    }

    private static int run(CommandContext<CommandSourceStack> ctx, boolean freeze) {
        if (!CharterServer.running()) return 0;
        CharterRuntime rt = CharterServer.runtime();
        MinecraftServer server = ctx.getSource().getServer();
        String raw = StringArgumentType.getString(ctx, "player");
        String by = ctx.getSource().getTextName();
        String[] why = {null};
        Optional<Resolve.Who> who = find(server, rt, raw, why);
        String problem = who.isEmpty() ? why[0] : freeze ? freeze(server, rt, who.get(), by) : unfreeze(server, rt, who.get(), by);
        if (problem != null) {
            ctx.getSource().sendFailure(Chat.bad(problem));
            return 0;
        }
        rt.siegeLog.admin(rt.clock.now(), by, ctx.getInput());
        String line = Text.get(freeze ? "freeze.done" : "freeze.undone", "player", who.get().name(), "uuid", who.get().id().value());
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
