package foundry.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Around a player's attack: the Greatsword of Sacrifice's price on a swing made mid swap (foundry.mc.GreatswordSwap). */
@Mixin(Player.class)
abstract class GreatswordSwapHook {
    @Inject(method = "attack", at = @At("HEAD"))
    private void foundry$greatswordBefore(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer player) foundry.mc.GreatswordSwap.before(player, target);
    }

    @Inject(method = "attack", at = @At("TAIL"))
    private void foundry$greatswordAfter(Entity target, CallbackInfo ci) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer player) foundry.mc.GreatswordSwap.after(player, target);
    }
}
