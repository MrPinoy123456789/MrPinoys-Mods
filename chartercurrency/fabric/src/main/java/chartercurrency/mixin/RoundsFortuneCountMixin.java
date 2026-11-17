package chartercurrency.mixin;

import chartercurrency.RoundsHooks;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.ApplyBonusCount;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The prospector round: a block's ore and crop bonus ("apply_bonus") reads the round's Fortune level. */
@Mixin(ApplyBonusCount.class)
public abstract class RoundsFortuneCountMixin {

    @Redirect(method = "run", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getItemEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/ItemInstance;)I"))
    private int chartercurrency$prospector(Holder<Enchantment> enchantment, ItemInstance tool, ItemStack stack, LootContext ctx) {
        return RoundsHooks.fortune(enchantment, ctx, EnchantmentHelper.getItemEnchantmentLevel(enchantment, tool));
    }
}
