package chartercurrency.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player shops: dispensers do not fire in the market, where arrows and fire charges cross the gap (review M5). */
@Mixin(DispenserBlock.class)
public abstract class MarketDispenserMixin {

    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void chartercurrency$marketDispenser(ServerLevel level, BlockState state, BlockPos pos, CallbackInfo ci) {
        if (chartercurrency.Market.dispenserBlocked(level, pos)) ci.cancel();
    }
}
