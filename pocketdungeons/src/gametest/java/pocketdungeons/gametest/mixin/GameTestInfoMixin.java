package pocketdungeons.gametest.mixin;

import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.world.level.block.entity.TestInstanceBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pocketdungeons.gametest.ChunkForceGuard;

/** A test waits for its whole footprint, margin included, before it starts, and is named while it ticks. */
@Mixin(GameTestInfo.class)
public abstract class GameTestInfoMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void pocketdungeons$enter(GameTestRunner runner, CallbackInfo ci) {
        ChunkForceGuard.ticking((GameTestInfo) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void pocketdungeons$leave(GameTestRunner runner, CallbackInfo ci) {
        ChunkForceGuard.ticking(null);
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/"
            + "TestInstanceBlockEntity;getStructureBoundingBox()"
            + "Lnet/minecraft/world/level/levelgen/structure/BoundingBox;"))
    private BoundingBox pocketdungeons$waitForFootprint(TestInstanceBlockEntity block) {
        return ChunkForceGuard.footprint(block);
    }
}
