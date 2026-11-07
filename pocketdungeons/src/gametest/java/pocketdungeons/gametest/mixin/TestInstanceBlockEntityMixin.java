package pocketdungeons.gametest.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.TestInstanceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pocketdungeons.gametest.ChunkForceGuard;

/** Vanilla forces the structure's chunks; this adds the margin around them. */
@Mixin(TestInstanceBlockEntity.class)
public abstract class TestInstanceBlockEntityMixin {
    @Inject(method = "forceLoadChunks", at = @At("HEAD"))
    private void pocketdungeons$startPlacing(CallbackInfo ci) {
        ChunkForceGuard.placing(true);
    }

    @Inject(method = "forceLoadChunks", at = @At("TAIL"))
    private void pocketdungeons$forceFootprint(CallbackInfo ci) {
        TestInstanceBlockEntity self = (TestInstanceBlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            ChunkForceGuard.footprint(self).intersectingChunks()
                    .forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), true));
        }
        ChunkForceGuard.placing(false);
    }
}
