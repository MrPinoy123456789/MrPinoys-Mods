package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No rocket boost on an elytra ({@link foundry.mc.RocketBan}): the use fails and the rocket stays in the hand. */
@Mixin(FireworkRocketItem.class)
public abstract class FireworkBoost {
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void foundry$noRocketOnElytra(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (player instanceof ServerPlayer p && foundry.mc.RocketBan.refuses(p)) cir.setReturnValue(InteractionResult.FAIL);
    }
}
