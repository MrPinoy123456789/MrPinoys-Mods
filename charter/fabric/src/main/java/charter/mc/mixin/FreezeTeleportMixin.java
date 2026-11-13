package charter.mc.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/**
 * Every move the server makes for a player (a /tp, a portal, a cell, a push) ends in this teleport; a player's own
 * walking never does. A frozen player moved this way is held where they land (staff freeze, 2026-11-13).
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FreezeTeleportMixin {

    @Shadow
    public ServerPlayer player;

    @Inject(method = "teleport(Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;)V", at = @At("TAIL"))
    private void charter$frozenHeldWhereMoved(PositionMoveRotation to, Set<Relative> relatives, CallbackInfo ci) {
        charter.mc.moderation.Freeze.movedByServer(player);
    }
}
