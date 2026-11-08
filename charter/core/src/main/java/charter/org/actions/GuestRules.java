package charter.org.actions;

import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.id.OrgId;
import charter.org.Guests;
import charter.org.Ranks;

/** Checks every guest action shares. */
final class GuestRules {

    private GuestRules() {
    }

    /** OK for a kingdom that exists; guests belong to top level kingdoms only. */
    static Outcome kingdom(ActionContext ctx, OrgId kingdom) {
        return Ranks.isKingdom(ctx.state, kingdom) ? Outcome.OK : Outcome.refuse(Guests.NOT_A_KINGDOM);
    }
}
