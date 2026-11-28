package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Natural Shears' break speed (the Drakari) counts on the server only for the block it was worked out for
 * ({@link foundry.mc.Hunting#guardShearSpeed}); on any other block the server's own progress checks refuse a sped up
 * break. Only a server player is answered; a client's own game is untouched.
 */
@Mixin(Player.class)
abstract class NaturalShearsSpeed {
    @Inject(method = "getDestroySpeed", at = @At("RETURN"), cancellable = true)
    private void foundry$guardShearSpeed(BlockState state, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ServerPlayer player) {
            float speed = cir.getReturnValueF();
            float guarded = foundry.mc.Hunting.guardShearSpeed(player, state, speed);
            if (guarded != speed) cir.setReturnValue(guarded);
        }
    }
}
