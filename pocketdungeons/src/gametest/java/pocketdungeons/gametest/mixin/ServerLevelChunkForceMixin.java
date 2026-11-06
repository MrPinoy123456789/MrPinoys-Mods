package pocketdungeons.gametest.mixin;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pocketdungeons.gametest.ChunkForceGuard;

/** Every force-load release in the run comes through here: test code, mod code and the runner's own. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelChunkForceMixin {
    @Inject(method = "setChunkForced", at = @At("HEAD"), cancellable = true)
    private void pocketdungeons$keepTestChunks(int chunkX, int chunkZ, boolean forced,
            CallbackInfoReturnable<Boolean> cir) {
        if (!forced && ChunkForceGuard.refuseRelease(chunkX, chunkZ)) {
            cir.setReturnValue(false);
        }
    }
}
