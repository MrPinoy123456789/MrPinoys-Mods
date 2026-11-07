package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Newcomer shield: a zombie hit by a shielded player calls no reinforcements, as on Normal. The only difficulty read in
 * {@code hurtServer} is the reinforcement check.
 */
@Mixin(Zombie.class)
public abstract class ShieldZombieMixin {

    @ModifyExpressionValue(method = "hurtServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldReinforcements(Difficulty world, @Local(argsOnly = true) DamageSource source) {
        return NewcomerShield.reinforcementDifficulty((Zombie) (Object) this, source, world);
    }
}
