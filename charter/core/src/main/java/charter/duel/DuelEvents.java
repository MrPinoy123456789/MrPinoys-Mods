package charter.duel;

import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;

/**
 * The duel arena's Chronicle lines (owner, 2026-11-15: "words with record as well as results of the fight"). Only a duel
 * with a stake or terms is written. Nothing a player typed is kept here: the terms themselves live in the duel record,
 * and the line only says there are some, so the Chronicle feed never carries player text.
 */
public final class DuelEvents {

    private DuelEvents() {
    }

    /** {@code stake} is plain words ("10 Sovereigns") or null for none; {@code terms} is true when the loser owes some. */
    public record Won(long at, PlayerId winner, PlayerId loser, OrgId winnerKingdom, OrgId loserKingdom, String stake,
                      boolean terms) implements HistoryEvent {
    }

    /** The terms {@code owed} owed {@code to} ran out. */
    public record TermEnded(long at, PlayerId owed, PlayerId to, OrgId owedKingdom, OrgId toKingdom) implements HistoryEvent {
    }
}
