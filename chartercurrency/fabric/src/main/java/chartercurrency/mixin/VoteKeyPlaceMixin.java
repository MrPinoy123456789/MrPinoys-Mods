package chartercurrency.mixin;

import chartercurrency.VoteKeys;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Vote Key is a tripwire hook underneath and must never be placed (it would be lost as a plain hook). Stopped here,
 * at the place itself, so every block use (doors, chests, levers) still goes through vanilla and Charter's land
 * protection as with any item in hand (review 2026-11-29).
 */
@Mixin(BlockItem.class)
public abstract class VoteKeyPlaceMixin {

    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void chartercurrency$voteKey(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (VoteKeys.refusePlace(context)) cir.setReturnValue(InteractionResult.FAIL);
        // Player shops (2026-11-30): in the market, only a plot's owner places, and only inside their plot.
        else if (chartercurrency.Market.refusePlace(context)) cir.setReturnValue(InteractionResult.FAIL);
    }
}
