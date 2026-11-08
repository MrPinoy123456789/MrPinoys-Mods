package foundry.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The creeper's charged flag, so a command charge can be undone. */
@Mixin(Creeper.class)
public interface CreeperAccess {
    @Accessor("DATA_IS_POWERED")
    static EntityDataAccessor<Boolean> foundry$powered() {
        throw new AssertionError();
    }
}
