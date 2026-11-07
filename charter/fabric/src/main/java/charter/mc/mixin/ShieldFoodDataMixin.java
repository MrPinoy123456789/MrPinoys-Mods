package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Newcomer shield: starvation stops at half a heart for a shielded player, as on Normal. */
@Mixin(FoodData.class)
public abstract class ShieldFoodDataMixin {

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldStarvation(Difficulty world, @Local(argsOnly = true) ServerPlayer player) {
        return NewcomerShield.difficultyFor(player, world);
    }
}
