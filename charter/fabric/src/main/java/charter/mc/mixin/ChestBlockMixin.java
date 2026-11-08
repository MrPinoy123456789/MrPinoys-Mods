package charter.mc.mixin;

import charter.mc.CharterServer;
import charter.mc.land.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A new chest joins a single chest beside it into one double chest, and either half then opens both. Placement is
 * judged at the new block only, so a chest set down in the wild against a kingdom's chest on the border opened the
 * kingdom's half (review 2026-11-08, H9). A chest now joins a partner only on the same land, and stays single
 * otherwise. The old chest joins only when the new one points at it, so it stays single too.
 */
@Mixin(ChestBlock.class)
public abstract class ChestBlockMixin {

    @Inject(method = "getStateForPlacement", at = @At("RETURN"), cancellable = true)
    private void charter$joinOnlyOnTheSameLand(BlockPlaceContext context, CallbackInfoReturnable<BlockState> cir) {
        BlockState state = cir.getReturnValue();
        if (state == null || !state.hasProperty(ChestBlock.TYPE) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return;
        if (context.getLevel().isClientSide() || !CharterServer.running()) return;
        BlockPos pos = context.getClickedPos();
        BlockPos partner = ChestBlock.getConnectedBlockPos(pos, state);
        if (!Protection.sameLand(context.getLevel(), pos, partner)) {
            cir.setReturnValue(state.setValue(ChestBlock.TYPE, ChestType.SINGLE));
        }
    }
}
