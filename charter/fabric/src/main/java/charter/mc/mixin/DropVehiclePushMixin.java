package charter.mc.mixin;

import charter.mc.CharterServer;
import charter.mc.land.Protection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keep protection dropped (owner, 2026-11-27, "Block it"): an outsider walking into a boat or a cart on a player
 * kingdom's land does not push it, so a chest cart or a boat with a villager in it cannot be shoved off the land.
 */
@Mixin({AbstractMinecart.class, AbstractBoat.class})
public abstract class DropVehiclePushMixin {

    @Inject(method = "push(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"), cancellable = true)
    private void charter$holdOnDroppedLand(Entity pusher, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!(pusher instanceof Player player) || self.level().isClientSide() || !CharterServer.running()) return;
        if (Protection.outsiderOnDroppedLand(player, self.level(), self.blockPosition())) ci.cancel();
    }
}
