package charter.mc.mixin;

import charter.mc.frame.ImageLinks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Image signs ({@link ImageLinks}): a frame with a link is not emptied or broken by damage unless a staff member is
 * behind it (punches, arrows, tridents, explosions), and stays up when the block behind it goes, the way a vanilla
 * fixed frame does. A staff hit that lands takes the link off the whole picture: Image2Map empties every piece when one
 * is broken, so the pieces are found before the hit. Glow item frames inherit both methods.
 */
@Mixin(ItemFrame.class)
public abstract class ImageFrameMixin {

    @Unique
    private List<ItemFrame> charter$staffHitGroup;

    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void charter$keepLinkedFrame(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> cir) {
        ItemFrame self = (ItemFrame) (Object) this;
        charter$staffHitGroup = null;
        if (!ImageLinks.linked(self)) return;
        if (!ImageLinks.damageAllowed(source)) {
            cir.setReturnValue(false);
            return;
        }
        charter$staffHitGroup = ImageLinks.group(self, true);
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void charter$dropLinkOnStaffHit(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> cir) {
        List<ItemFrame> group = charter$staffHitGroup;
        charter$staffHitGroup = null;
        if (group == null || !cir.getReturnValueZ()) return;
        ItemFrame self = (ItemFrame) (Object) this;
        ImageLinks.Link link = ImageLinks.linkOf(self);
        ImageLinks.setLink(self, null);
        if (link == null) return;
        // Only the pieces with this frame's link: a neighbouring sign with its own link keeps it.
        for (ItemFrame frame : group) {
            if (link.equals(ImageLinks.linkOf(frame))) ImageLinks.setLink(frame, null);
        }
    }

    @Inject(method = "survives", at = @At("HEAD"), cancellable = true)
    private void charter$linkedFrameHangs(CallbackInfoReturnable<Boolean> cir) {
        if (ImageLinks.linked((ItemFrame) (Object) this)) cir.setReturnValue(true);
    }
}
