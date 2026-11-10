package foundry.mc;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

/**
 * The one-off elytra purge (owner, 2026-11-10): elytras are for the Fairies, so everyone else's go, and so do the ones
 * stored around the world. {@code /foundry purge elytra start|status|stop}.
 *
 * <ul>
 *   <li>Players: a Fairy ({@link ElytraRaces#keepsElytras}, the purgeKeepRaces list in elytra.json) keeps everything. Anyone else
 *       loses every elytra in their inventory, armour, offhand, crafting grid, cursor and ender chest, and inside the
 *       shulker boxes and bundles they carry. Online players are done at start; the rest a second after they next join. Each UUID is done once (Bedrock players have their Floodgate UUID).
 *   <li>The world: each chunk is done the first time it is loaded after the start, then marked (a chunk attachment
 *       saved with the chunk, so the mark and the chunk's contents can never disagree after a crash). Every container
 *       block, container entity, horse bag, villager or allay inventory, worn or held mob item, item frame and dropped
 *       item loses its elytras, nested shulkers and bundles included. Item frames in the End stay, so End ships keep
 *       theirs, and containers whose loot is not rolled yet are left alone (no player put anything in them).
 *   <li>Nothing force-loads a chunk; the queue waits for a chunk's entities and spends at most {@link #BUDGET_NANOS}
 *       a tick.
 * </ul>
 *
 * Every removal is a line in {@code <world>/foundry/elytra_purge.log}; the state is {@code elytra_purge.json} beside it.
 */
public final class ElytraPurge {
    /** At most this much time a tick goes to the queue. */
    static final long BUDGET_NANOS = 2_000_000L;
    /** At most this many chunks a tick, whatever the time. */
    static final int CHUNKS_PER_TICK = 16;
    /**
     * A joining player is done this many ticks after they join. Short, so there is little time to hide an elytra in a
     * chunk already done; the Fairy check asks the race nodes directly, so it does not wait for the race cache.
     */
    static final int JOIN_DELAY = 20;
    /** A queued chunk waits at most this many tries for its entities, then is left for its next load. */
    static final int MAX_WAITS = 200;

    /** The purge id a chunk was done for. Saved with the chunk. */
    static AttachmentType<Integer> DONE;

    private static int id;
    private static boolean active;
    private static String startedAt = "";
    private static long fromPlayers;
    private static long fromContainers;
    private static long fromEntities;
    private static long chunksDone;
    private static final Set<UUID> PLAYERS_DONE = new HashSet<>();
    private static final Map<UUID, Integer> DUE = new HashMap<>();
    private static final ArrayDeque<Job> QUEUE = new ArrayDeque<>();
    private static final Map<ResourceKey<Level>, LongOpenHashSet> QUEUED = new HashMap<>();
    private static final Map<ResourceKey<Level>, LongOpenHashSet> LOADED = new HashMap<>();
    private static final List<String> LOG_LINES = new ArrayList<>();
    private static boolean dirty;
    private static Path folder;

    private record Job(ResourceKey<Level> dim, long pos, int waits) {}

