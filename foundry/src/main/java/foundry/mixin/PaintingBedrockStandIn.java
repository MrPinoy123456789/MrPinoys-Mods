package foundry.mixin;

import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.painting.Painting;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A Bedrock player is shown a custom painting as a vanilla one of the same size (PaintingStandIns). */
@Mixin(ServerEntity.class)
abstract class PaintingBedrockStandIn {
    @Shadow @Final private Entity entity;

    @ModifyVariable(method = "sendPairingData", at = @At("HEAD"), argsOnly = true)
    private Consumer<Packet<ClientGamePacketListener>> foundry$standIn(Consumer<Packet<ClientGamePacketListener>> send, ServerPlayer player) {
        if (!(entity instanceof Painting) || !foundry.core.Floodgate.isBedrock(player.getUUID())) return send;
        var registries = player.level().registryAccess();
        return packet -> send.accept(foundry.mc.PaintingStandIns.forBedrock(packet, registries));
    }
}
