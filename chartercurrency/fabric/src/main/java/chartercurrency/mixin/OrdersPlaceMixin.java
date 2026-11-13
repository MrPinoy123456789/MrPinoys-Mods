package chartercurrency.mixin;

import chartercurrency.OrdersHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Kingdom Orders' build deeds: a block a player placed on their kingdom's land counts toward a "place" order.
 * Fabric API has no server side place event. Seen at the return, so a place another mod refused (Charter's land
 * protection) never counts. The block comes from the item, since the stack may be empty by now.
 */
@Mixin(BlockItem.class)
public abstract class OrdersPlaceMixin {

    /** A spawn buyer chest from the kit: its key is read before the stack is used up. */
    @Inject(method = "place", at = @At("HEAD"))
    private void chartercurrency$buyerKey(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        OrdersHooks.buyerHead(context.getItemInHand());
    }

    @Inject(method = "place", at = @At("RETURN"))
    private void chartercurrency$orders(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        String buyer = OrdersHooks.takeBuyer();
        if (!(context.getPlayer() instanceof ServerPlayer player)) return;
        InteractionResult result = cir.getReturnValue();
        if (result == null || !result.consumesAction()) return;
        if (buyer != null) OrdersHooks.buyerPlaced(player, context.getLevel(), context.getClickedPos(), buyer);
        OrdersHooks.placed(player, context.getLevel(), context.getClickedPos(), (BlockItem) (Object) this);
    }
}
