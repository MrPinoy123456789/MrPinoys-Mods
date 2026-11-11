package charter.mc.throne;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Claim;
import charter.mc.CharterMod;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BoundItems;
import charter.mc.book.Cues;
import charter.mc.land.Protection;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.season.Thrones;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The game side of a throne challenge's item lock (Thrones). A locked player keeps worn armour, the knob's weapons,
 * food and Charter's bound items; everything else is set aside into a saved escrow (one JSON file a player, in the
 * Charter folder's {@code throne-escrow}), their ender chest will not open, and outside their own kingdom's land they
 * may open (or break) only a container whose loot was never rolled. On release everything comes back; what does not
 * fit stays set aside and comes back as room frees up, so nothing is ever dropped.
 *
 * <p>Order, so a crash can only duplicate, never lose: lock writes the escrow first, then clears the slots, then
 * saves the player; release gives back first, saves the player, then rewrites the escrow.
 */
public final class ThroneLock {

    private static final Map<UUID, List<ItemStack>> CACHE = new HashMap<>();
    private static final Map<UUID, Integer> TOLD_OWED = new HashMap<>();
    private static final Gson GSON = new Gson();

    private ThroneLock() {
    }

    public static void register() {
        ThroneCommands.register();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (CharterServer.running() && server.getTickCount() % 20 == 7) tick(server);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (CharterServer.running()) tend(handler.player);
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (CharterServer.running()) tend(newPlayer);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !lockedNow(sp)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            if (level.getBlockState(pos).getBlock() instanceof EnderChestBlock) {
                Cues.actionBar(sp, Text.get("throne.ender_shut"), ChatFormatting.RED);
                return InteractionResult.FAIL;
            }
            if (sp.isSecondaryUseActive() && !sp.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
            if (refusedContainer(sp, level, pos, level.getBlockEntity(pos))) {
                Cues.actionBar(sp, Text.get("throne.container_shut"), ChatFormatting.RED);
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            if (!(player instanceof ServerPlayer sp) || !lockedNow(sp)) return true;
            if (refusedContainer(sp, level, pos, be)) {
                Cues.actionBar(sp, Text.get("throne.container_shut"), ChatFormatting.RED);
                return false;
            }
            return true;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !lockedNow(sp)) return InteractionResult.PASS;
            if (refusedEntity(sp, entity)) {
                Cues.actionBar(sp, Text.get("throne.container_shut"), ChatFormatting.RED);
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    // ---- the pass ----

    /** Once a second: settle challenges from beef wars, lock rebels who are not yet locked, release the rest. */
    static void tick(MinecraftServer server) {
        CharterRuntime rt = rt();
        for (SeasonBook.Throne t : Thrones.settle(rt.state, rt.clock.now())) {
            CharterMod.LOG.info("[Throne] {} against {} ended by the beef war: {}", rt.describe.org(t.rebels), rt.describe.org(t.kingdom), t.endedBy);
        }
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) tend(p);
    }

    /** Locks or releases one player as the challenges say. Returns true when it changed anything. */
    public static boolean tend(ServerPlayer player) {
        if (!CharterServer.running() || player.isDeadOrDying()) return false;
        CharterRuntime rt = rt();
        PlayerId id = new PlayerId(player.getUUID());
        var lock = Thrones.toLock(rt.state, id);
        if (lock.isPresent()) {
            lock(player, lock.get());
            return true;
        }
        if (!Thrones.locked(rt.state, id) && !held(player.getUUID()).isEmpty()) return release(player);
        return false;
    }

    public static boolean lockedNow(ServerPlayer player) {
        return CharterServer.running() && Thrones.locked(rt().state, new PlayerId(player.getUUID()));
    }

    // ---- lock and release ----

    static void lock(ServerPlayer player, SeasonBook.Throne throne) {
        CharterRuntime rt = rt();
        // Whatever sits in the crafting grid or on the cursor goes back to the inventory first.
        player.closeContainer();
        player.inventoryMenu.removed(player);
        Inventory inv = player.getInventory();
        List<Integer> slots = new ArrayList<>();
        List<ItemStack> taken = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (i >= Inventory.INVENTORY_SIZE && i != Inventory.SLOT_OFFHAND) continue; // worn armour stays
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || keeps(stack, rt.knobs.throneKeepItems)) continue;
            slots.add(i);
            taken.add(stack.copy());
        }
        List<ItemStack> all = new ArrayList<>(held(player.getUUID()));
        all.addAll(taken);
        if (!write(player.level().getServer(), player.getUUID(), all)) {
            // No escrow on disk means nothing is taken: better a stash than a loss.
            CharterMod.LOG.error("[Throne] could not save {}'s set aside items; nothing was taken", player.getName().getString());
            return;
        }
        for (int i : slots) inv.setItem(i, ItemStack.EMPTY);
        player.containerMenu.broadcastChanges();
        Thrones.markLocked(rt.state, throne, new PlayerId(player.getUUID()));
        rt.save();
        player.level().getServer().getPlayerList().saveAll();
        player.sendSystemMessage(Component.literal(Text.get("throne.locked", "count", count(taken))).withStyle(ChatFormatting.GOLD));
        CharterMod.LOG.info("[Throne] {} locked: {} stacks set aside", player.getName().getString(), taken.size());
    }

