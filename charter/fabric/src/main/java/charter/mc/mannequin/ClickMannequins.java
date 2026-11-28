package charter.mc.mannequin;

import charter.mc.CharterMod;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.land.Protection;
import charter.mc.mixin.MannequinAccess;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Click mannequins (owner, 2026-11-27): a player shaped mannequin at spawn that runs a command for whoever clicks it,
 * like "/DISCORD (click)" on other servers. Staff place them with {@code /charter admin mannequin add <skin> <command>}.
 *
 * <ul>
 *   <li>A right click (a Bedrock tap) or a left click runs the stored command as the clicking player, with that
 *       player's own permissions, never as op or the console. One click a second per player.</li>
 *   <li>The title is the mannequin's custom name (aqua, bold) and the subtitle is the vanilla mannequin's own
 *       description line under it (white). Both are vanilla entity data, so they save with the entity.</li>
 *   <li>It cannot be hurt, pushed, moved, killed or stripped; it has no gravity and puts out any fire. It is an ordinary
 *       saved entity (a mannequin never despawns), so it survives restarts and chunk unloads with its chunk. The
 *       command and the spot live in {@code click_mannequins.json}, keyed by the entity's UUID; a tagged mannequin that
 *       loads with no entry there (one removed while its chunk was unloaded) is discarded, unless the file could not be
 *       read at start: then nothing is discarded and the bad file is kept beside the new one.</li>
 *   <li>Its head turns toward the nearest player within 8 blocks, up to 70 degrees off the way it faces.</li>
 *   <li>The skin is a player name or a MineSkin link or id ({@link MannequinSkins}); {@code skin} changes it on any
 *       mannequin looked at, Charter's or not.</li>
 * </ul>
 */
public final class ClickMannequins {

    public static final String TAG = "charter.click_mannequin";
    /** Asked before the land guard and the duel rules, which refuse clicks at spawn and in a duel. */
    public static final Identifier PHASE = Identifier.fromNamespaceAndPath("charter", "click_mannequin");
    public static final int COOLDOWN_TICKS = 20;
    private static final double REACH = 6.0;
    private static final double LOOK_RANGE = 8.0;
    private static final float MAX_HEAD_TURN = 70.0F;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** One mannequin as saved: where it stands, what it runs and what it says. */
    public static final class Spot {
        public String id;
        public String dimension;
        public double x;
        public double y;
        public double z;
        public float yaw;
        public String command;
        public String title;
        public String subtitle;
        public String skin;
    }

    private static final Map<UUID, Spot> SPOTS = new LinkedHashMap<>();
    private static final Set<Mannequin> LOADED = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final Map<UUID, Integer> LAST_CLICK = new HashMap<>();
    private static int ticks;
    /**
     * Whether the saved list could not be read at start. Then nothing is discarded on load (an unlisted mannequin just
     * runs nothing) and the unreadable file is kept beside the new one, so a broken file never deletes a mannequin.
     */
    private static boolean unreadable;

