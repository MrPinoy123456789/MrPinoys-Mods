package foundry.mc;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import foundry.core.NetherSwap;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ContainerComponent;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.phys.Vec3;

/**
 * Gives back the Incendium originals that the first nether arsenal (2026-11-07) had turned into ours (see
 * {@link NetherSwap}). A player's own inventory and ender chest are checked when they join; after that a listener on
 * their inventory menu notices one of those items arriving (picked up, taken out of a chest or shulker, given) and the
 * swap runs at the end of that tick for that player alone. Shulkers and bundles they carry are looked inside too. Items
 * in placed containers are given back by the elytra purge's once-per-chunk pass ({@link #swapContainer}).
 *
 * <p>The original is rolled fresh from its own Incendium loot table, so its name, lore, look, attributes and fixed
 * enchantments are exactly Incendium's (rolled ranges, such as a damage roll, roll again). Carried over from ours: every
 * enchantment the original can take, kept at the higher level when the table already gives it; how worn it was, as a
 * share of its durability; a name given at an anvil; an armour trim.
 *
 * <p>The Sunburst Arbalest stack cannot say whether it was a Sentry's Wrath or a Holy Wrath (the first batch made a
 * fresh stack), so it goes back to Sentry's Wrath, except for the players the log shows had Holy Wraths:
 * {@code config/foundry/nether_swap.json}, {@code {"holyWrathOwed": {"<uuid or name>": 3}}}. Each owed count turns that
 * many of the player's arbalests into Holy Wraths and is counted down in the file. Server thread only.
 */
public final class IncendiumSwap {
    static final NetherSwap.Original HOLY_WRATH = new NetherSwap.Original("holy_wrath", "incendium:artifact/patron/holy_wrath");
    private static final Set<UUID> PENDING = new LinkedHashSet<>();

