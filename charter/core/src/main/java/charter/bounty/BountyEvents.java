package charter.bounty;

import charter.history.HistoryEvent;
import charter.id.PlayerId;

/** History events of the bounty board. Every bounty's start and end is one of these, so the Chronicle tells them all. */
public final class BountyEvents {

    private BountyEvents() {
    }

    public record BountyPosted(long at, long bounty, PlayerId target, PlayerId poster, long marks, long fee) implements HistoryEvent {
    }

    /** {@code paid} came out of the target's bank into the hunter's; {@code back} is the escrow returned to the poster. */
    public record BountyClaimed(long at, long bounty, PlayerId target, PlayerId hunter, PlayerId poster, long paid, long back) implements HistoryEvent {
    }

    /** The target lived out the clock: they keep {@code kept}, the poster gets {@code back}. */
    public record BountySurvived(long at, long bounty, PlayerId target, PlayerId poster, long kept, long back) implements HistoryEvent {
    }

    /** The window closed before anyone claimed it or the target lived out the clock. */
    public record BountyExpired(long at, long bounty, PlayerId target, PlayerId poster, long back) implements HistoryEvent {
    }

    /** An operator took it off. */
    public record BountyCancelled(long at, long bounty, PlayerId target, PlayerId poster, long back) implements HistoryEvent {
    }
}
