package foundry.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * Elytras fly for the Fairies only (owner, 2026-11-09: "it should only work for fairies"). Anyone may loot, carry, wear,
 * trade and store one; only the glide is refused. The LivingEntityGlide mixin asks {@link #mayGlide} when vanilla checks
 * whether a player can glide, so the refusal goes through vanilla's own path: a start is refused with stopFallFlying,
 * which sends the client the flag on and off, so a Java or a Bedrock (Geyser) client drops the glide instead of
 * looping; a glide already under way (the race changed, or another race put one on in the air) stops at the next glide
 * tick. A player whose glide was stopped in the air keeps a short Slow Falling, renewed until they land, so the stop
 * never kills them.
 *
 * <p>Race wings (Foundry gliders) are not elytras: their own lock (Gate) and the race glide (Wings) decide them.
 *
 * <p>Knob: {@code config/foundry/elytra.json}, {@code {"elytraRaces": ["everdelle", "faeloria"], "message": "Only Fairies and
 * Fae can fly these."}}. Race ids are the part after {@code race:} in a race node. An empty list refuses every race; {@code ["*"]}
 * lets everyone fly. {@code "purgeKeepRaces"} (default {@code ["everdelle"]}) is a separate list, used only by the elytra
 * purge: the races that keep their elytras when it runs, whatever {@code elytraRaces} says (owner, 2026-11-10: the
 * Fairy-only glide is held with {@code ["*"]}, but the purge still takes non-Fairies' elytras). Read when the server starts and again whenever the file changes (checked every few seconds), so
 * opening it up needs no build and no restart.
 */
public final class ElytraRaces {
    public static final List<String> DEFAULT_RACES = List.of("everdelle", "faeloria");
    public static final List<String> DEFAULT_PURGE_KEEP = List.of("everdelle");
    public static final String DEFAULT_MESSAGE = "Only Fairies and Fae can fly these.";
    /** How long each Slow Falling lasts, and how often it is renewed until the player lands. */
    static final int SAFE_TICKS = 40;
    /** At most one action bar line per player in this many ticks. */
    static final int MESSAGE_EVERY = 60;

    private static Set<String> races = new HashSet<>(DEFAULT_RACES);
    private static Set<String> purgeKeep = new HashSet<>(DEFAULT_PURGE_KEEP);
    private static String message = DEFAULT_MESSAGE;
    /** True while a test has set the lists; the file is not read until it lets go. */
    private static boolean pinned;
    private static long checkedAt;
    private static long fileStamp = Long.MIN_VALUE;
    /** Players whose glide was stopped in the air, kept falling slowly until they land. */
    private static final Set<UUID> FLOATING = new HashSet<>();
    private static final Map<UUID, Long> TOLD_AT = new HashMap<>();

    private ElytraRaces() {}

    /** True when this player may glide with what they wear: their race is listed, or the glider is a race's own wings. */
    public static boolean mayGlide(ServerPlayer player) {
        refresh();
        if (races.contains("*")) return true;
        String node = RaceTraitsRuntime.nodeOf(player.getUUID());
        if (node != null && node.startsWith("race:") && races.contains(node.substring(5))) return true;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            var stack = player.getItemBySlot(slot);
            if (stack.getItem() instanceof FoundryItem && LivingEntity.canGlideUsing(stack, slot)) return true;
        }
        return false;
    }

    /**
     * True when this player keeps their elytras in the purge: their race is on {@code purgeKeepRaces}, which is
     * independent of the glide list. It also asks the permission nodes directly, since the cached race is only filled
     * a moment after a player joins, and a Fairy must never lose an elytra to that gap.
     */
    public static boolean keepsElytras(ServerPlayer player) {
        refresh();
        if (purgeKeep.contains("*")) return true;
        String node = RaceTraitsRuntime.nodeOf(player.getUUID());
        if (node != null && node.startsWith("race:") && purgeKeep.contains(node.substring(5))) return true;
        for (String race : purgeKeep) if (Gate.hasNode(player, "race:" + race)) return true;
        return false;
    }

    /**
     * For a test: sets both lists now and stops the file being read; {@code null, null} restores the defaults and
     * reads the file again on the next check.
     */
    public static void pinForTest(List<String> glide, List<String> keep) {
        if (glide == null) {
            races = new HashSet<>(DEFAULT_RACES);
            purgeKeep = new HashSet<>(DEFAULT_PURGE_KEEP);
            pinned = false;
            checkedAt = 0;
            fileStamp = Long.MIN_VALUE;
            return;
        }
        races = new HashSet<>(glide);
        purgeKeep = new HashSet<>(keep);
        pinned = true;
    }

    /** A refused glide: a stop in the air starts the safe fall, and the player is told on the action bar. */
    public static void refused(ServerPlayer player) {
        if (player.isFallFlying()) {
            FLOATING.add(player.getUUID());
            floatDown(player);
        }
        long now = player.level().getServer().getTickCount();
        Long told = TOLD_AT.get(player.getUUID());
        if (told == null || now - told >= MESSAGE_EVERY) {
            TOLD_AT.put(player.getUUID(), now);
            player.sendSystemMessage(Component.literal(message), true);
        }
    }

    static void tick(MinecraftServer server) {
        if (FLOATING.isEmpty()) return;
        FLOATING.removeIf(id -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || !p.isAlive() || p.onGround() || p.isInWater() || p.onClimbable() || p.isPassenger()) return true;
            floatDown(p);
            return false;
        });
    }

    /** True while a stopped glider is being let down slowly (for tests). */
    public static boolean floating(ServerPlayer player) {
        return FLOATING.contains(player.getUUID());
    }

    private static void floatDown(ServerPlayer player) {
        var have = player.getEffect(MobEffects.SLOW_FALLING);
        if (have == null || have.getDuration() < SAFE_TICKS / 2) {
            player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, SAFE_TICKS, 0, false, false, true));
        }
        player.resetFallDistance();
    }

    /** Reads config/foundry/elytra.json when it is new or changed, at most every 5 seconds. */
    private static void refresh() {
        if (pinned) return;
        long now = System.currentTimeMillis();
        if (now - checkedAt < 5000) return;
        checkedAt = now;
        Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("foundry/elytra.json");
        try {
            if (!Files.isRegularFile(file)) {
                writeDefault(file);
                fileStamp = Files.getLastModifiedTime(file).toMillis();
                return;
            }
            long stamp = Files.getLastModifiedTime(file).toMillis();
            if (stamp == fileStamp) return;
            fileStamp = stamp;
            JsonObject json = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            Set<String> next = new HashSet<>();
            if (json.has("elytraRaces")) {
                for (var e : json.getAsJsonArray("elytraRaces")) next.add(e.getAsString().replaceFirst("^race:", ""));
            } else {
                next.addAll(DEFAULT_RACES);
            }
            races = next;
            Set<String> keep = new HashSet<>();
            if (json.has("purgeKeepRaces")) {
                for (var e : json.getAsJsonArray("purgeKeepRaces")) keep.add(e.getAsString().replaceFirst("^race:", ""));
            } else {
                keep.addAll(DEFAULT_PURGE_KEEP);
            }
            purgeKeep = keep;
            message = json.has("message") ? json.get("message").getAsString() : DEFAULT_MESSAGE;
            FoundryMod.LOG.info("Foundry: elytras fly for {}; the elytra purge spares {}.", races.isEmpty() ? "nobody" : races,
                    purgeKeep.isEmpty() ? "nobody" : purgeKeep);
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read {} ({}); elytras fly for {}.", file, e.toString(), races);
        }
    }

    private static void writeDefault(Path file) throws java.io.IOException {
        Files.createDirectories(file.getParent());
        JsonObject json = new JsonObject();
        JsonArray list = new JsonArray();
        DEFAULT_RACES.forEach(list::add);
        json.add("elytraRaces", list);
        JsonArray keep = new JsonArray();
        DEFAULT_PURGE_KEEP.forEach(keep::add);
        json.add("purgeKeepRaces", keep);
        json.addProperty("message", DEFAULT_MESSAGE);
        Files.writeString(file, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n");
    }

    static void clear() {
        FLOATING.clear();
        TOLD_AT.clear();
    }
}
