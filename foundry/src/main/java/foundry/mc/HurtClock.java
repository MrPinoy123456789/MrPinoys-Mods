package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.level.ServerPlayer;

/**
 * When each player last took damage, for the {@code hurt_within} condition (the Climbing Hook will not fire in a fight).
 * Fed by Fabric's after damage event; a hit a shield took whole does not count. Held in memory, server thread only.
 */
public final class HurtClock {
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private HurtClock() {}

    static void register() {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer p && (taken > 0 || base > 0 && !blocked)) LAST.put(p.getUUID(), (long) p.level().getServer().getTickCount());
        });
    }

    /** The server tick this player last took damage, or -1 for not since they joined. */
    public static long last(ServerPlayer player) {
        return LAST.getOrDefault(player.getUUID(), -1L);
    }

    static void forget(UUID player) {
        LAST.remove(player);
    }

    static void clear() {
        LAST.clear();
    }
}
