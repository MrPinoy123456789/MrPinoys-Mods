package chartercurrency;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * In creative mode the server takes whatever stack the client says is in a slot, components and all. Coin and the Bank
 * are told apart from plain items only by their {@code custom_data} marker, so a creative client could write Gold
 * Sovereigns from nothing and bank them (review 2026-11-08, N8). A marked stack sent by a creative player who is not an
 * op is refused; ops keep the free hand they already have through commands.
 */
public final class CreativeCoinGuard {

    private CreativeCoinGuard() {}

    /**
     * True if this creative slot write must be refused. The slot's current stack counts too: moving a stack in the
     * creative screen clears its old slot first, and refusing only the second write would leave the coin nowhere.
     * So a non-op in creative cannot move coin at all, and never loses it.
     */
    public static boolean refuses(ServerPlayer player, int slot, ItemStack stack) {
        boolean marked = carriesMarker(stack)
                || (slot >= 0 && slot < player.inventoryMenu.slots.size()
                    && carriesMarker(player.inventoryMenu.getSlot(slot).getItem()));
        if (!marked) return false;
        return !TreasuryCommands.isOp(player.createCommandSourceStack());
    }

    /** Any Charter Currency marked stack: coin, the Bank, anything else stamped with our root. */
    static boolean carriesMarker(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && !data.isEmpty() && data.copyTag().contains(CoinStacks.ROOT);
    }
}
