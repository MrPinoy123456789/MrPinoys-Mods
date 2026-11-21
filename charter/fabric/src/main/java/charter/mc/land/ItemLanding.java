package charter.mc.land;

import charter.mc.CharterServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.function.Supplier;

/**
 * An item that is not a block item but sets a block down anyway (Foundry's Singing Shell, a mod's furniture) lands on
 * the block beside the one clicked. The click is judged where it was aimed ({@link Guard}); this judges where the block
 * goes. While an item's own use on a block runs, any block it sets anywhere but the clicked block needs the right to
 * build there (the spawn rules included), or it is not set and the item is kept.
 *
 * <p>Judged at the moment a block is set, not from the click, so nothing else changes: a door or chest that takes the
 * click never reaches the item, and a tool that works on the clicked block (a hoe, an axe, a shovel, a brush, wax) sets
 * nothing beside it. Only the item's own first write is asked; the neighbour updates it causes are left alone.
 */
public final class ItemLanding {

    private ItemLanding() {
    }

    /** The use running now on the server thread, or null. */
    private static Scope current;

    private static final class Scope {
        final Thread thread = Thread.currentThread();
        final ServerPlayer player;
        final Level level;
        final BlockPos clicked;
        int depth;
        boolean told;

        Scope(ServerPlayer player, Level level, BlockPos clicked) {
            this.player = player;
            this.level = level;
            this.clicked = clicked;
        }
    }

    /** Around {@code ItemStack.useOn}: the item's use runs with its block writes judged. */
    public static InteractionResult around(UseOnContext context, Supplier<InteractionResult> original) {
        if (!(context.getPlayer() instanceof ServerPlayer player) || context.getLevel().isClientSide()
                || context.getItemInHand().getItem() instanceof BlockItem || !CharterServer.running() || current != null) {
            return original.get();
        }
        Scope scope = new Scope(player, context.getLevel(), context.getClickedPos());
        current = scope;
        try {
            return original.get();
        } finally {
            current = null;
        }
    }

    /** At the head of {@code Level.setBlock}: false when this write must not happen. Always paired with {@link #left}. */
    public static boolean refuses(Level level, BlockPos pos) {
        Scope s = current;
        if (s == null || s.thread != Thread.currentThread() || s.level != level) return false;
        if (s.depth++ > 0 || pos.equals(s.clicked)) return false;
        if (Protection.mayAct(s.player, level, pos)) return false;
        s.depth--;
        if (!s.told) {
            s.told = true;
            Protection.deny(s.player, level, pos);
        }
        return true;
    }

    /** At the end of a {@code Level.setBlock} that {@link #refuses} let through. */
    public static void left(Level level) {
        Scope s = current;
        if (s != null && s.thread == Thread.currentThread() && s.level == level && s.depth > 0) s.depth--;
    }
}
