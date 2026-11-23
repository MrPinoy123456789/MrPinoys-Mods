package foundry.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A weapon's own armour piercing ({@link foundry.mc.ArmourPierce}), where vanilla works out Breach; no breach swapping. */
@Mixin(EnchantmentHelper.class)
public abstract class ArmourEffectiveness {
    @Inject(method = "modifyArmorEffectiveness", at = @At("RETURN"), cancellable = true)
    private static void foundry$pierce(ServerLevel level, ItemStack weapon, Entity target, DamageSource source, float base,
            CallbackInfoReturnable<Float> cir) {
        // a Breach mace swapped in mid swing gives no Breach: the hit starts from full armour (BreachSwap)
        float start = foundry.mc.BreachSwap.swapped(weapon, source) ? base : cir.getReturnValueF();
        float next = foundry.mc.ArmourPierce.adjust(level, weapon, start);
        // Runesteel gives back its share of what Breach or a weapon's piercing took (PierceGuard)
        if (target instanceof net.minecraft.world.entity.LivingEntity living) next = foundry.mc.PierceGuard.effectiveness(living, base, next);
        if (next != cir.getReturnValueF()) cir.setReturnValue(next);
    }
}
