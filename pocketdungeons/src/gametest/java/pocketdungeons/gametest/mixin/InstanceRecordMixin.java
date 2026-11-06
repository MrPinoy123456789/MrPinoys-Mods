package pocketdungeons.gametest.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pocketdungeons.gametest.TestSlots;

/** Every record claims its slot; see {@link TestSlots}. */
@Mixin(targets = "pocketdungeons.InstanceRecord")
public abstract class InstanceRecordMixin {
    @Shadow
    @Final
    int slot;

    @Inject(method = "<init>*", at = @At("RETURN"))
    private void pocketdungeons$claimSlot(CallbackInfo ci) {
        TestSlots.claim(slot);
    }
}
