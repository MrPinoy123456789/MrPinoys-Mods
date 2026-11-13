package chartercurrency;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;

/** The door the mixins use into Kingdom Orders, which is package private. Never throws into the game. */
public final class OrdersHooks {

    private OrdersHooks() {}

    /**
     * A place the game accepted. Counted a moment later, and only if the block still stands: Charter can undo a
     * Nexus or war banner place after the original returned (owner-charter, 2026-11-12).
     */
    public static void placed(ServerPlayer player, Level level, BlockPos pos, BlockItem item) {
        Services s = Services.current;
        if (s == null || s.orders == null || !s.orders.enabled() || level.getServer() == null) return;
        BlockPos at = pos.immutable();
        level.getServer().execute(() -> {
            try {
                if (level.getBlockState(at).is(item.getBlock())) s.orders.placed(player, level, at, item);
            } catch (RuntimeException e) {
                CharterCurrencyMod.LOG.error("Kingdom Orders failed on a block place", e);
            }
        });
    }

    /** The spawn buyer key on the stack being placed, between the head and the return of the place. */
    private static String pendingBuyer;

    public static void buyerHead(net.minecraft.world.item.ItemStack stack) {
        pendingBuyer = SpawnTurnIns.kitKey(stack);
    }

    public static String takeBuyer() {
        String key = pendingBuyer;
        pendingBuyer = null;
        return key;
    }

    /** A kit chest placed: it becomes a working buyer a moment later, if it still stands and the placer is staff. */
    public static void buyerPlaced(ServerPlayer player, Level level, BlockPos pos, String key) {
        Services s = Services.current;
        if (s == null || s.turnIns == null || level.getServer() == null) return;
        BlockPos at = pos.immutable();
        level.getServer().execute(() -> {
            try {
                s.turnIns.placed(player, level, at, key);
            } catch (RuntimeException e) {
                CharterCurrencyMod.LOG.error("The spawn buyer failed on a chest place", e);
            }
        });
    }

    /** As {@link #placed}, at once, for tests. */
    static void placedNow(ServerPlayer player, Level level, BlockPos pos, BlockItem item) {
        Services s = Services.current;
        if (s != null && s.orders != null && level.getBlockState(pos).is(item.getBlock())) {
            s.orders.placed(player, level, pos, item);
        }
    }
}
