package foundry.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The Skarn's Longship ({@link foundry.mc.Longships}): a plain boat (two seats of its own) on which a crouching right
 * click opens the clicker's own hold ({@link foundry.mc.LongshipHold}; anyone not a Skarn is told it is a Skarn's). It
 * is in the boat's own interact, after every mod's entity use check (Charter's land), so the hold is refused wherever
 * using the boat would be. A lead or shears in hand pass through to vanilla, so a Longship still leashes and unleashes
 * as any boat does.
 */
@Mixin(AbstractBoat.class)
abstract class LongshipBoat {
    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void foundry$hold(Player player, InteractionHand hand, Vec3 location, CallbackInfoReturnable<InteractionResult> cir) {
        if (!(player instanceof ServerPlayer sp) || !player.isSecondaryUseActive()) return;
        var boat = (AbstractBoat) (Object) this;
        if (!foundry.mc.Longships.is(boat) || foundry.mc.Longships.isOld(boat)) return;
        var held = player.getItemInHand(hand);
        if (held.is(net.minecraft.world.item.Items.LEAD) || held.is(net.minecraft.world.item.Items.SHEARS)) return;
        foundry.mc.LongshipHold.open(sp, boat);
        cir.setReturnValue(InteractionResult.SUCCESS);
    }
}
