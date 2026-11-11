package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hearty (a farming race): crop foods fill a share more saturation ({@link foundry.mc.Farming#heartyBonus}). */
@Mixin(FoodProperties.class)
abstract class HeartyFood {
    @Inject(method = "onConsume", at = @At("TAIL"))
    private void foundry$hearty(Level level, LivingEntity user, ItemStack stack, Consumable consumable, CallbackInfo ci) {
        if (!(user instanceof ServerPlayer player)) return;
        float bonus = foundry.mc.Farming.heartyBonus(player, stack, ((FoodProperties) (Object) this).saturation());
        if (bonus <= 0) return;
        var food = player.getFoodData();
        // vanilla never lets saturation pass the food level
        food.setSaturation(Math.min(food.getFoodLevel(), food.getSaturationLevel() + bonus));
    }
}
