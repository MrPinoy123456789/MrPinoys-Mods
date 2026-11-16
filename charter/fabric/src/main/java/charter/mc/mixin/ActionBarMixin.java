package charter.mc.mixin;

import charter.mc.land.ClaimWand;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Notes when an action bar line goes to a player, so the claiming wand's own line waits its turn and never talks over the
 * combat tag, a duel or a capture. It only notes the time; it never changes or stops a message.
 */
@Mixin(ServerPlayer.class)
public abstract class ActionBarMixin {

    @Inject(method = "sendSystemMessage(Lnet/minecraft/network/chat/Component;Z)V", at = @At("HEAD"))
    private void charter$noteActionBar(Component message, boolean overlay, CallbackInfo ci) {
        if (overlay) ClaimWand.otherBar((ServerPlayer) (Object) this);
    }

    @Inject(method = "sendOverlayMessage(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    private void charter$noteOverlay(Component message, CallbackInfo ci) {
        ClaimWand.otherBar((ServerPlayer) (Object) this);
    }
}
