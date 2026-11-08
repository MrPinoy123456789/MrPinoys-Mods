package charter.mc.mixin;

import charter.mc.land.Hazards;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fire: a small fireball that lands sets a fire with no event and asks only whether a mob shot it. On protected land
 * the fire is set only when a permitted player is behind the fireball (Hazards.mayIgnite): a dispenser's fire charge,
 * a blaze, or a modded bow's summoned, ownerless fireball (Incendium's Trailblazer) lights nothing there.
 */
@Mixin(SmallFireball.class)
public abstract class FireSmallFireballMixin {

    @WrapOperation(method = "onHitBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean charter$guardFireballFire(Level level, BlockPos target, BlockState state, Operation<Boolean> original) {
        if (!Hazards.mayIgnite(level, target, (Entity) (Object) this)) return false;
        return original.call(level, target, state);
    }
}
