package foundry.mixin;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A shapeless Foundry recipe with {@code keep_enchantments} hands the result the enchantments on its ingredients
 * (foundry.mc.KeptEnchants). The crafting grid shows that result and the craft gives it, for Java and Bedrock alike,
 * since both read assemble.
 */
@Mixin(ShapelessRecipe.class)
abstract class KeepEnchantments {
    @Inject(method = "assemble(Lnet/minecraft/world/item/crafting/CraftingInput;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"))
    private void foundry$keepEnchantments(CraftingInput input, CallbackInfoReturnable<ItemStack> cir) {
        foundry.mc.KeptEnchants.apply(input, cir.getReturnValue());
    }
}
