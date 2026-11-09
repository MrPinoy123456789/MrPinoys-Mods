package foundry.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Underwater nether portals, part two: flint and steel, a fire charge or a dispenser may "light" a block of water when
 * that water sits inside an obsidian frame the game would turn into a portal (with PortalShapeWater, a frame full of
 * water counts). Anywhere else water still refuses fire.
 *
 * The item then places its fire as it always does, and the fire's own placement fills the frame with portal blocks at
 * once, so no fire is ever left in the water. Keeping that vanilla path means every guard on it still applies: Charter
 * judges the clicked block and the lit block the same way as any flint and steel on that land.
 */
@Mixin(BaseFireBlock.class)
abstract class PortalLightUnderwater {

    @Shadow
    private static boolean isPortal(Level level, BlockPos pos, Direction forwardDirection) {
        throw new AssertionError();
    }

    @Inject(method = "canBePlacedAt", at = @At("HEAD"), cancellable = true)
    private static void foundry$lightInWater(Level level, BlockPos pos, Direction forwardDirection, CallbackInfoReturnable<Boolean> cir) {
        if (level.getBlockState(pos).is(Blocks.WATER)) cir.setReturnValue(isPortal(level, pos, forwardDirection));
    }
}
