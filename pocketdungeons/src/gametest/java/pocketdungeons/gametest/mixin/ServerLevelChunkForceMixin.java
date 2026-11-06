package pocketdungeons.gametest.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pocketdungeons.gametest.ChunkForceGuard;

/** Every force-load change in the run comes through here: test code, mod code and the runner's own. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelChunkForceMixin {
    @Shadow
    @Final
    private PersistentEntitySectionManager<Entity> entityManager;

    @Inject(method = "setChunkForced", at = @At("HEAD"), cancellable = true)
    private void pocketdungeons$keepTestChunks(int chunkX, int chunkZ, boolean forced,
            CallbackInfoReturnable<Boolean> cir) {
        if (forced) {
            ChunkForceGuard.noteForce(chunkX, chunkZ);
        } else if (ChunkForceGuard.refuseRelease(chunkX, chunkZ)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "setChunkForced", at = @At("RETURN"))
    private void pocketdungeons$settleForcedChunk(int chunkX, int chunkZ, boolean forced,
            CallbackInfoReturnable<Boolean> cir) {
        if (forced) {
            ChunkForceGuard.settle((ServerLevel) (Object) this, chunkX, chunkZ, entityManager::processPendingLoads);
        }
    }
}
