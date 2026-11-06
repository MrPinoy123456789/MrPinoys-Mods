package pocketdungeons.gametest.mixin;

import java.util.Collection;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestTicker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pocketdungeons.gametest.ChunkForceGuard;

/** Hands {@link ChunkForceGuard} the tests the runner holds, once a tick. */
@Mixin(GameTestTicker.class)
public abstract class GameTestTickerMixin {
    @Shadow
    @Final
    private Collection<GameTestInfo> testInfos;

    @Inject(method = "tick", at = @At("HEAD"))
    private void pocketdungeons$tickGuard(CallbackInfo ci) {
        ChunkForceGuard.tick(testInfos);
    }
}
