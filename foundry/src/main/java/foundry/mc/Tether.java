package foundry.mc;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The Skarn Harpoon's Tether (owner, 2026-11-27): a harpoon that hurt its target hooks it on a line, and for the line's
 * time the thrower reels it in with a tug every so often. The numbers are the {@code tether} action's, in the item file.
 * The line ends when its time is up, the thrower throws again, either of them dies or leaves the world, the target comes
 * within {@code stop} blocks, or it gets more than {@code snap} blocks away (the line snaps). A player is reeled only
 * while the thrower could hurt them (FoundryProtection, asked at every tug). A target riding something tugs what it
 * rides. The Java fishing line stays drawn the whole time (Bolts); a thin line of dust is drawn for everyone, as Bedrock
 * players see no fishing line. Server thread only.
 */
public final class Tether {
    private static final DustParticleOptions LINE = new DustParticleOptions(0xCFE3EA, 0.6f);

    private static final class Hook {
        /** Kept as is: a gametest player is not on the player list. */
        final ServerPlayer owner;
        final LivingEntity target;
        final int every;
        final double strength;
        final double stop;
        final double snap;
        int left;
        int age;

        Hook(ServerPlayer owner, LivingEntity target, int ticks, int every, double strength, double stop, double snap) {
            this.owner = owner;
            this.target = target;
            this.left = ticks;
            this.every = Math.max(1, every);
            this.strength = strength;
            this.stop = stop;
            this.snap = snap;
        }
    }

    /** One line per thrower: a new hook replaces the old. */
    private static final Map<UUID, Hook> HOOKS = new HashMap<>();

    private Tether() {}

    /** Hooks {@code target} for {@code ticks}, tugging every {@code every} ticks at {@code strength} blocks a tick. */
    static void hook(ServerPlayer thrower, LivingEntity target, int ticks, int every, double strength, double stop, double snap) {
        HOOKS.put(thrower.getUUID(), new Hook(thrower, target, ticks, every, strength, stop, snap));
    }

    /** True while this thrower's line holds this target (Bolts keeps the fishing line drawn). */
    static boolean holds(UUID thrower, LivingEntity target) {
        Hook h = HOOKS.get(thrower);
        return h != null && h.target == target;
    }

    /** Ticks this thrower's line on this target has left, 0 for none. */
    static int ticksLeft(UUID thrower, LivingEntity target) {
        Hook h = HOOKS.get(thrower);
        return h != null && h.target == target ? h.left : 0;
    }

    /** For tests: the entity this thrower has on the line, or null. */
    public static LivingEntity hooked(UUID thrower) {
        Hook h = HOOKS.get(thrower);
        return h == null ? null : h.target;
    }

    static void tick(MinecraftServer server) {
        if (HOOKS.isEmpty()) return;
        Iterator<Hook> it = HOOKS.values().iterator();
        while (it.hasNext()) {
            Hook h = it.next();
            if (!step(h.owner, h)) it.remove();
        }
    }

    /** One tick of a line; false when it is over. */
    private static boolean step(ServerPlayer owner, Hook h) {
        LivingEntity t = h.target;
        if (owner.isRemoved() || !owner.isAlive() || t.isRemoved() || !t.isAlive() || t.level() != owner.level() || --h.left < 0) {
            return false;
        }
        double far = t.distanceTo(owner);
        if (far > h.snap) {
            ServerLevel level = owner.level();
            level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.LEAD_BREAK, SoundSource.PLAYERS, 1f, 1f);
            owner.sendSystemMessage(Component.literal("The line snapped."), true);
            return false;
        }
        if (far <= h.stop) return false;
        if (h.age++ % 4 == 0) draw(owner, t);
        if (h.age % h.every == 1 && foundry.api.FoundryProtection.mayAffect(owner, t)) tug(owner, t, h.strength);
        return true;
    }

    /** One pull toward the thrower: what the target rides, or the target, as a Snaghook's yank but gentle. */
    static void tug(ServerPlayer owner, LivingEntity target, double strength) {
        Entity root = target.getRootVehicle();
        if (root != target && !(root instanceof ServerPlayer)) {
            Vec3 way = owner.position().subtract(root.position());
            if (way.lengthSqr() < 1.0E-4) return;
            Vec3 v = way.normalize().scale(strength);
            root.setDeltaMovement(v.x, Math.max(root.getDeltaMovement().y, v.y), v.z);
            root.syncVelocity = true;
            return;
        }
        // no lift: a target kept on the ground drags to a stop in about a block, so a sprinter can still pull away
        Effects.yank(owner, target, strength, 0);
        owner.level().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.FISHING_BOBBER_RETRIEVE,
                SoundSource.PLAYERS, 0.6f, 0.7f);
    }

    private static void draw(ServerPlayer owner, LivingEntity t) {
        Vec3 from = owner.getEyePosition().add(0, -0.4, 0);
        Vec3 to = t.position().add(0, t.getBbHeight() / 2, 0);
        Vec3 step = to.subtract(from).scale(1 / 10.0);
        for (int i = 1; i < 10; i++) {
            Vec3 p = from.add(step.scale(i));
            owner.level().sendParticles(LINE, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    static void forget(UUID player) {
        HOOKS.remove(player);
    }

    static void clear() {
        HOOKS.clear();
    }
}
