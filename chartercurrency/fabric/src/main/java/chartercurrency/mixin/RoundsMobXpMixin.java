package chartercurrency.mixin;

import chartercurrency.RoundsHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Scholar's Round: a mob's XP doubles. Vanilla only drops it for a player's kill. */
@Mixin(LivingEntity.class)
public abstract class RoundsMobXpMixin {

    @Inject(method = "getExperienceReward", at = @At("RETURN"), cancellable = true)
    private void chartercurrency$scholar(ServerLevel level, Entity killer, CallbackInfoReturnable<Integer> cir) {
        int scale = RoundsHooks.xpScale(level);
        if (scale > 1) cir.setReturnValue(cir.getReturnValueI() * scale);
    }
}
