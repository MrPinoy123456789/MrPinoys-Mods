package foundry.mixin;

import net.minecraft.world.inventory.AnvilMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The anvil's own state the Forge reads and sets on an anvil that is never opened: how many repair materials its
 * result takes, and the name it is told the item has (set straight, so the anvil's name filter never runs).
 */
@Mixin(AnvilMenu.class)
public interface AnvilRepairCount {
    @Accessor("repairItemCountCost")
    int foundry$repairCount();

    @Accessor("itemName")
    void foundry$setItemName(String name);
}
