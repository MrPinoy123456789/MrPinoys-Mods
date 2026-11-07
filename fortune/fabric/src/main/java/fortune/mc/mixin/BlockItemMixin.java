package fortune.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import fortune.mc.MachineItem;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Block placement, as Charter does it: Fabric API has no server side event for it, so the placement is wrapped and the
 * game is asked where the block settled. A Fortune Machine item registers that block; everything else passes through.
 * Wrapping (not cancelling) lets Charter's own wrap of the same method still refuse placement in protected land.
 */
@Mixin(BlockItem.class)
public abstract class BlockItemMixin {

    @WrapMethod(method = "place")
    private InteractionResult fortune$aroundPlace(BlockPlaceContext context, Operation<InteractionResult> original) {
        return MachineItem.place(context, () -> original.call(context));
    }
}
