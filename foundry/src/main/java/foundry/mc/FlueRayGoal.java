package foundry.mc;

import foundry.core.NetherMobRules;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * The Flue Keeper's ray: when it has a player in sight within {@link NetherMobRules#RAY_RANGE}, it glows for a second
 * (the warning), then a line of light hits that player for {@link NetherMobRules#RAY_DAMAGE}, credited to the Flue
 * Keeper. A goal, so it runs only while the mob's own AI runs (near a player), like any vanilla attack. No block is
 * touched and nothing is set alight.
 */
public final class FlueRayGoal extends Goal {
    private static final DustParticleOptions LIGHT = new DustParticleOptions(0xFFE9A0, 1.0f);
    private final Mob mob;
    private long readyAt;
    private int windup;
    private ServerPlayer target;

    FlueRayGoal(Mob mob) {
        this.mob = mob;
    }

    private ServerPlayer aim() {
        if (!(mob.getTarget() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || p.isCreative()) return null;
        if (mob.distanceToSqr(p) > NetherMobRules.RAY_RANGE * NetherMobRules.RAY_RANGE || !mob.hasLineOfSight(p)) return null;
        return p;
    }

    @Override
    public boolean canUse() {
        if (mob.level().getGameTime() < readyAt) return false;
        target = aim();
        return target != null;
    }

    @Override
    public boolean canContinueToUse() {
        return windup > 0 && target != null && target.isAlive();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        windup = NetherMobRules.RAY_WINDUP;
        if (mob.level() instanceof ServerLevel level) {
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 0.8f, 1.6f);
        }
    }

    @Override
    public void tick() {
        if (!(mob.level() instanceof ServerLevel level)) return;
        if (target != null) mob.getLookControl().setLookAt(target);
        if (windup % 4 == 0) {
            level.sendParticles(ParticleTypes.END_ROD, mob.getX(), mob.getY() + mob.getBbHeight() * 0.6, mob.getZ(), 4, 0.4, 0.4, 0.4, 0.01);
        }
        if (--windup > 0) return;
        if (target != null && aim() == target) fire(mob, target);
        readyAt = level.getGameTime() + NetherMobRules.RAY_RECHARGE;
    }

    /** The ray itself: a line of light and the hit. Public so a test can drive it. */
    public static boolean fire(Mob mob, LivingEntity target) {
        if (!(mob.level() instanceof ServerLevel level)) return false;
        Effects.line(level, LIGHT, mob.getEyePosition(), target.getEyePosition().subtract(0, 0.4, 0));
        level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.HOSTILE, 1f, 1.4f);
        return target.hurtServer(level, level.damageSources().indirectMagic(mob, mob), NetherMobRules.RAY_DAMAGE);
    }
}
