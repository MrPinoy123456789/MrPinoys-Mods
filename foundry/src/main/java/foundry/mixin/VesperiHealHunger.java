package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Blood Hunger (foundry.mc.Vesperi) on natural healing, which adds its exhaustion straight to the food bar. */
@Mixin(FoodData.class)
abstract class VesperiHealHunger {
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;addExhaustion(F)V"))
    private void foundry$bloodHungerHeal(FoodData food, float exhaustion, ServerPlayer player) {
        food.addExhaustion(foundry.mc.Vesperi.drain(player, exhaustion));
    }
}
