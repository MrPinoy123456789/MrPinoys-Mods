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

/** Keep protection dropped: an item holder on a kingdom's land is put back when a move would take it off ({@link LandHold}). */
@Mixin(Entity.class)
public abstract class EntityHoldMixin {

    @Unique
    private Vec3 charter$heldFrom;

    @Inject(method = "move", at = @At("HEAD"))
    private void charter$before(MoverType type, Vec3 delta, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        charter$heldFrom = LandHold.watching(self) ? self.position() : null;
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
