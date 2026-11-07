package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.spider.CaveSpider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Newcomer shield: a cave spider poisons a shielded player for the Normal 7 seconds, not 15. */
@Mixin(CaveSpider.class)
public abstract class ShieldCaveSpiderMixin {

    @ModifyExpressionValue(method = "doHurtTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldPoison(Difficulty world, @Local(argsOnly = true) Entity target) {
        return NewcomerShield.difficultyFor(target, world);
    }
}
