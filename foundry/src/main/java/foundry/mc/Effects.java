package foundry.mc;

import foundry.core.mechanics.Step;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The look and push of weapon hits: knockback and particle shapes (rings, bursts, lines, columns, arcs and spirals) for
 * the {@code knockback} and {@code particle_shape} actions. Everything is vanilla particles and motion, so Bedrock
 * players see and feel it too.
 */
public final class Effects {
    private Effects() {}

    /**
     * Pushes {@code target} away from {@code from}, across the ground by {@code strength} and up by {@code lift}; a
     * negative strength pulls it in (an undertow).
     */
    static void knock(ServerPlayer from, LivingEntity target, double strength, double lift) {
        knockFrom(from.position(), from, target, strength, lift);
    }

    /** As {@link #knock}, away from a spot (where a bolt burst); straight below it, along the caster's look. */
    static void knockFrom(Vec3 centre, ServerPlayer from, LivingEntity target, double strength, double lift) {
        Vec3 away = target.position().subtract(centre);
        Vec3 flat = new Vec3(away.x, 0, away.z);
        flat = flat.lengthSqr() < 1.0E-4 ? from.getLookAngle().multiply(1, 0, 1) : flat;
        flat = flat.normalize().scale(strength * (1 - target.getAttributeValue(
                net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)));
        target.push(flat.x, lift, flat.z);
        target.syncVelocity = true;
    }

    /**
     * Pulls a target straight at the caster at {@code speed} blocks a tick, plus {@code lift}, through the air rather than
     * along the ground, so a flyer comes down to them; a glide ends. Knockback resistance counts, as for a shove.
     */
    public static void yank(ServerPlayer from, LivingEntity target, double speed, double lift) {
        // a boss or a very heavy mob (100 health or more) is pulled a quarter as hard (the Tide Net, owner 2026-11-11)
        if (heavy(target)) speed *= 0.25;
        Vec3 toward = from.position().subtract(target.position());
        toward = toward.lengthSqr() < 1.0E-4 ? Vec3.ZERO : toward.normalize().scale(speed * (1 - target.getAttributeValue(
                net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)));
        if (target instanceof ServerPlayer glider && glider.isFallFlying()) glider.stopFallFlying();
        target.setDeltaMovement(toward.x, toward.y + lift, toward.z);
        target.syncVelocity = true;
    }

    /** A boss, or a mob with 100 health or more: pulled a quarter as hard. */
    public static boolean heavy(LivingEntity target) {
        var type = target.getType();
        return type == net.minecraft.world.entity.EntityTypes.ENDER_DRAGON || type == net.minecraft.world.entity.EntityTypes.WITHER
                || type == net.minecraft.world.entity.EntityTypes.WARDEN || type == net.minecraft.world.entity.EntityTypes.ELDER_GUARDIAN
                || (!(target instanceof ServerPlayer) && target.getMaxHealth() >= 100);
    }

    /**
     * How hard a yank pulls: {@code speed}, or with a {@code reel} a tenth of the distance a tick up to that, which is what a
     * fishing rod does and about what air drag lets carry a target the whole way in.
     */
    public static double reeled(ServerPlayer from, LivingEntity target, double speed, double reel) {
        return reel <= 0 ? speed : Math.max(speed, Math.min(reel, from.distanceTo(target) * 0.1));
    }

    /**
     * The caster is pulled to a spot at up to {@code speed} blocks a tick: enough to carry them there through air drag, with a
     * little lift so they clear the ground. The fall is forgotten.
     */
    static void pullTo(ServerPlayer player, Vec3 spot, double speed) {
        Vec3 way = spot.subtract(player.position());
        double pull = Math.min(speed, way.length() * 0.1 + 0.3);
        Vec3 v = way.lengthSqr() < 1.0E-4 ? Vec3.ZERO : way.normalize().scale(pull);
        // gravity spends an upward push more slowly than air drag spends a level one: this much climbs about that far
        double up = way.y > 0 ? Math.min(v.y, Math.sqrt(0.2 * way.y)) : v.y;
        player.setDeltaMovement(v.x, up + 0.25, v.z);
        player.syncVelocity = true;
        player.resetFallDistance();
        if (player.connection != null) player.connection.resetFlyingTicks();
    }

