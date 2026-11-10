package charter.mc.land;

import charter.mc.CharterServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * A double chest that straddles a border (built before chests stopped joining across one) is one container to a
 * hopper, so a hopper under the wild half would drain the kingdom's half too. No hopper or hopper cart pulls from or
 * pushes into such a chest. A double chest on one side of a border is untouched (review 2026-11-08 gap after H9).
 */
public final class SplitChests {

    private SplitChests() {
    }

    public static void register() {
        HopperGate.register(SplitChests::hopper);
    }

    static ItemStack hopper(Container source, Container destination, ItemStack stack, Direction face) {
        if (!CharterServer.running()) return null;
        return straddles(source, destination) || straddles(destination, source) ? stack : null;
    }

    /** Whether {@code chest} is a double chest across a border, found from the hopper or cart beside it. */
    static boolean straddles(Container chest, Container other) {
        if (!(chest instanceof CompoundContainer both)) return false;
        Level level;
        BlockPos at;
        if (other instanceof BlockEntity be) {
            level = be.getLevel();
            at = be.getBlockPos();
        } else if (other instanceof Entity e) {
            level = e.level();
            at = e.blockPosition();
        } else {
            return false;
        }
        if (level == null) return false;
        for (Direction d : Direction.values()) {
            BlockPos p = at.relative(d);
            BlockState state = level.getBlockState(p);
            if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) continue;
            if (!(level.getBlockEntity(p) instanceof Container half) || !both.contains(half)) continue;
            return !Protection.sameLand(level, p, ChestBlock.getConnectedBlockPos(p, state));
        }
        return false;
    }
}
