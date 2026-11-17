package chartercurrency.mixin;

import chartercurrency.RoundsHooks;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.EnchantedCountIncreaseFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The looter round: a mob's extra drops per Looting level ("enchanted_count_increase") read the round's level. */
@Mixin(EnchantedCountIncreaseFunction.class)
public abstract class RoundsLootCountMixin {

    @Redirect(method = "run", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I"))
    private int chartercurrency$looter(Holder<Enchantment> enchantment, LivingEntity entity, ItemStack stack, LootContext ctx) {
        return RoundsHooks.looting(enchantment, entity, ctx, EnchantmentHelper.getEnchantmentLevel(enchantment, entity));
    }
}
