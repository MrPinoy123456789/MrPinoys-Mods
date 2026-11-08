package foundry.mixin;

import foundry.mc.IncendiumRevival;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.commands.PlaceCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Incendium's Restless Nature grows its tree only clear of kingdom land (the whole tree, not just where it lands). */
@Mixin(PlaceCommand.class)
abstract class IncendiumPlaceGuard {
    @Inject(method = "placeFeature", at = @At("HEAD"), cancellable = true)
    private static void foundry$clearOfKingdoms(CommandSourceStack source, Holder<?> feature, BlockPos pos,
            CallbackInfoReturnable<Integer> cir) {
        if (IncendiumRevival.refusePlace(source.getLevel(), pos)) cir.setReturnValue(0);
    }
}
