package foundry.mixin;

import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The crafter block has no player to ask, so a Foundry recipe kept for one race (a race:* unlock_permission: Runesteel is
 * for Dwarves, owner 2026-11-17) never crafts in it. Recipes with another node (the War Drum) craft as before.
 */
@Mixin(CrafterBlock.class)
abstract class CrafterLock {
    @Inject(method = "getPotentialResults", at = @At("RETURN"), cancellable = true)
    private static void foundry$raceRecipes(ServerLevel level, CraftingInput input,
                                            CallbackInfoReturnable<Optional<RecipeHolder<CraftingRecipe>>> cir) {
        var found = cir.getReturnValue();
        if (found.isPresent() && foundry.mc.RecipeUnlocks.lockFor(found.get().id().identifier()) != null) {
            cir.setReturnValue(Optional.empty());
        }
    }
}
