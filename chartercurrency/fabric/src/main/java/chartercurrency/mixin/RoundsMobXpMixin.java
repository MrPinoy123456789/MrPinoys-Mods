package chartercurrency.mixin;

import chartercurrency.RoundsHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Scholar's Round: a mob's XP doubles. Vanilla only drops it for a player's kill. A player's own death XP is not. */
@Mixin(LivingEntity.class)
public abstract class RoundsMobXpMixin {

    @Inject(method = "getExperienceReward", at = @At("RETURN"), cancellable = true)
    private void chartercurrency$scholar(ServerLevel level, Entity killer, CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof Player) return;
        int scale = RoundsHooks.xpScale(level);
        if (scale > 1) cir.setReturnValue(cir.getReturnValueI() * scale);
    }
}
