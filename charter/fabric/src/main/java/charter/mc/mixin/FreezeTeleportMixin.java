package charter.mc.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A move the server makes for a player (/tp, a portal, a cell, a push) goes through these two; the server's own
 * movement corrections and a player's walking never do, so a frozen player is held where staff or the world put them
 * and nowhere a modified client asks for (staff freeze, 2026-11-13, review fix).
 */
@Mixin(ServerPlayer.class)
public abstract class FreezeTeleportMixin {

    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;", at = @At("RETURN"))
    private void charter$frozenHeldWhereSent(TeleportTransition to, CallbackInfoReturnable<ServerPlayer> cir) {
        ServerPlayer moved = cir.getReturnValue();
        charter.mc.moderation.Freeze.movedByServer(moved != null ? moved : (ServerPlayer) (Object) this);
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("RETURN"))
    private void charter$frozenHeldWherePushed(double x, double y, double z, CallbackInfo ci) {
        charter.mc.moderation.Freeze.movedByServer((ServerPlayer) (Object) this);
    }
}
