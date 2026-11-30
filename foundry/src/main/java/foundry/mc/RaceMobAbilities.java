package foundry.mc;

import foundry.core.RaceMobRules;
import foundry.core.RaceMobRules.Kind;
import foundry.core.mechanics.MechanicDef;
import foundry.core.mechanics.Step;
import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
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
 *   never through a wall). The whole path is walked every half block: each step needs room for the player, firm ground
 *   (a block with a sturdy top) or water under it, and no hazard (lava, fire, magma, a campfire, cactus, berries, wither
 *   roses, dripstone, powder snow, cobwebs, trapdoors, or anything the pathfinder calls dangerous), so a pull that stops
 *   short still leaves the player on safe ground. Also refused when either end is on land a kingdom holds (Charter's
 *   public map), in Charter's spawn or a build area (Friendly PvP areas, the war arena, the tavern; the Pit is at spawn),
 *   under the server's spawn protection, in any dimension but vanilla's and the Frontier (never the shops or Pocket
 *   Dungeons), and on a player in creative or spectator. Players only.</li>
 *   <li><b>Venom.</b> The Drakari Wight's claws poison what they hit: short and mild in the wild, longer for a Nether
 *   Warden minion.</li>
 *   <li><b>Bolts.</b> The Drowned Merfolk (trident), the Rogue Fae (staff) and the Zombie Fairy (wand) shoot their
 *   weapon's bolt at a target in range and in sight, on a cooldown, and fight in melee up close. A bolt is a short lived
 *   streak of the weapon's own particle, moved by the server: it stops at the first block it meets and never touches
 *   it, cannot be picked up and leaves nothing behind. It strikes the first thing its line passes through (never through
 *   a pane, bars, a fence or a door), and never another monster, its shooter's mount or riders. It stops at an unloaded
 *   chunk rather than load it. Its damage and effects are the weapon's own (its first bolt hit with a damage), on the one
 *   target it strikes; the Rogue Fae's Slow lands with it.</li>
 * </ul>
 * No ability breaks, places or burns a block.
 */
public final class RaceMobAbilities {
    private RaceMobAbilities() {}

    /** Mobs whose goals are already in, so a mob loaded twice is not given them twice. */
    private static final Set<Mob> ARMED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<Bolt> BOLTS = new ArrayList<>();
    /** The one modded dimension a hook works in: the live wild world. */
    static final String FRONTIER = "lostrealm:frontier";
    /** The hook's path is checked this often, in blocks. */
    private static final double STEP = 0.5;

    /** Whether a block column is in a protected zone. */
    @FunctionalInterface
    public interface AreaCheck {
        boolean in(ServerLevel level, int x, int z);
    }

    /** Charter's spawn and build areas (Friendly PvP areas, the war arena, the tavern). A test may replace it. */
    public static AreaCheck spawnCheck = RaceMobAbilities::charterSpawn;