    /**
     * Draws a shape, centred on the struck entity (or the caster): a {@code ring} on the ground around it, a
     * {@code burst} out from its middle, a {@code line} from the caster's hand to it, a {@code column} rising from it,
     * an {@code arc} sweeping in front of the caster (a blade's swing), or a {@code spiral} climbing around it.
     * {@code colour} draws coloured dust in place of the particle.
     */
    static void shape(ServerLevel level, ServerPlayer caster, LivingEntity struck, Step action) {
        LivingEntity at = struck != null ? struck : caster;
        shapeAt(level, caster, at.position(), at.getBbHeight(), action, at == caster);
    }

    /** As {@link #shape}, centred on a spot (where a bolt burst) as if something {@code tall} blocks high stood there. */
    static void shapeAt(ServerLevel level, ServerPlayer caster, Vec3 feet, double tall, Step action) {
        shapeAt(level, caster, feet, tall, action, false);
    }

    private static void shapeAt(ServerLevel level, ServerPlayer caster, Vec3 feet, double tall, Step action, boolean onCaster) {
        ParticleOptions particle = particle(action);
        if (particle == null) return;
        String shape = action.param("shape", "ring");
        int count = action.intParam("count", 24);
        double r = action.decimalParam("radius", 1.5);
        double h = action.decimalParam("height", 0.1);
        Vec3 base = feet.add(0, h, 0);
        switch (shape) {
            case "ring" -> {
                for (int i = 0; i < count; i++) {
                    double a = Math.PI * 2 * i / count;
                    send(level, particle, base.x + Math.cos(a) * r, base.y, base.z + Math.sin(a) * r);
                }
            }
            case "burst" -> {
                Vec3 mid = feet.add(0, tall / 2, 0);
                var random = level.getRandom();
                for (int i = 0; i < count; i++) {
                    Vec3 d = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize().scale(r * random.nextDouble());
                    send(level, particle, mid.x + d.x, mid.y + d.y, mid.z + d.z);
                }
            }
            case "line" -> {
                Vec3 from = caster.getEyePosition().add(0, -0.3, 0);
                Vec3 to = onCaster ? from.add(caster.getLookAngle().scale(r)) : feet.add(0, tall / 2, 0);
                for (int i = 0; i <= count; i++) {
                    Vec3 p = from.lerp(to, (double) i / count);
                    send(level, particle, p.x, p.y, p.z);
                }
            }
            case "column" -> {
                for (int i = 0; i < count; i++) {
                    double y = r * i / Math.max(1, count - 1);
                    send(level, particle, base.x, base.y + y, base.z);
                }
            }
            case "arc" -> {
                // a half circle in front of the caster at chest height, from their right to their left
                double yaw = Math.toRadians(caster.getYRot());
                Vec3 c = caster.position().add(0, 1.1 + h, 0);
                for (int i = 0; i < count; i++) {
                    double a = yaw - Math.PI / 2 + Math.PI * i / Math.max(1, count - 1);
                    send(level, particle, c.x - Math.sin(a) * r, c.y + Math.sin(i * 0.4) * 0.05, c.z + Math.cos(a) * r);
                }
            }
            case "spiral" -> {
                double height = Math.max(1, tall);
                for (int i = 0; i < count; i++) {
                    double t = (double) i / count;
                    double a = t * Math.PI * 6;
                    send(level, particle, base.x + Math.cos(a) * r, base.y + t * height, base.z + Math.sin(a) * r);
                }
            }
            default -> { }
        }
    }

    /** A straight line of particles from one point to another, about three to a block, at most 48. */
    static void line(ServerLevel level, ParticleOptions particle, Vec3 from, Vec3 to) {
        int n = (int) Math.min(48, Math.max(2, from.distanceTo(to) * 3));
        for (int i = 0; i <= n; i++) {
            Vec3 p = from.lerp(to, (double) i / n);
            send(level, particle, p.x, p.y, p.z);
        }
    }

    private static ParticleOptions particle(Step action) {
        String colour = action.param("colour", "");
        if (!colour.isEmpty()) {
            return new DustParticleOptions(Integer.parseInt(colour.substring(1), 16), (float) action.decimalParam("size", 1.0));
        }
        var type = BuiltInRegistries.PARTICLE_TYPE.getValue(Identifier.parse(action.param("particle", "minecraft:end_rod")));
        return type instanceof SimpleParticleType s ? s : ParticleTypes.END_ROD;
    }

    private static void send(ServerLevel level, ParticleOptions particle, double x, double y, double z) {
        level.sendParticles(particle, x, y, z, 1, 0, 0, 0, 0);
    }
}
