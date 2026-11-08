package charter.mc.mixin;

import charter.mc.land.Hazards;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Fire: a lightning bolt sets fire where it strikes and around it. On protected land it does so only when the player
 * whose Channeling trident called it may act there (Hazards.mayIgnite); a stranger's bolt, natural lightning and a
 * summoned bolt light nothing there. The strike itself (its damage, a charged creeper) is unchanged.
 */
@Mixin(LightningBolt.class)
public abstract class FireLightningMixin {

    @WrapOperation(method = "spawnFire", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean charter$guardLightningFire(ServerLevel level, BlockPos target, BlockState state, Operation<Boolean> original) {
        if (!Hazards.mayIgnite(level, target, (Entity) (Object) this)) return false;
        return original.call(level, target, state);
    }
}
