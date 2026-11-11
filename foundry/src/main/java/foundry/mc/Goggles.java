package foundry.mc;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import foundry.core.RaceTraits;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Safety Goggles (owner, 2026-11-11): a lava sense anyone can wear, since fair play maps hide lava underground. Worn in
 * the helmet slot (in place of a helmet), they point at the nearest lava, source or flowing, the way a race sense
 * points: a short red orange dust trail and a line on the action bar. Lava the wearer stands in or beside is left out.
 * Underground, on the surface and in the Nether alike.
 *
 * <p>Knobs: {@code config/foundry/goggles.json}, {@code {"radius": 8, "every": 40, "ignoreWithin": 2.0}}, read when it
 * changes (checked every few seconds), so it needs no restart. The look: the item's equipment asset
 * ({@code kingdoms:safety_goggles}) draws the goggles on the head as a helmet layer; race looks that sit on a helmet sit
 * on the goggles the same way (HeadVisual).
 */
public final class Goggles {
    public static final String ID = "kingdoms:safety_goggles";
    /** The equipment asset the goggles are drawn with on the head. */
    public static final String ASSET = "kingdoms:safety_goggles";
    static final int COLOUR = 0xFF5A1F;

    private static int radius = 8;
    private static int every = 40;
    private static double ignoreWithin = 2.0;
    private static RaceTraits.Sense sense = sense();
    private static long checkedAt;
    private static long fileStamp = Long.MIN_VALUE;

    private Goggles() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Goggles::tick);
    }

    private static RaceTraits.Sense sense() {
        return new RaceTraits.Sense("Goggles", List.of("minecraft:lava"), radius, every, COLOUR);
    }

    /** True when the player wears the goggles in the helmet slot. */
    public static boolean wears(ServerPlayer player) {
        ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
        return head.getItem() instanceof FoundryItem f && ID.equals(f.contentId());
    }

    static void tick(MinecraftServer server) {
        refresh();
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            // half a beat off the race senses, so the two lines do not fight over the action bar
            if ((now + (player.getUUID().hashCode() & 0xff) + every / 2) % every != 0) continue;
            if (wears(player)) look(player);
        }
    }

    /** One look for lava now: the find, or null. Public for tests. */
    public static net.minecraft.core.BlockPos look(ServerPlayer player) {
        return RaceTraitsRuntime.sense(player, sense, ignoreWithin);
    }

    /** The knobs in force (for tests): radius, every, ignoreWithin. */
    public static double[] knobs() {
        return new double[] {radius, every, ignoreWithin};
    }

    private static Path file() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("foundry/goggles.json");
    }

    private static void refresh() {
        long now = System.currentTimeMillis();
        if (now - checkedAt < 5000) return;
        checkedAt = now;
        Path file = file();
        try {
            if (!Files.isRegularFile(file)) {
                Files.createDirectories(file.getParent());
                JsonObject json = new JsonObject();
                json.addProperty("radius", radius);
                json.addProperty("every", every);
                json.addProperty("ignoreWithin", ignoreWithin);
                Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n");
                fileStamp = Files.getLastModifiedTime(file).toMillis();
                return;
            }
            long stamp = Files.getLastModifiedTime(file).toMillis();
            if (stamp == fileStamp) return;
            fileStamp = stamp;
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            radius = Math.max(1, Math.min(16, json.has("radius") ? json.get("radius").getAsInt() : 8));
            every = Math.max(10, json.has("every") ? json.get("every").getAsInt() : 40);
            ignoreWithin = Math.max(0, Math.min(radius, json.has("ignoreWithin") ? json.get("ignoreWithin").getAsDouble() : 2.0));
            sense = sense();
            FoundryMod.LOG.info("Foundry: Safety Goggles see lava within {} blocks every {} ticks, not within {}.", radius, every, ignoreWithin);
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read {} ({}); the goggles keep radius {} and every {}.", file, e.toString(), radius, every);
        }
    }
}