    /** What one chunk or player gave up: a count per place. */
    public record Removed(Map<String, Integer> places) {
        public int total() {
            return places.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private ElytraPurge() {}

    static void register() {
        DONE = AttachmentRegistry.create(Identifier.parse("foundry:elytra_purge"), b -> b.persistent(Codec.INT));
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            long pos = chunk.getPos().pack();
            LOADED.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet()).add(pos);
            if (active) enqueue(level.dimension(), pos);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var set = LOADED.get(level.dimension());
            if (set != null) set.remove(chunk.getPos().pack());
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (active && !PLAYERS_DONE.contains(handler.player.getUUID())) {
                DUE.put(handler.player.getUUID(), server.getTickCount() + JOIN_DELAY);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(ElytraPurge::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            flush();
            save();
            QUEUE.clear();
            QUEUED.clear();
            LOADED.clear();
            DUE.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(ElytraPurge::tick);
    }

    // ---- the command ----

    /** Starts (or resumes) the purge. Returns what to tell the op. */
    public static String start(MinecraftServer server) {
        if (active) return "The elytra purge is already running. " + status();
        if (id == 0) id = 1;
        active = true;
        if (startedAt.isEmpty()) startedAt = Instant.now().toString();
        int players = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (PLAYERS_DONE.contains(player.getUUID())) continue;
            purgePlayerOnce(player);
            players++;
        }
        int chunks = 0;
        for (var e : LOADED.entrySet()) {
            for (long pos : e.getValue()) {
                enqueue(e.getKey(), pos);
                chunks++;
            }
        }
        dirty = true;
        flush();
        save();
        FoundryMod.LOG.info("Foundry: elytra purge {} started; {} online players done, {} loaded chunks queued.", id, players, chunks);
        return "Elytra purge started. " + players + " online players done, " + chunks + " loaded chunks queued.";
    }

    public static String stop() {
        if (!active) return "The elytra purge is not running. " + status();
        active = false;
        QUEUE.clear();
        QUEUED.clear();
        DUE.clear();
        dirty = true;
        flush();
        save();
        return "Elytra purge stopped. Start it again to carry on where it left off. " + status();
    }

    public static String status() {
        long total = fromPlayers + fromContainers + fromEntities;
        return (active ? "Running" : id == 0 ? "Never started" : "Stopped")
                + (startedAt.isEmpty() ? "" : " (started " + startedAt + ")") + ". "
                + total + " elytras removed: " + fromPlayers + " from players, " + fromContainers + " from containers, "
                + fromEntities + " from mobs, frames and dropped items. "
                + PLAYERS_DONE.size() + " players done, " + chunksDone + " chunks done, " + QUEUE.size() + " chunks waiting.";
    }

    public static boolean active() {
        return active;
    }

    // ---- the work ----

    private static void enqueue(ResourceKey<Level> dim, long pos) {
        if (QUEUED.computeIfAbsent(dim, k -> new LongOpenHashSet()).add(pos)) QUEUE.add(new Job(dim, pos, 0));
    }

    static void tick(MinecraftServer server) {
        if (!active) return;
        long deadline = System.nanoTime() + BUDGET_NANOS;
        int now = server.getTickCount();
        if (!DUE.isEmpty()) {
            Iterator<Map.Entry<UUID, Integer>> it = DUE.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                if (e.getValue() > now) continue;
                it.remove();
                ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
                if (player != null && !PLAYERS_DONE.contains(player.getUUID())) purgePlayerOnce(player);
            }
        }
        int done = 0;
        int looked = 0;
        int size = QUEUE.size();
        while (!QUEUE.isEmpty() && looked < size && done < CHUNKS_PER_TICK && System.nanoTime() < deadline) {
            Job job = QUEUE.poll();
            looked++;
            ServerLevel level = server.getLevel(job.dim());
            LevelChunk chunk = level == null ? null
                    : level.getChunkSource().getChunkNow(ChunkPos.getX(job.pos()), ChunkPos.getZ(job.pos()));
            if (chunk == null) {
                unqueue(job);
                continue;
            }
            if (!level.areEntitiesLoaded(job.pos())) {
                if (job.waits() < MAX_WAITS) QUEUE.add(new Job(job.dim(), job.pos(), job.waits() + 1));
                else unqueue(job);
                continue;
            }
            unqueue(job);
            if (purgeChunk(level, chunk, id, null) >= 0) done++;
        }
        flush();
        if (dirty && now % 200 == 0) save();
    }

    private static void unqueue(Job job) {
        var set = QUEUED.get(job.dim());
        if (set != null) set.remove(job.pos());
    }

    /** Purges this player once for the running purge and records them as done. */
    static void purgePlayerOnce(ServerPlayer player) {
        Removed removed = purgePlayer(player);
        PLAYERS_DONE.add(player.getUUID());
        dirty = true;
        int total = removed.total();
        if (total > 0) {
            fromPlayers += total;
            player.sendSystemMessage(Component.literal(chatLine(total)));
            player.sendSystemMessage(Component.literal(actionBar(total)), true);
        }
    }

    /** What a player is told in chat (owner's words, 2026-11-10). Java and Bedrock alike; not from a lang file. */
    public static String chatLine(int taken) {
        return "Elytras weren't meant to turn up in the Nether, and how they'll work is still being decided. We took "
                + taken + (taken == 1 ? " elytra" : " elytras") + " from you.";
    }

    /** The action bar line beside it. */
    public static String actionBar(int taken) {
        return "Elytras removed: " + taken;
    }

