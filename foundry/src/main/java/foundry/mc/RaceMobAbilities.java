package foundry.mc;

import foundry.core.RaceMobRules;
import foundry.core.RaceMobRules.Kind;
import foundry.core.mechanics.MechanicDef;
import foundry.core.mechanics.Step;
import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What race mobs do with their race weapons (owner 2026-11-30, all three: "Hooks pull players, Drakari venom, Ranged
 * bolts"). The table is {@link RaceMobRules}; this is the game side.
 *
 * <ul>
 *   <li><b>Hook.</b> The Goblin Raider (snaghook) and the Skarn Reaver (harpoon) now and then hook the player they hunt
 *   and drag them a few blocks closer: a cooldown, a range from {@link RaceMobRules#HOOK_MIN} to
 *   {@link RaceMobRules#HOOK_MAX}, a clear line of sight, and a pull given as a shove the game's own collision moves (so
 *   never through a wall). Refused when a wall stands in the pull's path, when the spot it ends at is lava, fire or
 *   without ground (the void or a drop), when either end is on land a kingdom holds (Charter's public map, which also
 *   covers areas staff hold, like spawn), under the server's spawn protection, in any dimension but vanilla's (the shops),
 *   and on a player in creative or spectator. Players only.</li>
 *   <li><b>Venom.</b> The Drakari Wight's claws poison what they hit: short and mild in the wild, longer for a Nether
 *   Warden minion.</li>
 *   <li><b>Bolts.</b> The Drowned Merfolk (trident), the Rogue Fae (staff) and the Zombie Fairy (wand) shoot their
 *   weapon's bolt at a target in range and in sight, on a cooldown, and fight in melee up close. A bolt is a short lived
 *   streak of the weapon's own particle, moved by the server: it stops at the first block it meets and never touches
 *   it, cannot be picked up and leaves nothing behind. Its damage and effects are the weapon's own (its first bolt hit
 *   with a damage), on the one target it strikes; the Rogue Fae's Slow lands with it. It never hits another monster.</li>
 * </ul>
 * No ability breaks, places or burns a block.
 */
public final class RaceMobAbilities {
    private RaceMobAbilities() {}

    /** Mobs whose goals are already in, so a mob loaded twice is not given them twice. */
    private static final Set<Mob> ARMED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<UUID, Long> NEXT_HOOK = new HashMap<>();
    private static final Map<UUID, Long> NEXT_BOLT = new HashMap<>();
    private static final List<Bolt> BOLTS = new ArrayList<>();

    static void register() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(RaceMobAbilities::tickBolts);
    }

    /** Gives a race mob the goals its ability needs (its goals are not saved, so on every load). */
    static void install(Mob mob, Kind kind) {
        if (!ARMED.add(mob)) return;
        switch (RaceMobRules.abilityOf(kind)) {
            case HOOK -> mob.getGoalSelector().addGoal(2, new Every(mob, 10, () -> {
                if (mob.getTarget() instanceof ServerPlayer p) tryHook(mob, p);
            }));
            case BOLT -> mob.getGoalSelector().addGoal(2, new Every(mob, 5, () -> {
                LivingEntity t = mob.getTarget();
                if (t == null || !t.isAlive() || mob.isNoAi()) return;
                double d = mob.distanceTo(t);
                if (d < RaceMobRules.BOLT_MIN || d > RaceMobRules.BOLT_MAX || !mob.hasLineOfSight(t)) return;
                long now = mob.level().getGameTime();
                if (now < NEXT_BOLT.getOrDefault(mob.getUUID(), 0L)) return;
                if (fire(mob, t)) NEXT_BOLT.put(mob.getUUID(), now + RaceMobRules.boltCooldown(kind));
            }));
            default -> {}
        }
    }

    /** A goal that runs a check every few ticks while the mob has a target; it takes no control from the mob's own goals. */
    private static final class Every extends Goal {
        private final Mob mob;
        private final int every;
        private final Runnable check;
        private int ticks;

        Every(Mob mob, int every, Runnable check) {
            this.mob = mob;
            this.every = every;
            this.check = check;
            setFlags(java.util.EnumSet.noneOf(Goal.Flag.class));
        }

        @Override
        public boolean canUse() {
            return mob.getTarget() != null && mob.getTarget().isAlive();
        }

        @Override
        public void tick() {
            if (++ticks % every == 0) check.run();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }
    }

    // ---- the hook ----

    /** Hooks a player toward the mob when every rule allows it; true when it pulled. Public for tests. */
    public static boolean tryHook(Mob mob, ServerPlayer p) {
        return hookRefusal(mob, p, true) == null;
    }

    /** Why a hook would not pull now (null: it pulls, and does when {@code pull}). Public for tests. */
    public static String hookRefusal(Mob mob, ServerPlayer p, boolean pull) {
        if (!(mob.level() instanceof ServerLevel level) || p.level() != level || !p.isAlive()) return "not here";
        var mode = p.gameMode.getGameModeForPlayer();
        if (mode == net.minecraft.world.level.GameType.CREATIVE || mode == net.minecraft.world.level.GameType.SPECTATOR) {
            return "creative or spectator";
        }
        if (!"minecraft".equals(level.dimension().identifier().getNamespace())) return "not a vanilla dimension";
        long now = level.getGameTime();
        if (now < NEXT_HOOK.getOrDefault(mob.getUUID(), 0L)) return "cooldown";
        double d = mob.distanceTo(p);
        if (d < RaceMobRules.HOOK_MIN || d > RaceMobRules.HOOK_MAX) return "out of reach " + d;
        if (!mob.hasLineOfSight(p)) return "no line of sight";
        MinecraftServer server = level.getServer();
        if (server != null && server.isUnderSpawnProtection(level, p.blockPosition(), p)) return "spawn protection";
        String dim = level.dimension().identifier().toString();
        if (held(dim, p.blockPosition()) || held(dim, mob.blockPosition())) return "kingdom land";
        Vec3 dir = mob.position().subtract(p.position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 1e-4) return "on top";
        dir = dir.normalize();
        double reach = Math.min(RaceMobRules.HOOK_PULL_BLOCKS, d - 1.5);
        Vec3 dest = p.position().add(dir.scale(reach));
        if (!clearPath(level, p, dest)) return "a wall in the way";
        if (!safeLanding(level, BlockPos.containing(dest))) return "no safe landing";
        if (!pull) return null;
        p.setDeltaMovement(dir.scale(RaceMobRules.HOOK_SPEED_PER_BLOCK * reach).add(0, RaceMobRules.HOOK_LIFT, 0));
        p.syncVelocity = true;
        mob.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.HOSTILE, 1f, 0.8f);
        Vec3 from = mob.getEyePosition(), to = p.position().add(0, 1, 0);
        for (int i = 1; i < 8; i++) {
            Vec3 at = from.lerp(to, i / 8.0);
            level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
        NEXT_HOOK.put(mob.getUUID(), now + RaceMobRules.HOOK_COOLDOWN_TICKS);
        return null;
    }

    private static boolean held(String dim, BlockPos at) {
        return RaceMobs.landCheck.held(dim, at.getX(), at.getZ(), at.getX(), at.getZ());
    }

    /** No block stands between the player and where the pull would leave them, at the feet, the waist or the head. */
    private static boolean clearPath(ServerLevel level, ServerPlayer p, Vec3 dest) {
        for (double h : new double[] {0.2, 1.0, 1.6}) {
            var hit = level.clip(new ClipContext(p.position().add(0, h, 0), dest.add(0, h, 0), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, p));
            if (hit.getType() != HitResult.Type.MISS) return false;
        }
        return true;
    }

    /** Ground within three blocks under the spot (or water there), and no lava or fire on the way down. */
    private static boolean safeLanding(ServerLevel level, BlockPos feet) {
        if (level.getBlockState(feet).getFluidState().is(FluidTags.LAVA) || level.getBlockState(feet.above()).getFluidState().is(FluidTags.LAVA)) {
            return false;
        }
        for (int i = 0; i <= 3; i++) {
            BlockPos b = feet.below(i);
            if (b.getY() < level.getMinY()) return false;
            var st = level.getBlockState(b);
            if (st.getFluidState().is(FluidTags.LAVA) || st.is(BlockTags.FIRE)) return false;
            if (st.getFluidState().is(FluidTags.WATER)) return true;
            if (!st.getCollisionShape(level, b).isEmpty()) return true;
        }
        return false;
    }

    // ---- venom ----

    /** The Drakari Wight's claws: poison on a hit, a tier longer for a Warden minion. */
    static void venom(Mob attacker, LivingEntity hit) {
        boolean minion = attacker.entityTags().contains(NetherWarden.ADD_TAG);
        int ticks = minion ? RaceMobRules.VENOM_MINION_TICKS : RaceMobRules.VENOM_WILD_TICKS;
        hit.addEffect(new MobEffectInstance(MobEffects.POISON, ticks, 0), attacker);
    }

    // ---- bolts ----

    /** The bolt a weapon shoots: speed, particle, damage and the effects on whatever it hits. */
    record Shot(double speed, ParticleOptions particle, float damage, List<MobEffectInstance> effects) {}

    /** The bolt a race weapon shoots, read from its own mechanics (its launch_bolt and its first bolt hit with a damage). */
    static Shot shotOf(net.minecraft.world.item.ItemStack weapon) {
        if (!(weapon.getItem() instanceof FoundryItem f) || f.def() == null) return null;
        double speed = 1.4;
        ParticleOptions particle = ParticleTypes.CRIT;
        Float damage = null;
        List<MobEffectInstance> effects = new ArrayList<>();
        for (MechanicDef m : f.def().mechanics()) {
            for (Step a : m.actions()) {
                if (a.type().equals("launch_bolt")) {
                    speed = a.decimalParam("speed", speed);
                    var type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.parse(a.param("particle", "minecraft:crit")));
                    if (type instanceof SimpleParticleType simple) particle = simple;
                }
            }
            if (m.trigger() != Trigger.ON_BOLT_HIT || damage != null) continue;
            if (m.actions().stream().noneMatch(a -> a.type().equals("damage"))) continue;
            for (Step a : m.actions()) {
                if (a.type().equals("damage")) damage = (float) a.decimalParam("amount", 4);
                if (a.type().equals("apply_effect")) {
                    var effect = BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(a.param("effect", "")));
                    effect.ifPresent(e -> effects.add(new MobEffectInstance(e, a.intParam("duration", 60), a.intParam("amplifier", 0))));
                }
            }
        }
        return damage == null ? null : new Shot(speed, particle, damage, List.copyOf(effects));
    }

    private static final class Bolt {
        final ServerLevel level;
        final Mob shooter;
        final Shot shot;
        Vec3 pos;
        final Vec3 vel;
        int life = RaceMobRules.BOLT_LIFE_TICKS;

        Bolt(ServerLevel level, Mob shooter, Shot shot, Vec3 pos, Vec3 vel) {
            this.level = level;
            this.shooter = shooter;
            this.shot = shot;
            this.pos = pos;
            this.vel = vel;
        }
    }

    /** Shoots the mob's weapon bolt at a target; true when one went out. Public for tests. */
    public static boolean fire(Mob mob, LivingEntity target) {
        if (!(mob.level() instanceof ServerLevel level)) return false;
        Shot shot = shotOf(mob.getMainHandItem());
        if (shot == null) return false;
        Vec3 from = mob.getEyePosition();
        Vec3 to = target.position().add(0, target.getBbHeight() * 0.6, 0);
        Vec3 dir = to.subtract(from);
        if (dir.lengthSqr() < 1e-4) return false;
        BOLTS.add(new Bolt(level, mob, shot, from, dir.normalize().scale(shot.speed())));
        mob.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.TRIDENT_THROW.value(), SoundSource.HOSTILE, 0.7f, 1.3f);
        return true;
    }

    /** Bolts in flight, for tests. */
    public static int bolts() {
        return BOLTS.size();
    }

    private static void tickBolts(MinecraftServer server) {
        for (Iterator<Bolt> it = BOLTS.iterator(); it.hasNext(); ) {
            Bolt b = it.next();
            if (--b.life < 0 || b.shooter.isRemoved()) {
                it.remove();
                continue;
            }
            Vec3 next = b.pos.add(b.vel);
            var block = b.level.clip(new ClipContext(b.pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, b.shooter));
            Vec3 end = block.getType() == HitResult.Type.MISS ? next : block.getLocation();
            LivingEntity struck = null;
            double best = Double.MAX_VALUE;
            for (var e : b.level.getEntities(b.shooter, new AABB(b.pos, end).inflate(0.5),
                    e -> e instanceof LivingEntity le && le.isAlive() && !(e instanceof Enemy) && !e.isSpectator())) {
                double dd = e.distanceToSqr(b.pos);
                if (dd < best) {
                    best = dd;
                    struck = (LivingEntity) e;
                }
            }
            for (int i = 1; i <= 3; i++) {
                Vec3 at = b.pos.lerp(end, i / 3.0);
                b.level.sendParticles(b.shot.particle(), at.x, at.y, at.z, 1, 0.02, 0.02, 0.02, 0);
            }
            if (struck != null) {
                if (struck.hurtServer(b.level, b.level.damageSources().mobAttack(b.shooter), b.shot.damage())) {
                    for (MobEffectInstance effect : b.shot.effects()) struck.addEffect(new MobEffectInstance(effect), b.shooter);
                }
                it.remove();
                continue;
            }
            if (block.getType() != HitResult.Type.MISS) {
                // it stops where it meets a block, and leaves the block as it was
                it.remove();
                continue;
            }
            b.pos = next;
        }
    }

    static void clear() {
        BOLTS.clear();
        NEXT_HOOK.clear();
        NEXT_BOLT.clear();
    }
}
