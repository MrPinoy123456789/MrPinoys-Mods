package foundry.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Fae Thorn Guard (foundry.mc.Guards): after vanilla's own block, an off hand shield blocks too while the guard is
 * held, Bedrock's toggled guard blocks, and a melee attacker is pricked.
 */
@Mixin(LivingEntity.class)
abstract class GuardBlocking {
    @Inject(method = "applyItemBlocking", at = @At("RETURN"), cancellable = true)
    private void foundry$guard(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Float> cir) {
        float blocked = foundry.mc.Guards.afterBlocking((LivingEntity) (Object) this, level, source, damage, cir.getReturnValueF());
        if (blocked != cir.getReturnValueF()) cir.setReturnValue(blocked);
    }
}
