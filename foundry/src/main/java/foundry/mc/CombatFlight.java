package foundry.mc;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;

/**
 * Combat flight (owner, 2026-11-11, after complaints about endless flight in fights): a PvP hit, dealt or taken, stops a
 * flying race's wingbeats (the Fairies) and wing dash charges (the Fae, the Shel'dorian) coming back for
 * {@code combatBeatPauseSeconds} (race_traits.json, 15 by default). They can still glide and spend what they have. A
 * hit counts when one player hurts another, directly or with something they shot or threw; Foundry sees it itself, so
 * it needs no Charter.
 */
public final class CombatFlight {
    private CombatFlight() {}

    /** A hurt landed (the AFTER_DAMAGE event): when both sides are players, both have their refills paused. */
    public static void hurt(ServerPlayer victim, DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer attacker) || attacker == victim) return;
        pause(victim);
        pause(attacker);
    }

    /** Pauses this player's refills for the knob's seconds from now. Public for tests. */
    public static void pause(ServerPlayer player) {
        int seconds = RaceTraitsRuntime.traits().combatPauseSeconds();
        if (seconds <= 0) return;
        long until = player.level().getServer().getTickCount() + seconds * 20L;
        FairyFlight.pauseRefill(player.getUUID(), until);
        DoubleJump.pauseRefill(player.getUUID(), until);
    }
}
