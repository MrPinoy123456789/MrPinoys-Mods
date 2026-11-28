package charter.mc.mixin;

import charter.mc.CharterServer;
import charter.mc.land.GuestActs;
import charter.mc.land.Guard;
import charter.mc.land.Protection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reeling in pulls whatever the hook caught. The hook deals no damage, so no damage check saw it, and a stranger could
 * drag a kingdom's villagers, horses, pets, armour stands and dropped items over its wall (review 2026-11-08, H10). The
 * pull now needs the same right as using that entity where it stands. Players and hostile mobs stay fair game.
 */
@Mixin(FishingHook.class)
public abstract class FishingHookMixin {

    @Inject(method = "pullEntity", at = @At("HEAD"), cancellable = true)
    private void charter$guardPull(Entity entity, CallbackInfo ci) {
        if (!CharterServer.running()) return;
        if (!(((FishingHook) (Object) this).getPlayerOwner() instanceof ServerPlayer angler)) return;
        // Reeling a duellist out of the pit would lose them the duel; only their opponent may pull them.
        if (charter.mc.duel.Duels.pullRefused(entity, angler)) {
            ci.cancel();
            return;
        }
        if (!Guard.isProtectedKind(entity)) return;
        // Protection dropped: an outsider reels nothing off the kingdom's land.
        if (Protection.outsiderOnDroppedLand(angler, entity.level(), entity.blockPosition())) {
            ci.cancel();
            return;
        }
        if (!Protection.mayAct(angler, entity.level(), entity.blockPosition(), GuestActs.toUseEntity(entity))) ci.cancel();
    }
}
