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
 * Fairy Fire (the Everdelle Wand's sparkle bolts, owner 2026-11-11): the target burns and its armour is halved for the
 * same time, with pink dust circling it. A new bolt sets the time again; it never stacks. Fire resistance stops the burn
 * (vanilla's own rule), not the armour cut, and the cut ends exactly when the Fairy Fire does, or at once if the target
 * dies. The cut is a transient attribute modifier, so it is never saved with a player or a mob.
 */
public final class FairyFire {
    public static final Identifier MODIFIER = Identifier.fromNamespaceAndPath("foundry", "fairy_fire");

    record Burn(LivingEntity target, long until, int colour) {}

    private static final Map<UUID, Burn> BURNS = new HashMap<>();

    private FairyFire() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(FairyFire::tick);
    }

    /** Sets the target alight for ticks with its armour cut by this share (0.5 halves it). Public for tests. */
    public static void light(LivingEntity target, int ticks, double armourCut, int colour) {
        if (!target.isAlive() || target.level().getServer() == null) return;
        long now = target.level().getServer().getTickCount();
        target.igniteForTicks(Math.max(target.getRemainingFireTicks(), ticks));
        var armour = target.getAttribute(Attributes.ARMOR);
        if (armour != null) {
            // Runesteel shrugs off a share of the cut (PierceGuard)
            armour.addOrUpdateTransientModifier(new AttributeModifier(MODIFIER, -PierceGuard.cut(target, armourCut),
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        BURNS.put(target.getUUID(), new Burn(target, now + ticks, colour));
    }

    /** True while this target has Fairy Fire (for tests). */
    public static boolean on(LivingEntity target) {
        Burn b = BURNS.get(target.getUUID());
        return b != null && b.target() == target;
    }

    private static void tick(MinecraftServer server) {
        if (BURNS.isEmpty()) return;
        long now = server.getTickCount();
        for (Burn b : new ArrayList<>(BURNS.values())) {
            LivingEntity t = b.target();
            if (t.isRemoved() || !t.isAlive() || now >= b.until()) {
                putOut(t);
                BURNS.remove(t.getUUID(), b);
                continue;
            }
            if (now % 2 == 0 && t.level() instanceof ServerLevel level) {
                // three motes chasing each other round the target, rising and falling
                for (int k = 0; k < 3; k++) {
                    double a = now * 0.35 + k * Math.PI * 2 / 3;
                    double r = Math.max(0.5, t.getBbWidth() * 0.8);
                    double y = t.getY() + t.getBbHeight() * (0.5 + 0.35 * Math.sin(now * 0.2 + k));
                    level.sendParticles(new DustParticleOptions(b.colour(), 1.0f), t.getX() + Math.cos(a) * r, y,
                            t.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
                }
            }
        }
    }

    private static void putOut(LivingEntity t) {
        var armour = t.getAttribute(Attributes.ARMOR);
        if (armour != null) armour.removeModifier(MODIFIER);
    }

    static void clear() {
        BURNS.values().forEach(b -> putOut(b.target()));
        BURNS.clear();
    }
}
