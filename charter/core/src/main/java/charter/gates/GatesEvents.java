package charter.gates;

import charter.history.HistoryEvent;
import charter.id.OrgId;

/** The Five Gates, an arena bout Pocket Dungeons runs. Charter only writes down who won. */
public final class GatesEvents {

    private GatesEvents() {
    }

    /** {@code left} is plain words: "2 lives". */
    public record Won(long at, OrgId kingdom, String left) implements HistoryEvent {
    }
}
