package foundry.core;

/**
 * One player's Wall Scrabble (the Goblins): a fresh press of jump in the air beside a wall kicks them up it. A set number of
 * kicks each time off the ground, all back on landing, at least a gap apart. Pure, so it can be tested.
 */
public final class WallKick {
    /** Ticks in the air before a press counts: the ground jump's own press can arrive in the tick the player lifts off. */
    static final int SETTLE = 2;
    private boolean held;
    private int used;
    private int airTicks;
    private long nextAt = Long.MIN_VALUE;
    private boolean kicked;
    private long lastCling = Long.MIN_VALUE;
    private long refillAt;

    /**
     * Feeds one tick and answers whether to kick now. {@code grounded} is anything that ends a time in the air (on the
     * ground, in water, riding, flying, gliding or on a ladder).
     */
    public boolean tick(boolean jumpHeld, boolean grounded, boolean byWall, long now, RaceTraits.Scrabble scrabble) {
        boolean pressed = jumpHeld && !held;
        held = jumpHeld;
        if (grounded) {
            used = 0;
            airTicks = 0;
            return false;
        }
        airTicks++;
        if (!pressed || !byWall || airTicks <= SETTLE || used >= scrabble.kicks() || now < nextAt) return false;
        used++;
        nextAt = now + scrabble.gap();
        kicked = true;
        return true;
    }

    /** One tick holding on to a wall: a kick comes back each refill. True when one just did. */
    public boolean cling(long now, RaceTraits.Scrabble scrabble) {
        boolean held = lastCling == now - 1;
        lastCling = now;
        if (!held) refillAt = now + scrabble.clingRefill();
        if (now < refillAt || used == 0) return false;
        used--;
        refillAt = now + scrabble.clingRefill();
        return true;
    }

    /** Moves the gap between kicks on after a pause (FoundryCooldowns.shift); a cling refill restarts by itself. */
    public void shift(long from, long ticks) {
        nextAt = Cooldowns.shifted(nextAt, from, ticks);
    }

    /** Kicks left this time off the ground. */
    public int left(RaceTraits.Scrabble scrabble) {
        return Math.max(0, scrabble.kicks() - used);
    }

    /** True once this player has ever kicked, so the hint stops. */
    public boolean kicked() {
        return kicked;
    }
}
