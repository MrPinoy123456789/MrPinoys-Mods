package foundry.mc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Crack (the Runesteel Warhammer, owner 2026-11-17): a full strength blow takes a share off the target's armour for a
 * few seconds, stacking up to a limit; each blow sets the time again. Everyone hitting that target gains from it. The
 * cut is a transient attribute modifier, so it is never saved, and it ends when its time runs out or the target dies.
 */
public final class Crack {
    public static final Identifier MODIFIER = Identifier.fromNamespaceAndPath("foundry", "crack");

    record Cracked(LivingEntity target, int stacks, double share, long until) {}

    private static final Map<UUID, Cracked> CRACKED = new HashMap<>();

    private Crack() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Crack::tick);
    }

    /** Adds one stack of {@code share} off the armour, up to {@code max}, for {@code ticks}. Returns the stacks now. */
    public static int add(LivingEntity target, double share, int max, int ticks) {
        if (!target.isAlive() || target.level().getServer() == null) return 0;
        long now = target.level().getServer().getTickCount();
        Cracked old = CRACKED.get(target.getUUID());
        int stacks = old != null && old.target() == target ? Math.min(max, old.stacks() + 1) : 1;
        var armour = target.getAttribute(Attributes.ARMOR);
        if (armour != null) {
            // Runesteel shrugs off a share of the crack (PierceGuard)
            armour.addOrUpdateTransientModifier(new AttributeModifier(MODIFIER, -PierceGuard.cut(target, share * stacks),
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        CRACKED.put(target.getUUID(), new Cracked(target, stacks, share, now + ticks));
        if (target.level() instanceof ServerLevel level) {
            level.sendParticles(new DustParticleOptions(0x8A94AA, 1.2f), target.getX(), target.getY() + target.getBbHeight() * 0.6,
                    target.getZ(), 6 * stacks, 0.3, 0.3, 0.3, 0.02);
        }
        return stacks;
    }

    /** This target's stacks now (0 for none; for tests). */
    public static int stacks(LivingEntity target) {
        Cracked c = CRACKED.get(target.getUUID());
        return c != null && c.target() == target ? c.stacks() : 0;
    }

    private static void tick(MinecraftServer server) {
        if (CRACKED.isEmpty()) return;
        long now = server.getTickCount();
        for (Cracked c : new ArrayList<>(CRACKED.values())) {
            LivingEntity t = c.target();
            if (t.isRemoved() || !t.isAlive() || now >= c.until()) {
                var armour = t.getAttribute(Attributes.ARMOR);
                if (armour != null) armour.removeModifier(MODIFIER);
                CRACKED.remove(t.getUUID(), c);
            }
        }
    }

    static void clear() {
        for (Cracked c : CRACKED.values()) {
            var armour = c.target().getAttribute(Attributes.ARMOR);
            if (armour != null) armour.removeModifier(MODIFIER);
        }
        CRACKED.clear();
    }
}
