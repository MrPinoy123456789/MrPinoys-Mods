package foundry.mc;

import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** Every Foundry recharge one player holds, moved on after a pause (the store behind foundry.api.FoundryCooldowns). */
public final class CooldownShift {
    private static volatile MinecraftServer server;

    private CooldownShift() {}

    static void started(MinecraftServer s) {
        server = s;
    }

    static void stopped() {
        server = null;
    }

    /**
     * Moves on by {@code ticks} every recharge {@code player} holds that was still running {@code ticks} ago, when the
     * pause began. Item abilities, race moves, the ability bar's ready chime and Sticky Fingers. A no-op with no server,
     * for an unknown id, or for {@code ticks <= 0}. Server thread only.
     */
    public static void shift(UUID player, long ticks) {
        MinecraftServer s = server;
        if (player == null || ticks <= 0 || s == null) return;
        long from = s.getTickCount() - ticks;
        MechanicHost.shiftCooldowns(player, from, ticks);
        AbilityBar.shift(player, from, ticks);
        ArmsRuntime.shift(player, from, ticks);
        DoubleJump.shift(player, from, ticks);
        FairyFlight.shift(player, from, ticks);
        SwimDash.shift(player, from, ticks);
        HumanSlide.shift(player, from, ticks);
        WallScrabble.shift(player, from, ticks);
    }
}
