package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A command summoned small fireball (Incendium's Trailblazer) hitting a block places no fire; it still burns what it hits. */
@Mixin(SmallFireball.class)
abstract class SafeProjectiles {
    @Inject(method = "onHitBlock", at = @At("HEAD"), cancellable = true)
    private void foundry$noBlockFire(BlockHitResult hit, CallbackInfo ci) {
        if (IncendiumRevival.tame((SmallFireball) (Object) this)) ci.cancel();
    }
}
