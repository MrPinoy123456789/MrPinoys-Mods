package charter.mc.mixin;

import charter.mc.land.Hazards;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fire: flint and steel sets its fire beside the block clicked, and the use event only judges the block clicked. So a
 * stranger clicking a block just outside a border, on the face that points in, would set fire inside it. Every block it
 * changes (the fire, or a campfire or candle it lights) is judged on its own (Hazards.mayIgnite).
 */
@Mixin(FlintAndSteelItem.class)
public abstract class FireFlintAndSteelMixin {

    @WrapOperation(method = "useOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean charter$guardFlint(Level level, BlockPos target, BlockState state, int flags, Operation<Boolean> original,
                                       @Local(argsOnly = true) UseOnContext context) {
        if (!level.isClientSide() && !Hazards.mayIgnite(level, target, context.getPlayer())) return false;
        return original.call(level, target, state, flags);
    }
}
