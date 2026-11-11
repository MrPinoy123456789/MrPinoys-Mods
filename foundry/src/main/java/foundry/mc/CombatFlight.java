package foundry.mc;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;

/**
 * Combat flight (owner, 2026-11-11, after complaints about endless flight in fights): a PvP hit, dealt or taken, slows a
 * flying race's wingbeats (the Fairies, the Fae) and wing dash charges (the Shel'dorian) coming back, to
 * {@code combatRechargeMultiplier} of the usual speed (0.5, half) for {@code combatBeatPauseSeconds} (15), one at a time
 * even on landing (race_traits.json). It began as a full stop; the owner asked for a slow recharge instead the same day.
 * They can still glide and spend what they have. A hit counts when one player hurts another, directly or with something
 * they shot or threw; Foundry sees it itself, so it needs no Charter.
 */
public final class CombatFlight {
    /** The tick of each player's last PvP hit, dealt or taken (the rocket limit reads it); kept over a relog, so logging out is no way round it. */
    private static final java.util.Map<java.util.UUID, Long> LAST_HIT = new java.util.HashMap<>();

    private CombatFlight() {}

    /** True when this player dealt or took a PvP hit within the last {@code ticks}. */
    public static boolean hitWithin(ServerPlayer player, long ticks) {
        Long at = LAST_HIT.get(player.getUUID());
        return at != null && player.level().getServer().getTickCount() - at < ticks;
    }

    /** Ticks since this player's last PvP hit, or Long.MAX_VALUE for none. */
    public static long sinceHit(ServerPlayer player) {
        Long at = LAST_HIT.get(player.getUUID());
        return at == null ? Long.MAX_VALUE : player.level().getServer().getTickCount() - at;
    }

    /** Counts a PvP hit for this player now. Public for tests. */
    public static void fought(ServerPlayer player) {
        LAST_HIT.put(player.getUUID(), (long) player.level().getServer().getTickCount());
    }

    static void clear() {
        LAST_HIT.clear();
    }

    /** A hurt landed (the AFTER_DAMAGE event): when both sides are players, both have their refills slowed. */
    public static void hurt(ServerPlayer victim, DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer attacker) || attacker == victim) return;
        fought(victim);
        fought(attacker);
        // a Glamoured Fae who strikes a player is seen (the staff's cloak is an escape, not an ambush)
        ArmourCloak.attacked(attacker);
        slow(victim);
        slow(attacker);
    }

    /** Slows this player's refills for the knob's seconds from now. Public for tests. */
    public static void slow(ServerPlayer player) {
        var traits = RaceTraitsRuntime.traits();
        int seconds = traits.combatPauseSeconds();
        if (seconds <= 0 || traits.combatRechargeMultiplier() >= 1) return;
        long now = player.level().getServer().getTickCount();
        long until = now + seconds * 20L;
        FairyFlight.slowRefill(player.getUUID(), now, until, traits.combatRechargeMultiplier());
        DoubleJump.slowRefill(player.getUUID(), now, until, traits.combatRechargeMultiplier());
    }
}
