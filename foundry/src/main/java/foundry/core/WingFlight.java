package foundry.core;

/**
 * One Fairy's powered flight, the middle way between gliding only and rockets. Pure, so it can be tested.
 *
 * <ul>
 *   <li>Armed by a crouch (owner, 2026-11-15: "just make it so they have to crouch just before"): a fresh press of
 *   jump within {@code arm_ticks} of a fresh press of sneak arms the wings, on the ground or in the air, and they stay
 *   armed until the player lands. Unarmed, a jump press in the air does nothing: no beat, and the glide does not open
 *   ({@link #mayOpen}), so jump crits and hopping are safe. Sneak held or toggled on from long ago never arms.</li>
 *   <li>Wingbeats: armed and gliding, a fresh press of jump beats the wings, the press that opens the glide too: a lift
 *   and a little push forward. There are only a few; all come back after a moment on the ground, and one at a time,
 *   slowly, in the air. So a Fairy can climb out of a dive or over a hill, but cannot stay up for ever or keep pace
 *   with rockets.</li>
 *   <li>Lag spikes (owner, 2026-11-15): presses are read once a tick from the latest client input, so a burst of bunched
 *   packets is one press at most, beats are at least {@code beat_gap} ticks apart (a press sooner is not spent), and the
 *   arming crouch must be seen in an earlier tick than the jump.</li>
 *   <li>No takeoff leap (owner, 2026-11-15: "we don't need a leap") and no folding: sneak in the air only arms.</li>
 * </ul>
 */
public final class WingFlight {
    /** What to do this tick. */
    public enum Act { NONE, BEAT }

    /** Ticks on the ground before the wingbeats all come back. */
    static final int LANDED = 10;
    /** Ticks on the ground after the arming press before the wings disarm: the jump leaves the ground a tick or two late. */
    static final int DISARM = 4;

    private boolean held;
    private boolean sneaking;
    /** When sneak was last pressed fresh (Long.MIN_VALUE before the first). */
    private long sneakAt = Long.MIN_VALUE;
    private boolean armed;
    private long armedAt = Long.MIN_VALUE;
    /** When the wings last beat (Long.MIN_VALUE before the first): the next waits {@code beat_gap}. */
    private long lastBeat = Long.MIN_VALUE;
    private int charges = -1;
    private int grounded;
    private long refillAt = Long.MIN_VALUE;
    /** Until this tick wingbeats come back slowly, landing too (a PvP hit, CombatFlight). */
    private long slowUntil = Long.MIN_VALUE;
    /** The refill speed while slowed: 0.5 is half speed, 0 none at all. */
    private double slowSpeed = 1;

    /**
     * Wingbeats come back at {@code speed} times the usual rate until {@code until}, one at a time even on the ground
     * (owner, 2026-11-11: "should just be slow recharge in combat"); the ones left can still be spent. 0 stops them.
     */
    public void slowRefill(long now, long until, double speed) {
        speed = Math.max(0, Math.min(1, speed));
        // a refill already under way runs at the new speed from now: what was left of its wait is stretched
        if (refillAt != Long.MIN_VALUE && now >= slowUntil && speed > 0 && refillAt > now) {
            refillAt = now + (long) Math.ceil((refillAt - now) / speed);
        }
        if (until > slowUntil) slowUntil = until;
        slowSpeed = speed;
    }

    /** True while the refill is slowed. */
    public boolean refillSlowed(long now) {
        return now < slowUntil;
    }

    /** Ticks for one wingbeat to come back now, or -1 while none can. */
    long refillTicks(long now, RaceTraits.Flight f) {
        if (now >= slowUntil) return f.refill();
        if (slowSpeed <= 0) return -1;
        return (long) Math.ceil(f.refill() / slowSpeed);
    }

    /** One step of the one at a time refill. */
    private void refillStep(long now, RaceTraits.Flight f) {
        if (charges >= f.beats()) {
            refillAt = Long.MIN_VALUE;
            return;
        }
        long wait = refillTicks(now, f);
        if (wait < 0) return;
        if (refillAt == Long.MIN_VALUE) refillAt = now + wait;
        else if (now >= refillAt) {
            charges++;
            refillAt = charges < f.beats() ? now + wait : Long.MIN_VALUE;
        }
    }

