package charter.mc.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A player frozen by staff picks up no trident (staff freeze, 2026-11-13). */
@Mixin(ThrownTrident.class)
public abstract class FreezeTridentMixin {

    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void charter$frozenTakesNoTrident(Player player, CallbackInfo ci) {
        if (player instanceof ServerPlayer sp && charter.mc.moderation.Freeze.frozen(sp)) ci.cancel();
    }
}
