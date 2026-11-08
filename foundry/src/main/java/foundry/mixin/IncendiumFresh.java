package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Notices entities spawned now (not loaded from disk), which Incendium's first sight step used to see. */
@Mixin(ServerLevel.class)
abstract class IncendiumFresh {
    @Inject(method = "addFreshEntity", at = @At("RETURN"))
    private void foundry$fresh(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) IncendiumRevival.fresh(entity);
    }
}
