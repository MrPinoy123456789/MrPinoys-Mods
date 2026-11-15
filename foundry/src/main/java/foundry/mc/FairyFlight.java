package foundry.mc;

import foundry.core.RaceTraits;
import foundry.core.WingFlight;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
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
 * Powered flight for the Fairies and, since 2026-11-11, the Fae (race_traits.json {@code flight}; rules in {@link WingFlight}): a takeoff leap from
 * the ground (sneak and jump) that springs them up and starts the glide at the top, and a few wingbeats while gliding
 * (jump) that lift them and push them on. Like the double jump, each is the server telling the player's own client its
 * new motion, so it needs no client mod; it does not touch the glide itself ({@link Wings} and the LivingEntityGlide
 * mixin). Sneak in the air does nothing; there is no folding. Beats left show on the action bar after each beat.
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
    /** Players who leapt and should start gliding at the top of the leap. */
    private static final Set<UUID> RISING = new HashSet<>();
    /**
     * The lowest height a leap or a wingbeat lifted each Fairy from this time in the air (owner, 2026-11-09). Wing height
     * is no mace smash: only the drop below it counts, as for the Fae ({@link DoubleJump#creditFall}).
     */
    private static final Map<UUID, Double> CLIMB_FROM = new HashMap<>();

    /** When each flier last leapt or beat their wings (the Thornglaive's ambush reads it). */
    private static final Map<UUID, Long> LAST_FLAP = new HashMap<>();

    private FairyFlight() {}

    /** True when this player leapt or beat their wings within {@code ticks} (the Thornglaive's ambush, as a wing dash). */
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
            // a leap leaves the ground a tick or two after it is sent, so the climb it starts is kept until it rises
            if ((onGround || player.isInWater()) && !RISING.contains(player.getUUID())) landed(player);
            // only looked at on a press while gliding: the beat that would launch a jump crit
            boolean low = input.jump() && player.isFallFlying() && nearGround(player, f.beatClearance());
            switch (state.tick(input.jump(), input.shift(), onGround, player.isFallFlying(), low, now, f)) {
                case LEAP -> leap(player, f);
                case BEAT -> beat(player, f, state.charges());
                case NONE -> { }
            }
            // glide from the top of the leap
            if (RISING.contains(player.getUUID()) && !player.onGround() && PlayerMotion.of(player).y <= 0.05) {
                RISING.remove(player.getUUID());
                if (!player.isFallFlying() && !player.isInWater()) player.startFallFlying();
            } else if (RISING.contains(player.getUUID()) && player.onGround() && state.leapWait(now) < f.leapCooldown() - 10) {
                RISING.remove(player.getUUID());
            }
        }
    }

    /**
     * True when ground or water is within {@code blocks} below the player's feet anywhere under their footprint, so a
     * wingbeat would only be a jump crit's second press (owner, 2026-11-14). 0 blocks is never near. Public so a test can
     * drive it.
     */
    public static boolean nearGround(ServerPlayer player, double blocks) {
        if (blocks <= 0) return false;
        var level = player.level();
        var box = player.getBoundingBox();
        double feet = box.minY;
        int x0 = net.minecraft.util.Mth.floor(box.minX), x1 = net.minecraft.util.Mth.floor(box.maxX - 1e-7);
        int z0 = net.minecraft.util.Mth.floor(box.minZ), z1 = net.minecraft.util.Mth.floor(box.maxZ - 1e-7);
        int top = net.minecraft.util.Mth.floor(feet), bottom = net.minecraft.util.Mth.floor(feet - blocks);
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = top; y >= bottom; y--) {
                    pos.set(x, y, z);
                    var state = level.getBlockState(pos);
                    double surface = Double.NEGATIVE_INFINITY;
                    if (!state.getFluidState().isEmpty()) surface = y + state.getFluidState().getHeight(level, pos);
                    var shape = state.getCollisionShape(level, pos);
                    if (!shape.isEmpty()) surface = Math.max(surface, y + shape.max(net.minecraft.core.Direction.Axis.Y));
                    if (surface != Double.NEGATIVE_INFINITY && feet - surface <= blocks) return true;
                }
            }
        }
        return false;
    }

    /** Springs a Fairy up from the ground; they start gliding at the top. Public so a test can drive it. */
    public static void leap(ServerPlayer player, RaceTraits.Flight f) {
        Hints.learn(player, foundry.core.HintBook.LEAP);
        climbedFrom(player);
        flapped(player);
        Vec3 v = PlayerMotion.of(player);
        player.setDeltaMovement(v.x, f.leap(), v.z);
        player.syncVelocity = true;
        player.resetFallDistance();
        RISING.add(player.getUUID());
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 0.2, player.getZ(), 12, 0.4, 0.1, 0.4, 0.05);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS,
                    0.6f, 1.6f);
        }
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
     * Wing height is no smash: as a Fairy holding a mace attacks, the fall is cut to the drop below the lowest point a leap
     * or wingbeat lifted them from this time in the air. A drop off a cliff or a wind charge still counts in full.
     */
    public static void creditFall(ServerPlayer player) {
        Double from = CLIMB_FROM.get(player.getUUID());
        if (from == null || !player.getMainHandItem().is(net.minecraft.world.item.Items.MACE)) return;
        player.fallDistance = Math.min(player.fallDistance, Math.max(0, from - player.getY()));
    }

    /** Moves the leap cooldown and the wingbeat refill on after a pause (FoundryCooldowns.shift). */
    static void shift(UUID player, long from, long ticks) {
        WingFlight state = STATE.get(player);
        if (state != null) state.shift(from, ticks);
    }

    static void forget(UUID player) {
        STATE.remove(player);
        RISING.remove(player);
        CLIMB_FROM.remove(player);
        LAST_FLAP.remove(player);
    }

    static void clear() {
        STATE.clear();
        RISING.clear();
        CLIMB_FROM.clear();
        LAST_FLAP.clear();
    }
}
