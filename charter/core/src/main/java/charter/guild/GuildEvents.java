package charter.guild;

import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;

/** History events of the Mercenary Guild. Every movement of coin is one of these, so the Chronicle tells them all. */
public final class GuildEvents {

    private GuildEvents() {
    }

    /** {@code by} is null when a vote posted it. */
    public record ContractPosted(long at, long contract, OrgId kingdom, OrgId target, PlayerId by, long marks, int slots, long share) implements HistoryEvent {
    }

    /** An outpost contract: no war and no target; it pays for caps in the outpost season. {@code by} is null when a vote posted it. */
    public record OutpostContractPosted(long at, long contract, OrgId kingdom, PlayerId by, long marks, int slots, long share) implements HistoryEvent {
    }

    public record OutpostContractAccepted(long at, long contract, PlayerId mercenary, OrgId kingdom) implements HistoryEvent {
    }

    public record OutpostContractCancelled(long at, long contract, OrgId kingdom) implements HistoryEvent {
    }

    public record ContractAccepted(long at, long contract, PlayerId mercenary, OrgId kingdom, OrgId target) implements HistoryEvent {
    }

    /** {@code result} is plain words: "a kill", "the capture". */
    public record ContractPaid(long at, long contract, PlayerId mercenary, OrgId kingdom, long marks, String result) implements HistoryEvent {
    }

    public record ContractHonoured(long at, long contract, PlayerId mercenary, OrgId kingdom, long honour) implements HistoryEvent {
    }

    /** Joined the poster's kingdom during the term; {@code marks} of their share stays with the kingdom. */
    public record ContractForfeited(long at, long contract, PlayerId mercenary, OrgId kingdom, long marks) implements HistoryEvent {
    }

    /** Joined some other kingdom during the term. */
    public record ContractLeft(long at, long contract, PlayerId mercenary, OrgId kingdom, OrgId joined) implements HistoryEvent {
    }

    public record ContractCancelled(long at, long contract, OrgId kingdom, OrgId target) implements HistoryEvent {
    }

    /** {@code why} is plain words: "its term ran out". {@code fee} is what a cancel fee took. */
    public record ContractRefunded(long at, long contract, OrgId kingdom, long marks, long fee, String why) implements HistoryEvent {
    }
}
