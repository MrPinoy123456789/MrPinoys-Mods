package charter.org;

import charter.engine.Actor;
import charter.engine.ActionContext;
import charter.engine.Reason;
import charter.gov.Deciders;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.state.CharterState;

/**
 * Who may let a player out of a kingdom (owner, 2026-11-11: "Make leaving/kicking out of kingdoms only for Lords and
 * admins"). With {@code membersCanLeave} off, only a Lord may leave on their own; everyone else is released by their
 * Lord or by staff. With {@code expelLordsOnly} on, only the kingdom's Lords (the holders of its decision office, as
 * players or voting together as its seats) and staff may expel; other offices and ranks with the manage members power
 * may not. Both knobs flip the old behaviour back.
 */
public final class Release {

    public static final Reason LEAVE_LORDS_ONLY = new Reason("leave_lords_only", "Only your Lord or staff can release you from the kingdom.");
    public static final Reason EXPEL_LORDS_ONLY = new Reason("expel_lords_only", "Only the kingdom's Lord or staff can remove a member.");

    private Release() {
    }

    /**
     * After a player was let out of a kingdom (leave, expel, a dissolved faction): with mercenaries closed they keep
     * their race but are not a mercenary, so no new mercenaries appear (owner, 2026-11-12).
     */
    public static void afterLeaving(CharterState state, charter.config.Knobs knobs, PlayerId player) {
        if (!knobs.mercenaryChoiceEnabled && state.membership(player).isEmpty()) state.player(player).notMercenary = true;
    }

    /** Whether this player holds the decision office (the Lord office) of the kingdom at the root of {@code org}. */
    public static boolean lordOf(CharterState state, OrgId org, PlayerId player) {
        if (player == null || org == null) return false;
        OrgId root = state.root(org);
        return Deciders.of(state, root).map(office -> office.holds(player)).orElse(false);
    }

    /** Why this player may not leave on their own now, or null. Staff (an admin actor) and the rules are never stopped. */
    public static Reason leaveProblem(ActionContext ctx, PlayerId player) {
        if (ctx.knobs.membersCanLeave || ctx.admin() || ctx.actor instanceof Actor.System) return null;
        OrgId org = ctx.state.membership(player).map(MemberRecord::org).orElse(null);
        if (org == null) return null;
        return lordOf(ctx.state, org, player) ? null : LEAVE_LORDS_ONLY;
    }

    /** Why this actor may not expel from {@code org} now, or null. */
    public static Reason expelProblem(ActionContext ctx, OrgId org) {
        if (!ctx.knobs.expelLordsOnly || ctx.admin() || ctx.actor instanceof Actor.System) return null;
        if (ctx.actor instanceof Actor.Player p) return lordOf(ctx.state, org, p.id()) ? null : EXPEL_LORDS_ONLY;
        if (ctx.actor instanceof Actor.Vote v) {
            // The Lords voting together as the decision office's seats count as the Lords; a members' vote does not.
            OrgId root = ctx.state.root(org);
            var seats = ctx.state.vote(v.id()).map(vote -> vote.seatsOf).orElse(null);
            boolean lords = seats != null && Deciders.of(ctx.state, root).map(office -> office.id.equals(seats)).orElse(false);
            return lords ? null : EXPEL_LORDS_ONLY;
        }
        return EXPEL_LORDS_ONLY;
    }
}
