package foundry.mixin;

import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Lucky Horseshoe steed (foundry.mc.Steeds) never opens its saddle bag, so its saddle cannot be taken off. */
@Mixin(AbstractHorse.class)
abstract class SteedInventory {
    @Inject(method = "openCustomInventoryScreen", at = @At("HEAD"), cancellable = true)
    private void foundry$noSteedBag(Player player, CallbackInfo ci) {
        if (foundry.mc.Steeds.is((AbstractHorse) (Object) this)) ci.cancel();
    }
}
