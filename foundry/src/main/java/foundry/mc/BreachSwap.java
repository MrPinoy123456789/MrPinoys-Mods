package foundry.mc;

import foundry.mixin.LastEquipment;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * No breach swapping (owner, 2026-11-23: "can we block 'Breach swapping'?", then "breach only"). Vanilla refreshes a
 * player's attack attributes once a tick, so a swing made in the tick a Breach mace was swapped in still has the old
 * weapon's damage and timing, while Breach reads the item in hand at the hit and cuts the target's armour too. When the
 * weapon in force carries no Breach but the item in hand does, that hit gets no Breach: armour counts in full. A hit with
 * the Breach mace really in force is untouched, as is every other enchantment and swap.
 */
public final class BreachSwap {
    private BreachSwap() {}

    /** Is this blow a melee hit whose Breach comes only from an item swapped into the hand this tick? */
    public static boolean swapped(ItemStack weapon, DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player) return false;
        if (weapon == null || !EnchantmentHelper.has(weapon, EnchantmentEffectComponents.ARMOR_EFFECTIVENESS)) return false;
        // only the item in hand: the weapon of a player's melee blow is their main hand
        ItemStack hand = player.getMainHandItem();
        if (weapon != hand && !ItemStack.matches(weapon, hand)) return false;
        ItemStack inForce = ((LastEquipment) player).foundry$lastEquipment().get(EquipmentSlot.MAINHAND);
        return inForce == null || !EnchantmentHelper.has(inForce, EnchantmentEffectComponents.ARMOR_EFFECTIVENESS);
    }
}
