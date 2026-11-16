package foundry.mc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Items held for players between a death and the respawn, kept on disk as well as in memory, so a server stop or a
 * crash while someone is dead loses nothing (owner, 2026-11-16; the same store as Excellent Enchants' Soulbound). The file is rewritten each time the list changes and
 * read when the server starts: {@code <world>/foundry/<name>.json}, {@code {"<uuid>": [{"slot": 39, "item":
 * {...}}]}}. A file that cannot be read is moved aside as {@code .bad} and reported, never overwritten.
 */
public final class PendingItems {

    /** One held stack and the inventory slot it came from. */
    public record Held(int slot, ItemStack stack) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final String name;
    private final Map<UUID, List<Held>> held = new LinkedHashMap<>();
    private MinecraftServer server;

    public PendingItems(String name) {
        this.name = name;
    }

    private Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve(FoundryMod.ID).resolve(name + ".json");
    }

    /** Reads the file for this server (at start up); anything held in memory from before is dropped. */
    public synchronized void load(MinecraftServer server) {
        this.server = server;
        held.clear();
        Path file = file();
        if (!Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            for (var entry : root.entrySet()) {
                List<Held> list = new ArrayList<>();
                for (JsonElement e : entry.getValue().getAsJsonArray()) {
                    JsonObject o = e.getAsJsonObject();
                    var stack = ItemStack.CODEC.parse(ops, o.get("item")).result();
                    if (stack.isEmpty()) {
                        FoundryMod.LOG.error("{}: an item for {} could not be read and stays in the file: {}", name, entry.getKey(), o);
                        throw new IllegalStateException("unreadable item");
                    }
                    list.add(new Held(o.get("slot").getAsInt(), stack.get()));
                }
                if (!list.isEmpty()) held.put(UUID.fromString(entry.getKey()), list);
            }
        } catch (Exception e) {
            held.clear();
            try {
                Files.move(file, file.resolveSibling(name + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // left where it is
            }
            FoundryMod.LOG.error("{}: could not read {}; moved it aside as {}.bad, fix it by hand", name, file, name, e);
        }
    }

    /** Forgets the server and the list (at stop): the file already has everything. */
    public synchronized void unload() {
        server = null;
        held.clear();
    }

    /** Adds stacks for a player and saves. */
    public synchronized void add(UUID player, List<Held> stacks) {
        if (stacks.isEmpty()) return;
        held.computeIfAbsent(player, id -> new ArrayList<>()).addAll(stacks);
        save();
    }

    /** Takes a player's stacks out and saves; null when there were none. */
    public synchronized List<Held> take(UUID player) {
        List<Held> list = held.remove(player);
        if (list != null) save();
        return list;
    }

    /** Who has stacks waiting. */
    public synchronized java.util.Set<UUID> ids() {
        return java.util.Set.copyOf(held.keySet());
    }

    public synchronized boolean isEmpty() {
        return held.isEmpty();
    }

    /** How many stacks wait for this player. */
    public synchronized int count(UUID player) {
        List<Held> list = held.get(player);
        return list == null ? 0 : list.size();
    }

    /** For tests: forgets memory only, as a restart would, so {@link #load} must bring the list back from the file. */
    public synchronized void forgetMemory() {
        held.clear();
    }

    private void save() {
        if (server == null) return;
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            JsonObject root = new JsonObject();
            for (var entry : held.entrySet()) {
                JsonArray list = new JsonArray();
                for (Held h : entry.getValue()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("slot", h.slot());
                    o.add("item", ItemStack.CODEC.encodeStart(ops, h.stack()).getOrThrow());
                    list.add(o);
                }
                root.add(entry.getKey().toString(), list);
            }
            Path tmp = file.resolveSibling(name + ".json.tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            FoundryMod.LOG.error("{}: could not save {}; the items are still held in memory", name, file, e);
        }
    }
}
