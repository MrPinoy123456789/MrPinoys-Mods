package foundry.mixin;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A Bedrock Fairy's stand in elytra survives every inventory resync ({@link foundry.mc.Wings#keepStandIn}). Every send
 * ends in this one.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class StandInPackets {
    @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), argsOnly = true)
    private Packet<?> foundry$keepStandIn(Packet<?> packet, Packet<?> same, ChannelFutureListener listener) {
        if ((Object) this instanceof ServerGamePacketListenerImpl game) return foundry.mc.Wings.keepStandIn(game.player, packet);
        return packet;
    }
}
