package pocketdungeons.gametest.mixin;

import net.minecraft.gametest.framework.StructureGridSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import pocketdungeons.gametest.ChunkForceGuard;

/**
 * Vanilla leaves 5 and 6 blocks between tests. These tests build whole 16 block cells at their own origin and let mobs
 * walk, so at that spacing one test stamped over the next and a neighbour's succeed() discarded mobs that had wandered
 * into its bounds.
 */
@Mixin(StructureGridSpawner.class)
public abstract class StructureGridSpawnerMixin {
    @ModifyConstant(method = "spawnStructure", constant = @Constant(intValue = 5))
    private int pocketdungeons$spaceBetweenColumns(int vanilla) {
        return ChunkForceGuard.gridGap(vanilla);
    }

    @ModifyConstant(method = "spawnStructure", constant = @Constant(intValue = 6))
    private int pocketdungeons$spaceBetweenRows(int vanilla) {
        return ChunkForceGuard.gridGap(vanilla);
    }
}
