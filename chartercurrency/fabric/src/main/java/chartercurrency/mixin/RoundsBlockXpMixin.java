package chartercurrency.mixin;

import chartercurrency.RoundsHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Scholar's Round: the XP a broken block drops (ores, sculk, spawners) doubles. Furnaces, bottles, breeding and
 * trading give XP another way and are not touched.
 */
@Mixin(Block.class)
public abstract class RoundsBlockXpMixin {

    @ModifyVariable(method = "popExperience", at = @At("HEAD"), argsOnly = true)
    private int chartercurrency$scholar(int amount, ServerLevel level, BlockPos pos) {
        return amount * RoundsHooks.xpScale(level);
    }
}
