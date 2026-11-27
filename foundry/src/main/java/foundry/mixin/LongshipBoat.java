package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractChestBoat;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Skarn's Longship ({@link foundry.mc.Longships}): a chest boat that seats two, and that a sneaking right click packs
 * back into its item. The pack is in the boat's own interact, after every mod's entity use check (Charter's land), so it
 * is refused wherever opening the boat would be.
 */
@Mixin(AbstractChestBoat.class)
abstract class LongshipBoat {
    @Inject(method = "getMaxPassengers", at = @At("HEAD"), cancellable = true)
    private void foundry$twoSeats(CallbackInfoReturnable<Integer> cir) {
        if (foundry.mc.Longships.is((AbstractChestBoat) (Object) this)) cir.setReturnValue(2);
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void foundry$pack(Player player, InteractionHand hand, Vec3 location, CallbackInfoReturnable<InteractionResult> cir) {
        if (!(player instanceof ServerPlayer sp) || !player.isSecondaryUseActive()) return;
        var boat = (AbstractChestBoat) (Object) this;
        if (!foundry.mc.Longships.is(boat)) return;
        InteractionResult packed = foundry.mc.Longships.pack(sp, boat);
        if (packed != null) cir.setReturnValue(packed);
    }
}
