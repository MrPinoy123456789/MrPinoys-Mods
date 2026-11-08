package charter.org;

import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;

/**
 * History events for guests of a kingdom (charter.org.Guests). Each names the role by the name it had at that moment,
 * so the story reads right after a rename.
 */
public final class GuestEvents {

    private GuestEvents() {
    }

    /**
     * {@code player} is a guest of {@code org} as the role named {@code name}, for {@code durationMillis} (0 until
     * removed). {@code from} is the role they held before when this changed an existing pass, else null.
     */
    public record GuestAdded(long at, OrgId org, PlayerId player, String role, String name, long durationMillis, String from)
            implements HistoryEvent {
    }

    public record GuestRemoved(long at, OrgId org, PlayerId player, String name) implements HistoryEvent {
    }

    /** A timed pass ran out. */
    public record GuestExpired(long at, OrgId org, PlayerId player, String name) implements HistoryEvent {
    }

    public record GuestRoleRenamed(long at, OrgId org, String role, String from, String to) implements HistoryEvent {
    }

    public record GuestRoleRightSet(long at, OrgId org, String role, String name, Guests.Right right, boolean on) implements HistoryEvent {
    }
}