    /** A listener for one player's inventory menu: a first batch item landing in a slot queues that player. */
    private static ContainerListener listener(UUID player) {
        return new ContainerListener() {
            @Override
            public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
                if (holds(stack)) PENDING.add(player);
            }

            @Override
            public void dataChanged(AbstractContainerMenu menu, int id, int value) {}
        };
    }

    private IncendiumSwap() {}

    static void register() {
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            player.inventoryMenu.addSlotListener(listener(player.getUUID()));
            swapAll(player, player.getEnderChestInventory());
            PENDING.add(player.getUUID());
        });
        // a respawned player is a new object with a new inventory menu
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                newPlayer.inventoryMenu.addSlotListener(listener(newPlayer.getUUID())));
    }

    /** Swaps what the players queued this tick carry. A tick with nothing queued costs one empty check. */
    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        var due = new java.util.ArrayList<>(PENDING);
        PENDING.clear();
        for (UUID id : due) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) swapAll(player, player.getInventory());
        }
    }

    /** Gives back the original of every first batch item in {@code container}, nested ones included. Public for tests. */
    public static int swapAll(ServerPlayer player, Container container) {
        int changed = 0;
        String who = player.getGameProfile().name();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack old = container.getItem(i);
            if (old.isEmpty()) continue;
            ItemStack next = converted(player.level(), player.position(), player, old);
            if (next != null) {
                container.setItem(i, next);
                changed++;
                FoundryMod.LOG.info("Foundry: {}'s {} went back to Incendium's {}", who, idOf(old), IncendiumLoot.name(next));
                continue;
            }
            int n = swapNested(player.level(), player.position(), player, old, who + "'s " + idOf(old));
            if (n > 0) {
                container.setItem(i, old);
                changed += n;
            }
        }
        if (changed > 0) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(changed == 1
                    ? "Your old nether gear is back, powers and all."
                    : changed + " pieces of old nether gear are back, powers and all."), false);
        }
        return changed;
    }

    /**
     * The elytra purge's chunk pass: gives back the originals of the first batch items in a placed container or a
     * container entity, nested shulkers included, rolled at the container. Returns how many changed; each is logged.
     */
    public static int swapContainer(ServerLevel level, Container container, Vec3 at, String where) {
        int changed = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack old = container.getItem(i);
            if (old.isEmpty()) continue;
            ItemStack next = converted(level, at, null, old);
            if (next != null) {
                container.setItem(i, next);
                changed++;
                note(where, old, next);
                continue;
            }
            int n = swapNested(level, at, null, old, where);
            if (n > 0) {
                container.setItem(i, old);
                changed += n;
            }
        }
        if (changed > 0) container.setChanged();
        return changed;
    }

    private static void note(String where, ItemStack old, ItemStack next) {
        FoundryMod.LOG.info("Foundry: {} {} went back to Incendium's {}", where, idOf(old), IncendiumLoot.name(next));
        ElytraPurge.line(where + " nether " + idOf(old) + " -> " + IncendiumLoot.name(next));
    }

    private static int swapNested(ServerLevel level, Vec3 at, ServerPlayer player, ItemStack stack, String where) {
        return nested(level, at, player, stack, DataComponents.CONTAINER, where) + nested(level, at, player, stack, DataComponents.BUNDLE_CONTENTS, where);
    }

    private static <T extends ContainerComponent<T>> int nested(ServerLevel level, Vec3 at, ServerPlayer player, ItemStack stack,
            DataComponentType<T> type, String where) {
        T contents = stack.get(type);
        if (contents == null) return 0;
        int[] changed = {0};
        List<ItemStack> next = contents.itemCopies().map(inner -> {
            ItemStack swapped = inner.isEmpty() ? null : converted(level, at, player, inner);
            if (swapped != null) {
                changed[0]++;
                note(where + " (inside)", inner, swapped);
                return swapped;
            }
            changed[0] += inner.isEmpty() ? 0 : swapNested(level, at, player, inner, where);
            return inner;
        }).toList();
        if (changed[0] == 0) return 0;
        stack.set(type, contents.copyWithContents(next.stream()));
        return changed[0];
    }

    /** The Incendium original for one of our first batch stacks held by {@code player}; null when not one. */
    public static ItemStack converted(ServerPlayer player, ItemStack old) {
        return converted(player.level(), player.position(), player, old);
    }

    /**
     * The Incendium original for one of our first batch stacks, rolled at {@code at} for {@code player} (null for a
     * container nobody holds); null when the stack is not one, or Incendium is missing.
     */
    static ItemStack converted(ServerLevel level, Vec3 at, ServerPlayer player, ItemStack old) {
        NetherSwap.Original o = original(old);
        if (o == null) return null;
        boolean holy = o.name().equals("sentrys_wrath") && player != null && owesHolyWrath(player);
        if (holy) o = HOLY_WRATH;
        ItemStack next = null;
        for (ItemStack s : IncendiumLoot.rollAt(level, o.lootTable(), at, player)) {
            if (!s.isEmpty()) {
                next = s;
                break;
            }
        }
        if (next == null || !o.name().equals(IncendiumLoot.name(next))) {
            FoundryMod.LOG.warn("Foundry: could not roll Incendium's {} from {} for {}; it stays as it is.", o.name(), o.lootTable(), idOf(old));
            return null;
        }
        if (holy) paidHolyWrath(player);
        if (old.isDamageableItem() && next.isDamageableItem() && old.getMaxDamage() > 0) {
            double worn = old.getDamageValue() / (double) old.getMaxDamage();
            next.setDamageValue(Math.min((int) Math.round(worn * next.getMaxDamage()), next.getMaxDamage() - 1));
        }
        var name = old.get(DataComponents.CUSTOM_NAME);
        if (name != null) next.set(DataComponents.CUSTOM_NAME, name);
        var trim = old.get(DataComponents.TRIM);
        if (trim != null && next.has(DataComponents.EQUIPPABLE)) next.set(DataComponents.TRIM, trim);
        ItemEnchantments ours = old.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (var e : ours.entrySet()) {
            if (!e.getKey().value().canEnchant(next)) continue;
            int had = EnchantmentHelper.getItemEnchantmentLevel(e.getKey(), next);
            if (e.getIntValue() > had) next.enchant(e.getKey(), e.getIntValue());
        }
        return next;
    }

    /** True when a stack is, or holds (in a shulker or bundle), one of our first batch items. */
    static boolean holds(ItemStack stack) {
        if (original(stack) != null) return true;
        if (stack.isEmpty()) return false;
        var box = stack.get(DataComponents.CONTAINER);
        if (box != null && box.itemCopies().anyMatch(IncendiumSwap::holds)) return true;
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        return bundle != null && bundle.itemCopies().anyMatch(IncendiumSwap::holds);
    }

    /** The original a stack goes back to: it is one of our first batch items. */
    static NetherSwap.Original original(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof FoundryItem f)) return null;
        return NetherSwap.original(f.contentId());
    }

    private static String idOf(ItemStack stack) {
        return String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    // ---- Holy Wraths owed (config/foundry/nether_swap.json) ----

    private static Path owedFile() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("foundry/nether_swap.json");
    }

    /** The key in holyWrathOwed that names this player (their UUID, or their name in any case), or null. */
    private static String owedKey(JsonObject owed, ServerPlayer player) {
        String uuid = player.getUUID().toString();
        if (owed.has(uuid)) return uuid;
        String name = player.getGameProfile().name().toLowerCase(Locale.ROOT);
        for (String key : owed.keySet()) if (key.toLowerCase(Locale.ROOT).equals(name)) return key;
        return null;
    }

    private static JsonObject owedJson() {
        try {
            Path file = owedFile();
            if (!Files.isRegularFile(file)) return null;
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            return json.has("holyWrathOwed") ? json : null;
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read {} ({}); no Holy Wraths are owed.", owedFile(), e.toString());
            return null;
        }
    }

    static boolean owesHolyWrath(ServerPlayer player) {
        JsonObject json = owedJson();
        if (json == null) return false;
        JsonObject owed = json.getAsJsonObject("holyWrathOwed");
        String key = owedKey(owed, player);
        return key != null && owed.get(key).getAsInt() > 0;
    }

    private static void paidHolyWrath(ServerPlayer player) {
        JsonObject json = owedJson();
        if (json == null) return;
        JsonObject owed = json.getAsJsonObject("holyWrathOwed");
        String key = owedKey(owed, player);
        if (key == null) return;
        owed.addProperty(key, Math.max(0, owed.get(key).getAsInt() - 1));
        try {
            Files.writeString(owedFile(), new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n");
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not count down the Holy Wrath owed to {} ({}).", player.getGameProfile().name(), e.toString());
        }
        FoundryMod.LOG.info("Foundry: {} got a Holy Wrath back; {} more owed.", player.getGameProfile().name(), owed.get(key).getAsInt());
    }

    static void clear() {
        PENDING.clear();
    }
}
