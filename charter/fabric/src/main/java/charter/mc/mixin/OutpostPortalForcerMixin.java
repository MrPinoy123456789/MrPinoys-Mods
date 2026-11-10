package charter.mc.mixin;

import charter.mc.season.SeasonWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * The outpost season: no nether portal links into an outpost plot. A portal found inside one is not used, and no new
 * frame is built in or within 16 blocks of one. With nowhere else to come out, the trip does not happen.
 */
@Mixin(PortalForcer.class)
public abstract class OutpostPortalForcerMixin {

    @Shadow @Final private ServerLevel level;

    @Inject(method = "findClosestPortalPosition", at = @At("RETURN"), cancellable = true)
    private void charter$noPortalOutOfAPlot(BlockPos pos, boolean toNether, WorldBorder border, CallbackInfoReturnable<Optional<BlockPos>> cir) {
        Optional<BlockPos> found = cir.getReturnValue();
        if (found != null && found.isPresent() && SeasonWorld.portalBarred(level, found.get(), 0)) cir.setReturnValue(Optional.empty());
    }

    @Inject(method = "createPortal", at = @At("HEAD"), cancellable = true)
    private void charter$noPortalInAPlot(BlockPos pos, Direction.Axis axis, CallbackInfoReturnable<Optional<BlockUtil.FoundRectangle>> cir) {
        if (SeasonWorld.portalBarred(level, pos, 16)) cir.setReturnValue(Optional.empty());
    }
}
