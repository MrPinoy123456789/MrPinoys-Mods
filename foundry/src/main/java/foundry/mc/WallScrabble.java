package foundry.mc;

import foundry.core.RaceTraits;
import foundry.core.WallKick;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Wall Scrabble, the Goblins' movement (the {@code scrabble} trait): press jump in the air beside a wall to kick up it.
 * Each kick is a server push, the same kind of packet a knockback sends, so it works on vanilla and Bedrock clients
 * alike. It keeps what speed they had across the ground, resets the fall and shows the kicks left on the action bar.
 * Holding sneak beside a wall stops the fall, and kicks come back while they hang there, so they can rest and climb on.
 */
public final class WallScrabble {
    private static final Map<UUID, WallKick> STATE = new HashMap<>();
    private static final java.util.Set<UUID> TAUGHT = new java.util.HashSet<>();
    /** How far past the player's body a wall still counts. */
    private static final double REACH = 0.35;

    private WallScrabble() {}

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RaceTraits.Scrabble scrabble = RaceTraitsRuntime.of(player.getUUID()).scrabble();
            if (scrabble == null) {
                STATE.remove(player.getUUID());
                continue;
            }
            WallKick state = STATE.computeIfAbsent(player.getUUID(), id -> new WallKick());
            if (TAUGHT.add(player.getUUID()) && !state.kicked()) {
                player.sendSystemMessage(Component.literal("Press jump in the air beside a wall to kick up it. Hold sneak there to cling and get kicks back.")
                        .withStyle(net.minecraft.ChatFormatting.GREEN));
            }
            boolean grounded = player.onGround() || player.isInWater() || player.isInLava() || player.isPassenger()
                    || player.getAbilities().flying || player.isFallFlying() || player.onClimbable() || !player.isAlive()
                    || player.isSpectator();
            if (state.tick(player.getLastClientInput().jump(), grounded, !grounded && byWall(player), now, scrabble)) {
                kick(player, scrabble);
                player.sendSystemMessage(Component.literal("Scrabble " + "●".repeat(state.left(scrabble))
                        + "○".repeat(scrabble.kicks() - state.left(scrabble))), true);
            } else if (!grounded && player.getLastClientInput().shift() && player.getKnownMovement().y <= 0 && byWall(player)) {
                hold(player);
                state.cling(now, scrabble);
                player.sendSystemMessage(Component.literal("Clinging " + "●".repeat(state.left(scrabble))
                        + "○".repeat(scrabble.kicks() - state.left(scrabble))), true);
            }
        }
    }

    /** True when something solid stands within reach of the player's sides. Public so a test can drive it. */
    public static boolean byWall(ServerPlayer player) {
        return !player.level().noBlockCollision(player, player.getBoundingBox().inflate(REACH, -0.1, REACH));
    }

    /**
     * One tick hanging on a wall: the push stops the fall, and a moment of Slow Falling (a client runs it itself, on
     * Bedrock too) stops the client dropping between pushes. Public so a test can drive it.
     */
    public static void hold(ServerPlayer player) {
        player.setDeltaMovement(Vec3.ZERO);
        player.syncVelocity = true;
        player.resetFallDistance();
        if (player.connection != null) player.connection.resetFlyingTicks();
        var slow = player.getEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING);
        if (slow == null || slow.getDuration() < 3) {
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING,
                    6, 0, false, false, false));
        }
    }

    /** One kick: up the wall, the fall forgotten. Public so a test can drive it. */
    public static void kick(ServerPlayer player, RaceTraits.Scrabble scrabble) {
        Vec3 v = player.getDeltaMovement();
        player.setDeltaMovement(v.x, scrabble.lift(), v.z);
        player.syncVelocity = true;
        player.resetFallDistance();
        if (player.connection != null) player.connection.resetFlyingTicks();
        var level = player.level();
        level.sendParticles(ParticleTypes.POOF, player.getX(), player.getY() + 0.2, player.getZ(), 4, 0.25, 0.1, 0.25, 0.01);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GRAVEL_STEP, SoundSource.PLAYERS, 0.9f, 1.3f);
    }

    /** Moves the gap between wall kicks on after a pause (FoundryCooldowns.shift). */
    static void shift(UUID player, long from, long ticks) {
        WallKick state = STATE.get(player);
        if (state != null) state.shift(from, ticks);
    }

    static void forget(UUID player) {
        STATE.remove(player);
        TAUGHT.remove(player);
    }

    static void clear() {
        STATE.clear();
        TAUGHT.clear();
    }
}
