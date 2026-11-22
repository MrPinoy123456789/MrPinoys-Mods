package foundry.mixin;

import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Message in a Bottle is written on the game's own writing screen (foundry.mc.Bottles): after a save lands on a
 * bottle its line is cleaned and filtered, and the screen's "Sign" never turns a bottle into a written book.
 */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class BottleWriting {
    @Shadow public ServerPlayer player;

    @Inject(method = "updateBookContents", at = @At("RETURN"))
    private void foundry$bottleWritten(List<FilteredText> pages, int slot, CallbackInfo ci) {
        foundry.mc.Bottles.written(player, player.getInventory().getItem(slot));
    }

    @Inject(method = "signBook", at = @At("HEAD"), cancellable = true)
    private void foundry$bottleNeverSigned(FilteredText title, List<FilteredText> pages, int slot, CallbackInfo ci) {
        if (foundry.mc.Bottles.isBottle(player.getInventory().getItem(slot))) ci.cancel();
    }
}
