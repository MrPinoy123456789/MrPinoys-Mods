package foundry.mc;

import foundry.core.NetherSwap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Turns Incendium items into ours (see {@link NetherSwap}): never by searching the world. A player's own inventory and
 * ender chest are checked when they join; after that a listener on their inventory menu notices a listed item arriving
 * (picked up, taken out of a chest or shulker when it closes, crafted, given) and the swap runs at the end of that tick
 * for that player alone. Items in placed chests and shulkers change only once a player takes them.
 *
 * <p>What carries over: every enchantment the new item could take at an anvil (Unbreaking, Mending, Sharpness and the
 * like); the rest is dropped (Power, Piercing, Quick Charge, Loyalty: our bows and crossbows fire bolts, not arrows);
 * and an armour trim, onto armour. Not kept: Incendium's name, lore and attributes. One of our items starts unworn; a
 * plain vanilla item (an Incendium item whose power is gone and that we have no version of) keeps its count and wear.
 * Server thread only.
 */
public final class IncendiumSwap {
    private static final Set<UUID> PENDING = new LinkedHashSet<>();

    /** A listener for one player's inventory menu: a listed item landing in a slot queues that player. */
    private static ContainerListener listener(UUID player) {
        return new ContainerListener() {
            @Override
            public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
                if (name(stack) != null) PENDING.add(player);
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

    /** Swaps every listed Incendium item in {@code container}. Returns how many changed. Public for tests. */
    public static int swapAll(ServerPlayer player, Container container) {
        int changed = 0, plain = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack old = container.getItem(i);
            ItemStack next = converted(player, old);
            if (next == null) continue;
            container.setItem(i, next);
            if (NetherSwap.plain(NetherSwap.target(name(old)))) plain++;
            else changed++;
            FoundryMod.LOG.info("Foundry: {}'s Incendium {} became {}", player.getGameProfile().name(), name(old),
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(next.getItem()));
        }
        if (changed > 0) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(changed == 1
                    ? "Your old nether gear was reforged into the new kind."
                    : changed + " pieces of old nether gear were reforged into the new kind."), false);
        }
        if (plain > 0) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(plain == 1
                    ? "An old nether trinket lost its spent magic."
                    : plain + " old nether trinkets lost their spent magic."), false);
        }
        return changed + plain;
    }

    /** Our item for an Incendium stack, with the enchantments it can take; null when the stack is not a listed one. */
    public static ItemStack converted(ServerPlayer player, ItemStack old) {
        var target = NetherSwap.target(name(old));
        if (target == null) return null;
        boolean plain = NetherSwap.plain(target);
        var item = plain ? net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
                net.minecraft.resources.Identifier.parse(target.toString())).orElse(null) : FoundryItems.get(target);
        if (item == null) return null;
        ItemStack next = new ItemStack(item, plain ? Math.min(old.getCount(), item.getDefaultMaxStackSize()) : 1);
        if (plain && next.isDamageableItem() && old.isDamageableItem()) next.setDamageValue(Math.min(old.getDamageValue(), next.getMaxDamage() - 1));
        var trim = old.get(DataComponents.TRIM);
        if (trim != null && next.has(DataComponents.EQUIPPABLE)) next.set(DataComponents.TRIM, trim);
        ItemEnchantments enchantments = old.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (var e : enchantments.entrySet()) {
            if (e.getKey().value().canEnchant(next)) next.enchant(e.getKey(), e.getIntValue());
        }
        return next;
    }

    /** The Incendium item name a stack carries ({@code custom_data.incendium.item}), or null. */
    static String name(ItemStack stack) {
        if (stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        var tag = data.copyTag();
        if (!tag.contains("incendium")) return null;
        String name = tag.getCompoundOrEmpty("incendium").getStringOr("item", "");
        return NetherSwap.target(name) == null ? null : name;
    }

    static void clear() {
        PENDING.clear();
    }
}
