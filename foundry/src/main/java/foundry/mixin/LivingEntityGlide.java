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

    /**
     * Wings shut by a bola (foundry.mc.Bola): no glide opens and a glide under way stops, through vanilla's own path, for
     * an elytra and for the Fairy and Fae wings alike. Not through ElytraRaces.refused, whose Slow Falling would float
     * them down: a bola drops them.
     */
    @Inject(method = "canGlide", at = @At("RETURN"), cancellable = true)
    private void foundry$bolaShutWings(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this instanceof net.minecraft.server.level.ServerPlayer player
                && foundry.mc.Bola.shut(player)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * A Fae or Fairy's wings open only when armed by a crouch just before (owner, 2026-11-15; FairyFlight.mayOpen), so a
     * jump crit or a hop never takes off. Only the start is refused (vanilla answers a refused start with stopFallFlying,
     * which drops the client's glide at once, Java or Bedrock); a glide under way is never stopped here.
     */
    @Inject(method = "canGlide", at = @At("RETURN"), cancellable = true)
    private void foundry$wingsNeedACrouch(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this instanceof net.minecraft.server.level.ServerPlayer player
                && !player.isFallFlying() && !foundry.mc.FairyFlight.mayOpen(player)) {
            cir.setReturnValue(false);
        }
    }
}