    static void register() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(RaceMobAbilities::tickBolts);
    }

    /** Gives a race mob the goals its ability needs (its goals are not saved, so on every load). */
    static void install(Mob mob, Kind kind) {
        if (!ARMED.add(mob)) return;
        var ability = RaceMobRules.abilityOf(kind);
        switch (ability) {
            case HOOK -> mob.getGoalSelector().addGoal(2, new Every(mob, kind, ability, 10));
            case BOLT -> mob.getGoalSelector().addGoal(2, new Every(mob, kind, ability, 5));
            default -> {}
        }
    }

    /** The mob's ability goal, which keeps its cooldown, or null. */
    private static Every goalOf(Mob mob) {
        for (var w : mob.getGoalSelector().getAvailableGoals()) {
            if (w.getGoal() instanceof Every e) return e;
        }
        return null;
    }

    /**
     * A goal that runs the mob's ability every few ticks while it has a target; it takes no control from the mob's own
     * goals. It keeps the mob's cooldown, so the cooldown lives and dies with the mob.
     */
    private static final class Every extends Goal {
        private final Mob mob;
        private final Kind kind;
        private final RaceMobRules.Ability ability;
        private final int every;
        private int ticks;
        /** The game time the ability is ready again. */
        long next;

        Every(Mob mob, Kind kind, RaceMobRules.Ability ability, int every) {
            this.mob = mob;
            this.kind = kind;
            this.ability = ability;
            this.every = every;
            setFlags(java.util.EnumSet.noneOf(Goal.Flag.class));
        }

        private void check() {
            switch (ability) {
                case HOOK -> {
                    if (mob.getTarget() instanceof ServerPlayer p) tryHook(mob, p);
                }
                case BOLT -> {
                    LivingEntity t = mob.getTarget();
                    if (t == null || !t.isAlive() || mob.isNoAi()) return;
                    double d = mob.distanceTo(t);
                    if (d < RaceMobRules.BOLT_MIN || d > RaceMobRules.BOLT_MAX || !mob.hasLineOfSight(t)) return;
                    long now = mob.level().getGameTime();
                    if (now < next) return;
                    if (fire(mob, t)) next = now + RaceMobRules.boltCooldown(kind);
                }
                default -> {}
            }
        }

        @Override
        public boolean canUse() {
            return mob.getTarget() != null && mob.getTarget().isAlive();
        }

        @Override
        public void tick() {
            if (++ticks % every == 0) check();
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
        var dimension = level.dimension().identifier();
        if (!"minecraft".equals(dimension.getNamespace()) && !FRONTIER.equals(dimension.toString())) return "not a vanilla dimension";
        Every goal = goalOf(mob);
        long now = level.getGameTime();
        if (goal != null && now < goal.next) return "cooldown";
        double d = mob.distanceTo(p);
        if (d < RaceMobRules.HOOK_MIN || d > RaceMobRules.HOOK_MAX) return "out of reach " + d;
        if (!mob.hasLineOfSight(p)) return "no line of sight";
        MinecraftServer server = level.getServer();
        if (server != null && server.isUnderSpawnProtection(level, p.blockPosition(), p)) return "spawn protection";
        String dim = level.dimension().identifier().toString();
        if (held(dim, p.blockPosition()) || held(dim, mob.blockPosition())) return "kingdom land";
        if (spawnCheck.in(level, p.getBlockX(), p.getBlockZ()) || spawnCheck.in(level, mob.getBlockX(), mob.getBlockZ())) {
            return "spawn or build area";
        }
        Vec3 dir = mob.position().subtract(p.position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 1e-4) return "on top";
        dir = dir.normalize();
        double reach = Math.min(RaceMobRules.HOOK_PULL_BLOCKS, d - 1.5);
        // the shove carries on past its aim (about 4 blocks for a 3 block pull), so check half again as far, up to the mob
        String path = pathRefusal(level, mob, p, dir, Math.min(d - 0.5, reach * 1.5));
        if (path != null) return path;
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
        if (goal != null) goal.next = now + RaceMobRules.HOOK_COOLDOWN_TICKS;
        return null;
    }

    private static boolean held(String dim, BlockPos at) {
        return RaceMobs.landCheck.held(dim, at.getX(), at.getZ(), at.getX(), at.getZ());
    }

    /** What the pathfinder treats as dangerous to stand in or beside, plus what a player sinks or falls through. */
    private static final Set<PathType> DANGER = java.util.EnumSet.of(PathType.LAVA, PathType.FIRE, PathType.FIRE_IN_NEIGHBOR,
            PathType.DAMAGING, PathType.DAMAGING_IN_NEIGHBOR, PathType.DAMAGE_CAUTIOUS, PathType.POWDER_SNOW,
            PathType.ON_TOP_OF_POWDER_SNOW, PathType.TRAPDOOR, PathType.ON_TOP_OF_TRAPDOOR, PathType.STICKY_HONEY);

    /**
     * Why the pull's path is unsafe, or null. Walks every half block from the player as far as the pull could carry them:
     * each step needs room for the player's body, firm ground under it (a sturdy top face, or water), and no hazard at
     * the feet, the head or the ground. Every step must pass, because the shove can stop short (a low ceiling).
     */
    private static String pathRefusal(ServerLevel level, Mob mob, ServerPlayer p, Vec3 dir, double length) {
        Vec3 start = p.position();
        int steps = Math.max(1, (int) Math.ceil(length / STEP));
        for (int i = 1; i <= steps; i++) {
            Vec3 at = start.add(dir.scale(Math.min(length, i * STEP)));
            BlockPos ground = BlockPos.containing(at.x, at.y - 0.5, at.z);
            BlockPos feet = ground.above();
            if (!level.hasChunkAt(ground) || !level.hasChunkAt(feet.above())) return "a wall in the way";
            if (!level.noCollision(p, p.getBoundingBox().move(at.subtract(start)))) return "a wall in the way";
            var feetState = level.getBlockState(feet);
            var headState = level.getBlockState(feet.above());
            var groundState = level.getBlockState(ground);
            if (hazard(feetState) || hazard(headState) || hazard(groundState)) return "no safe landing";
            if (DANGER.contains(WalkNodeEvaluator.getPathTypeStatic(mob, feet))) return "no safe landing";
            boolean water = feetState.getFluidState().is(FluidTags.WATER) || groundState.getFluidState().is(FluidTags.WATER);
            if (!water && !groundState.isFaceSturdy(level, ground, Direction.UP)) return "no safe landing";
        }
        return null;
    }

    /** A block that hurts, burns, slows or swallows a player. */
    private static boolean hazard(BlockState st) {
        return st.getFluidState().is(FluidTags.LAVA) || st.is(BlockTags.FIRE) || st.is(BlockTags.CAMPFIRES)
                || st.is(Blocks.MAGMA_BLOCK) || st.is(Blocks.CACTUS) || st.is(Blocks.SWEET_BERRY_BUSH) || st.is(Blocks.WITHER_ROSE)
                || st.is(Blocks.POINTED_DRIPSTONE) || st.is(Blocks.POWDER_SNOW) || st.is(Blocks.COBWEB) || st.is(BlockTags.TRAPDOORS);
    }

    /** Charter's spawn and build areas, read by reflection so Foundry does not need Charter to build or run. */
    private static boolean charterSpawn(ServerLevel level, int x, int z) {
        try {
            var m = Class.forName("charter.mc.land.SpawnRules").getMethod("inSpawn", net.minecraft.world.level.Level.class, int.class, int.class);
            return (boolean) m.invoke(null, level, x, z);
        } catch (ClassNotFoundException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            FoundryMod.LOG.warn("Foundry: could not read Charter's spawn and build areas ({}); no hook to be safe.", e.toString());
            return true;
        }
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
            if (!b.level.hasChunkAt(BlockPos.containing(next))) {
                // never load a chunk for a bolt
                it.remove();
                continue;
            }
            var block = b.level.clip(new ClipContext(b.pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, b.shooter));
            Vec3 end = block.getType() == HitResult.Type.MISS ? next : block.getLocation();
            // the first body the line itself passes through, as a projectile finds it; never the shooter's mount or riders
            LivingEntity struck = null;
            double best = Double.MAX_VALUE;
            Entity root = b.shooter.getRootVehicle();
            for (var e : b.level.getEntities(b.shooter, new AABB(b.pos, end).inflate(1.0),
                    e -> e instanceof LivingEntity le && le.isAlive() && le.isPickable() && !(e instanceof Enemy) && !e.isSpectator()
                            && e.getRootVehicle() != root)) {
                AABB box = e.getBoundingBox().inflate(e.getPickRadius());
                double dd;
                if (box.contains(b.pos)) {
                    dd = 0;
                } else {
                    var hit = box.clip(b.pos, end);
                    if (hit.isEmpty()) continue;
                    dd = b.pos.distanceToSqr(hit.get());
                }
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
    }
}
