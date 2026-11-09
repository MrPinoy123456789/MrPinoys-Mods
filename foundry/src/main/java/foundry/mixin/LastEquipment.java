package foundry.mixin;

import java.util.Map;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The items a living thing's attributes were last taken from. Vanilla only refreshes them each tick, so for the rest of
 * a tick in which a player swapped items, their attack still uses the old item's damage (GreatswordSwap).
 */
@Mixin(LivingEntity.class)
public interface LastEquipment {
    @Accessor("lastEquipmentItems")
    Map<EquipmentSlot, ItemStack> foundry$lastEquipment();
}
