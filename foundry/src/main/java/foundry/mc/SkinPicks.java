package foundry.mc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Which race look each player picked with /skin: a skin node they own, or {@link foundry.core.WornPlacement#RACE_LOOK}
 * for the race's own look. Kept in {@code <world>/foundry/skin_picks.json}, so a pick survives a restart. A player with
 * no pick shows what they always did (the first skin node held, in worn_displays.json's order).
 */
public final class SkinPicks {
    private static final Map<UUID, String> PICKS = new HashMap<>();
    private static MinecraftServer loadedFor;

    private SkinPicks() {}

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FoundryMod.ID).resolve("skin_picks.json");
    }

    private static synchronized void load(MinecraftServer server) {
        if (server == null || loadedFor == server) return;
        loadedFor = server;
        PICKS.clear();
        Path f = file(server);
        if (!Files.isRegularFile(f)) return;
        try {
            JsonObject picks = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject()
                    .getAsJsonObject("picks");
            if (picks != null) {
                for (var e : picks.entrySet()) PICKS.put(UUID.fromString(e.getKey()), e.getValue().getAsString());
            }
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read skin_picks.json: {}", e.toString());
        }
    }

    /** The player's pick, or null when they never picked. */
    public static synchronized String get(MinecraftServer server, UUID player) {
        load(server);
        return PICKS.get(player);
    }

    /** Sets the player's pick (null forgets it) and saves the file. */
    public static synchronized void set(MinecraftServer server, UUID player, String pick) {
        load(server);
        if (pick == null) PICKS.remove(player);
        else PICKS.put(player, pick);
        var picks = new JsonObject();
        new TreeMap<>(PICKS).forEach((id, node) -> picks.addProperty(id.toString(), node));
        var root = new JsonObject();
        root.add("picks", picks);
        Path f = file(server);
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("skin_picks.json.tmp");
            Files.writeString(tmp, root + "\n", StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            FoundryMod.LOG.warn("Foundry: could not save skin_picks.json: {}", e.toString());
        }
    }

    /** Forgets what was read, so the next call reads the file again (tests: a restart). */
    public static synchronized void reloadForTest() {
        loadedFor = null;
        PICKS.clear();
    }
}
