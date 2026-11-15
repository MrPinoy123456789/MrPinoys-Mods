package foundry.api;

import java.util.UUID;

/**
 * Pushes a player's Foundry recharges back after a pause (owner, 2026-11-15, for Charter's duel "grace to rejoin": a
 * fight paused while a duellist reconnects must not recharge their weapon abilities for free).
 *
 * <p>Call {@link #shift} once, when the pause ends, with how long it really lasted. Every recharge that was still
 * running when the pause began then has as long left as it had then; one already ready before the pause stays ready.
 * Takes only JDK types, so another mod can call it by reflection.
 */
public final class FoundryCooldowns {
    private FoundryCooldowns() {}

    /**
     * Moves on by {@code ticks} every Foundry recharge {@code player} holds that was running {@code ticks} ago. Call it
     * at the end of the pause with the ticks actually paused (not at the start, not with the longest allowed pause), on
     * the server thread. Safe for an offline player (their item ability recharges are kept and move on) and a no-op for
     * an unknown id or {@code ticks <= 0}.
     */
    public static void shift(UUID player, long ticks) {
        foundry.mc.CooldownShift.shift(player, ticks);
    }
}
