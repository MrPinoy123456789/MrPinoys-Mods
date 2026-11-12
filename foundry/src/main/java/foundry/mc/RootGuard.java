package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * Roots never chain into a kill (owner, 2026-11-11, with the Briarthorn Staff's longer root): an apply_effect with a
 * {@code root_guard} that lands on a player keeps any other root_guard effect off them until that many ticks after it
 * ends. The Bramble Burst's root and the Thornglaive's bloom share it, so the two cannot be stacked back to back on one
 * player. Mobs are never guarded.
 */
public final class RootGuard {
    private static final Map<UUID, Long> GUARDED_UNTIL = new HashMap<>();

    private RootGuard() {}

    /**
     * Whether a guarded root of {@code ticks} may land on this target now; when it may and the target is a player, the guard
     * starts and runs until {@code guard} ticks after the root ends.
     */
    public static boolean allow(LivingEntity target, int ticks, int guard) {
        if (guard <= 0 || !(target instanceof ServerPlayer p) || p.level().getServer() == null) return true;
        long now = p.level().getServer().getTickCount();
        Long until = GUARDED_UNTIL.get(p.getUUID());
        if (until != null && now < until) return false;
        GUARDED_UNTIL.put(p.getUUID(), now + ticks + guard);
        return true;
    }

    static void clear() {
        GUARDED_UNTIL.clear();
    }
}
