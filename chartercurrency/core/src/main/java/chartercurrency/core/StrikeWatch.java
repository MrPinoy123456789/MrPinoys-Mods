package chartercurrency.core;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Coin a player struck at the Mint in the last hour, so a {@code /pay} soon after a strike can be marked in the
 * analytics line (owner accepted alts and the Mint cap on 2026-11-09 and asked to see strike then pay). Memory only:
 * a restart forgets, which only hides a pay right after it. Pure, with the clock passed in; not thread safe, used on
 * the server thread.
 */
public final class StrikeWatch {

    /** How far back a strike counts. */
    public static final long WINDOW_MILLIS = 60L * 60 * 1000;
    /** Past this many players tracked, a strike sweeps out everyone whose strikes have all aged out. */
    static final int SWEEP_AT = 512;

    private record Strike(long at, long marks) {}

    private final Map<UUID, Deque<Strike>> strikes = new HashMap<>();

    /** A strike of {@code marks} by {@code player} at {@code now}. Nothing for a zero strike. */
    public void struck(UUID player, long now, long marks) {
        if (player == null || marks <= 0) return;
        if (strikes.size() >= SWEEP_AT) sweep(now);
        strikes.computeIfAbsent(player, k -> new ArrayDeque<>()).addLast(new Strike(now, marks));
    }

    /** Marks the player struck in the hour before {@code now}; 0 for none. */
    public long struckWithin(UUID player, long now) {
        Deque<Strike> list = player == null ? null : strikes.get(player);
        if (list == null) return 0;
        prune(list, now);
        if (list.isEmpty()) {
            strikes.remove(player);
            return 0;
        }
        long sum = 0;
        for (Strike s : list) sum = sum > Long.MAX_VALUE - s.marks() ? Long.MAX_VALUE : sum + s.marks();
        return sum;
    }

    /** How many players have a strike still being watched. */
    public int tracked() {
        return strikes.size();
    }

    private void sweep(long now) {
        for (Iterator<Deque<Strike>> it = strikes.values().iterator(); it.hasNext(); ) {
            Deque<Strike> list = it.next();
            prune(list, now);
            if (list.isEmpty()) it.remove();
        }
    }

    private static void prune(Deque<Strike> list, long now) {
        while (!list.isEmpty() && now - list.peekFirst().at() >= WINDOW_MILLIS) list.removeFirst();
    }
}
