package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Notices Incendium's tags as they are added (tag @s add ...), so its ticking entities run without a world scan. */
@Mixin(Entity.class)
abstract class IncendiumTracking {
    @Inject(method = "addTag", at = @At("RETURN"))
    private void foundry$tagged(String tag, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (tag.startsWith("in.") || tag.equals("laser"))) IncendiumRevival.tagged((Entity) (Object) this, tag);
    }
}
