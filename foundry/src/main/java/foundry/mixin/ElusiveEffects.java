package foundry.mixin;

import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Elusive (foundry.mc.FairyEnchants, owner 2026-11-20): a harmful effect, or Glowing, that another living thing puts on
 * the wearer (a blow, a shot, a thrown potion, a Foundry power) may be shrugged off. One roll per source per tick, so
 * every effect of one hit goes the same way. The wearer's own effects and those with no source always land.
 */
@Mixin(LivingEntity.class)
abstract class ElusiveEffects {
    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), cancellable = true)
    private void foundry$elusive(MobEffectInstance effect, Entity source, CallbackInfoReturnable<Boolean> cir) {
        if (source == null || source == (Object) this) return;
        var e = effect.getEffect();
        if (e.value().getCategory() != MobEffectCategory.HARMFUL && !e.is(MobEffects.GLOWING)) return;
        if (foundry.mc.FairyEnchants.dodges((LivingEntity) (Object) this, source, e.value().getDisplayName())) {
            cir.setReturnValue(false);
        }
    }
}
