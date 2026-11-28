package charter.gametest.mixin;

import charter.gametest.MockPlayers;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Records every logged in mock player against the test that made it, so {@link MockPlayers} can log it out. */
@Mixin(GameTestHelper.class)
public abstract class GameTestHelperMockMixin {
    @Shadow
    @Final
    private GameTestInfo testInfo;

    @Inject(method = "makeMockServerPlayerInLevel", at = @At("RETURN"))
    private void charter$trackMock(CallbackInfoReturnable<ServerPlayer> cir) {
        MockPlayers.track(testInfo, cir.getReturnValue());
    }
}
