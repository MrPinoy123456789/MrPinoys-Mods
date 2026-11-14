package charter.gametest.mixin;

import charter.gametest.ExplosionHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Another mod's hook applied before Charter's (lower priority applies first), shaped like Wild Dungeons': a
 * cancellable inject at RETURN that sets the value. Charter's filter must still run after it.
 */
@Mixin(value = ServerExplosion.class, priority = 900)
public abstract class EarlierExplosionHookMixin {
    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"), cancellable = true)
    private void charter$earlierHook(CallbackInfoReturnable<List<BlockPos>> cir) {
        ExplosionHooks.earlierRan++;
        if (ExplosionHooks.earlierSets) cir.setReturnValue(new ArrayList<>(cir.getReturnValue()));
    }
}
