package foundry.mc;

import foundry.mixin.LastEquipment;
import java.util.Objects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * No attribute swapping with Incendium weapons (owner, 2026-11-23: "can we instead just make it so you can't attribute
 * swap with incendium weapons?"). Vanilla refreshes a player's attack attributes once a tick, so a swing made in the tick
 * of a swap mixes two items: one item's damage and timing with the other's enchantments and Incendium's on hit scripts
 * (the Greatsword of Sacrifice's price dodged, reported 2026-11-09; Breach on a sword's swing). When a player's melee hit
 * comes in the tick of a swap and either the item in force or the item in hand is an Incendium item, the hit is
 * cancelled: no damage, knockback, enchantment or Incendium effect. A hit with the Incendium weapon really in force, and
 * any swap with no Incendium item in it, is untouched.
 */
public final class WeaponSwap {
    private WeaponSwap() {}

    /** Should this player's hit be cancelled as a swap with an Incendium item in it? */
    public static boolean blocks(ServerPlayer player) {
        ItemStack inForce = ((LastEquipment) player).foundry$lastEquipment().get(EquipmentSlot.MAINHAND);
        if (inForce == null) inForce = ItemStack.EMPTY;
        ItemStack hand = player.getMainHandItem();
        String was = IncendiumLoot.name(inForce), now = IncendiumLoot.name(hand);
        if (was == null && now == null) return false;
        // a swap: another item, or another Incendium item on the same base (wear from the last hit does not count)
        return !ItemStack.isSameItem(inForce, hand) || !Objects.equals(was, now);
    }
}
