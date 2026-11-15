package foundry.core;

/**
 * One Fairy's powered flight, the middle way between gliding only and rockets. Pure, so it can be tested.
 *
 * <ul>
 *   <li>Takeoff leap: on the ground, holding sneak, a fresh press of jump springs them high into the air, and they glide
 *   from the top of it. It has its own cooldown.</li>
 *   <li>Wingbeats: while gliding, a fresh press of jump beats the wings: a lift and a little push forward. There are only
 *   a few; all come back after a moment on the ground, and one at a time, slowly, in the air. So a Fairy can climb out
 *   of a dive or over a hill, but cannot stay up for ever or keep pace with rockets.</li>
 *   <li>No beat from a jump crit (owner, 2026-11-14): the press that opens the glide never beats, and no beat fires while
 *   the ground is close below (race_traits.json {@code beat_clearance}). A refused beat is not spent.</li>
 *   <li>No folding: sneak in the air does nothing (owner, 2026-11-08: folding dropped Bedrock players out of the sky).</li>
 * </ul>
 */
public final class WingFlight {
    /** What to do this tick. */
    public enum Act { NONE, LEAP, BEAT }

    /** Ticks on the ground before the wingbeats all come back. */
    static final int LANDED = 10;

    private boolean held;
    /** Gliding last tick: the press that opens a glide comes in the tick the glide starts, so it is not a beat. */
    private boolean wasGliding;
    private int charges = -1;
    private int grounded;
    private long leapReady = Long.MIN_VALUE;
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
     * Feeds one tick and answers what to do. {@code gliding} is the elytra glide; {@code grounded} is standing on
     * something (not in water, not riding). The ground is taken as far below: see the other tick.
     */
    public Act tick(boolean jumpHeld, boolean sneakHeld, boolean onGround, boolean gliding, long now, RaceTraits.Flight f) {
        return tick(jumpHeld, sneakHeld, onGround, gliding, false, now, f);
    }

    /**
     * Feeds one tick and answers what to do. {@code nearGround} is true when ground or water is within
     * {@code beat_clearance} blocks below, so a beat is refused (a jump crit's second press peaks at about 1.25).
     */
    public Act tick(boolean jumpHeld, boolean sneakHeld, boolean onGround, boolean gliding, boolean nearGround, long now,
                    RaceTraits.Flight f) {
        if (charges < 0) charges = f.beats();
        boolean pressed = jumpHeld && !held;
        held = jumpHeld;
        boolean glidingBefore = wasGliding;
        wasGliding = gliding;
        boolean slowed = now < slowUntil;
        if (onGround && !slowed) {
            if (++grounded >= LANDED) charges = f.beats();
            refillAt = Long.MIN_VALUE;
        } else {
            // slowly, one at a time, in the air (and on the ground too while a fight slows them)
            grounded = onGround ? grounded + 1 : 0;
            refillStep(now, f);
        }
        if (!pressed) return Act.NONE;
        if (onGround && sneakHeld && f.leap() > 0 && now >= leapReady) {
            leapReady = now + f.leapCooldown();
            return Act.LEAP;
        }
        if (gliding && glidingBefore && !nearGround && charges > 0 && f.beatLift() > 0) {
            charges--;
            if (refillAt == Long.MIN_VALUE && refillTicks(now, f) >= 0) refillAt = now + refillTicks(now, f);
            return Act.BEAT;
        }
        return Act.NONE;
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
     * Moves the leap cooldown, the wingbeat refill and a fight's slow refill on after a pause that began at {@code from}
     * and lasted {@code ticks} (FoundryCooldowns.shift).
     */
    public void shift(long from, long ticks) {
        leapReady = Cooldowns.shifted(leapReady, from, ticks);
        refillAt = Cooldowns.shifted(refillAt, from, ticks);
        slowUntil = Cooldowns.shifted(slowUntil, from, ticks);
    }

    /** Ticks until the takeoff leap is ready again (0 when ready). */
    public long leapWait(long now) {
        return Math.max(0, leapReady - now);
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
