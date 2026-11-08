package charter.mc.mixin;

import charter.mc.land.Hazards;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fire: a projectile asks this before it changes a block it hits, as a flaming arrow lighting TNT, a campfire or a
 * candle, or an arrow breaking a pot. On protected land only a projectile with a permitted player behind it may
 * (Hazards.projectileMayTouch).
 */
@Mixin(Projectile.class)
public abstract class FireProjectileMixin {

    @Inject(method = "mayInteract", at = @At("HEAD"), cancellable = true)
    private void charter$guardProjectileTouch(ServerLevel level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!Hazards.projectileMayTouch(level, pos, (Entity) (Object) this)) cir.setReturnValue(false);
    }
}
