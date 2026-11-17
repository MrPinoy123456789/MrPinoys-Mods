package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The Tide Trident's pull (owner, 2026-11-14: "trident throw shortly after hit can right click again to pull user to
 * the target"). A thrown trident that hurt something remembers it (mark_pull); a fresh right click within the window
 * pulls the thrower to it, stopping short, once per throw. The pull follows the target, not the trident. Nothing
 * happens when the target is gone, in another world or out of range. Server thread only.
 */
public final class TidePull {
    /** How fast the pull may carry the thrower, blocks a tick (Effects.pullTo). */
    static final double SPEED = 3.0;

    private record Mark(String contentId, LivingEntity target, long until, double range) {}

    private static final Map<UUID, Mark> MARKS = new HashMap<>();

    private TidePull() {}

    /** The thrown weapon hurt {@code target}: a pull to it is ready for {@code window} ticks. */
    static void mark(ServerPlayer thrower, String contentId, LivingEntity target, int window, double range) {
        MARKS.put(thrower.getUUID(), new Mark(contentId, target, thrower.level().getServer().getTickCount() + window, range));
    }

    /** The target a pull would go to now, or null. */
    private static LivingEntity target(ServerPlayer thrower, String contentId) {
        Mark m = MARKS.get(thrower.getUUID());
        if (m == null) return null;
        if (m.until() < thrower.level().getServer().getTickCount() || !m.contentId().equals(contentId)) {
            MARKS.remove(thrower.getUUID());
            return null;
        }
        LivingEntity t = m.target();
        if (!t.isAlive() || t.isRemoved() || t.level() != thrower.level() || t.distanceTo(thrower) > m.range()) return null;
        return t;
    }

    /** True when a right click now would pull (the pull_ready condition). */
    static boolean ready(ServerPlayer thrower, String contentId) {
        return target(thrower, contentId) != null;
    }

    /** Pulls the thrower to the marked target, stopping {@code stop} blocks short, and spends the mark. */
    static boolean pull(ServerPlayer thrower, String contentId, double stop) {
        LivingEntity t = target(thrower, contentId);
        MARKS.remove(thrower.getUUID());
        if (t == null) return false;
        Vec3 way = t.position().subtract(thrower.position());
        double far = way.length();
        if (far <= stop) return true;
        Effects.pullTo(thrower, thrower.position().add(way.scale((far - stop) / far)), SPEED);
        return true;
    }

    static void forget(UUID player) {
        MARKS.remove(player);
    }

    static void clear() {
        MARKS.clear();
    }
}
