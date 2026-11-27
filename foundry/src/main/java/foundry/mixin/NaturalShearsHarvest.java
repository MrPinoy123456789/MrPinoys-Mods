package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Natural Shears (the Drakari): a block that drops only for the right tool (a cobweb) counts their hand as shears, so it
 * drops at all; what it drops is then rolled with shears (NaturalShears).
 */
@Mixin(Player.class)
abstract class NaturalShearsHarvest {
    @Inject(method = "hasCorrectToolForDrops", at = @At("RETURN"), cancellable = true)
    private void foundry$shearsHarvest(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && (Object) this instanceof ServerPlayer player && foundry.mc.Hunting.shearsHarvest(player, state)) {
            cir.setReturnValue(true);
        }
    }
}
