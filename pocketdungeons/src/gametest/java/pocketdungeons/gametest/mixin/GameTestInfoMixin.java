package pocketdungeons.gametest.mixin;

import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.world.level.block.entity.TestInstanceBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import pocketdungeons.gametest.ChunkForceGuard;

/** A test waits for its whole footprint, margin included, before it starts. */
@Mixin(GameTestInfo.class)
public abstract class GameTestInfoMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/"
            + "TestInstanceBlockEntity;getStructureBoundingBox()"
            + "Lnet/minecraft/world/level/levelgen/structure/BoundingBox;"))
    private BoundingBox pocketdungeons$waitForFootprint(TestInstanceBlockEntity block) {
        return ChunkForceGuard.footprint(block);
    }
}
