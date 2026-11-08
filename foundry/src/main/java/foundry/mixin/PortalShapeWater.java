package foundry.mixin;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.PortalShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Underwater nether portals, part one: the frame search counts water (source or flowing) as room inside the frame, as
 * it already counts air and fire. So an obsidian frame full of water is a frame the game will light.
 *
 * A lit portal is still only kept while every block inside is a portal block (the count in {@code isComplete} is of
 * portal blocks alone), so water never holds a broken portal open. Waterlogged blocks, kelp and seagrass still block
 * the frame, as they would on land. The exit portal the game builds on the far side has its own search
 * ({@code PortalForcer}), which this does not touch.
 */
@Mixin(PortalShape.class)
abstract class PortalShapeWater {

    @Inject(method = "isEmpty", at = @At("HEAD"), cancellable = true)
    private static void foundry$waterIsRoom(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (state.is(Blocks.WATER)) cir.setReturnValue(true);
    }
}
