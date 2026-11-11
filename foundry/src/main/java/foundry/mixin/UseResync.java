package foundry.mixin;

import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * After a refused item use the hand slot is sent back, so a client that guessed the use went through (a Bedrock client
 * shows a rocket as spent at once) never shows a vanished item (live report, 2026-11-11). A refusal (FAIL) is resent for
 * everyone; a use that did nothing (PASS) only for Bedrock players, whose client guesses more. One small packet.
 */
@Mixin(ServerPlayerGameMode.class)
abstract class UseResync {
    @Inject(method = "useItem", at = @At("RETURN"))
    private void foundry$resync(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        InteractionResult result = cir.getReturnValue();
        boolean refused = result instanceof InteractionResult.Fail;
        boolean nothing = result instanceof InteractionResult.Pass && foundry.core.Floodgate.isBedrock(player.getUUID());
        if (!refused && !nothing) return;
        int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : Inventory.SLOT_OFFHAND;
        player.connection.send(new ClientboundSetPlayerInventoryPacket(slot, player.getItemInHand(hand).copy()));
    }
}