    /** Gives back what fits. Returns true when anything moved. */
    static boolean release(ServerPlayer player) {
        if (player.isDeadOrDying()) return false;
        List<ItemStack> held = held(player.getUUID());
        if (held.isEmpty()) return false;
        List<ItemStack> left = new ArrayList<>();
        int before = count(held);
        for (ItemStack stack : held) {
            ItemStack give = stack.copy();
            player.getInventory().add(give);
            if (!give.isEmpty()) left.add(give);
        }
        int after = count(left);
        if (after == before) {
            tellOwed(player, after);
            return false;
        }
        player.containerMenu.broadcastChanges();
        player.level().getServer().getPlayerList().saveAll();
        write(player.level().getServer(), player.getUUID(), left);
        if (left.isEmpty()) {
            TOLD_OWED.remove(player.getUUID());
            player.sendSystemMessage(Component.literal(Text.get("throne.released")).withStyle(ChatFormatting.GREEN));
        } else {
            tellOwed(player, after);
        }
        return true;
    }

    private static void tellOwed(ServerPlayer player, int count) {
        Integer told = TOLD_OWED.get(player.getUUID());
        if (told != null && told == count) return;
        TOLD_OWED.put(player.getUUID(), count);
        player.sendSystemMessage(Component.literal(Text.get("throne.owed", "count", count)).withStyle(ChatFormatting.YELLOW));
    }

    private static int count(List<ItemStack> stacks) {
        int n = 0;
        for (ItemStack s : stacks) n += s.getCount();
        return n;
    }

    // ---- what is kept ----

    /** Kept under the lock: Charter's bound items, food, and anything the keep list names. */
    public static boolean keeps(ItemStack stack, List<String> keepList) {
        if (BoundItems.isBound(stack)) return true;
        if (stack.has(net.minecraft.core.component.DataComponents.FOOD)) return true;
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String key = id.toString();
        for (String raw : keepList == null ? List.<String>of() : keepList) {
            String entry = raw == null ? "" : raw.strip();
            if (entry.isEmpty()) continue;
            if (entry.startsWith("#")) {
                Identifier tag = Identifier.tryParse(entry.substring(1));
                if (tag != null && stack.is(TagKey.create(net.minecraft.core.registries.Registries.ITEM, tag))) return true;
            } else if (entry.endsWith("*")) {
                if (key.startsWith(entry.substring(0, entry.length() - 1))) return true;
            } else if (entry.equals(key)) {
                return true;
            }
        }
        return false;
    }

    // ---- containers ----

    /** A container block a locked player may not open or break here: not their own land and not an unrolled loot chest. */
    static boolean refusedContainer(ServerPlayer player, Level level, BlockPos pos, BlockEntity be) {
        if (!(be instanceof Container)) return false;
        if (be instanceof RandomizableContainer loot && loot.getLootTable() != null) return false;
        return !ownLand(player, level, pos);
    }

    static boolean refusedEntity(ServerPlayer player, Entity entity) {
        if (!(entity instanceof ContainerEntity container)) return false;
        if (container.getContainerLootTable() != null) return false;
        return !ownLand(player, entity.level(), entity.blockPosition());
    }

    static boolean ownLand(ServerPlayer player, Level level, BlockPos pos) {
        CharterRuntime rt = rt();
        OrgId mine = Seasons.kingdomOf(rt.state, new PlayerId(player.getUUID()));
        if (mine == null) return false;
        Claim claim = Protection.claimAt(level, pos);
        return claim != null && mine.equals(rt.state.root(claim.owner));
    }

    // ---- the escrow on disk ----

    /** What is set aside for this player now (empty when nothing). */
    public static List<ItemStack> held(UUID player) {
        List<ItemStack> cached = CACHE.get(player);
        if (cached != null) return cached;
        MinecraftServer server = CharterServer.server();
        List<ItemStack> read = server == null ? List.of() : read(server, player);
        CACHE.put(player, read);
        return read;
    }

    /** Drops the in-memory copy, so the next read comes from disk (tests). */
    public static void forget() {
        CACHE.clear();
        TOLD_OWED.clear();
    }

    static Path dir(MinecraftServer server) {
        return CharterServer.charterDir(server).resolve("throne-escrow");
    }

    private static Path file(MinecraftServer server, UUID player) {
        return dir(server).resolve(player + ".json");
    }

    private static List<ItemStack> read(MinecraftServer server, UUID player) {
        Path f = file(server, player);
        if (!Files.exists(f)) return List.of();
        try {
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            List<ItemStack> out = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("items")) {
                ItemStack.CODEC.parse(ops, e).resultOrPartial(err -> CharterMod.LOG.warn("[Throne] an item in {} did not load: {}", f, err))
                        .ifPresent(out::add);
            }
            return List.copyOf(out);
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.error("[Throne] could not read {}; it is left on disk for staff", f, e);
            return List.of();
        }
    }

    /** Writes the escrow (a temp file moved into place), or deletes it when empty. False when it could not. */
    static boolean write(MinecraftServer server, UUID player, List<ItemStack> items) {
        Path f = file(server, player);
        try {
            if (items.isEmpty()) {
                Files.deleteIfExists(f);
                CACHE.put(player, List.of());
                return true;
            }
            Files.createDirectories(f.getParent());
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            JsonObject o = new JsonObject();
            o.addProperty("player", player.toString());
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            for (ItemStack s : items) {
                if (s.isEmpty()) continue;
                arr.add(ItemStack.CODEC.encodeStart(ops, s).getOrThrow());
            }
            o.add("items", arr);
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            CACHE.put(player, List.copyOf(items.stream().map(ItemStack::copy).toList()));
            return true;
        } catch (IOException | RuntimeException e) {
            CharterMod.LOG.error("[Throne] could not write {}", f, e);
            return false;
        }
    }
}
