package foundry.mixin;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A horse's (donkey's, mule's, llama's) saddle bag, so the elytra purge can empty elytras out of it. */
@Mixin(AbstractHorse.class)
public interface HorseInventoryAccess {
    @Accessor("inventory")
    SimpleContainer foundry$inventory();

    /** Rebuilds the bag at the size the horse has now (tests: a donkey given a chest). */
    @Invoker("createInventory")
    void foundry$createInventory();
}
