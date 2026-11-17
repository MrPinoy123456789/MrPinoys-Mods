package chartercurrency.mixin;

import chartercurrency.RoundsHooks;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceWithEnchantedBonusCondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The looter round: a rare drop's chance per Looting level ("random_chance_with_enchanted_bonus") reads the round's level. */
@Mixin(LootItemRandomChanceWithEnchantedBonusCondition.class)
public abstract class RoundsLootChanceMixin {

    @Redirect(method = "test(Lnet/minecraft/world/level/storage/loot/LootContext;)Z", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/LivingEntity;)I"))
    private int chartercurrency$looter(Holder<Enchantment> enchantment, LivingEntity entity, LootContext ctx) {
        return RoundsHooks.looting(enchantment, entity, ctx, EnchantmentHelper.getEnchantmentLevel(enchantment, entity));
    }
}
