package foundry.mc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import net.minecraft.world.entity.animal.fish.Cod;
import net.minecraft.world.entity.animal.fish.Pufferfish;
import net.minecraft.world.entity.animal.fish.Salmon;
import net.minecraft.world.entity.animal.fish.TropicalFish;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * The Shoal Conch (Merfolk, owner 2026-11-25 "As proposed", built 2026-11-27): blown in water, up to 6 wild fish within
 * 16 blocks follow the Merfolk for 30 seconds and bite whatever the Merfolk hits, or whatever hits the Merfolk, while it
 * is in water within 8 blocks of them. They never pick a target of their own.
 *
 * <p>Once a second the fish close to the target bite together: 1 damage per fish on a mob, 0.5 on a player, armour
 * counting; a pufferfish among them adds 3 seconds of Poison I. The bite is the Merfolk's own hit (a player attack in
 * their name), so the PvE race rule, land protection and friendly fire judge it as they judge a blow by hand.
 *
 * <p>While in a shoal a fish's own wandering, fleeing and panic are paused (its MOVE goals, kept off by the ShoalSwim
 * mixin, held only in memory), so it goes where it is steered, and a pufferfish stings nobody by touch (ShoalPufferfish):
 * it poisons only through the bite. The bite comes from the fish with the Merfolk as the one behind it, so a held weapon's
 * melee extras (thorns, guards, punch) never fire on it.
 *
 * <p>It ends when the 30 seconds run out, or the Merfolk is out of the water for over a second (a leap or a breach is
 * fine), logs out, dies or changes world; the fish
 * just swim on as before. Fish a player has named or let out of a bucket are left alone. Nothing is saved to the world.
 */
public final class ShoalConch {
    /** Fish follow within this many blocks of the caller. */
    static final double FOLLOW = 2.0;
    /** A target is bitten only while it is within this many blocks of the caller. */
    public static final double REACH = 8.0;
    /** A fish bites when it is this close to the target. */
    static final double BITE = 2.5;
    /** Ticks a caller may be out of the water (a leap, a breach) before the call ends. */
    static final int DRY_GRACE = 20;
    /** Ticks between bites. */
    static final int BITE_EVERY = 20;
    public static final float MOB_BITE = 1.0f;
    public static final float PLAYER_BITE = 0.5f;
    static final int POISON_TICKS = 60;

    /** nextBite[0] is the tick of the next bite, nextBite[1] the last tick the caller was in water. */
    record Shoal(UUID owner, List<AbstractFish> fish, long until, LivingEntity[] target, long[] nextBite) {}

    private static final Map<UUID, Shoal> BY_OWNER = new HashMap<>();
    /** Every fish in a shoal now, for the mixins. */
    private static final Set<AbstractFish> SHOALED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** True while this fish is in someone's shoal (ShoalSwim, ShoalPufferfish). */
    public static boolean inShoal(AbstractFish fish) {
        return !SHOALED.isEmpty() && SHOALED.contains(fish);
    }

