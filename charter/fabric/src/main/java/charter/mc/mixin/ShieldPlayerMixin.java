package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Newcomer shield: a shielded player takes Normal mob damage (x1, not the Hard x1.5) on a Hard world. */
@Mixin(Player.class)
public abstract class ShieldPlayerMixin {

    @ModifyExpressionValue(method = "hurtServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldDamage(Difficulty world) {
        return NewcomerShield.difficultyFor((Player) (Object) this, world);
    }
}
