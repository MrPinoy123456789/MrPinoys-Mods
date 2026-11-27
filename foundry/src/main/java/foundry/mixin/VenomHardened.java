package foundry.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Venom-Hardened (the Drakari): poison on them is cut short ({@link foundry.mc.Hunting#poison}). */
@Mixin(LivingEntity.class)
abstract class VenomHardened {
    @ModifyVariable(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), argsOnly = true)
    private MobEffectInstance foundry$venomHardened(MobEffectInstance effect, MobEffectInstance same, Entity source) {
        return foundry.mc.Hunting.poison((LivingEntity) (Object) this, effect);
    }
}
