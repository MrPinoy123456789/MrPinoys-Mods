package charter.mc.mixin;

import charter.mc.land.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keep protection dropped: a crafter on a player kingdom's land does not fire, so an outsider at a lever cannot spill its
 * items. It overrides {@code dispenseFrom}, so {@link DispenserBlockMixin} never sees it.
 */
@Mixin(CrafterBlock.class)
public abstract class DropCrafterMixin {

    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void charter$holdOnDroppedLand(BlockState state, ServerLevel level, BlockPos pos, CallbackInfo ci) {
        if (Protection.dropped(level, pos)) ci.cancel();
    }
}