    /**
     * Feeds one tick and answers what to do. {@code gliding} is the elytra glide; {@code onGround} is standing on
     * something (not in water, not riding).
     */
    public Act tick(boolean jumpHeld, boolean sneakHeld, boolean onGround, boolean gliding, long now, RaceTraits.Flight f) {
        if (charges < 0) charges = f.beats();
        boolean pressed = jumpHeld && !held;
        held = jumpHeld;
        if (sneakHeld && !sneaking) sneakAt = now;
        sneaking = sneakHeld;
        boolean slowed = now < slowUntil;
        if (onGround && !slowed) {
            if (++grounded >= LANDED) charges = f.beats();
            refillAt = Long.MIN_VALUE;
        } else {
            // slowly, one at a time, in the air (and on the ground too while a fight slows them)
            grounded = onGround ? grounded + 1 : 0;
            refillStep(now, f);
        }
        if (pressed && crouchedJustNow(now, f)) {
            armed = true;
            armedAt = now;
        } else if (onGround && armed && now - armedAt >= DISARM) {
            armed = false;  // landed: the next flight needs a crouch again
        }
        if (!pressed) return Act.NONE;
        boolean gapOver = lastBeat == Long.MIN_VALUE || now - lastBeat >= f.beatGap();
        if (armed(f) && gliding && gapOver && charges > 0 && f.beatLift() > 0) {
            lastBeat = now;
            charges--;
            if (refillAt == Long.MIN_VALUE && refillTicks(now, f) >= 0) refillAt = now + refillTicks(now, f);
            return Act.BEAT;
        }
        return Act.NONE;
    }

    /** True while the jump key was held at the last tick (a press is a jump held now that was not then). */
    public boolean jumpHeld() {
        return held;
    }

    /** Disarms the wings (in water: that is a landing too). */
    public void disarm() {
        armed = false;
    }

    /**
     * True when sneak was pressed fresh within {@code arm_ticks} before now, in an earlier tick than the jump, or arming is
     * off ({@code arm_ticks} 0). A crouch and a jump that arrive in the same tick (bunched after a lag spike, from a
     * player who was sneaking along a ledge and jumped later) do not arm.
     */
    private boolean crouchedJustNow(long now, RaceTraits.Flight f) {
        return f.armTicks() <= 0 || (sneakAt != Long.MIN_VALUE && now > sneakAt && now - sneakAt <= f.armTicks());
    }

    /** True while the wings are armed this time off the ground (always, with {@code arm_ticks} 0). */
    public boolean armed(RaceTraits.Flight f) {
        return f.armTicks() <= 0 || armed;
    }

    /**
     * True when a glide may open now: armed, or a fresh crouch just before this press (the glide request is read before
     * the tick that arms them). Unarmed, the glide stays shut, so a jump crit or a hop never opens the wings.
     */
    public boolean mayOpen(long now, RaceTraits.Flight f) {
        return armed(f) || crouchedJustNow(now, f);
    }

    /** Gives back {@code n} wingbeats, never past the most (the Glimmerlance's Skewer and Soar). */
    public void refund(int n, RaceTraits.Flight f) {
        if (charges < 0) charges = f.beats();
        charges = Math.min(f.beats(), charges + n);
    }

    /** Takes one wingbeat away (a Quake Maul's shockwave passing under); the slow refill starts. True when one was left. */
    public boolean spend(long now, RaceTraits.Flight f) {
        if (charges < 0) charges = f.beats();
        if (charges <= 0) return false;
        charges--;
        if (refillAt == Long.MIN_VALUE && refillTicks(now, f) >= 0) refillAt = now + refillTicks(now, f);
        return true;
    }

    /** Wingbeats left. */
    public int charges() {
        return Math.max(0, charges);
    }

    /**
     * Moves the wingbeat refill and a fight's slow refill on after a pause that began at {@code from} and lasted
     * {@code ticks} (FoundryCooldowns.shift).
     */
    public void shift(long from, long ticks) {
        refillAt = Cooldowns.shifted(refillAt, from, ticks);
        slowUntil = Cooldowns.shifted(slowUntil, from, ticks);
    }

    /**
     * The motion after a wingbeat, as {x, y, z}, from the motion before it and the way the Fairy looks ({@code lookX},
     * {@code lookZ}, the horizontal part of the look). The lift sets the climb (any fall is cancelled first, so a beat
     * always rises), the push adds speed the way they look, and the horizontal speed is capped at {@code maxSpeed} so
     * beats never stack into rocket speed. A Fairy already faster than the cap (out of a dive) keeps their speed: a beat
     * adds none, and never brakes them (2026-11-12, "flying and then it abruptly stopped").
     */
    public static double[] beat(double vx, double vy, double vz, double lookX, double lookZ, RaceTraits.Flight f, double maxSpeed) {
        double len = Math.sqrt(lookX * lookX + lookZ * lookZ);
        double nx = len == 0 ? 0 : lookX / len, nz = len == 0 ? 0 : lookZ / len;
        double x = vx + nx * f.beatPush(), z = vz + nz * f.beatPush();
        double h = Math.sqrt(x * x + z * z);
        double cap = Math.max(maxSpeed, Math.sqrt(vx * vx + vz * vz));
        if (h > cap) {
            x = x / h * cap;
            z = z / h * cap;
        }
        return new double[] {x, Math.max(0, vy) + f.beatLift(), z};
    }
}
