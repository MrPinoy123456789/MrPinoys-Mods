package charter.gametest.mixin;

import charter.gametest.MockPlayers;
import net.minecraft.gametest.framework.GameTestInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Logs out a test's mock players when it ends. {@code finish} is the one place both ends pass through: {@code succeed}
 * calls it, and a failure (an assertion, a thrown error, a timeout) sets the error that the next tick finishes on.
 */
@Mixin(GameTestInfo.class)
public abstract class GameTestInfoFinishMixin {
    @Inject(method = "finish", at = @At("HEAD"))
    private void charter$releaseMocks(CallbackInfo ci) {
        MockPlayers.release((GameTestInfo) (Object) this);
    }
}
