package chartercurrency.mixin;

import chartercurrency.CreativeCoinGuard;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refuses coin and Bank items a non-op creative client writes into a slot ({@link CreativeCoinGuard}), then sends the
 * real inventory back so the client shows what the server holds. Same hook as Foundry's guard for its served copies.
 */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class CreativeSlotMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleSetCreativeModeSlot", cancellable = true, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void chartercurrency$refuseForgedCoin(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (CreativeCoinGuard.refuses(player, packet.slotNum(), packet.itemStack())) {
            player.inventoryMenu.sendAllDataToRemote();
            ci.cancel();
        }
    }
}
