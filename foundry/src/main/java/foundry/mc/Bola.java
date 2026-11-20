package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The bola (owner, 2026-11-20: "build the bola but as a consumable, it also slows", then "all defaults"): a thrown hit
 * shuts a player's wings for a few seconds. While shut no glide opens and a glide under way stops (an elytra, and the
 * Fairy and Fae wings, which are real elytras), so rockets do nothing either; no wingbeat, wing dash or double jump
 * fires. The hooks: the LivingEntityGlide mixin (canGlide), {@link FairyFlight#mayOpen} (the server opened glide) and
 * DoubleJump.tick. They drop with no Slow Falling. Once the wings open again they cannot be shut for a while, so nobody
 * is chain grounded; a bola in that window still slows and hurts. Kept over a relog, so logging out is no way round it.
 */
public final class Bola {
    /** The tick each player's wings open again. */
    private static final Map<UUID, Long> SHUT_UNTIL = new HashMap<>();
    /** The tick each player's wings may be shut again. */
    private static final Map<UUID, Long> IMMUNE_UNTIL = new HashMap<>();

    private Bola() {}

    private static long now(ServerPlayer player) {
        return player.level().getServer().getTickCount();
    }

    /** True while this player's wings are shut. */
    public static boolean shut(ServerPlayer player) {
        Long until = SHUT_UNTIL.get(player.getUUID());
        if (until == null) return false;
        if (now(player) < until) return true;
        SHUT_UNTIL.remove(player.getUUID());
        return false;
    }

    /** True while this player's wings cannot be shut again (for tests). */
    public static boolean immune(ServerPlayer player) {
        Long until = IMMUNE_UNTIL.get(player.getUUID());
        return until != null && now(player) < until;
    }

    /**
     * Shuts this player's wings for {@code ticks}, then keeps them from being shut again for {@code immuneTicks} after
     * that. False when they are already shut or still in that window.
     */
    public static boolean shutWings(ServerPlayer player, int ticks, int immuneTicks) {
        long now = now(player);
        Long immuneUntil = IMMUNE_UNTIL.get(player.getUUID());
        if (immuneUntil != null && now < immuneUntil) return false;
        SHUT_UNTIL.put(player.getUUID(), now + ticks);
        IMMUNE_UNTIL.put(player.getUUID(), now + ticks + immuneTicks);
        if (player.isFallFlying()) player.stopFallFlying();
        DoubleJump.slowFall(player, false);
        player.sendSystemMessage(Component.literal("Wings shut " + (ticks / 20) + "s")
                .withStyle(net.minecraft.ChatFormatting.RED), true);
        return true;
    }

    static void clear() {
        SHUT_UNTIL.clear();
        IMMUNE_UNTIL.clear();
    }
}
