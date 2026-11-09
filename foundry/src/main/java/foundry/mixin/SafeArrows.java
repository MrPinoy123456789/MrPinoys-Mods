package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Incendium's burning arrows (Trailblazer, Holy Wrath) lose their flame on a block, so they light no TNT, campfire or candle. */
@Mixin(AbstractArrow.class)
abstract class SafeArrows {
    @Inject(method = "onHitBlock", at = @At("HEAD"))
    private void foundry$douse(BlockHitResult hit, CallbackInfo ci) {
        IncendiumRevival.douse((AbstractArrow) (Object) this);
    }
}
