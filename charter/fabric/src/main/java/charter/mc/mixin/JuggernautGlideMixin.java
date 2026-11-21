package charter.mc.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Juggernaut can't glide (owner, 2026-11-21: no flying), with an elytra or with race wings. Foundry's own glide
 * mixin answers yes for a winged race at the same spot, so this one runs first (a lower priority) and answers no. The
 * tick in JuggernautWorld stops any glide that starts anyway.
 */
@Mixin(value = LivingEntity.class, priority = 500)
public abstract class JuggernautGlideMixin {

    @Inject(method = "canGlide", at = @At("HEAD"), cancellable = true)
    private void charter$juggernautWalks(CallbackInfoReturnable<Boolean> cir) {
        if (charter.mc.season.JuggernautWorld.mayNotGlide((LivingEntity) (Object) this)) cir.setReturnValue(false);
    }
}
