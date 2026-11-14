package foundry.mixin;

import foundry.mc.GunPowers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Foundry item takes the enchantments its own list names (GunPowers.takes), at the anvil (canEnchant) and wherever
 * the game asks isSupportedItem, without joining the enchantment's item tag. Exclusive sets still apply as usual. One
 * that never wears is refused the wear enchants a tag would otherwise bring (GunPowers.refusesWear).
 */
@Mixin(Enchantment.class)
abstract class EnchantmentTakes {
    @Inject(method = "canEnchant", at = @At("HEAD"), cancellable = true)
    private void foundry$listedCan(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (GunPowers.takes(stack, (Enchantment) (Object) this)) cir.setReturnValue(true);
        else if (GunPowers.refusesWear(stack, (Enchantment) (Object) this)) cir.setReturnValue(false);
    }

    @Inject(method = "isSupportedItem", at = @At("HEAD"), cancellable = true)
    private void foundry$listedSupported(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (GunPowers.takes(stack, (Enchantment) (Object) this)) cir.setReturnValue(true);
        else if (GunPowers.refusesWear(stack, (Enchantment) (Object) this)) cir.setReturnValue(false);
    }
}
