package foundry.mixin;

import foundry.mc.DaybreakerGold;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Remembers what a player killed while the kill is awarded, which is when advancement kill rewards run (Incendium's
 * Daybreaker gold among them), so DaybreakerGold can tell a player kill from a mob kill.
 */
@Mixin(ServerPlayer.class)
abstract class KillVictim {
    @Unique
    private Entity foundry$outerVictim;

    @Inject(method = "awardKillScore", at = @At("HEAD"))
    private void foundry$awarding(Entity victim, DamageSource source, CallbackInfo ci) {
        foundry$outerVictim = DaybreakerGold.awarding(victim);
    }

    @Inject(method = "awardKillScore", at = @At("RETURN"))
    private void foundry$awarded(Entity victim, DamageSource source, CallbackInfo ci) {
        DaybreakerGold.awarded(foundry$outerVictim);
        foundry$outerVictim = null;
    }
}
