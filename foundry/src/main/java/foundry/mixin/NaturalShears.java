package foundry.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Natural Shears (the Drakari): a block that gives itself only to shears drops as if sheared ({@link foundry.mc.Hunting#shears}). */
@Mixin(Block.class)
abstract class NaturalShears {
    @ModifyVariable(method = "playerDestroy", at = @At("HEAD"), argsOnly = true)
    private ItemStack foundry$shears(ItemStack tool, ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state, BlockEntity be) {
        return foundry.mc.Hunting.shears(level, player, pos, state, be, tool);
    }
}
