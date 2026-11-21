package foundry.mc;

import foundry.core.RaceTraits;
import foundry.core.WingFlight;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Powered flight for the Fairies and, since 2026-11-11, the Fae (race_traits.json {@code flight}; rules in {@link WingFlight}):
 * a crouch just before a jump arms the wings until they land; armed, a jump in the air opens the glide and every press
 * while gliding beats the wings (a lift and a push on). Unarmed, a jump in the air neither beats nor opens the glide
 * ({@link #mayOpen}, asked by the LivingEntityGlide mixin), so jump crits and hops stay on the ground. Each beat is the
 * server telling the player's own client its new motion, so it needs no client mod. There is no takeoff leap and no
 * folding. Beats left show on the action bar after each beat.
 */
public final class FairyFlight {
    private static final Map<UUID, WingFlight> STATE = new HashMap<>();

    /** True while this player's wingbeats come back slowly after a fight (for tests). */
    public static boolean refillSlowed(UUID player, long now) {
        WingFlight state = STATE.get(player);
        return state != null && state.refillSlowed(now);
    }

    /** This player's wingbeats come back at {@code speed} until {@code until} (CombatFlight). */
    public static void slowRefill(UUID player, long now, long until, double speed) {
        STATE.computeIfAbsent(player, id -> new WingFlight()).slowRefill(now, until, speed);
    }
    /**
     * The lowest height a wingbeat lifted each Fairy from this time in the air (owner, 2026-11-09). Wing height
     * is no mace smash: only the drop below it counts, as for the Fae ({@link DoubleJump#creditFall}).
     */
    private static final Map<UUID, Double> CLIMB_FROM = new HashMap<>();

    /** When each flier last beat their wings (the Thornglaive's ambush reads it). */
    private static final Map<UUID, Long> LAST_FLAP = new HashMap<>();

    private FairyFlight() {}

    /** True when this player beat their wings within {@code ticks} (the Thornglaive's ambush, as a wing dash). */
    public static boolean flappedWithin(ServerPlayer player, int ticks) {
        Long at = LAST_FLAP.get(player.getUUID());
        return at != null && player.level().getServer().getTickCount() - at <= ticks;
    }

    private static void flapped(ServerPlayer player) {
        LAST_FLAP.put(player.getUUID(), (long) player.level().getServer().getTickCount());
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RaceTraits.Flight f = RaceTraitsRuntime.of(player.getUUID()).flight();
            if (f == null || !player.isAlive() || player.isSpectator() || player.getAbilities().flying || player.isPassenger()) {
                if (f == null) forget(player.getUUID());
                continue;
            }
            WingFlight state = STATE.computeIfAbsent(player.getUUID(), id -> new WingFlight());
            var input = player.getLastClientInput();
            boolean onGround = player.onGround() && !player.isInWater();
            if (onGround || player.isInWater()) landed(player);
            if (player.isInWater()) state.disarm();
            if (Juggernaut.grounded(player)) {
                // the Juggernaut fights on foot: the wings never arm or beat (refills carry on as if the jump was let go)
                state.disarm();
                if (input.jump() && !onGround && !player.isInWater()) Juggernaut.tell(player, now);
                state.tick(false, false, onGround, player.isFallFlying(), now, f);
                continue;
            }
            boolean pressed = input.jump() && !state.jumpHeld();
            if (state.tick(input.jump(), input.shift(), onGround, player.isFallFlying(), now, f) == WingFlight.Act.BEAT) {
                beat(player, f, state.charges());
            } else if (pressed && !onGround) {
                // an armed jump in the air the client could not turn into a glide (its wings were shown no glider a
                // moment ago): the server opens them itself (GliderView)
                GliderView.openIfBeaten(player, now);
            }
        }
    }

    /**
     * True when this player may open a glide now: anyone without flight (the elytra rules decide), or a flier whose wings
     * are armed by a crouch just before (owner, 2026-11-15). Unarmed, a Fae or Fairy's jump in the air opens nothing, so
     * a jump crit or a hop never takes off. Only the start of a glide asks; a glide under way is never stopped here.
     */
    public static boolean mayOpen(ServerPlayer player) {
        if (Bola.shut(player) || Juggernaut.grounded(player)) return false;
        RaceTraits.Flight f = RaceTraitsRuntime.of(player.getUUID()).flight();
        if (f == null || f.armTicks() <= 0) return true;
        WingFlight state = STATE.get(player.getUUID());
        return state != null && state.mayOpen(player.level().getServer().getTickCount(), f);
    }

    /** True while this flier's wings are armed (for tests); false for anyone without flight. */
    public static boolean armed(ServerPlayer player) {
        RaceTraits.Flight f = RaceTraitsRuntime.of(player.getUUID()).flight();
        WingFlight state = STATE.get(player.getUUID());
        return f != null && state != null && state.armed(f);
    }

    /** Beats a gliding Fairy's wings: a lift and a push the way they look. Public so a test can drive it. */
    public static void beat(ServerPlayer player, RaceTraits.Flight f, int left) {
        climbedFrom(player);
        flapped(player);
        Vec3 v = PlayerMotion.of(player);
        Vec3 look = player.getLookAngle();
        double[] after = WingFlight.beat(v.x, v.y, v.z, look.x, look.z, f, f.maxSpeed());
        player.setDeltaMovement(after[0], after[1], after[2]);
        player.syncVelocity = true;
        player.resetFallDistance();
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 0.8, player.getZ(), 8, 0.5, 0.2, 0.5, 0.03);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS,
                    0.7f, 1.8f);
        }
        player.sendSystemMessage(Component.literal("Wingbeats " + "●".repeat(left) + "○".repeat(Math.max(0, f.beats() - left))), true);
    }

    /** This Fairy's wing state, made the first time it is asked for; null for anyone without flight. */
    private static WingFlight stateOf(ServerPlayer player) {
        RaceTraits.Flight f = RaceTraitsRuntime.of(player.getUUID()).flight();
        return f == null ? null : STATE.computeIfAbsent(player.getUUID(), id -> new WingFlight());
    }

    /** Gives a Fairy back {@code n} wingbeats (the Glimmerlance), showing the beats left. True when they are a Fairy. */
    public static boolean refund(ServerPlayer player, int n) {
        WingFlight state = stateOf(player);
        if (state == null) return false;
        RaceTraits.Flight f = RaceTraitsRuntime.of(player.getUUID()).flight();
        state.refund(n, f);
        player.sendSystemMessage(Component.literal("Wingbeats " + "●".repeat(state.charges())
                + "○".repeat(Math.max(0, f.beats() - state.charges()))), true);
        return true;
    }

    /** Takes a wingbeat from a Fairy (a Quake Maul's shockwave). True when one was taken. */
    public static boolean spend(ServerPlayer player) {
        WingFlight state = stateOf(player);
        return state != null && state.spend(player.level().getServer().getTickCount(), RaceTraitsRuntime.of(player.getUUID()).flight());
    }

    /** Wingbeats a Fairy has left, or -1 for anyone without flight (for tests). */
    public static int beatsLeft(ServerPlayer player) {
        WingFlight state = stateOf(player);
        return state == null ? -1 : state.charges();
    }

    /** A push up that is not a smash: notes the climb, as a beat does (the Glimmerlance's pop). */
    public static void lifted(ServerPlayer player) {
        if (RaceTraitsRuntime.of(player.getUUID()).flight() != null) climbedFrom(player);
    }

    private static void climbedFrom(ServerPlayer player) {
        CLIMB_FROM.merge(player.getUUID(), player.getY(), Math::min);
    }

    /** On the ground or in water the wing climb is forgotten, so the next fall counts in full. Public so a test can drive it. */
    public static void landed(ServerPlayer player) {
        CLIMB_FROM.remove(player.getUUID());
    }

    /**
     * Wing height is no smash: as a Fairy holding a mace attacks, the fall is cut to the drop below the lowest point a
     * wingbeat lifted them from this time in the air. A drop off a cliff or a wind charge still counts in full.
     */
    public static void creditFall(ServerPlayer player) {
        Double from = CLIMB_FROM.get(player.getUUID());
        if (from == null || !player.getMainHandItem().is(net.minecraft.world.item.Items.MACE)) return;
        player.fallDistance = Math.min(player.fallDistance, Math.max(0, from - player.getY()));
    }

    /** Moves the wingbeat refill on after a pause (FoundryCooldowns.shift). */
    static void shift(UUID player, long from, long ticks) {
        WingFlight state = STATE.get(player);
        if (state != null) state.shift(from, ticks);
    }

    static void forget(UUID player) {
        STATE.remove(player);
        CLIMB_FROM.remove(player);
        LAST_FLAP.remove(player);
    }

    static void clear() {
        STATE.clear();
        CLIMB_FROM.clear();
        LAST_FLAP.clear();
    }
}
