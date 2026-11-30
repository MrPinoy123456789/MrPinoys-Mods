package chartercurrency.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A client sent back to configuration loses its scoreboard, so the stats sidebar forgets what it showed. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class StatsReconfigureMixin {

    @Inject(method = "switchToConfig", at = @At("HEAD"))
    private void chartercurrency$statsReconfigure(CallbackInfo ci) {
        chartercurrency.StatsSidebar.reconfiguring((ServerGamePacketListenerImpl) (Object) this);
    }
}
