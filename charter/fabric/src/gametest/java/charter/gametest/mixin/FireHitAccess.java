package charter.gametest.mixin;

import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets a fire gametest land a fireball on a block in the same tick, instead of hoping a flying one arrives. */
@Mixin(Projectile.class)
public interface FireHitAccess {
    @Invoker("onHitBlock")
    void charter$onHitBlock(BlockHitResult hit);
}
