package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Cold Born (the Skarn): a player of the race never freezes in powder snow, so takes no freezing damage and gets no
 * frost on their screen (the server sends their freeze ticks, which stay at 0). LivingEntity declares canFreeze in
 * 26.3; only a ServerPlayer of the race is answered here.
 */
@Mixin(LivingEntity.class)
abstract class PlayerFreeze {
    @Inject(method = "canFreeze", at = @At("HEAD"), cancellable = true)
    private void foundry$coldBorn(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayer player && foundry.mc.RaceTraitsRuntime.coldBorn(player)) cir.setReturnValue(false);
    }
}