    /**
     * Takes every elytra a non-Fairy carries and logs each place. A Fairy keeps everything (an empty result). Does not
     * record the player as done; {@link #purgePlayerOnce} does.
     */
    public static Removed purgePlayer(ServerPlayer player) {
        Map<String, Integer> places = new java.util.LinkedHashMap<>();
        if (ElytraRaces.keepsElytras(player)) return new Removed(places);
        add(places, "inventory", purgeContainer(player.getInventory()));
        int worn = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) worn += purgeSlot(player, slot);
        add(places, "worn", worn);
        add(places, "crafting_grid", purgeContainer(player.inventoryMenu.getCraftSlots()));
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty()) {
            if (carried.is(Items.ELYTRA)) {
                add(places, "cursor", carried.getCount());
                player.containerMenu.setCarried(ItemStack.EMPTY);
            } else {
                int n = purgeNested(carried);
                if (n > 0) {
                    add(places, "cursor", n);
                    player.containerMenu.setCarried(carried.copy());
                }
            }
        }
        add(places, "ender_chest", purgeContainer(player.getEnderChestInventory()));
        if (!places.isEmpty()) {
            player.inventoryMenu.broadcastChanges();
            player.containerMenu.broadcastChanges();
            String who = "player " + player.getGameProfile().name() + " " + player.getUUID();
            places.forEach((where, n) -> line(who + " " + where + " " + n));
        }
        return new Removed(places);
    }

    /**
     * Purges one chunk for purge {@code purge} and marks it done. Returns -1 when it was already done for that purge
     * (and nothing is touched), otherwise the elytras removed. {@code within} limits the work to a box (tests); null is
     * the whole chunk.
     */
    public static int purgeChunk(ServerLevel level, LevelChunk chunk, int purge, AABB within) {
        Integer mark = chunk.getAttached(DONE);
        if (mark != null && mark == purge) return -1;
        int removed = 0;
        String dim = level.dimension().identifier().toString();
        for (BlockEntity be : new ArrayList<>(chunk.getBlockEntities().values())) {
            if (!(be instanceof Container container)) continue;
            if (within != null && !within.contains(net.minecraft.world.phys.Vec3.atCenterOf(be.getBlockPos()))) continue;
            if (be instanceof RandomizableContainer r && r.getLootTable() != null) continue;
            int n = purgeContainer(container);
            if (n > 0) {
                removed += n;
                fromContainers += n;
                var p = be.getBlockPos();
                line(dim + " " + p.getX() + " " + p.getY() + " " + p.getZ() + " "
                        + BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()) + " " + n);
            }
        }
        ChunkPos cp = chunk.getPos();
        long packed = cp.pack();
        AABB box = within != null ? within
                : new AABB(cp.getMinBlockX(), level.getMinY(), cp.getMinBlockZ(), cp.getMaxBlockX() + 1, level.getMaxY() + 1, cp.getMaxBlockZ() + 1);
        boolean end = level.dimension() == Level.END;
        for (Entity entity : level.getEntities((Entity) null, box, e -> e.chunkPosition().pack() == packed)) {
            if (entity instanceof Player || entity.isRemoved()) continue;
            int n = purgeEntity(entity, end);
            if (n > 0) {
                removed += n;
                fromEntities += n;
                line(dim + " " + entity.getBlockX() + " " + entity.getBlockY() + " " + entity.getBlockZ() + " "
                        + EntityType.getKey(entity.getType()) + " " + n);
            }
        }
        chunk.setAttached(DONE, purge);
        chunk.markUnsaved();
        chunksDone++;
        dirty = true;
        return removed;
    }

    private static int purgeEntity(Entity entity, boolean end) {
        if (entity instanceof ItemEntity item) {
            ItemStack stack = item.getItem();
            if (stack.is(Items.ELYTRA)) {
                int n = stack.getCount();
                item.discard();
                return n;
            }
            int n = purgeNested(stack);
            if (n > 0) item.setItem(stack.copy());
            return n;
        }
        if (entity instanceof ItemFrame frame) {
            if (end) return 0; // End ships keep their elytras for new explorers
            ItemStack stack = frame.getItem();
            if (stack.is(Items.ELYTRA)) {
                frame.setItem(ItemStack.EMPTY);
                return stack.getCount();
            }
            int n = purgeNested(stack);
            if (n > 0) frame.setItem(stack.copy());
            return n;
        }
        int n = 0;
        if (entity instanceof ContainerEntity container && container.getContainerLootTable() == null) n += purgeContainer(container);
        if (entity instanceof AbstractHorse horse) n += purgeContainer(((foundry.mixin.HorseInventoryAccess) horse).foundry$inventory());
        if (entity instanceof InventoryCarrier carrier) n += purgeContainer(carrier.getInventory());
        if (entity instanceof LivingEntity living) {
            for (EquipmentSlot slot : EquipmentSlot.values()) n += purgeSlot(living, slot);
        }
        return n;
    }

    private static int purgeSlot(LivingEntity living, EquipmentSlot slot) {
        ItemStack stack = living.getItemBySlot(slot);
        if (stack.isEmpty()) return 0;
        if (stack.is(Items.ELYTRA)) {
            living.setItemSlot(slot, ItemStack.EMPTY);
            return stack.getCount();
        }
        int n = purgeNested(stack);
        if (n > 0) living.setItemSlot(slot, stack.copy());
        return n;
    }

    /** Empties every elytra out of a container, nested ones included. Returns how many went. */
    static int purgeContainer(Container container) {
        int removed = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            if (stack.is(Items.ELYTRA)) {
                removed += stack.getCount();
                container.setItem(i, ItemStack.EMPTY);
                continue;
            }
            int n = purgeNested(stack);
            if (n > 0) {
                removed += n;
                container.setItem(i, stack);
            }
        }
        if (removed > 0) container.setChanged();
        return removed;
    }

    /** Takes the elytras out of a shulker box's or a bundle's contents, at any depth, in place. */
    static int purgeNested(ItemStack stack) {
        return nested(stack, DataComponents.CONTAINER, true) + nested(stack, DataComponents.BUNDLE_CONTENTS, false);
    }

    private static <T extends ContainerComponent<T>> int nested(ItemStack stack, DataComponentType<T> type, boolean keepSlots) {
        T contents = stack.get(type);
        if (contents == null) return 0;
        int[] removed = {0};
        List<ItemStack> next = contents.itemCopies().map(inner -> {
            if (inner.is(Items.ELYTRA)) {
                removed[0] += inner.getCount();
                return ItemStack.EMPTY;
            }
            removed[0] += purgeNested(inner);
            return inner;
        }).toList();
        if (removed[0] == 0) return 0;
        Stream<ItemStack> kept = keepSlots ? next.stream() : next.stream().filter(s -> !s.isEmpty());
        stack.set(type, contents.copyWithContents(kept));
        return removed[0];
    }

    private static void add(Map<String, Integer> places, String where, int n) {
        if (n > 0) places.merge(where, n, Integer::sum);
    }

    // ---- files ----

    private static void line(String text) {
        LOG_LINES.add(Instant.now() + " " + text);
    }

    private static void flush() {
        if (LOG_LINES.isEmpty()) return;
        if (folder == null) {
            LOG_LINES.clear();
            return;
        }
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve("elytra_purge.log"), String.join("\n", LOG_LINES) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not write the elytra purge log ({}); {} lines lost.", e.toString(), LOG_LINES.size());
        }
        LOG_LINES.clear();
    }

    private static void load(MinecraftServer server) {
        folder = server.getWorldPath(LevelResource.ROOT).resolve("foundry");
        Path file = folder.resolve("elytra_purge.json");
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            id = json.get("id").getAsInt();
            active = json.get("active").getAsBoolean();
            startedAt = json.has("startedAt") ? json.get("startedAt").getAsString() : "";
            fromPlayers = json.get("fromPlayers").getAsLong();
            fromContainers = json.get("fromContainers").getAsLong();
            fromEntities = json.get("fromEntities").getAsLong();
            chunksDone = json.get("chunksDone").getAsLong();
            PLAYERS_DONE.clear();
            for (var e : json.getAsJsonArray("playersDone")) PLAYERS_DONE.add(UUID.fromString(e.getAsString()));
            if (active) {
                FoundryMod.LOG.info("Foundry: the elytra purge is running. {}", status());
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    if (!PLAYERS_DONE.contains(player.getUUID())) DUE.put(player.getUUID(), server.getTickCount() + JOIN_DELAY);
                }
                for (var e : LOADED.entrySet()) for (long pos : e.getValue()) enqueue(e.getKey(), pos);
            }
        } catch (Exception e) {
            active = false;
            FoundryMod.LOG.error("Foundry: could not read {} ({}); the elytra purge is paused until this is fixed.", file, e.toString());
        }
    }

    private static void save() {
        if (folder == null || id == 0) return;
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("active", active);
        json.addProperty("startedAt", startedAt);
        json.addProperty("fromPlayers", fromPlayers);
        json.addProperty("fromContainers", fromContainers);
        json.addProperty("fromEntities", fromEntities);
        json.addProperty("chunksDone", chunksDone);
        JsonArray players = new JsonArray();
        PLAYERS_DONE.forEach(u -> players.add(u.toString()));
        json.add("playersDone", players);
        try {
            Files.createDirectories(folder);
            Path tmp = folder.resolve("elytra_purge.json.tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n");
            Files.move(tmp, folder.resolve("elytra_purge.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not save the elytra purge state ({}).", e.toString());
        }
    }
}
