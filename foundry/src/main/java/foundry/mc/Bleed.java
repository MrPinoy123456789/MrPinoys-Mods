package foundry.mc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * A stacking bleed (the Oathblade, owner 2026-11-11: "Add a stacking bleed damage to the oath blade"). Each blow adds a
 * stack, up to a cap, and sets the bleed to last its seconds again. Every second it does a little magic damage a stack,
 * credited to the wielder: armour does not block it, Protection eases it. Red dust drips from the target, and the
 * wielder sees "Bleed 2/3" on the action bar. A bleed tick never knocks the target back and never takes the hit delay a
 * blow would need, so it costs the next swing nothing. It ends when its time runs out or the target dies.
 */
public final class Bleed {
    /** One target's bleed: who cut them, how deep, until when, and when it bites next. */
    record Wound(LivingEntity target, UUID attacker, int stacks, int max, double perStack, long until, long next, int colour) {}

    private static final Map<UUID, Wound> WOUNDS = new HashMap<>();

    private Bleed() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Bleed::tick);
    }

    /** A blow landed: one more stack (up to max) and the full time again. Public for tests. */
    public static void cut(ServerPlayer attacker, LivingEntity target, double perStack, int seconds, int max, int colour) {
        if (!target.isAlive() || target == attacker) return;
        long now = attacker.level().getServer().getTickCount();
        Wound had = WOUNDS.get(target.getUUID());
        boolean live = had != null && had.until() > now && had.target() == target;
        int stacks = Math.min(max, (live ? had.stacks() : 0) + 1);
        long next = live ? had.next() : now + 20;
        WOUNDS.put(target.getUUID(), new Wound(target, attacker.getUUID(), stacks, max, perStack, now + seconds * 20L, next, colour));
        if (attacker.level() instanceof ServerLevel level) {
            level.sendParticles(new DustParticleOptions(colour, 1.0f), target.getX(), target.getY() + target.getBbHeight() * 0.6,
                    target.getZ(), 4 + 2 * stacks, 0.25, 0.3, 0.25, 0.01);
        }
        attacker.sendSystemMessage(Component.literal(line(stacks, max)), true);
    }

    /** The wielder's action bar line. */
    public static String line(int stacks, int max) {
        return "Bleed " + stacks + "/" + max;
    }

    /** Stacks on this target now, 0 for none (for tests). */
    public static int stacks(LivingEntity target) {
        Wound w = WOUNDS.get(target.getUUID());
        return w == null || w.target() != target ? 0 : w.stacks();
    }

    private static void tick(MinecraftServer server) {
        if (WOUNDS.isEmpty()) return;
        long now = server.getTickCount();
        for (Wound w : new ArrayList<>(WOUNDS.values())) {
            LivingEntity t = w.target();
            if (t.isRemoved() || !t.isAlive() || now >= w.until()) {
                WOUNDS.remove(t.getUUID(), w);
                continue;
            }
            if (now < w.next()) continue;
            // a blow's hit delay still running would swallow the bite: wait for it rather than spend it
            if (t.damageCooldownTime > 10) continue;
            bite(server, w);
            WOUNDS.put(t.getUUID(), new Wound(t, w.attacker(), w.stacks(), w.max(), w.perStack(), w.until(), now + 20, w.colour()));
        }
    }

    private static void bite(MinecraftServer server, Wound w) {
        LivingEntity t = w.target();
        if (!(t.level() instanceof ServerLevel level)) return;
        ServerPlayer attacker = server.getPlayerList().getPlayer(w.attacker());
        var source = attacker != null ? level.damageSources().indirectMagic(attacker, attacker) : level.damageSources().magic();
        int cooldown = t.damageCooldownTime;
        Vec3 motion = t.getDeltaMovement();
        t.damageCooldownTime = 0;
        t.hurtServer(level, source, (float) (w.perStack() * w.stacks()));
        // no knockback from a bleed, and no hit delay that would blunt the next blow
        t.setDeltaMovement(motion);
        t.syncVelocity = false;
        t.damageCooldownTime = cooldown;
        level.sendParticles(new DustParticleOptions(w.colour(), 0.9f), t.getX(), t.getY() + t.getBbHeight() * 0.5, t.getZ(),
                3 + 2 * w.stacks(), 0.2, 0.35, 0.2, 0.0);
    }

    static void clear() {
        WOUNDS.clear();
    }
}
