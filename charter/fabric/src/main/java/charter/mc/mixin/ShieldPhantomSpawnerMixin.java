package charter.mc.mixin;

import charter.mc.NewcomerShield;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Newcomer shield: phantoms come for a shielded player in groups of at most 3, as on Normal (Hard: up to 4). */
@Mixin(PhantomSpawner.class)
public abstract class ShieldPhantomSpawnerMixin {

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/DifficultyInstance;getDifficulty()Lnet/minecraft/world/Difficulty;"))
    private Difficulty charter$shieldPhantoms(Difficulty world, @Local ServerPlayer player) {
        return NewcomerShield.difficultyFor(player, world);
    }
}
