package charter.guild;

import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A kingdom's offer on the Guild's board: Marks held in escrow for mercenaries who get verified results against a named
 * kingdom. Always {@code escrow + paid + refunded + fees == total}.
 */
public final class HireContract {

    public long id;
    /** Who posted it; null when a vote did. */
    public PlayerId postedBy;
    public OrgId kingdom;
    public OrgId target;
    public long share;
    public int slots;
    public long total;
    public long postedAtSiege;
    public long expiresAtSiege;
    /** Marks still held. */
    public long escrow;
    public long paid;
    public long refunded;
    public long fees;
    /** Cancelled by the kingdom: no more accepts, and accepted slots run to the end of the term. */
    public boolean cancelled;
    public boolean closed;
    public final List<Assignment> assignments = new ArrayList<>();

    public Optional<Assignment> assignment(PlayerId merc) {
        return assignments.stream().filter(a -> a.merc.equals(merc)).findFirst();
    }

    public int openSlots() {
        return Math.max(0, slots - assignments.size());
    }

    public long active() {
        return assignments.stream().filter(a -> a.state == Assignment.State.ACTIVE).count();
    }

    /** True while a mercenary may sign. */
    public boolean accepting() {
        return !closed && !cancelled && openSlots() > 0;
    }

    /** Marks that must stay in escrow: what working mercenaries may still earn, and everything earned but undelivered. */
    public long committed() {
        long sum = 0;
        for (Assignment a : assignments) {
            sum += a.owed;
            if (a.state == Assignment.State.ACTIVE) sum += a.left(share);
        }
        return sum;
    }
}
