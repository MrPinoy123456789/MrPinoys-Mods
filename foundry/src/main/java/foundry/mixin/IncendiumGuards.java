package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While Incendium's item code runs from Foundry, an effect it may not give a player (Unstable Powder's glow) is refused. */
@Mixin(LivingEntity.class)
abstract class IncendiumGuards {
    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"),
            cancellable = true)
    private void foundry$noPlayerGlow(MobEffectInstance effect, Entity source, CallbackInfoReturnable<Boolean> cir) {
        if (IncendiumRevival.refuseEffect((LivingEntity) (Object) this, effect)) cir.setReturnValue(false);
    }
}
