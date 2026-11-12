package charter.season;

import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.Set;

/** Who stands where, for the turn and the cap Valor. The host supplies it; the rules never look at the world. */
public interface SeasonInputs {

    /** Players of this side (a kingdom's members and its contracted mercenaries) inside this outpost's plot now. */
    Set<PlayerId> inPlot(SeasonBook.Standing outpost, OrgId side);

    /**
     * Members of this kingdom online now who may fight for it (the war roster). For the horn's warning by who is home;
     * a host that cannot tell answers "plenty", so the normal notice applies.
     */
    default int online(OrgId kingdom) {
        return Integer.MAX_VALUE;
    }

    SeasonInputs NONE = (outpost, side) -> Set.of();
}
