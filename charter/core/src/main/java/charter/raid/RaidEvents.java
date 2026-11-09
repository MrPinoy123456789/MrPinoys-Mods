package charter.raid;

import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;

/** History events of raids. The Chronicle tells both; the kingdom is told on the horn, in game and on Discord. */
public final class RaidEvents {

    private RaidEvents() {
    }

    /** A horn was blown. {@code writ} is the Marks staked; {@code opensAt} and {@code endsAt} are wall times. */
    public record RaidStarted(long at, long raid, PlayerId raider, OrgId kingdom, long writ, long opensAt, long endsAt) implements HistoryEvent {
    }

    /**
     * A raid ended. {@code how} is plain words ("got away", "was caught"); {@code escaped} says whether the raider kept
     * the loot and the Writ. {@code slots}, {@code coin} and {@code power} are what they carried off or dropped.
     */
    public record RaidEnded(long at, long raid, PlayerId raider, OrgId kingdom, String how, boolean escaped, int slots, long coin,
            int power, long writ) implements HistoryEvent {
    }
}
