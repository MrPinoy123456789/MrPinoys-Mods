package charter.mc.mixin;

import charter.mc.land.ItemLanding;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;

/**
 * An item's own use on a block runs with its block writes judged ({@link ItemLanding}), so an item that is not a block
 * item cannot set a block down on land beside the click where its user may not build. Wraps the whole method, so a
 * mod's item (Foundry's Singing Shell) is inside it.
 */
@Mixin(ItemStack.class)
public abstract class ItemLandingUseMixin {

    @WrapMethod(method = "useOn")
    private InteractionResult charter$judgeWhereItLands(UseOnContext context, Operation<InteractionResult> original) {
        return ItemLanding.around(context, () -> original.call(context));
    }
}
