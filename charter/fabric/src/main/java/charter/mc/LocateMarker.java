package charter.mc;

import charter.mc.cmd.Chat;
import charter.mc.land.Protection;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.waypoints.Waypoint;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A fixed spot on one player's locator bar, for Wild Dungeons' locator items (owner, 2026-11-20). Wild runs
 * {@code charter admin locate pos <buyer> <x y z> <minutes> <reach> <label>} from the console; the marker shows while
 * the buyer is in the world they were in when it started, and ends when they come within {@code reach} blocks (0:
 * never early) or after {@code minutes} of them being online. One marker a player; a new one is refused (0). Bedrock
 * is not refused: it has no locator bar, and Wild also tells the player the way in chat. Saved in
 * {@code locate_markers.json} so a restart keeps it. Sent as waypoint packets to that player only, as the
 * Juggernaut's marker is.
 */
public final class LocateMarker {

    private static final String FILE = "locate_markers.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int EVERY_TICKS = 20;
    private static final int COLOUR = 0x55FFFF;

    /** One player's marker. */
    public static final class Place {
        public String dimension;
        public int x;
        public int y;
        public int z;
        public String label;
        public int reach;
        public long secondsLeft;
        public UUID marker;
    }

    /** What is saved: markers by player. */
    public static final class Saved {
        public Map<UUID, Place> places = new LinkedHashMap<>();
    }

    private static Saved saved = new Saved();
    /** Players whose bar holds their marker right now. */
    private static final Set<UUID> SHOWN = new HashSet<>();
    private static int ticks;

