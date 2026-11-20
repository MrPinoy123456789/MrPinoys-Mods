package foundry.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Trail Rations (foundry.mc.FoodBuffs): while the buff lasts, each bit of hunger counts for less. */
@Mixin(Player.class)
abstract class FoodBuffHunger {
    @ModifyVariable(method = "causeFoodExhaustion", at = @At("HEAD"), argsOnly = true)
    private float foundry$slowerHunger(float exhaustion) {
        return exhaustion * foundry.mc.FoodBuffs.hungerScale((Player) (Object) this);
    }
}
