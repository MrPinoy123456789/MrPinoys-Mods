package foundry.core.mechanics;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Runs a mechanic with the safety rules: cooldown, probability, a per-actor rate limit and a re-entrancy guard so
 * an action can never set off another mechanic in the same call. Pure; the world is reached only through {@link Host}.
 * Not thread safe: call on the server thread.
 */
public final class MechanicRunner {
    /** Most firings one actor may start inside {@link #WINDOW_TICKS}. */
    public static final int MAX_FIRES_PER_WINDOW = 20;
    public static final long WINDOW_TICKS = 20;

    public interface Host {
        long nowTick();
        /** True when the condition holds for the actor (or the hit entity, for a {@code target "hit"} condition). */
        boolean holds(Step condition);
        boolean roll(double probability);
        /** Performs one validated action. Must not fire mechanics. */
        void perform(Step action);

        /** Ticks taken off this mechanic's cooldown (the Quickcast enchantment); never below one tick. */
        default int cooldownCut(MechanicDef m) {
            return 0;
        }
    }

    public enum Outcome { RAN, ON_COOLDOWN, CONDITION_FAILED, CHANCE_FAILED, RATE_LIMITED, REENTERED }

    private final Map<String, Long> readyAt = new HashMap<>();
    private final Map<String, Deque<Long>> recent = new HashMap<>();
    private boolean running;

    /** Ticks until the mechanic may run again, or 0 when it is ready. */
    public long cooldownLeft(String actor, String contentId, int mechanicIndex, long now) {
        return Math.max(0, readyAt.getOrDefault(actor + "|" + contentId + "|" + mechanicIndex, 0L) - now);
    }

    /**
     * Gives back {@code ticks} of a running recharge (a parry that landed), never past ready. Returns the tick the
     * mechanic is now ready at.
     */
    public long refund(String actor, String contentId, int mechanicIndex, long ticks, long now) {
        String key = actor + "|" + contentId + "|" + mechanicIndex;
        Long at = readyAt.get(key);
        if (at == null || at <= now) return now;
        long next = Math.max(now, at - ticks);
        readyAt.put(key, next);
        return next;
    }

    /**
     * Makes a mechanic recharge until {@code until} if that is later than it would be ready now (set_cooldown); never
     * shortens a recharge. Returns the tick the mechanic is now ready at.
     */
    public long extend(String actor, String contentId, int mechanicIndex, long until) {
        String key = actor + "|" + contentId + "|" + mechanicIndex;
        long next = Math.max(until, readyAt.getOrDefault(key, 0L));
        readyAt.put(key, next);
        return next;
    }

    /**
     * Moves every recharge {@code actor} holds on after a pause that began at {@code from} and lasted {@code ticks}
     * (FoundryCooldowns.shift): one still running when the pause began keeps the time it had left.
     */
    public void shift(String actor, long from, long ticks) {
        String prefix = actor + "|";
        readyAt.replaceAll((key, at) -> key.startsWith(prefix) ? foundry.core.Cooldowns.shifted(at, from, ticks) : at);
    }

    /** True when the mechanic's conditions hold and it is off cooldown: the check a hold-to-charge start makes. */
    public boolean ready(String actor, String contentId, int mechanicIndex, MechanicDef m, Host host) {
        if (running) return false;
        for (Step c : m.conditions()) {
            if (!host.holds(c)) return false;
        }
        return cooldownLeft(actor, contentId, mechanicIndex, host.nowTick()) <= 0;
    }

    public Outcome fire(String actor, String contentId, int mechanicIndex, MechanicDef m, Host host) {
        return fire(actor, contentId, mechanicIndex, m, host, true);
    }

    /**
     * As {@link #fire(String, String, int, MechanicDef, Host)}. {@code checkConditions} false runs a charged mechanic
     * whose conditions were checked when the hold began, so letting go of sneak mid-hold does not change what fires.
     */
    public Outcome fire(String actor, String contentId, int mechanicIndex, MechanicDef m, Host host, boolean checkConditions) {
        if (running) return Outcome.REENTERED;
        long now = host.nowTick();
        Deque<Long> window = recent.computeIfAbsent(actor, k -> new ArrayDeque<>());
        while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_TICKS) window.pollFirst();
        if (window.size() >= MAX_FIRES_PER_WINDOW) return Outcome.RATE_LIMITED;

        String key = actor + "|" + contentId + "|" + mechanicIndex;
        // Conditions first: a sneak-only power on cooldown must not answer a plain right click.
        for (Step c : m.conditions()) {
            if (checkConditions && !host.holds(c)) return Outcome.CONDITION_FAILED;
        }
        if (m.cooldownTicks() > 0 && readyAt.getOrDefault(key, 0L) > now) return Outcome.ON_COOLDOWN;
        if (m.probability() < 1.0 && !host.roll(m.probability())) return Outcome.CHANCE_FAILED;

        window.addLast(now);
        if (m.cooldownTicks() > 0) readyAt.put(key, now + Math.max(1, m.cooldownTicks() - host.cooldownCut(m)));
        running = true;
        try {
            int count = 0;
            for (Step a : m.actions()) {
                if (++count > MechanicDef.MAX_ACTIONS) break;
                host.perform(a);
            }
        } finally {
            running = false;
        }
        return Outcome.RAN;
    }
}
