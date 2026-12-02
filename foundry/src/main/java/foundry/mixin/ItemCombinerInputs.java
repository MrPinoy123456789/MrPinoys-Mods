package foundry.mixin;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.ItemCombinerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An anvil's input container, so the Forge can lay its two inputs in without a result being worked out for each. */
@Mixin(ItemCombinerMenu.class)
public interface ItemCombinerInputs {
    @Accessor("inputSlots")
    Container foundry$inputs();

    @Accessor("resultSlots")
    net.minecraft.world.inventory.ResultContainer foundry$result();
}
