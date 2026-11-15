package foundry.mc;

import foundry.core.Momentum;
import foundry.core.mechanics.Step;
import foundry.core.mechanics.Trigger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Water momentum for the items with a {@code crash} action (the Tidebreaker; rules in {@link Momentum}). Each tick it
 * samples how far each player holding one has moved while wet; the next melee blow takes it as a bonus through
 * {@link FoundryItem#getAttackDamageBonus}, the hook a mace uses, so armour, Breach and a critical judge it as they judge
 * a smash. Only players with such an item in the main hand are tracked. Server thread only.
 */
public final class Tidewater {
    private static final Map<UUID, Momentum> MOMENTUM = new HashMap<>();
    private static final Map<UUID, Vec3> LAST = new HashMap<>();
    /** The crash the blow of this tick carried: its bonus and its momentum, read by the crashed condition and crash action. */
    private record Crash(long tick, double bonus, double blocks) {}
    private static final Map<UUID, Crash> CRASHED = new HashMap<>();

    private Tidewater() {}

    static void register() {
        // a blow from someone resets it; a fall onto the shore or a cactus does not (a riptide landing must still crash)
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer p && taken > 0 && source.getEntity() != null && source.getEntity() != p) reset(p);
        });
    }

    /** The crash action of the item in the player's main hand, or null when it has none. */
    static Step crashOf(ItemStack held) {
        if (!(held.getItem() instanceof FoundryItem f) || f.def() == null) return null;
        for (var m : f.def().mechanics()) {
            if (m.trigger() != Trigger.ON_HIT_ENTITY) continue;
            for (Step a : m.actions()) if (a.type().equals("crash")) return a;
        }
        return null;
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (crashOf(p.getMainHandItem()) == null || !p.isAlive() || p.isSpectator()) {
                forget(p.getUUID());
                continue;
            }
            sample(p, now);
        }
    }

    /** Feeds one tick of this player's movement. Public so a test can drive it. */
    public static void sample(ServerPlayer p, long now) {
        Vec3 here = p.position();
        Vec3 before = LAST.put(p.getUUID(), here);
        double moved = before == null ? 0 : here.distanceTo(before);
        boolean wet = p.isSwimming() || p.isUnderWater() || p.isAutoSpinAttack();
        MOMENTUM.computeIfAbsent(p.getUUID(), id -> new Momentum()).tick(now, moved, wet);
    }

    /** Blocks of momentum the player's next blow carries now. */
    public static double blocks(ServerPlayer p) {
        var m = MOMENTUM.get(p.getUUID());
        return m == null ? 0 : m.blocks(p.level().getServer().getTickCount());
    }

    /**
     * A blow is being struck: the crash bonus it carries (Density added), and the momentum is spent whether it lands or
     * not. Called from getAttackDamageBonus, before the target is hurt.
     */
    static float strike(ServerPlayer p, Step crash, Entity target, DamageSource source) {
        long now = p.level().getServer().getTickCount();
        double blocks = blocks(p);
        reset(p);
        double cap = crash.decimalParam("cap", 30);
        double bonus = Momentum.bonus(blocks, cap);
        if (bonus <= 0) {
            CRASHED.remove(p.getUUID());
            return 0;
        }
        if (p.level() instanceof ServerLevel level) {
            // Density: vanilla's own per block number for the held weapon (0.5 a level), as a mace reads it per fallen block
            float perBlock = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyFallBasedDamage(level,
                    p.getMainHandItem(), target, source, 0f);
            bonus += Momentum.density(perBlock, blocks, cap);
        }
        CRASHED.put(p.getUUID(), new Crash(now, bonus, blocks));
        return (float) bonus;
    }

    /** True when the blow of this tick was a crash (for the crashed condition). */
    static boolean crashed(ServerPlayer p) {
        Crash c = CRASHED.get(p.getUUID());
        return c != null && c.tick() == p.level().getServer().getTickCount();
    }

    /** The bonus the last crash added, for tests; 0 when the last blow carried none. */
    public static double lastBonus(ServerPlayer p) {
        Crash c = CRASHED.get(p.getUUID());
        return c == null ? 0 : c.bonus();
    }

    /**
     * The crash action: an undertow pulls everything within radius of the struck one (never the wielder, narrowed by the
     * filters) toward it, and Wind Burst throws the wielder up as it does after a smash. Only on a crash.
     */
    static void undertow(ServerPlayer p, net.minecraft.world.entity.LivingEntity hit, Step action) {
        if (hit == null || !crashed(p)) return;
        double r = action.decimalParam("radius", 2), pull = action.decimalParam("pull", 0.5);
        Vec3 impact = hit.position();
        for (var e : p.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, hit.getBoundingBox().inflate(r),
                e -> e != p && e != hit && e.isAlive() && !e.isSpectator() && e.distanceToSqr(hit) <= r * r
                        && MechanicHost.passesFilters(action, e) && foundry.api.FoundryProtection.mayAffect(p, e))) {
            Vec3 to = impact.subtract(e.position());
            Vec3 flat = new Vec3(to.x, 0, to.z);
            if (flat.lengthSqr() < 1.0e-4) continue;
            // about half a block once friction has had it: the first tick's push is about half the distance it carries
            Vec3 push = flat.normalize().scale(Math.min(pull, flat.length()) * 0.5);
            e.setDeltaMovement(e.getDeltaMovement().add(push.x, 0.05, push.z));
            e.syncVelocity = true;
        }
        windBurst(p);
    }

    /** Wind Burst after a crash: the wielder alone is thrown up, as a smash throws them, and the fall it starts is forgiven. */
    static void windBurst(ServerPlayer p) {
        // a blow from a real fall already set off vanilla's own wind burst (it needs a 1.5 block fall); never twice
        if (p.fallDistance >= 1.5) return;
        var lookup = p.level().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        int level = lookup.get(net.minecraft.world.item.enchantment.Enchantments.WIND_BURST)
                .map(h -> net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(h, p.getMainHandItem()))
                .orElse(0);
        double lift = Momentum.windBurstLift(level);
        if (lift <= 0) return;
        Vec3 v = p.getDeltaMovement();
        p.setDeltaMovement(v.x, lift, v.z);
        p.syncVelocity = true;
        p.setIgnoreFallDamageFromCurrentImpulse(true, p.position());
        if (p.level() instanceof ServerLevel level2) {
            level2.sendParticles(net.minecraft.core.particles.ParticleTypes.GUST_EMITTER_SMALL, p.getX(), p.getY(), p.getZ(),
                    1, 0, 0, 0, 0);
            level2.playSound(null, p.getX(), p.getY(), p.getZ(), net.minecraft.sounds.SoundEvents.WIND_CHARGE_BURST,
                    net.minecraft.sounds.SoundSource.PLAYERS, 1f, 1f);
        }
    }

    /** A missed swing spends the momentum too. */
    public static void swung(ServerPlayer p) {
        if (MOMENTUM.containsKey(p.getUUID())) reset(p);
    }

    static void reset(ServerPlayer p) {
        var m = MOMENTUM.get(p.getUUID());
        if (m != null) m.reset();
    }

    static void forget(UUID player) {
        MOMENTUM.remove(player);
        LAST.remove(player);
        CRASHED.remove(player);
    }

    static void clear() {
        MOMENTUM.clear();
        LAST.clear();
        CRASHED.clear();
    }
}
