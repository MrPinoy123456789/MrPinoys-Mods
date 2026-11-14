package charter.contract;

import charter.history.HistoryEvent;
import charter.id.ContractId;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.treasury.Currency;

import java.util.List;

/**
 * History events for contracts and justice. Imposed ones are recorded under the
 * name of whoever imposed them (DESIGN.md §15.4); the engine's actor does that.
 */
public final class ContractEvents {

    private ContractEvents() {
    }

    /** A player was caught on a faction's land. */
    public record Arrested(long at, OrgId faction, PlayerId prisoner, PlayerId officer) implements HistoryEvent {
    }

    /** A downed player was taken prisoner, to be walked to a cell (capture, owner 2026-11-11). */
    public record Captured(long at, OrgId faction, PlayerId prisoner, PlayerId captor) implements HistoryEvent {
    }

    /** A captured player was walked into one of the kingdom's cells. The sentence that follows is its own Imposed. */
    public record Delivered(long at, OrgId faction, PlayerId prisoner, PlayerId captor, String cell) implements HistoryEvent {
    }

    /** A carried prisoner got away: the time ran out, the captor fell or left, or the rope snapped. */
    public record CaptureLost(long at, OrgId faction, PlayerId prisoner, String why) implements HistoryEvent {
    }

    /** A kingdom named a mercenary a fugitive: its members may capture them anywhere until {@code until}. */
    public record FugitiveNamed(long at, OrgId faction, PlayerId player, long until) implements HistoryEvent {
    }

    /** A kingdom stopped wanting its fugitive, or the naming ran out. */
    public record FugitiveCleared(long at, OrgId faction, PlayerId player) implements HistoryEvent {
    }

    /** Custody ran out with no sentence. */
    public record CustodyLapsed(long at, OrgId faction, PlayerId prisoner) implements HistoryEvent {
    }

    /**
     * A contract was imposed. {@code cut} says a term was cut down to its cap;
     * {@code outsider} says the subject belongs to another faction (jailing one is
     * an act of war, DESIGN.md §15.5, recorded for the war exhaustion that follows).
     */
    public record Imposed(long at, ContractId contract, Basis basis, Party imposer, Party subject, List<Term> terms,
                          boolean cut, boolean outsider, double notoriety) implements HistoryEvent {
    }

    /** A sentence's fine was taken from the prisoner's own deposit. */
    public record Fined(long at, ContractId contract, PlayerId prisoner, OrgId to, long asked, long paid) implements HistoryEvent {
    }

    /** A sentence's fine in Marks was paid through the payment port; {@code paid} may be less than asked, or nothing. */
    public record FinedMarks(long at, ContractId contract, PlayerId prisoner, OrgId to, long asked, long paid) implements HistoryEvent {
    }

    /** A kingdom bought a member out of a sentence; the Marks went to the jailing faction. */
    public record Bailed(long at, ContractId contract, PlayerId prisoner, OrgId payer, OrgId to, long marks) implements HistoryEvent {
    }

    /** An operator executed a player: no sentence, a wait, and the crime they gave, which may be blank. */
    public record AdminExecuted(long at, PlayerId player, long waitMillis, String crime) implements HistoryEvent {
    }

    /** An operator gave a player builder for some minutes, or ended it with zero. */
    public record AdminBuilderSet(long at, PlayerId player, int minutes) implements HistoryEvent {
    }

    /** An operator ended the wait of an execution early. */
    public record AdminPardoned(long at, PlayerId player) implements HistoryEvent {
    }

    /** An execution: a respawn delay, then banishment. A prisoner of another kingdom drops what they carry. */
    public record Executed(long at, ContractId contract, OrgId faction, PlayerId prisoner, long respawnDelayMillis,
                           long banishmentMillis) implements HistoryEvent {
    }

    /** A prisoner got out by their own effort. Resistance, not breach. */
    public record Escaped(long at, ContractId contract, PlayerId prisoner, OrgId faction) implements HistoryEvent {
    }

    public record Pardoned(long at, ContractId contract, PlayerId prisoner, OrgId by) implements HistoryEvent {
    }

    public record Released(long at, ContractId contract, PlayerId prisoner, OrgId by) implements HistoryEvent {
    }

    /** Prisoners walked free because the keep that held them fell or was lost. */
    public record PrisonersFreed(long at, CoreId keep, List<PlayerId> prisoners) implements HistoryEvent {
    }

    /** A contract ran its course. */
    public record Fulfilled(long at, ContractId contract, Basis basis) implements HistoryEvent {
    }

    /** An imposed contract ended by being resisted: no mark on anyone. */
    public record Resisted(long at, ContractId contract, Basis basis, String how) implements HistoryEvent {
    }

    /** A signed contract was broken: a mark on the breaker. */
    public record Breached(long at, ContractId contract, Party by) implements HistoryEvent {
    }

    /** A contract ended early for another reason: an occupation settled, a keep lost. */
    public record Ended(long at, ContractId contract, Basis basis, String why) implements HistoryEvent {
    }

    /** A player put currency into their own deposit. */
    public record VaultDeposited(long at, PlayerId player, Currency currency, long amount) implements HistoryEvent {
    }
}
