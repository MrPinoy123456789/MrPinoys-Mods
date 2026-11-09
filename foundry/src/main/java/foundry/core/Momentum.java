package foundry.core;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The Tidebreaker's water momentum (owner, 2026-11-09): how far a Merfolk has moved through water, or in a riptide,
 * over the last two seconds, and what that adds to the next blow. The Merfolk's answer to the mace: water speed in
 * place of height. Pure, so it can be tested; the Minecraft layer feeds it one sample a tick.
 *
 * <ul>
 *   <li>Only movement while wet counts: swimming, fully under water, or spinning in a riptide.</li>
 *   <li>Out of the water the samples already taken still count for a second ({@link #GRACE}), so a Merfolk who bursts
 *   out of the sea onto the shore still crashes.</li>
 *   <li>A step longer than {@link #MAX_STEP} in one tick is a teleport, an ender pearl or a respawn, and is dropped.</li>
 * </ul>
 */
public final class Momentum {
    /** Ticks of movement that count: the last 2 seconds. */
    public static final int WINDOW = 40;
    /** Ticks after the water (or the riptide) that the momentum still counts: 1 second. */
    public static final int GRACE = 20;
    /** The most one tick may add; a riptide III spin moves about 3 blocks a tick. */
    public static final double MAX_STEP = 4.0;
    /** Below this many blocks there is no crash at all, as a mace needs a 1.5 block fall to smash. */
    public static final double CRASH_FROM = 1.5;

    private final Deque<long[]> samples = new ArrayDeque<>();
    private final Deque<Double> lengths = new ArrayDeque<>();
    private long lastWet = Long.MIN_VALUE / 2;

    /** Feeds one tick: {@code moved} blocks since the last tick, {@code wet} while swimming, under water or in a riptide. */
    public void tick(long now, double moved, boolean wet) {
        trim(now);
        if (!wet) return;
        lastWet = now;
        if (moved <= 0 || moved > MAX_STEP || Double.isNaN(moved)) return;
        samples.addLast(new long[] {now});
        lengths.addLast(moved);
    }

    /** Blocks of momentum the next blow carries now: 0 once the wielder has been dry for more than the grace. */
    public double blocks(long now) {
        if (now - lastWet > GRACE) return 0;
        trim(now);
        double sum = 0;
        for (double d : lengths) sum += d;
        return sum;
    }

    /** Forgets it all: after any blow, landed or not, and when the wielder is struck. */
    public void reset() {
        samples.clear();
        lengths.clear();
    }

    private void trim(long now) {
        while (!samples.isEmpty() && now - samples.peekFirst()[0] >= WINDOW) {
            samples.pollFirst();
            lengths.pollFirst();
        }
    }

    /**
     * The crash bonus for {@code blocks} of momentum, with a mace's kind of falloff: 3 a block for the first 4, 1.5 a
     * block for blocks 5 to 10, 0.5 a block after, never above {@code cap}. Nothing below {@link #CRASH_FROM}.
     */
    public static double bonus(double blocks, double cap) {
        if (blocks < CRASH_FROM) return 0;
        double b;
        if (blocks <= 4) b = 3 * blocks;
        else if (blocks <= 10) b = 12 + 1.5 * (blocks - 4);
        else b = 21 + 0.5 * (blocks - 10);
        return Math.min(b, cap);
    }

    /** The momentum at which the falloff reaches {@code cap} (28 blocks for a cap of 30). */
    public static double capBlocks(double cap) {
        if (cap <= 12) return cap / 3;
        if (cap <= 21) return 4 + (cap - 12) / 1.5;
        return 10 + (cap - 21) / 0.5;
    }

    /**
     * What Density adds: {@code perBlock} (vanilla: 0.5 a level) for each block of momentum, counted no further than the
     * cap's own reach, so a riptide cannot stack it without end. Nothing below {@link #CRASH_FROM}.
     */
    public static double density(double perBlock, double blocks, double cap) {
        if (blocks < CRASH_FROM || perBlock <= 0) return 0;
        return perBlock * Math.min(blocks, capBlocks(cap));
    }

    /**
     * How fast Wind Burst throws the wielder up after a crash. Vanilla's wind burst is an explosion of radius 3.5 at the
     * wielder with a knockback multiplier of 1.2, 1.75 and 2.2 for levels 1 to 3 (then 1.5 and 0.35 a level); at the
     * centre of it the push is (1 minus eye height over twice the radius) times that. The Tidebreaker gives the wielder
     * that push straight up and pushes nobody else.
     */
    public static double windBurstLift(int level) {
        if (level <= 0) return 0;
        double multiplier = level <= 3 ? new double[] {1.2, 1.75, 2.2}[level - 1] : 1.5 + 0.35 * (level - 1);
        return (1 - 1.62 / 7.0) * multiplier;
    }
}
