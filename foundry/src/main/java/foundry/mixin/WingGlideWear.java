package foundry.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Gliding never wears an armoured elytra (owner, 2026-11-28: "remove flying damaging chest plate for fairies and fae").
 * LivingEntity.updateFallFlying wears the glider by one every 10 ticks of a glide; that one call is skipped for the
 * elytra WingArmour made from a chestplate. Hits still wear it as armour, since they reach hurtAndBreak by other paths.
 */
@Mixin(LivingEntity.class)
abstract class WingGlideWear {
    @WrapOperation(method = "updateFallFlying", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"))
    private void foundry$noGlideWear(ItemStack stack, int amount, LivingEntity entity, EquipmentSlot slot, Operation<Void> original) {
        if (foundry.mc.WingArmour.isArmoured(stack)) return;
        original.call(stack, amount, entity, slot);
    }
}
