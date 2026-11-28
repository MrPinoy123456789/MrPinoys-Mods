package charter.mc.mixin;

import charter.mc.frame.ImageLinks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Image signs ({@link ImageLinks}): a frame with a link is not emptied or broken by damage unless a staff member is
 * behind it (punches, arrows, tridents, explosions), and stays up when the block behind it goes, the way a vanilla
 * fixed frame does. A staff hit that lands takes the link off the frame. Glow item frames inherit both methods.
 */
@Mixin(ItemFrame.class)
public abstract class ImageFrameMixin {

    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void charter$keepLinkedFrame(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> cir) {
        if (ImageLinks.linked((ItemFrame) (Object) this) && !ImageLinks.damageAllowed(source)) cir.setReturnValue(false);
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void charter$dropLinkOnStaffHit(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> cir) {
        ItemFrame self = (ItemFrame) (Object) this;
        if (cir.getReturnValueZ() && ImageLinks.linked(self)) ImageLinks.setLink(self, null);
    }

    @Inject(method = "survives", at = @At("HEAD"), cancellable = true)
    private void charter$linkedFrameHangs(CallbackInfoReturnable<Boolean> cir) {
        if (ImageLinks.linked((ItemFrame) (Object) this)) cir.setReturnValue(true);
    }
}
