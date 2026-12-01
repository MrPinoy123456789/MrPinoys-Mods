package chartercurrency.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Player shops: in the market a piston moves only blocks inside its own plot (review M5). */
@Mixin(PistonStructureResolver.class)
public abstract class MarketPistonMixin {

    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pistonPos;
    @Shadow @Final private Direction pushDirection;
    @Shadow @Final private List<BlockPos> toPush;
    @Shadow @Final private List<BlockPos> toDestroy;

    @Inject(method = "resolve", at = @At("RETURN"), cancellable = true)
    private void chartercurrency$marketPiston(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && !chartercurrency.Market.pistonAllowed(level, pistonPos, pushDirection, toPush, toDestroy)) {
            cir.setReturnValue(false);
        }
    }
}
