package foundry.mc;

import com.google.gson.GsonBuilder;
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
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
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
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The one-off elytra swap (owner, 2026-11-10: "Don't purge out of player's inventories, just make sure they're replaced
 * with sovereigns in all chests and drops"). {@code /foundry purge elytra start|status|stop}.
 *
 * <ul>
 *   <li>Players are never touched: nothing they hold, wear or keep in their ender chest changes.
 *   <li>The world: each chunk is done the first time it is loaded after the start, then marked (a chunk attachment
 *       saved with the chunk, so the mark and the chunk's contents never disagree after a crash). Every elytra in a
 *       container block, container entity, horse bag, villager inventory or armour stand, nested shulkers and bundles
 *       included, becomes {@link Sovereigns#PER_ELYTRA} Gold Sovereigns: the elytra's own slot first, then room in
 *       the coin stacks and empty slots there; whatever cannot fit is dropped on top and logged. Dropped elytras
 *       become coin where they lie. Item frames outside the End drop the coin; End item frames keep their elytras.
 *       Containers whose loot is not rolled yet are left alone (their roll is swapped below). The same pass gives back
 *       the Incendium originals of our first nether batch ({@link IncendiumSwap#swapContainer}).
 *   <li>Future elytras: outside the End, any loot roll ({@link #swapLoot}) and any mob drop (the SpawnAtLocation
 *       mixin) that would give an elytra gives the coin instead, whether or not the purge runs. End loot is unchanged.
 *   <li>Nothing force-loads a chunk; the queue waits for a chunk's entities and spends at most {@link #BUDGET_NANOS}
 *       a tick.
 * </ul>
 *
 * A player is told only when they get coin (a chest they roll, a mob they kill). Every swap is a line in
 * {@code <world>/foundry/elytra_purge.log}; the state is {@code elytra_purge.json} beside it.
 */
public final class ElytraPurge {
    /** At most this much time a tick goes to the queue. */
    static final long BUDGET_NANOS = 2_000_000L;
    /** At most this many chunks a tick, whatever the time. */
    static final int CHUNKS_PER_TICK = 16;
    /** A queued chunk waits at most this many tries for its entities, then is left for its next load. */
    static final int MAX_WAITS = 200;

    /** The purge id a chunk was done for. Saved with the chunk. */
    static AttachmentType<Integer> DONE;

    private static int id;
    private static boolean active;
    private static String startedAt = "";
    private static long fromContainers;
    private static long fromEntities;
    private static long fromLoot;
    private static long dropped;
    private static long netherSwaps;
    private static long chunksDone;
    private static final ArrayDeque<Job> QUEUE = new ArrayDeque<>();
    private static final Map<ResourceKey<Level>, LongOpenHashSet> QUEUED = new HashMap<>();
    private static final Map<ResourceKey<Level>, LongOpenHashSet> LOADED = new HashMap<>();
    private static final List<String> LOG_LINES = new ArrayList<>();
    private static boolean dirty;
    private static Path folder;

    private record Job(ResourceKey<Level> dim, long pos, int waits) {}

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
        LootTableEvents.MODIFY_DROPS.register((table, context, drops) -> swapLoot(context, drops));
        ServerLifecycleEvents.SERVER_STARTED.register(ElytraPurge::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            flush();
            save();
            QUEUE.clear();
            QUEUED.clear();
            LOADED.clear();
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
        FoundryMod.LOG.info("Foundry: elytra purge {} started; {} loaded chunks queued.", id, chunks);
        return "Elytra purge started. " + chunks + " loaded chunks queued. Players' own items are never touched.";
    }

    public static String stop() {
        if (!active) return "The elytra purge is not running. " + status();
        active = false;
        QUEUE.clear();
        QUEUED.clear();
        dirty = true;
        flush();
        save();
        return "Elytra purge stopped. Start it again to carry on where it left off. " + status();
    }

    public static String status() {
        long total = fromContainers + fromEntities;
        return (active ? "Running" : id == 0 ? "Never started" : "Stopped")
                + (startedAt.isEmpty() ? "" : " (started " + startedAt + ")") + ". "
                + total + " elytras swapped for Sovereigns: " + fromContainers + " in containers, " + fromEntities
                + " in frames, stands and dropped items" + (dropped > 0 ? " (" + dropped + " Sovereigns dropped for want of room)" : "")
                + ". " + fromLoot + " from new loot and mob drops. " + netherSwaps + " old nether items given back. "
                + chunksDone + " chunks done, " + QUEUE.size() + " chunks waiting.";
    }

    public static boolean active() {
        return active;
    }

    // ---- the queue ----

    private static void enqueue(ResourceKey<Level> dim, long pos) {
        if (QUEUED.computeIfAbsent(dim, k -> new LongOpenHashSet()).add(pos)) QUEUE.add(new Job(dim, pos, 0));
    }

    static void tick(MinecraftServer server) {
        if (!active) return;
        long deadline = System.nanoTime() + BUDGET_NANOS;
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
        if (dirty && server.getTickCount() % 200 == 0) save();
    }

    private static void unqueue(Job job) {
        var set = QUEUED.get(job.dim());
        if (set != null) set.remove(job.pos());
    }

    // ---- what players are told ----

    /** What a player is told in chat when they get coin for an elytra (owner's words, 2026-11-10). Not from a lang file. */
    public static String chatLine(int sovereigns) {
        return "Elytras weren't meant to turn up in the Nether, and how they'll work is still being decided. You got "
                + sovereigns + (sovereigns == 1 ? " Gold Sovereign" : " Gold Sovereigns") + " instead.";
    }

    /** The action bar line beside it. */
    public static String actionBar(int sovereigns) {
        return "+" + sovereigns + (sovereigns == 1 ? " Gold Sovereign" : " Gold Sovereigns");
    }

    static void tell(ServerPlayer player, int sovereigns) {
        if (player == null || sovereigns <= 0) return;
        player.sendSystemMessage(Component.literal(chatLine(sovereigns)));
        player.sendSystemMessage(Component.literal(actionBar(sovereigns)), true);
    }

    // ---- future elytras ----

    /** A loot roll outside the End: every elytra becomes coin. The player the roll is for is told. */
    static void swapLoot(LootContext context, List<ItemStack> drops) {
        if (context.getLevel().dimension() == Level.END) return;
        int elytras = 0;
        for (ItemStack s : drops) if (s.is(Items.ELYTRA)) elytras += s.getCount();
        if (elytras == 0) return;
        drops.removeIf(s -> s.is(Items.ELYTRA));
        drops.addAll(Sovereigns.stacks(elytras * Sovereigns.PER_ELYTRA));
        fromLoot += elytras;
        dirty = true;
        Entity who = context.getOptional(LootContextParams.THIS_ENTITY);
        ServerPlayer player = who instanceof ServerPlayer p ? p : null;
        if (player == null && context.getOptional(LootContextParams.LAST_DAMAGE_PLAYER) instanceof ServerPlayer p) player = p;
        var origin = context.getOptional(LootContextParams.ORIGIN);
        line(context.getLevel().dimension().identifier() + " " + (origin == null ? "?" : BlockPos.containing(origin).toShortString().replace(",", ""))
                + " loot elytras=" + elytras + " sovereigns=" + elytras * Sovereigns.PER_ELYTRA
                + (player == null ? "" : " for " + player.getGameProfile().name()));
        flush();
        tell(player, elytras * Sovereigns.PER_ELYTRA);
    }

    /**
     * A mob about to drop an elytra outside the End drops coin instead (the SpawnAtLocation mixin). Returns true when
     * it did, so the elytra is not dropped. The player who last hurt it is told.
     */
    public static boolean swapMobDrop(Entity mob, ServerLevel level, ItemStack stack, Vec3 offset) {
        if (!(mob instanceof net.minecraft.world.entity.Mob) || !stack.is(Items.ELYTRA) || level.dimension() == Level.END) return false;
        int sovereigns = stack.getCount() * Sovereigns.PER_ELYTRA;
        for (ItemStack coin : Sovereigns.stacks(sovereigns)) mob.spawnAtLocation(level, coin, offset);
        fromLoot += stack.getCount();
        dirty = true;
        Player killer = ((net.minecraft.world.entity.LivingEntity) mob).getLastHurtByPlayer();
        line(level.dimension().identifier() + " " + mob.getBlockX() + " " + mob.getBlockY() + " " + mob.getBlockZ() + " "
                + EntityType.getKey(mob.getType()) + " drop elytras=" + stack.getCount() + " sovereigns=" + sovereigns
                + (killer == null ? "" : " for " + killer.getGameProfile().name()));
        flush();
        tell(killer instanceof ServerPlayer p ? p : null, sovereigns);
        return true;
    }

    // ---- the chunk pass ----

    /**
     * Swaps one chunk for purge {@code purge} and marks it done. Returns -1 when it was already done for that purge (and
     * nothing is touched), otherwise the elytras swapped. {@code within} limits the work to a box (tests); null is the
     * whole chunk.
     */
    public static int purgeChunk(ServerLevel level, LevelChunk chunk, int purge, AABB within) {
        Integer mark = chunk.getAttached(DONE);
        if (mark != null && mark == purge) return -1;
        int swapped = 0;
        String dim = level.dimension().identifier().toString();
        for (BlockEntity be : new ArrayList<>(chunk.getBlockEntities().values())) {
            if (!(be instanceof Container container)) continue;
            if (within != null && !within.contains(Vec3.atCenterOf(be.getBlockPos()))) continue;
            if (be instanceof RandomizableContainer r && r.getLootTable() != null) continue;
            var p = be.getBlockPos();
            String where = dim + " " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType());
            int n = swapContainer(level, container, Vec3.atCenterOf(p).add(0, 0.7, 0), where);
            swapped += n;
            fromContainers += n;
            netherSwaps += IncendiumSwap.swapContainer(level, container, Vec3.atCenterOf(p), where);
        }
        ChunkPos cp = chunk.getPos();
        long packed = cp.pack();
        AABB box = within != null ? within
                : new AABB(cp.getMinBlockX(), level.getMinY(), cp.getMinBlockZ(), cp.getMaxBlockX() + 1, level.getMaxY() + 1, cp.getMaxBlockZ() + 1);
        boolean end = level.dimension() == Level.END;
        for (Entity entity : level.getEntities((Entity) null, box, e -> e.chunkPosition().pack() == packed)) {
            if (entity instanceof Player || entity.isRemoved()) continue;
            String where = dim + " " + entity.getBlockX() + " " + entity.getBlockY() + " " + entity.getBlockZ() + " " + EntityType.getKey(entity.getType());
            int n = swapEntity(level, entity, end, where);
            swapped += n;
            fromEntities += n;
        }
        chunk.setAttached(DONE, purge);
        chunk.markUnsaved();
        chunksDone++;
        dirty = true;
        flush();
        return swapped;
    }

    private static int swapEntity(ServerLevel level, Entity entity, boolean end, String where) {
        Vec3 at = entity.position().add(0, 0.5, 0);
        if (entity instanceof ItemEntity item) {
            ItemStack stack = item.getItem();
            if (WingArmour.isFree(stack)) {
                item.discard();
                return 0;
            }
            if (WingArmour.isArmoured(stack)) {
                item.setItem(WingArmour.restore(level.registryAccess(), stack));
                return 0;
            }
            if (stack.is(Items.ELYTRA)) {
                int n = stack.getCount();
                List<ItemStack> coins = Sovereigns.stacks(n * Sovereigns.PER_ELYTRA);
                item.setItem(coins.get(0));
                for (int i = 1; i < coins.size(); i++) drop(level, entity.position(), coins.get(i));
                line(where + " elytras=" + n + " sovereigns=" + n * Sovereigns.PER_ELYTRA);
                return n;
            }
            List<ItemStack> spill = new ArrayList<>();
            int n = swapNested(stack, spill);
            if (n > 0) {
                item.setItem(stack.copy());
                spill.forEach(s -> drop(level, entity.position(), s));
                line(where + " elytras=" + n + " sovereigns=" + n * Sovereigns.PER_ELYTRA + " (inside)");
            }
            return n;
        }
        if (entity instanceof ItemFrame frame) {
            if (end) return 0; // End ships keep their elytras for new explorers
            ItemStack stack = frame.getItem();
            if (stack.is(Items.ELYTRA)) {
                frame.setItem(ItemStack.EMPTY);
                Sovereigns.stacks(Sovereigns.PER_ELYTRA).forEach(s -> drop(level, at, s));
                line(where + " elytras=1 sovereigns=" + Sovereigns.PER_ELYTRA + " dropped from the frame");
                return 1;
            }
            List<ItemStack> spill = new ArrayList<>();
            int n = swapNested(stack, spill);
            if (n > 0) {
                frame.setItem(stack.copy());
                spill.forEach(s -> drop(level, at, s));
                line(where + " elytras=" + n + " sovereigns=" + n * Sovereigns.PER_ELYTRA + " (inside)");
            }
            return n;
        }
        int n = 0;
        if (entity instanceof ContainerEntity container && container.getContainerLootTable() == null) {
            n += swapContainer(level, container, at, where);
            netherSwaps += IncendiumSwap.swapContainer(level, container, at, where);
        }
        if (entity instanceof AbstractHorse horse) n += swapContainer(level, ((foundry.mixin.HorseInventoryAccess) horse).foundry$inventory(), at, where);
        if (entity instanceof InventoryCarrier carrier) n += swapContainer(level, carrier.getInventory(), at, where);
        if (entity instanceof ArmorStand stand) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack stack = stand.getItemBySlot(slot);
                if (stack.is(Items.ELYTRA)) {
                    stand.setItemSlot(slot, ItemStack.EMPTY);
                    Sovereigns.stacks(stack.getCount() * Sovereigns.PER_ELYTRA).forEach(s -> drop(level, at, s));
                    line(where + " elytras=" + stack.getCount() + " sovereigns=" + stack.getCount() * Sovereigns.PER_ELYTRA + " dropped from the stand");
                    n += stack.getCount();
                }
            }
        }
        // live mobs keep what they wear: their drop is swapped when they die (piglins would pick coin off the floor)
        return n;
    }

    /**
     * Every elytra in a container, nested ones included, becomes coin: its own slot first, then room in the coin stacks
     * and empty slots of the same container; the rest is dropped at {@code spillAt} and logged. Returns the elytras.
     */
    static int swapContainer(ServerLevel level, Container container, Vec3 spillAt, String where) {
        int elytras = 0;
        List<ItemStack> spill = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            // a gliding race's wings that got out (never meant to): a chestplate again, or gone, and never coin
            if (level != null && (WingArmour.isFree(stack) || WingArmour.isArmoured(stack))) {
                container.setItem(i, WingArmour.isFree(stack) ? ItemStack.EMPTY : WingArmour.restore(level.registryAccess(), stack));
                continue;
            }
            if (stack.is(Items.ELYTRA)) {
                elytras += stack.getCount();
                List<ItemStack> coins = Sovereigns.stacks(stack.getCount() * Sovereigns.PER_ELYTRA);
                container.setItem(i, coins.removeFirst());
                spill.addAll(coins);
                continue;
            }
            int n = swapNested(stack, spill);
            if (n > 0) {
                elytras += n;
                container.setItem(i, stack);
            }
        }
        if (elytras == 0) return 0;
        int left = 0;
        for (ItemStack coins : spill) {
            fit(container, coins);
            if (!coins.isEmpty()) {
                left += coins.getCount();
                if (level != null) drop(level, spillAt, coins);
            }
        }
        container.setChanged();
        dropped += left;
        line(where + " elytras=" + elytras + " sovereigns=" + elytras * Sovereigns.PER_ELYTRA + (left > 0 ? " no room for " + left + ", dropped on top" : ""));
        return elytras;
    }

    /** Puts as much of {@code stack} as fits into the container: matching stacks first, then empty slots. */
    static void fit(Container container, ItemStack stack) {
        for (int i = 0; i < container.getContainerSize() && !stack.isEmpty(); i++) {
            ItemStack there = container.getItem(i);
            if (there.isEmpty() || !ItemStack.isSameItemSameComponents(there, stack)) continue;
            int room = Math.min(there.getMaxStackSize(), container.getMaxStackSize()) - there.getCount();
            if (room <= 0) continue;
            int n = Math.min(room, stack.getCount());
            there.grow(n);
            stack.shrink(n);
            container.setItem(i, there);
        }
        for (int i = 0; i < container.getContainerSize() && !stack.isEmpty(); i++) {
            if (!container.getItem(i).isEmpty() || !container.canPlaceItem(i, stack)) continue;
            int n = Math.min(stack.getCount(), Math.min(stack.getMaxStackSize(), container.getMaxStackSize()));
            container.setItem(i, stack.split(n));
        }
    }

    /**
     * Swaps the elytras inside a shulker box's or a bundle's contents, at any depth, in place: each elytra's own place
     * takes one stack of coin, and the rest of its coin goes to {@code spill} for the container above. Returns the
     * elytras.
     */
    static int swapNested(ItemStack stack, List<ItemStack> spill) {
        return nested(stack, DataComponents.CONTAINER, spill) + nested(stack, DataComponents.BUNDLE_CONTENTS, spill);
    }

    private static <T extends ContainerComponent<T>> int nested(ItemStack stack, DataComponentType<T> type, List<ItemStack> spill) {
        T contents = stack.get(type);
        if (contents == null) return 0;
        int[] elytras = {0};
        List<ItemStack> next = contents.itemCopies().map(inner -> {
            if (inner.is(Items.ELYTRA)) {
                elytras[0] += inner.getCount();
                List<ItemStack> coins = Sovereigns.stacks(inner.getCount() * Sovereigns.PER_ELYTRA);
                ItemStack first = coins.removeFirst();
                spill.addAll(coins);
                return first;
            }
            elytras[0] += swapNested(inner, spill);
            return inner;
        }).toList();
        if (elytras[0] == 0) return 0;
        stack.set(type, contents.copyWithContents(next.stream()));
        return elytras[0];
    }

    private static void drop(ServerLevel level, Vec3 at, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemEntity item = new ItemEntity(level, at.x, at.y, at.z, stack);
        item.setDefaultPickUpDelay();
        level.addFreshEntity(item);
    }

    // ---- files ----

    static void line(String text) {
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

    private static long number(JsonObject json, String key) {
        return json.has(key) ? json.get(key).getAsLong() : 0;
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
            fromContainers = number(json, "fromContainers");
            fromEntities = number(json, "fromEntities");
            fromLoot = number(json, "fromLoot");
            dropped = number(json, "dropped");
            netherSwaps = number(json, "netherSwaps");
            chunksDone = number(json, "chunksDone");
            if (active) {
                FoundryMod.LOG.info("Foundry: the elytra purge is running. {}", status());
                for (var e : LOADED.entrySet()) for (long pos : e.getValue()) enqueue(e.getKey(), pos);
            }
        } catch (Exception e) {
            active = false;
            FoundryMod.LOG.error("Foundry: could not read {} ({}); the elytra purge is paused until this is fixed.", file, e.toString());
        }
    }

    private static void save() {
        if (folder == null || (id == 0 && fromLoot == 0)) return;
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("active", active);
        json.addProperty("startedAt", startedAt);
        json.addProperty("fromContainers", fromContainers);
        json.addProperty("fromEntities", fromEntities);
        json.addProperty("fromLoot", fromLoot);
        json.addProperty("dropped", dropped);
        json.addProperty("netherSwaps", netherSwaps);
        json.addProperty("chunksDone", chunksDone);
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

    /** For tests: the chunk pass count of nether items given back. */
    static long netherSwaps() {
        return netherSwaps;
    }
}
