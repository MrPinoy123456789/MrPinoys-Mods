package charter.mc.mixin;

import charter.mc.land.Protection;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keep protection dropped: an item frame on a player kingdom's land never pops off. A block set in its space, sand
 * falling on it or a piston moving its wall would otherwise drop the frame and its item for anyone to pick up.
 */
@Mixin(ItemFrame.class)
public abstract class DropFrameSurvivesMixin {

    @Inject(method = "survives", at = @At("RETURN"), cancellable = true)
    private void charter$holdOnDroppedLand(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        ItemFrame self = (ItemFrame) (Object) this;
        if (!self.level().isClientSide() && Protection.dropped(self.level(), self.getPos())) cir.setReturnValue(true);
    }
}
