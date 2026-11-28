package charter.mc.mixin;

import charter.mc.land.LandHold;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keep protection dropped: an item holder on a kingdom's land is put back when a move would take it off, and uses no
 * portal there ({@link LandHold}). Nether portals, end portals and end gateways all ask {@code canUsePortal} first.
 */
@Mixin(Entity.class)
public abstract class EntityHoldMixin {

    @Unique
    private Vec3 charter$heldFrom;

    @Inject(method = "move", at = @At("HEAD"))
    private void charter$before(MoverType type, Vec3 delta, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        charter$heldFrom = LandHold.watching(self) ? self.position() : null;
    }

    @Inject(method = "canUsePortal", at = @At("RETURN"), cancellable = true)
    private void charter$noPortal(boolean allowPassengers, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && LandHold.heldFromPortal((Entity) (Object) this)) cir.setReturnValue(false);
    }

    @Inject(method = "move", at = @At("RETURN"))
    private void charter$after(MoverType type, Vec3 delta, CallbackInfo ci) {
        Vec3 from = charter$heldFrom;
        if (from == null) return;
        charter$heldFrom = null;
        Entity self = (Entity) (Object) this;
        if (!LandHold.mustStay(self, net.minecraft.core.BlockPos.containing(from))) return;
        self.setPos(from);
        self.setDeltaMovement(Vec3.ZERO);
    }
}
