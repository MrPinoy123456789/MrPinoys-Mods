package foundry.mixin;

import foundry.mc.ShoalConch;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A fish in a Shoal Conch's shoal keeps its own swimming paused: the game turns a mob's MOVE goals back on every few
 * ticks (updateControlFlags), so they are switched off again right after, for as long as the fish is in the shoal. Held
 * in memory only; the fish swims on its own the moment it leaves the shoal.
 */
@Mixin(Mob.class)
abstract class ShoalSwim {
    @Shadow @Final protected GoalSelector goalSelector;

    @Inject(method = "updateControlFlags", at = @At("TAIL"))
    private void foundry$shoalSwim(CallbackInfo ci) {
        if ((Object) this instanceof AbstractFish fish && ShoalConch.inShoal(fish)) goalSelector.disableControlFlag(Goal.Flag.MOVE);
    }
}
