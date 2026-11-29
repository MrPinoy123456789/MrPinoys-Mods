package foundry.mc;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gametest stand-in for Foundry's furniture block, with the class name Charter knows it by (GuestActs.furnitureUse), so
 * the tests need no Foundry jar. A right click counts as a station's on_use. Never in the shipped jar.
 */
public class FurnitureBlock extends Block {
    public static final AtomicInteger USES = new AtomicInteger();

    public FurnitureBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        USES.incrementAndGet();
        return InteractionResult.SUCCESS;
    }
}
