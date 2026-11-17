package foundry.mixin;

import foundry.mc.Pve;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A PvE race (owner, 2026-11-17: "can't take damage or deal damage in from other players"): a harmful effect that
 * comes from another player across the PvE line does not land. That is a splash or lingering potion, a tipped arrow, or
 * a Foundry power (they all name the player as the effect's source). Helpful effects, and anything from a mob or the
 * world, land as before.
 */
@Mixin(LivingEntity.class)
abstract class PveEffects {
    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), cancellable = true)
    private void foundry$pveEffects(MobEffectInstance effect, Entity source, CallbackInfoReturnable<Boolean> cir) {
        if (source == null || effect.getEffect().value().getCategory() != MobEffectCategory.HARMFUL) return;
        if (Pve.apart(source, (LivingEntity) (Object) this)) cir.setReturnValue(false);
    }
}
