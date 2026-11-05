package charter.guild;

import charter.id.PlayerId;

import java.util.Map;
import java.util.TreeMap;

/** One mercenary on one {@link HireContract}. */
public final class Assignment {

    public enum State {
        /** Working: results count. */
        ACTIVE,
        /** Paid their full share. */
        HONOURED,
        /** Joined the poster's kingdom during the term: no more pay, no Honour. */
        FORFEIT,
        /** Finished without the full share: the contract closed, or they joined another kingdom. */
        ENDED
    }

    public PlayerId merc;
    public State state = State.ACTIVE;
    public long acceptedAtSiege;
    /** Marks delivered to their wallet. */
    public long paid;
    /** Marks earned by a verified result and not delivered yet; still in escrow until the wallet takes them. */
    public long owed;
    /** What {@link #owed} was earned for, in plain words, for the Chronicle line. */
    public String owedFor;
    /** Siege milliseconds held in the banner chunk, by war goal id, since a defender last broke the hold. */
    public final Map<Long, Long> held = new TreeMap<>();

    public Assignment() {
    }

    public Assignment(PlayerId merc, long acceptedAtSiege) {
        this.merc = merc;
        this.acceptedAtSiege = acceptedAtSiege;
    }

    /** What this mercenary could still earn on a share of this size. */
    public long left(long share) {
        return Math.max(0, share - paid - owed);
    }
}