    private ShoalConch() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ShoalConch::tick);
        // the caller's target: what they hit, or what hit them
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (BY_OWNER.isEmpty()) return;
            if (source.getEntity() instanceof ServerPlayer caller && caller != entity && !(source.getDirectEntity() instanceof AbstractFish)) {
                Shoal s = BY_OWNER.get(caller.getUUID());
                if (s != null && !s.fish().contains(entity)) s.target()[0] = entity;
            }
            if (entity instanceof ServerPlayer caller && source.getEntity() instanceof LivingEntity attacker && attacker != caller) {
                Shoal s = BY_OWNER.get(caller.getUUID());
                if (s != null && !s.fish().contains(attacker)) s.target()[0] = attacker;
            }
        });
    }

    /** True for a fish the conch may call: a wild cod, salmon, tropical fish or pufferfish in water. */
    static boolean callable(AbstractFish f) {
        return (f instanceof Cod || f instanceof Salmon || f instanceof TropicalFish || f instanceof Pufferfish)
                && f.isAlive() && f.isInWater() && !f.hasCustomName() && !f.fromBucket();
    }

    /**
     * Blows the conch for {@code caller}: up to {@code count} callable fish within {@code radius} blocks, nearest first,
     * follow them for {@code ticks}. A new call replaces the old. Returns how many came. Public for tests.
     */
    public static int call(ServerPlayer caller, int count, double radius, int ticks) {
        dismiss(caller.getUUID());
        ServerLevel level = caller.level();
        Set<AbstractFish> taken = new HashSet<>();
        for (Shoal s : BY_OWNER.values()) taken.addAll(s.fish());
        List<AbstractFish> near = level.getEntitiesOfClass(AbstractFish.class, caller.getBoundingBox().inflate(radius),
                f -> callable(f) && !taken.contains(f) && f.distanceToSqr(caller) <= radius * radius);
        near.sort(Comparator.comparingDouble(f -> f.distanceToSqr(caller)));
        List<AbstractFish> fish = new ArrayList<>(near.subList(0, Math.min(count, near.size())));
        if (fish.isEmpty()) return 0;
        for (AbstractFish f : fish) goals(f).disableControlFlag(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE);
        SHOALED.addAll(fish);
        long now = level.getServer().getTickCount();
        BY_OWNER.put(caller.getUUID(), new Shoal(caller.getUUID(), fish, now + ticks, new LivingEntity[1], new long[] {now + BITE_EVERY, now}));
        for (AbstractFish f : fish) level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP, f.getX(), f.getY(), f.getZ(), 6, 0.2, 0.2, 0.2, 0.05);
        return fish.size();
    }

    /** The fish following this player (for tests), empty when none. */
    public static List<AbstractFish> fishOf(UUID owner) {
        Shoal s = BY_OWNER.get(owner);
        return s == null ? List.of() : List.copyOf(s.fish());
    }

    /** What this player's fish are after, or null (for tests). */
    public static LivingEntity targetOf(UUID owner) {
        Shoal s = BY_OWNER.get(owner);
        return s == null ? null : s.target()[0];
    }

    /** Sends this player's fish back to normal. */
    public static void dismiss(UUID owner) {
        release(BY_OWNER.remove(owner));
    }

    private static net.minecraft.world.entity.ai.goal.GoalSelector goals(AbstractFish f) {
        return ((foundry.mixin.MobGoals) f).foundry$goals();
    }

    /** Gives every fish of a shoal its own swimming back. */
    private static void release(Shoal s) {
        if (s == null) return;
        for (AbstractFish f : s.fish()) {
            SHOALED.remove(f);
            goals(f).enableControlFlag(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE);
        }
        s.fish().clear();
    }

    private static void tick(MinecraftServer server) {
        if (BY_OWNER.isEmpty()) return;
        long now = server.getTickCount();
        for (Shoal s : new ArrayList<>(BY_OWNER.values())) {
            ServerPlayer caller = server.getPlayerList().getPlayer(s.owner());
            if (caller != null && caller.isInWater()) s.nextBite()[1] = now;
            if (caller == null || !caller.isAlive() || now - s.nextBite()[1] > DRY_GRACE || now >= s.until()) {
                BY_OWNER.remove(s.owner(), s);
                release(s);
                continue;
            }
            s.fish().removeIf(f -> {
                boolean lost = f.isRemoved() || !f.isAlive() || f.level() != caller.level();
                if (lost) {
                    SHOALED.remove(f);
                    goals(f).enableControlFlag(net.minecraft.world.entity.ai.goal.Goal.Flag.MOVE);
                }
                return lost;
            });
            if (s.fish().isEmpty()) {
                BY_OWNER.remove(s.owner(), s);
                continue;
            }
            LivingEntity target = s.target()[0];
            if (target != null && (target.isRemoved() || !target.isAlive() || target.level() != caller.level())) {
                target = null;
                s.target()[0] = null;
            }
            boolean chase = target != null && target.isInWater() && target.distanceToSqr(caller) <= REACH * REACH;
            for (AbstractFish f : s.fish()) {
                Vec3 goal = chase ? target.position().add(0, target.getBbHeight() * 0.5, 0) : caller.position().add(0, 0.5, 0);
                if (!chase && f.distanceToSqr(caller) <= FOLLOW * FOLLOW) continue;
                f.getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, 1.6);
                Vec3 push = goal.subtract(f.position());
                if (push.lengthSqr() > 1.0e-4) f.setDeltaMovement(f.getDeltaMovement().scale(0.5).add(push.normalize().scale(0.12)));
            }
            // a target still in its hurt window is waited out (the next tick tries again), so a bite never eats the
            // caller's own next blow
            if (chase && now >= s.nextBite()[0] && !hurtWindow(target)) {
                s.nextBite()[0] = now + BITE_EVERY;
                bite(caller, s.fish(), target);
            }
        }
    }

    /** One bite of every fish close to {@code target}, as one hit in the caller's name. Public for tests. */
    public static boolean bite(ServerPlayer caller, List<AbstractFish> fish, LivingEntity target) {
        int biters = 0;
        boolean puffer = false;
        AbstractFish first = null;
        for (AbstractFish f : fish) {
            if (f.distanceToSqr(target) <= BITE * BITE + target.getBbWidth()) {
                biters++;
                puffer |= f instanceof Pufferfish;
                if (first == null) first = f;
            }
        }
        if (biters == 0) return false;
        ServerLevel level = caller.level();
        if (hurtWindow(target)) return false;
        float amount = biters * (target instanceof Player ? PLAYER_BITE : MOB_BITE);
        // a player's attack in the caller's name, struck by the fish: land rules, the PvE line and kill credit see the
        // caller, and nothing that wants a blow by hand (thorns, guards, a held weapon's extras) does
        var type = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                .getOrThrow(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK);
        if (!target.hurtServer(level, new net.minecraft.world.damagesource.DamageSource(type, first, caller), amount)) return false;
        if (puffer && target.isAlive()) target.addEffect(new MobEffectInstance(MobEffects.POISON, POISON_TICKS, 0), caller);
        level.sendParticles(ParticleTypes.BUBBLE, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                4 * biters, 0.3, 0.3, 0.3, 0.05);
        return true;
    }

    /** True while a hit on the target would land inside its hurt window (the first half, as the game counts it). */
    static boolean hurtWindow(LivingEntity target) {
        return target.damageCooldownTime > 10;
    }

    static void forget(UUID owner) {
        dismiss(owner);
    }

    static void clear() {
        for (Shoal s : BY_OWNER.values()) release(s);
        BY_OWNER.clear();
        SHOALED.clear();
    }
}
