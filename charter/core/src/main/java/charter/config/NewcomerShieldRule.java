package charter.config;

/**
 * The newcomer shield rule ({@code newcomerShieldHours}): who is shielded, and what happens to their ribbon. Pure, so
 * the Fabric side only reads the world and applies the answer.
 */
public final class NewcomerShieldRule {

    /** Game ticks in one hour of play: the unit of the vanilla play time statistic. */
    public static final long TICKS_PER_HOUR = 72_000L;

    /** Where a player stands with their ribbon. Stored per player, kept through death. */
    public enum Stage {
        /** No ribbon handed out yet. */
        NONE,
        /** The ribbon was handed out and the shield is running. */
        GIVEN,
        /** The shield is over for good: the hours ran out or the ribbon was lost. */
        ENDED
    }

    /** What the server does for one player on a check. */
    public enum Step {
        /** Nothing changes. */
        NOTHING,
        /** Hand out the ribbon; the shield starts. */
        GIVE,
        /** The hours ran out: take the ribbon back and end the shield. */
        EXPIRE,
        /** The ribbon is gone: end the shield early. */
        LOST
    }

    private NewcomerShieldRule() {
    }

    /** Whether the shield is switched on at all. */
    public static boolean enabled(Knobs k) {
        return k.newcomerShieldHours > 0;
    }

    /** Whether a player first seen at {@code firstSeenMs} (0 when unknown, so new) counts as a newcomer at all. */
    public static boolean newJoiner(Knobs k, long firstSeenMs) {
        return k.newcomerShieldSince <= 0 || firstSeenMs <= 0 || firstSeenMs >= k.newcomerShieldSince;
    }

    /** Whether this much play time is still inside the shield. */
    public static boolean withinHours(Knobs k, long playTicks) {
        return enabled(k) && playTicks < (long) k.newcomerShieldHours * TICKS_PER_HOUR;
    }

    /** Whether a player at this stage with this much play time is shielded right now. */
    public static boolean shielded(Knobs k, Stage stage, long playTicks) {
        return stage != Stage.ENDED && withinHours(k, playTicks);
    }

    /** The one step for a living player on a check. With the shield off nothing ever happens. */
    public static Step step(Knobs k, Stage stage, long playTicks, boolean carriesRibbon) {
        if (!enabled(k) || stage == Stage.ENDED) return Step.NOTHING;
        if (!withinHours(k, playTicks)) return stage == Stage.GIVEN ? Step.EXPIRE : Step.NOTHING;
        if (stage == Stage.NONE) return Step.GIVE;
        return carriesRibbon ? Step.NOTHING : Step.LOST;
    }
}
