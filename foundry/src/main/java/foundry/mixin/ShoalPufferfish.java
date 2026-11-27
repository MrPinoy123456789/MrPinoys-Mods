package foundry.mixin;

import foundry.mc.ShoalConch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.fish.Pufferfish;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A pufferfish in a Shoal Conch's shoal stings nobody by touch: it swims at its caller's side and is led onto targets,
 * and a sting there is a mob's hit with no player behind it, so it would pass the PvE line and land rules. It poisons
 * only through the shoal's bite, which is the caller's own hit (the owner's design, 2026-11-25).
 */
@Mixin(Pufferfish.class)
abstract class ShoalPufferfish {
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void foundry$noShoalStingPlayer(Player player, CallbackInfo ci) {
        if (ShoalConch.inShoal((Pufferfish) (Object) this)) ci.cancel();
    }

    @Inject(method = "touch", at = @At("HEAD"), cancellable = true)
    private void foundry$noShoalStingMob(ServerLevel level, Mob mob, CallbackInfo ci) {
        if (ShoalConch.inShoal((Pufferfish) (Object) this)) ci.cancel();
    }
}
