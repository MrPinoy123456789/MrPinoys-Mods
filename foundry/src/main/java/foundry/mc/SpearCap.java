package foundry.mc;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** The gliding spear cap (the SpearGlideCap mixin): a gliding charge counts no more than glideSpearSpeedCap. */
public final class SpearCap {
    private SpearCap() {}

    /**
     * The speed a spear's charge counts for this attacker, in blocks a second: as vanilla gives it, or, while the
     * attacker glides (an elytra, a glider or race wings), no longer than the cap. Returns the same vector when unchanged.
     */
    public static Vec3 capped(Entity attacker, Vec3 motion) {
        if (!(attacker instanceof LivingEntity living) || !living.isFallFlying() || motion == null) return motion;
        double cap = RaceTraitsRuntime.traits().glideSpearSpeedCap();
        if (cap <= 0) return motion;
        double speed = motion.length();
        return speed > cap ? motion.scale(cap / speed) : motion;
    }
}
