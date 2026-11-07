package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Newcomer shield: a wither skull withers a shielded player for the Normal 10 seconds, not 40. */
@Mixin(WitherSkull.class)
public abstract class ShieldWitherSkullMixin {

    @ModifyExpressionValue(method = "onHitEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldWither(Difficulty world, @Local(argsOnly = true) EntityHitResult hit) {
        return NewcomerShield.difficultyFor(hit.getEntity(), world);
    }
}
