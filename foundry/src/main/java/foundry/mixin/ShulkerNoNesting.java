package foundry.mixin;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A hopper, a hopper minecart or a dropper feeding a placed shulker box asks canPlaceItemThroughFace, which vanilla answers
 * by whether the item places a shulker box block. An item that is not a block but cannot go inside container items (the
 * Treasure Shulk, foundry.mc.FoundryItem#canFitInsideContainerItems) would slip in that way; it is refused too, as the
 * shulker box's own slots already refuse it.
 */
@Mixin(ShulkerBoxBlockEntity.class)
abstract class ShulkerNoNesting {
    @Inject(method = "canPlaceItemThroughFace", at = @At("RETURN"), cancellable = true)
    private void foundry$noNesting(int slot, ItemStack stack, Direction side, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && !stack.getItem().canFitInsideContainerItems()) cir.setReturnValue(false);
    }
}
