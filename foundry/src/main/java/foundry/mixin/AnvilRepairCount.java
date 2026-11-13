package foundry.mixin;

import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How many repair materials an anvil's result takes (the Forge works it out on an anvil that is never opened). */
@Mixin(AnvilMenu.class)
public interface AnvilRepairCount {
    @Accessor("repairItemCountCost")
    int foundry$repairCount();
}
