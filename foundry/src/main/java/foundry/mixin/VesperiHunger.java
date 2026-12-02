package foundry.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Blood Hunger (foundry.mc.Vesperi): a Vesperi's hunger drains faster; natural healing is VesperiHealHunger. */
@Mixin(Player.class)
abstract class VesperiHunger {
    @ModifyVariable(method = "causeFoodExhaustion", at = @At("HEAD"), argsOnly = true)
    private float foundry$bloodHunger(float exhaustion) {
        return foundry.mc.Vesperi.drain((Player) (Object) this, exhaustion);
    }
}
