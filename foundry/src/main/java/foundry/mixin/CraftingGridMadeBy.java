package foundry.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Signs crafted gear "Made by" as the crafting table or the 2 by 2 grid shows its result (MadeBy), so a shift click
 * signs every one it makes. It also empties the result of a recipe kept for one race (a race:* unlock_permission) for
 * anyone without that race. The crafter block does not come through here; CrafterLock keeps such recipes out of it.
 */
@Mixin(CraftingMenu.class)
abstract class CraftingGridMadeBy {
    @WrapOperation(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/ResultContainer;setItem(ILnet/minecraft/world/item/ItemStack;)V"))
    private static void foundry$madeBy(ResultContainer result, int slot, ItemStack stack, Operation<Void> original,
                                       @Local(argsOnly = true) Player player, @Local(argsOnly = true) CraftingContainer grid) {
        // a recipe kept for one race (Runesteel, the race weapons' starters) gives nothing to anyone else laid out by hand
        ItemStack allowed = foundry.mc.RecipeUnlocks.allowed(stack, player, grid);
        // a grid repair keeps a Kill Counter (KillCounter.carry)
        original.call(result, slot, allowed.isEmpty() ? allowed
                : foundry.mc.KillCounter.carry(foundry.mc.MadeBy.sign(allowed, player, grid.getItems()), grid.getItems()));
    }
}
