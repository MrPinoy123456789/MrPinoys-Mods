package charter.mc.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A player frozen by staff picks up no arrows (staff freeze, 2026-11-13). */
@Mixin(AbstractArrow.class)
public abstract class FreezeArrowMixin {

    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void charter$frozenTakesNoArrow(Player player, CallbackInfo ci) {
        if (player instanceof ServerPlayer sp && charter.mc.moderation.Freeze.frozen(sp)) ci.cancel();
    }
}
