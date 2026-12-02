package foundry.mixin;

import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Kill Counter in the anvil's second slot (foundry.mc.KillCounter): a weapon in the first comes out counted, for one
 * level, taking one counter. Anything else with a counter there gives nothing, so the counter is never combined or used
 * up any other way. The Forge works the same anvil, so it applies counters too.
 */
@Mixin(AnvilMenu.class)
abstract class AnvilKillCounter {
    @Shadow @Final private DataSlot cost;
    @Shadow private int repairItemCountCost;

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void foundry$killCounter(CallbackInfo ci) {
        var inputs = ((ItemCombinerInputs) this).foundry$inputs();
        ItemStack second = inputs.getItem(AnvilMenu.ADDITIONAL_SLOT);
        if (!foundry.mc.KillCounter.isCounter(second)) return;
        ItemStack out = foundry.mc.KillCounter.applied(inputs.getItem(AnvilMenu.INPUT_SLOT));
        ((ItemCombinerInputs) this).foundry$result().setItem(0, out);
        cost.set(out.isEmpty() ? 0 : 1);
        repairItemCountCost = out.isEmpty() ? 0 : 1;
        ci.cancel();
    }

    /** Two counted weapons joined, or the counted one in the second slot: the result keeps the higher count. */
    @Inject(method = "createResult", at = @At("RETURN"))
    private void foundry$keepCount(CallbackInfo ci) {
        var inputs = ((ItemCombinerInputs) this).foundry$inputs();
        var results = ((ItemCombinerInputs) this).foundry$result();
        ItemStack result = results.getItem(0);
        if (result.isEmpty()) return;
        foundry.mc.KillCounter.carry(result, java.util.List.of(inputs.getItem(AnvilMenu.INPUT_SLOT), inputs.getItem(AnvilMenu.ADDITIONAL_SLOT)));
    }
}
