package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.bee.Bee;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Newcomer shield: a bee sting poisons a shielded player for the Normal 10 seconds, not 18. */
@Mixin(Bee.class)
public abstract class ShieldBeeMixin {

    @ModifyExpressionValue(method = "doHurtTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldSting(Difficulty world, @Local(argsOnly = true) Entity target) {
        return NewcomerShield.difficultyFor(target, world);
    }
}
