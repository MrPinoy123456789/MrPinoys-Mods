package foundry.core;

/** Pure helpers for moving a recharge on after a pause (FoundryCooldowns.shift). */
public final class Cooldowns {
    private Cooldowns() {}

    /**
     * The tick {@code at} after a pause of {@code ticks} that began at {@code from}: a recharge still running when the
     * pause began ({@code at > from}) moves on by the pause, so it has as long left as it had. One already over before
     * the pause, and the "never set" mark {@link Long#MIN_VALUE}, stay as they are.
     */
    public static long shifted(long at, long from, long ticks) {
        if (ticks <= 0 || at == Long.MIN_VALUE || at <= from) return at;
        return at > Long.MAX_VALUE - ticks ? Long.MAX_VALUE : at + ticks;
    }
}
