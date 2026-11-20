package foundry.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Smith's Pasty (foundry.mc.FoodBuffs): while the buff lasts, each point of wear on a player's tool or armour is skipped
 * with the buff's chance, after Unbreaking has had its say.
 */
@Mixin(ItemStack.class)
abstract class FoodBuffWear {
    @Inject(method = "processDurabilityChange", at = @At("RETURN"), cancellable = true)
    private void foundry$slowerWear(int amount, ServerLevel level, ServerPlayer player, CallbackInfoReturnable<Integer> cir) {
        double skip = foundry.mc.FoodBuffs.wearSkip(player);
        int wear = cir.getReturnValueI();
        if (skip <= 0 || wear <= 0) return;
        int kept = 0;
        for (int i = 0; i < wear; i++) if (level.getRandom().nextDouble() >= skip) kept++;
        cir.setReturnValue(kept);
    }
}
