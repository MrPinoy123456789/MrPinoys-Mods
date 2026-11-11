package foundry.mixin;

import foundry.mc.Wings;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Elytras glide for the races ElytraRaces allows. The glide by race alone (no elytra) and its own glide tick are gone
 * (2026-11-11): a gliding race now wears a real elytra (WingArmour), so vanilla's glide and its wear tick run as usual.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityGlide {
    @Shadow protected int fallFlyTicks;

    @Shadow
    protected abstract boolean canGlide();

    /**
     * Elytras fly for the Fairies only (ElytraRaces): for any other player, a glide that vanilla would allow is refused
     * here, which stops it through vanilla's own path, at the start or mid-air.
     */
    @Inject(method = "canGlide", at = @At("RETURN"), cancellable = true)
    private void foundry$elytraForSomeRaces(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this instanceof net.minecraft.server.level.ServerPlayer player
                && !foundry.mc.ElytraRaces.mayGlide(player)) {
            foundry.mc.ElytraRaces.refused(player);
            cir.setReturnValue(false);
        }
    }
}
