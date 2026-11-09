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
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Gives back the Incendium originals that the first nether arsenal (2026-11-07) had turned into ours (see
 * {@link NetherSwap}): never by searching the world. A player's own inventory and ender chest are checked when they
 * join; after that a listener on their inventory menu notices one of those items arriving (picked up, taken out of a
 * chest or shulker, given) and the swap runs at the end of that tick for that player alone. Items in placed chests and
 * shulkers change only once a player takes them, so the first batch items stay registered.
 *
 * <p>The original is rolled fresh from its own Incendium loot table, so its name, lore, look, attributes and fixed
 * enchantments are exactly Incendium's (rolled ranges, such as a damage roll, roll again). Carried over from ours: every
 * enchantment the original can take, kept at the higher level when the table already gives it; how worn it was, as a
 * share of its durability; a name given at an anvil; an armour trim. Server thread only.
 */
public final class IncendiumSwap {
    private static final Set<UUID> PENDING = new LinkedHashSet<>();

    /** A listener for one player's inventory menu: a first batch item landing in a slot queues that player. */
    private static ContainerListener listener(UUID player) {
        return new ContainerListener() {
            @Override
            public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
                if (original(stack) != null) PENDING.add(player);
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

    /** Gives back the original of every first batch item in {@code container}. Returns how many changed. Public for tests. */
    public static int swapAll(ServerPlayer player, Container container) {
        int changed = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack old = container.getItem(i);
            ItemStack next = converted(player, old);
            if (next == null) continue;
            container.setItem(i, next);
            changed++;
            FoundryMod.LOG.info("Foundry: {}'s {} went back to Incendium's {}", player.getGameProfile().name(),
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(old.getItem()), original(old).name());
        }
        if (changed > 0) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(changed == 1
                    ? "Your old nether gear is back, powers and all."
                    : changed + " pieces of old nether gear are back, powers and all."), false);
        }
        return changed;
    }

    /** The Incendium original for one of our first batch stacks; null when the stack is not one, or Incendium is missing. */
    public static ItemStack converted(ServerPlayer player, ItemStack old) {
        NetherSwap.Original o = original(old);
        if (o == null) return null;
        ItemStack next = IncendiumLoot.roll(player.level(), o.lootTable(), player);
        if (next == null || !o.name().equals(IncendiumLoot.name(next))) return null;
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

    /** The original a stack goes back to: it is one of our first batch items. */
    static NetherSwap.Original original(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof FoundryItem f)) return null;
        return NetherSwap.original(f.contentId());
    }

    static void clear() {
        PENDING.clear();
    }
}
