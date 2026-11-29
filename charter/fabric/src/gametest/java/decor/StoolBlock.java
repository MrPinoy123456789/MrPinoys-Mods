package decor;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gametest stand-in for Decor's bar stool, with the class name Charter knows it by (GuestActs.furnitureUse), so the
 * tests need no Decor jar. A right click counts as sitting down. Never in the shipped jar.
 */
public class StoolBlock extends Block {
    public static final AtomicInteger SITS = new AtomicInteger();

    public StoolBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        SITS.incrementAndGet();
        return InteractionResult.SUCCESS;
    }
}
