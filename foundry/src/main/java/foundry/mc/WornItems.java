package foundry.mc;

import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * What a player is wearing, for the while_worn trigger. The worn slots come from the Trinkets mod when it is installed;
 * the four armour slots always count, so an item can be worn without the mod. Wings (a glider item) are worn in the
 * chest slot, as an elytra is, and their lock is enforced here: a player without the permission stops gliding.
 */
final class WornItems {
    private static final boolean TRINKETS = FabricLoader.getInstance().isModLoaded("trinkets_updated");
    /** while_worn runs once a second. */
    static final int EVERY_TICKS = 20;

    private WornItems() {}

    static boolean trinkets() {
        return TRINKETS;
    }

    static List<ItemStack> of(ServerPlayer player) {
        List<ItemStack> out = new ArrayList<>();
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty()) out.add(stack);
        }
        if (TRINKETS) TrinketsHook.worn(player, out::add);
        return out;
    }

    static void tick(MinecraftServer server) {
        boolean pulse = server.getTickCount() % EVERY_TICKS == 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isFallFlying()) checkWings(player);
            checkArmour(player);
            if (!pulse) continue;
            // while_held: the item in the main hand, on the same once a second pulse
            if (!player.isSpectator() && player.getMainHandItem().getItem() instanceof FoundryItem held && held.def() != null
                    && held.def().mechanics().stream().anyMatch(m -> m.trigger() == Trigger.WHILE_HELD)) {
                held.fire(Trigger.WHILE_HELD, player, null);
            }
            // while_offhand: the item in the off hand (the sea charms), on the same pulse; on_fish for each catch since
            if (!player.isSpectator() && player.getOffhandItem().getItem() instanceof FoundryItem charm && charm.def() != null) {
                if (charm.def().mechanics().stream().anyMatch(m -> m.trigger() == Trigger.WHILE_OFFHAND)) {
                    charm.fire(Trigger.WHILE_OFFHAND, player, null);
                }
                for (int i = Charms.newCatches(player); i > 0; i--) charm.fire(Trigger.ON_FISH, player, null);
            } else {
                Charms.newCatches(player);
            }
            for (ItemStack stack : of(player)) {
                if (stack.getItem() instanceof FoundryItem item && item.def() != null && item.def().worn()) {
                    item.fire(Trigger.WHILE_WORN, player, null);
                }
            }
        }
    }

    /**
     * Locked armour (the Goblin Helm, owner 2026-11-28: "Goblins only") comes off anyone outside its permission the tick
     * it goes on, however it got there (a right click, a drag, a dispenser): back into the inventory, or dropped at their
     * feet when that is full, with the item's locked message. Operators pass, as with every lock.
     */
    static void checkArmour(ServerPlayer player) {
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof FoundryItem item) || item.def() == null || !item.def().locked()
                    || Gate.allowed(player, item.def())) {
                continue;
            }
            player.setItemSlot(slot, ItemStack.EMPTY);
            if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(item.def().lockedMessage()), true);
        }
    }

    /** A glider that is locked to a permission only lifts the holders of that permission. */
    private static void checkWings(ServerPlayer player) {
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (chest.getItem() instanceof FoundryItem item && item.def() != null && item.def().glider()
                && !Gate.allowed(player, item.def())) {
            player.stopFallFlying();
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(item.def().lockedMessage()), true);
        }
    }
}
