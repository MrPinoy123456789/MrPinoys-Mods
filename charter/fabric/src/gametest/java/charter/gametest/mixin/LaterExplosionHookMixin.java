package charter.gametest.mixin;

import charter.gametest.ExplosionHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Another mod's hook applied after Charter's (higher priority applies later). Charter's hook used to set the
 * return value from a cancellable inject, which returned at once and skipped this one: the live TNT bug in Wild
 * Dungeons, 2026-11-14.
 */
@Mixin(value = ServerExplosion.class, priority = 1100)
public abstract class LaterExplosionHookMixin {
    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"), cancellable = true)
    private void charter$laterHook(CallbackInfoReturnable<List<BlockPos>> cir) {
        ExplosionHooks.laterRan++;
    }
}