    private LocateMarker() {
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(LocateMarker::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(LocateMarker::save);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!CharterServer.running()) return;
            if (++ticks % EVERY_TICKS == 0) tick(server, 1);
        });
        // A client drops its waypoints on a relog or a world change; the next pass sends the marker again.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> SHOWN.remove(handler.player.getUUID()));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> SHOWN.remove(player.getUUID()));
    }

    /** Starts a marker. Returns the refusal text key, or null when it started. */
    public static String start(MinecraftServer server, ServerPlayer buyer, String dimension, int x, int y, int z,
                               int minutes, int reach, String label) {
        if (saved.places.containsKey(buyer.getUUID())) return "locate.place_busy";
        Place place = new Place();
        place.dimension = dimension;
        place.x = x;
        place.y = y;
        place.z = z;
        place.label = label;
        place.reach = Math.max(0, reach);
        place.secondsLeft = Math.max(1, minutes) * 60L;
        place.marker = UUID.randomUUID();
        saved.places.put(buyer.getUUID(), place);
        save(server);
        buyer.sendSystemMessage(Chat.good(Text.get("locate.place_started", "label", label, "minutes", Math.max(1, minutes))));
        CharterMod.LOG.info("Locate: {} has a marker on {} at {} {} {} {} for {} min", buyer.getName().getString(), label,
                dimension, x, y, z, minutes);
        tick(server, 0);
        return null;
    }

    /** The clock runs while the player is online; coming within reach, or running out of time, ends it. */
    public static void tick(MinecraftServer server, long seconds) {
        if (saved.places.isEmpty()) return;
        boolean changed = false;
        for (var it = saved.places.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer buyer = online(server, e.getKey());
            if (buyer == null) continue;
            Place place = e.getValue();
            boolean here = Protection.dimension(buyer.level()).equals(place.dimension);
            double dx = buyer.getX() - (place.x + 0.5);
            double dy = buyer.getY() - place.y;
            double dz = buyer.getZ() - (place.z + 0.5);
            boolean found = here && place.reach > 0 && dx * dx + dy * dy + dz * dz <= (double) place.reach * place.reach;
            place.secondsLeft -= seconds;
            if (found || place.secondsLeft <= 0) {
                if (SHOWN.remove(buyer.getUUID())) buyer.connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(place.marker));
                it.remove();
                changed = true;
                buyer.sendSystemMessage(Chat.good(Text.get(found ? "locate.place_found" : "locate.place_ended", "label", place.label)));
                continue;
            }
            if (here) {
                var icon = new Waypoint.Icon();
                icon.color = java.util.Optional.of(COLOUR);
                Vec3i at = new Vec3i(place.x, place.y, place.z);
                buyer.connection.send(SHOWN.add(buyer.getUUID())
                        ? ClientboundTrackedWaypointPacket.addWaypointPosition(place.marker, icon, at)
                        : ClientboundTrackedWaypointPacket.updateWaypointPosition(place.marker, icon, at));
            } else if (SHOWN.remove(buyer.getUUID())) {
                buyer.connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(place.marker));
            }
        }
        if (changed) save(server);
    }

    /** Drops every marker in this dimension (a fresh Frontier: what they pointed at is gone). How many went. */
    public static int dropIn(MinecraftServer server, String dimension) {
        int dropped = 0;
        for (var it = saved.places.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (!dimension.equals(e.getValue().dimension)) continue;
            ServerPlayer b = online(server, e.getKey());
            if (b != null && SHOWN.remove(e.getKey())) b.connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(e.getValue().marker));
            it.remove();
            dropped++;
        }
        if (dropped > 0) save(server);
        return dropped;
    }

    // ---- tests ----

    /** For tests: whether this player has a marker, and whether it shows. */
    public static boolean has(UUID player) {
        return saved.places.containsKey(player);
    }

    public static boolean shown(UUID player) {
        return SHOWN.contains(player);
    }

    /** For tests: forget every marker. */
    public static void clear(MinecraftServer server) {
        for (var e : saved.places.entrySet()) {
            ServerPlayer b = online(server, e.getKey());
            if (b != null && SHOWN.contains(e.getKey())) b.connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(e.getValue().marker));
        }
        saved = new Saved();
        SHOWN.clear();
    }

    // ---- the file ----

    static Path file(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve(FILE);
    }

    static void load(MinecraftServer server) {
        saved = new Saved();
        SHOWN.clear();
        Path path = file(server);
        try {
            if (!Files.exists(path)) return;
            Saved read = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Saved.class);
            if (read == null || read.places == null) return;
            read.places.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null
                    || e.getValue().dimension == null || e.getValue().secondsLeft <= 0);
            for (Place p : read.places.values()) if (p.marker == null) p.marker = UUID.randomUUID();
            saved.places.putAll(read.places);
        } catch (Exception e) {
            CharterMod.LOG.error("{} could not be read ({}); markers start empty", path, e.toString());
        }
    }

    static void save(MinecraftServer server) {
        Path path = file(server);
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, GSON.toJson(saved) + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            CharterMod.LOG.error("{} could not be saved: {}", path, e.toString());
        }
    }

    // ---- the command ----

    /** {@code charter admin locate pos <buyer> <x y z> <minutes> <reach> <label>}: the buyer by UUID or name. 1 when started. */
    public static LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("locate")
                .then(Commands.literal("pos")
                        .then(Commands.argument("buyer", StringArgumentType.word())
                                .then(Commands.argument("at", BlockPosArgument.blockPos())
                                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 600))
                                                .then(Commands.argument("reach", IntegerArgumentType.integer(0, 256))
                                                        .then(Commands.argument("label", StringArgumentType.greedyString())
                                                                .executes(LocateMarker::run)))))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        ServerPlayer buyer = player(server, StringArgumentType.getString(ctx, "buyer"));
        if (buyer == null) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("locate.no_buyer")));
            return 0;
        }
        BlockPos at = BlockPosArgument.getBlockPos(ctx, "at");
        String why = start(server, buyer, Protection.dimension(buyer.level()), at.getX(), at.getY(), at.getZ(),
                IntegerArgumentType.getInteger(ctx, "minutes"), IntegerArgumentType.getInteger(ctx, "reach"),
                StringArgumentType.getString(ctx, "label"));
        if (why == null) return 1;
        buyer.sendSystemMessage(Chat.bad(Text.get(why)));
        return 0;
    }

    private static ServerPlayer player(MinecraftServer server, String who) {
        try {
            return online(server, UUID.fromString(who));
        } catch (IllegalArgumentException notUuid) {
            return server.getPlayerList().getPlayerByName(who);
        }
    }

    private static ServerPlayer online(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null) return p;
        for (var level : server.getAllLevels()) {
            if (level.getPlayerByUUID(id) instanceof ServerPlayer sp && !sp.hasDisconnected()) return sp;
        }
        return null;
    }
}