    private ClickMannequins() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            // Read before any world loads its entities: a listed mannequin that loads first would be discarded.
            LAST_CLICK.clear();
            load(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LOADED.clear();
            SPOTS.clear();
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!(entity instanceof Mannequin m) || !m.entityTags().contains(TAG)) return;
            Spot spot = SPOTS.get(m.getUUID());
            if (spot == null) {
                if (unreadable) return;
                CharterMod.LOG.info("[Mannequin] Discarding a click mannequin with no saved entry at {}", m.blockPosition().toShortString());
                m.discard();
                return;
            }
            dress(m, spot);
            LOADED.add(m);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Mannequin m) LOADED.remove(m);
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                LAST_CLICK.remove(handler.player.getUUID()));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !isClick(entity));
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> !isClick(entity));

        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, charter.mc.land.Guard.ENTITY_PHASE);
        UseEntityCallback.EVENT.addPhaseOrdering(PHASE, charter.mc.duel.Duels.PHASE);
        UseEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> clicked(player, hand, entity));
        AttackEntityCallback.EVENT.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        AttackEntityCallback.EVENT.register(PHASE, (player, level, hand, entity, hit) -> clicked(player, InteractionHand.MAIN_HAND, entity));
        ServerTickEvents.END_SERVER_TICK.register(ClickMannequins::tick);
    }

    // ---- questions ----

    /** Whether this is a click mannequin, loaded or not yet listed. */
    public static boolean isClick(Entity entity) {
        return entity instanceof Mannequin && entity.entityTags().contains(TAG);
    }

    /** The saved entry for this mannequin, or null. */
    public static Spot spot(Entity entity) {
        return entity == null ? null : SPOTS.get(entity.getUUID());
    }

    public static List<Spot> spots() {
        return List.copyOf(SPOTS.values());
    }

    /** The command as stored: no leading slash, no outer spaces. */
    public static String clean(String command) {
        String c = command == null ? "" : command.strip();
        while (c.startsWith("/")) c = c.substring(1).strip();
        return c;
    }

    /** The default title for a command: {@code discord} becomes {@code /DISCORD}. */
    public static String defaultTitle(String command) {
        return "/" + command.toUpperCase(Locale.ROOT);
    }

    // ---- the click ----

    private static InteractionResult clicked(Player player, InteractionHand hand, Entity entity) {
        if (!isClick(entity)) return InteractionResult.PASS;
        // Every click on it is ours: nothing else handles it, nothing hurts it, no gear comes off it.
        if (player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) click(sp, (Mannequin) entity);
        return InteractionResult.SUCCESS;
    }

    /**
     * Runs the mannequin's command as the player, unless they clicked one less than a second ago (a right click can
     * arrive twice, so a repeat is quietly ignored). True when it ran.
     */
    public static boolean click(ServerPlayer player, Mannequin m) {
        Spot spot = SPOTS.get(m.getUUID());
        if (spot == null || spot.command == null || spot.command.isEmpty()) return false;
        Integer last = LAST_CLICK.get(player.getUUID());
        if (last != null && ticks - last < COOLDOWN_TICKS) return false;
        LAST_CLICK.put(player.getUUID(), ticks);
        // The player's own source: their name, their permissions, their position. Never the server's.
        player.level().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), spot.command);
        return true;
    }

    /** Forgets the click cooldowns. For gametests, which share one server clock. */
    public static void resetCooldowns() {
        LAST_CLICK.clear();
    }

    // ---- placing ----

    /** Places a click mannequin where the player stands, facing their way. Null if the world refused it. */
    public static Mannequin add(ServerPlayer staff, String skin, String command) {
        return add(staff, skin, command, line -> { });
    }

    /**
     * As {@link #add(ServerPlayer, String, String)}; {@code told} gets what the skin lookup said (null when the skin is
     * set, else a text key), on the server thread, maybe later. The skin is a player name or a MineSkin link or id.
     */
    public static Mannequin add(ServerPlayer staff, String skin, String command, java.util.function.Consumer<String> told) {
        ServerLevel level = staff.level();
        Mannequin m = EntityTypes.MANNEQUIN.create(level, EntitySpawnReason.COMMAND);
        if (m == null) return null;
        Spot spot = new Spot();
        spot.id = m.getUUID().toString();
        spot.dimension = Protection.dimension(level);
        spot.x = staff.getX();
        spot.y = staff.getY();
        spot.z = staff.getZ();
        spot.yaw = Mth.wrapDegrees(staff.getYRot());
        spot.command = clean(command);
        spot.title = defaultTitle(spot.command);
        spot.subtitle = Text.get("mannequin.subtitle_default");
        spot.skin = skin;
        m.snapTo(spot.x, spot.y, spot.z, spot.yaw, 0.0F);
        m.addTag(TAG);
        dress(m, spot);
        // Listed before it enters the world: the load event discards a tagged mannequin that is not listed.
        SPOTS.put(m.getUUID(), spot);
        if (!level.addFreshEntity(m)) {
            SPOTS.remove(m.getUUID());
            return null;
        }
        save(level.getServer());
        // A player name is set at once; a MineSkin skin arrives when MineSkin answers.
        MannequinSkins.apply(m, skin, told);
        CharterMod.LOG.info("[Mannequin] {} placed a click mannequin running /{} at {}", staff.getGameProfile().name(),
                spot.command, m.blockPosition().toShortString());
        return m;
    }

    /** The lines, the flags and the stance from the saved entry. Run on placing and on every load. */
    private static void dress(Mannequin m, Spot spot) {
        MannequinAccess access = (MannequinAccess) m;
        m.setCustomName(titleLine(spot.title));
        m.setCustomNameVisible(true);
        boolean noSubtitle = spot.subtitle == null || spot.subtitle.isBlank();
        access.charter$setDescription(noSubtitle ? Component.empty() : subtitleLine(spot.subtitle));
        access.charter$setHideDescription(noSubtitle);
        access.charter$setImmovable(true);
        m.setNoGravity(true);
        m.setPermanentlyInvulnerable(true);
        m.setSilent(true);
        m.setYHeadRot(spot.yaw);
        m.setYBodyRot(spot.yaw);
    }

    public static Component titleLine(String title) {
        return Component.literal(title == null ? "" : title).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD);
    }

    public static Component subtitleLine(String subtitle) {
        return Component.literal(subtitle == null ? "" : subtitle).withStyle(ChatFormatting.WHITE);
    }

    public static void setTitle(Mannequin m, String title) {
        Spot spot = SPOTS.get(m.getUUID());
        if (spot == null) return;
        spot.title = title.strip();
        dress(m, spot);
        save(m.level().getServer());
    }

    public static void setSubtitle(Mannequin m, String subtitle) {
        Spot spot = SPOTS.get(m.getUUID());
        if (spot == null) return;
        spot.subtitle = subtitle.strip();
        dress(m, spot);
        save(m.level().getServer());
    }

    /** Takes the mannequin away for good. */
    public static void remove(Mannequin m) {
        SPOTS.remove(m.getUUID());
        LOADED.remove(m);
        m.discard();
        save(m.level().getServer());
    }

    /** The click mannequin the player looks at within reach, or null. */
    public static Mannequin lookedAt(ServerPlayer player) {
        return lookedAt(player, ClickMannequins::isClick);
    }

    /** The mannequin of this kind the player looks at within reach, or null. */
    public static Mannequin lookedAt(ServerPlayer player, java.util.function.Predicate<Entity> kind) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1.0F).scale(REACH));
        Mannequin best = null;
        double bestDist = Double.MAX_VALUE;
        for (Mannequin m : player.level().getEntitiesOfClass(Mannequin.class, player.getBoundingBox().inflate(REACH + 1), kind::test)) {
            AABB box = m.getBoundingBox().inflate(0.3);
            var hit = box.contains(eye) ? java.util.Optional.of(eye) : box.clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestDist) {
                bestDist = d;
                best = m;
            }
        }
        return best;
    }

    // ---- standing still ----

    private static void tick(MinecraftServer server) {
        ticks++;
        if (LOADED.isEmpty()) return;
        boolean look = ticks % 4 == 0;
        for (Mannequin m : List.copyOf(LOADED)) {
            if (m.isRemoved()) {
                LOADED.remove(m);
                continue;
            }
            Spot spot = SPOTS.get(m.getUUID());
            if (spot == null) continue;
            hold(m, spot);
            if (look) lookAtNearest(m, spot);
        }
    }

    /** Back on its spot if anything moved it, out of any boat or cart, still, and not burning. */
    private static void hold(Mannequin m, Spot spot) {
        if (m.isPassenger()) m.stopRiding();
        if (m.position().distanceToSqr(spot.x, spot.y, spot.z) > 1.0E-4 || Mth.abs(Mth.wrapDegrees(m.getYRot() - spot.yaw)) > 0.01F) {
            m.snapTo(spot.x, spot.y, spot.z, spot.yaw, m.getXRot());
            m.setYBodyRot(spot.yaw);
        }
        if (m.getDeltaMovement().lengthSqr() > 0) m.setDeltaMovement(Vec3.ZERO);
        if (m.isOnFire()) m.clearFire();
    }

    private static void lookAtNearest(Mannequin m, Spot spot) {
        Player near = m.level().getNearestPlayer(m, LOOK_RANGE);
        float yaw = spot.yaw;
        float pitch = 0.0F;
        if (near != null) {
            double dx = near.getX() - m.getX();
            double dz = near.getZ() - m.getZ();
            double dy = near.getEyeY() - m.getEyeY();
            float toward = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
            float off = Mth.wrapDegrees(toward - spot.yaw);
            if (Math.abs(off) <= MAX_HEAD_TURN) {
                yaw = spot.yaw + off;
                pitch = Mth.clamp((float) (-(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG)), -40.0F, 40.0F);
            }
        }
        if (Mth.abs(Mth.wrapDegrees(m.getYHeadRot() - yaw)) > 0.5F) m.setYHeadRot(yaw);
        if (Math.abs(m.getXRot() - pitch) > 0.5F) m.setXRot(pitch);
    }

    // ---- the command ----

    /** {@code /charter admin mannequin ...}. */
    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("mannequin")
                .then(Commands.literal("add")
                        .then(Commands.argument("skin", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                .then(Commands.argument("command", StringArgumentType.greedyString())
                                        .executes(ClickMannequins::addCommand))))
                .then(Commands.literal("title")
                        .then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> lines(ctx, true))))
                .then(Commands.literal("subtitle")
                        .then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> lines(ctx, false))))
                .then(Commands.literal("skin")
                        .then(Commands.argument("skin", StringArgumentType.greedyString())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                .executes(ClickMannequins::skinCommand)))
                .then(Commands.literal("remove").executes(ClickMannequins::removeCommand)
                        .then(Commands.argument("number", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                .executes(ClickMannequins::removeNumberCommand)))
                .then(Commands.literal("list").executes(ClickMannequins::listCommand));
    }

    private static int addCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer staff = ctx.getSource().getPlayerOrException();
        String command = clean(StringArgumentType.getString(ctx, "command"));
        if (command.isEmpty()) return fail(ctx, Text.get("mannequin.no_command"));
        String skin = StringArgumentType.getString(ctx, "skin");
        if (!MannequinSkins.valid(skin)) return fail(ctx, Text.get("mannequin.skin_bad"));
        if (MannequinSkins.mineskinId(skin) != null) ctx.getSource().sendSuccess(() -> Chat.line(Text.get("mannequin.skin_fetching")), false);
        Mannequin m = add(staff, skin, command, skinTold(staff, false));
        if (m == null) return fail(ctx, Text.get("mannequin.not_placed"));
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("mannequin.added", "command", command)), true);
        return 1;
    }

    private static int lines(CommandContext<CommandSourceStack> ctx, boolean title) throws CommandSyntaxException {
        Mannequin m = lookedAt(ctx.getSource().getPlayerOrException());
        if (m == null || spot(m) == null) return fail(ctx, Text.get("mannequin.look_at"));
        String text = StringArgumentType.getString(ctx, "text");
        if (title) setTitle(m, text);
        else setSubtitle(m, text);
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get(title ? "mannequin.title_set" : "mannequin.subtitle_set")), true);
        return 1;
    }

    /** {@code skin <player name | MineSkin link or id>} on any mannequin looked at, Charter's or not. */
    private static int skinCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer staff = ctx.getSource().getPlayerOrException();
        // Any mannequin but a combat log body, whose skin is the player who logged out.
        Mannequin m = lookedAt(staff, e -> e instanceof Mannequin && !charter.mc.combat.CombatLog.isBody(e));
        if (m == null) return fail(ctx, Text.get("mannequin.look_at_any"));
        String skin = StringArgumentType.getString(ctx, "skin").strip();
        if (!MannequinSkins.valid(skin)) return fail(ctx, Text.get("mannequin.skin_bad"));
        boolean fetching = MannequinSkins.mineskinId(skin) != null;
        if (fetching) ctx.getSource().sendSuccess(() -> Chat.line(Text.get("mannequin.skin_fetching")), false);
        Spot spot = spot(m);
        if (spot != null) {
            spot.skin = skin;
            save(m.level().getServer());
        }
        MannequinSkins.apply(m, skin, skinTold(staff, true));
        return 1;
    }

    /** Tells staff how the skin went, if they are still online: a failure always, a success when asked to. */
    private static java.util.function.Consumer<String> skinTold(ServerPlayer staff, boolean sayDone) {
        UUID id = staff.getUUID();
        MinecraftServer server = staff.level().getServer();
        return key -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) return;
            if (key != null) p.sendSystemMessage(Chat.bad(Text.get(key)));
            else if (sayDone) p.sendSystemMessage(Chat.good(Text.get("mannequin.skin_set")));
        };
    }

    private static int removeCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Mannequin m = lookedAt(ctx.getSource().getPlayerOrException());
        if (m == null) return fail(ctx, Text.get("mannequin.look_at"));
        Spot spot = spot(m);
        String command = spot == null ? "?" : spot.command;
        remove(m);
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("mannequin.removed", "command", command)), true);
        return 1;
    }

    /**
     * {@code remove <number>}: the entry with that number in {@code list}, for one staff cannot look at (its chunk is
     * away, or the entity was lost). A loaded one goes at once; an unloaded one is discarded when its chunk loads.
     */
    private static int removeNumberCommand(CommandContext<CommandSourceStack> ctx) {
        int number = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "number");
        List<Spot> all = spots();
        if (number > all.size()) return fail(ctx, Text.get("mannequin.no_number", "number", number));
        Spot spot = all.get(number - 1);
        UUID id = UUID.fromString(spot.id);
        MinecraftServer server = ctx.getSource().getServer();
        Mannequin loaded = null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(id) instanceof Mannequin m) loaded = m;
        }
        if (loaded != null) remove(loaded);
        else {
            SPOTS.remove(id);
            save(server);
        }
        ctx.getSource().sendSuccess(() -> Chat.good(Text.get("mannequin.removed", "command", spot.command)), true);
        return 1;
    }

    private static int listCommand(CommandContext<CommandSourceStack> ctx) {
        List<Spot> all = spots();
        if (all.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("mannequin.list_none")), false);
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Chat.line(Text.get("mannequin.list_head", "count", all.size())), false);
        for (int i = 0; i < all.size(); i++) {
            Spot s = all.get(i);
            int number = i + 1;
            ctx.getSource().sendSuccess(() -> Chat.line(Text.get("mannequin.list_line", "number", number, "command", s.command,
                    "x", (int) Math.floor(s.x), "y", (int) Math.floor(s.y), "z", (int) Math.floor(s.z), "dimension", s.dimension)), false);
        }
        return all.size();
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Chat.bad(text));
        return 0;
    }

    // ---- the file ----

    private static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve("click_mannequins.json");
    }

    /** Reads the saved list again. Public for gametests, to stand in for a restart. */
    public static void load(MinecraftServer server) {
        SPOTS.clear();
        unreadable = false;
        Path f = file(server);
        if (!Files.exists(f)) return;
        try {
            List<Spot> read = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), new TypeToken<List<Spot>>() { }.getType());
            if (read == null) return;
            for (Spot s : read) {
                if (s == null || s.id == null || s.command == null) continue;
                try {
                    SPOTS.put(UUID.fromString(s.id), s);
                } catch (IllegalArgumentException e) {
                    CharterMod.LOG.warn("[Mannequin] Skipping a saved click mannequin with a bad id {}", s.id);
                }
            }
        } catch (IOException | RuntimeException e) {
            unreadable = true;
            Path kept = f.resolveSibling("click_mannequins.unreadable-" + System.currentTimeMillis() + ".json");
            try {
                Files.copy(f, kept);
            } catch (IOException copy) {
                CharterMod.LOG.warn("Could not keep a copy of {} ({})", f, copy.getMessage());
            }
            CharterMod.LOG.warn("Could not read {} ({}); kept it as {}. No click mannequin is discarded until a restart reads a good file",
                    f, e.getMessage(), kept.getFileName());
        }
    }

    private static void save(MinecraftServer server) {
        if (server == null) return;
        Path f = file(server);
        try {
            Files.createDirectories(f.getParent());
            // Written beside it and moved over it, so a crash mid write never leaves half a file.
            Path temp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(new ArrayList<>(SPOTS.values())), StandardCharsets.UTF_8);
            try {
                Files.move(temp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            CharterMod.LOG.warn("Could not write {} ({})", f, e.getMessage());
        }
    }
}
