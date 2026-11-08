package charter.gametest.mixin;

import net.minecraft.world.entity.LightningBolt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets a fire gametest ask a bolt to set its fire now, without the strike's damage or its random timing. */
@Mixin(LightningBolt.class)
public interface LightningFireAccess {
    @Invoker("spawnFire")
    void charter$spawnFire(int extraFires);
}
