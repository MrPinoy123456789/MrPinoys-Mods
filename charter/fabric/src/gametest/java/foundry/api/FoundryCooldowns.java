package foundry.api;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A stand-in for Foundry's cooldown hook (Foundry 4b30f11e), so the duel's call to it can be tested without Foundry on
 * the class path. Records each call as "uuid:ticks".
 */
public final class FoundryCooldowns {

    public static final List<String> CALLS = new ArrayList<>();

    private FoundryCooldowns() {
    }

    public static void shift(UUID player, long ticks) {
        CALLS.add(player + ":" + ticks);
    }
}
