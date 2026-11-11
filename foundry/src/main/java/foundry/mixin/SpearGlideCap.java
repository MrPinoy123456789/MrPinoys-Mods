package foundry.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A spear's charge while gliding counts no more than a sprint's speed (glideSpearSpeedCap in race_traits.json): the
 * charge damage, its knockback and dismount, and what it takes off a shield all come from that speed. Only the gliding
 * attacker's own speed is capped, during its own charge; a target's speed and a spear on foot are untouched.
 */
@Mixin(KineticWeapon.class)
abstract class SpearGlideCap {
    @Unique
    private static final ThreadLocal<LivingEntity> foundry$attacker = new ThreadLocal<>();

    @Inject(method = "damageEntities", at = @At("HEAD"))
    private void foundry$start(ItemStack stack, int ticks, LivingEntity attacker, EquipmentSlot slot, CallbackInfo ci) {
        foundry$attacker.set(attacker);
    }

    @Inject(method = "damageEntities", at = @At("RETURN"))
    private void foundry$end(ItemStack stack, int ticks, LivingEntity attacker, EquipmentSlot slot, CallbackInfo ci) {
        foundry$attacker.remove();
    }

    @Inject(method = "getMotion", at = @At("RETURN"), cancellable = true)
    private static void foundry$cap(Entity entity, CallbackInfoReturnable<Vec3> cir) {
        if (entity == null || entity != foundry$attacker.get()) return;
        Vec3 capped = foundry.mc.SpearCap.capped(entity, cir.getReturnValue());
        if (capped != cir.getReturnValue()) cir.setReturnValue(capped);
    }
}
