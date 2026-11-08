package charter.mc.mixin;

import charter.mc.land.Hazards;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fire: a fire charge used on a block, judged block by block like flint and steel (see FireFlintAndSteelMixin). */
@Mixin(FireChargeItem.class)
public abstract class FireChargeItemMixin {

    @WrapOperation(method = "useOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean charter$guardCharge(Level level, BlockPos target, BlockState state, Operation<Boolean> original,
                                        @Local(argsOnly = true) UseOnContext context) {
        if (!level.isClientSide() && !Hazards.mayIgnite(level, target, context.getPlayer())) return false;
        return original.call(level, target, state);
    }
}
