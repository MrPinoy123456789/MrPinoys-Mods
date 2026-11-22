package foundry.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.SlotDisplay;

/**
 * Live incident (2026-11-22, Foundry 9d295883): the Message in a Bottle's recipe made 2 of an item that now stacks to 1.
 * Sending a Merfolk player their recipe book on join, Polymer builds each result from its template; 26.3's
 * ItemStackTemplate.create() refuses a count above the item's stack size and gives an empty stack, Polymer's
 * fromNonEmptyStack throws, the packet fails to encode, and the player is kicked on every join. This builds every
 * Foundry recipe's result exactly as that packet does, so no such recipe can ship again.
 */
public final class RecipeDisplayGameTest {
    @GameTest
    public void everyFoundryRecipeResultBuildsAsTheRecipeBookSendsIt(GameTestHelper helper) {
        var recipes = helper.getLevel().getServer().getRecipeManager().getRecipes();
        int checked = 0;
        StringBuilder bad = new StringBuilder();
        for (var holder : recipes) {
            String id = holder.id().identifier().toString();
            if (!id.startsWith("kingdoms:") && !id.startsWith("foundry:")) continue;
            for (var display : holder.value().display()) {
                if (display.result() instanceof SlotDisplay.ItemStackSlotDisplay stackDisplay) {
                    ItemStack made = stackDisplay.stack().create();
                    checked++;
                    if (made.isEmpty()) bad.append(id).append(" (").append(stackDisplay.stack()).append(") ");
                }
            }
        }
        helper.assertTrue(checked >= 60, "too few Foundry recipes checked: " + checked);
        helper.assertTrue(bad.isEmpty(), "recipe results the recipe book cannot send (count above stack size?): " + bad);
        helper.succeed();
    }
}
