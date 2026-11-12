package charter.org.actions;

import charter.engine.ActionContext;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.MemberRecord;
import charter.org.OrgEvents;
import charter.org.OrgStatus;
import charter.org.Organization;

import java.util.ArrayList;
import java.util.List;

/** The steps of taking a player into a faction, shared by accepting an invite and being admitted. */
final class Joining {

    private Joining() {
    }

    /** An admin kingdom or a race with no kingdom takes no new members, however they come: asking, an invite, or being admitted. */
    static boolean closed(ActionContext ctx, OrgId org) {
        return ctx.state.org(ctx.state.root(org)).map(o -> o.adminKingdom || o.raceOnly).orElse(false);
    }

    /**
     * True when the join gate turns this player away: not an admin's act, not a move inside the kingdom they are
     * already in, and the host's gate says no ({@link charter.state.CharterState#joinGate}).
     */
    static boolean gated(ActionContext ctx, PlayerId player, OrgId org) {
        if (ctx.admin() || ctx.state.joinGate.test(player)) return false;
        return ctx.state.membership(player).map(m -> !ctx.state.root(m.org()).equals(ctx.state.root(org))).orElse(true);
    }

    static List<HistoryEvent> join(ActionContext ctx, PlayerId player, OrgId org) {
        OrgId from = ctx.state.membership(player).map(MemberRecord::org).orElse(null);
        List<HistoryEvent> events = new ArrayList<>();
        // A move inside one kingdom keeps personal grants; a move to another kingdom ends them.
        if (from != null && !ctx.state.root(from).equals(ctx.state.root(org))) {
            events.addAll(charter.grant.PersonalGrants.endInTree(ctx.state, player, ctx.state.root(from), ctx.now));
        }
        ctx.state.leave(player, ctx.now);
        ctx.state.join(player, org, ctx.now);
        ctx.state.removeInvite(org, player);
        ctx.state.removeJoinRequestsOf(player);
        events.add(new OrgEvents.Joined(ctx.now, org, player, from));
        Organization joined = ctx.state.org(org).orElseThrow();
        if (joined.status() == OrgStatus.FORMING && ctx.state.members(org).size() >= 2) {
            ctx.state.setStatus(org, OrgStatus.ACTIVE);
            events.add(new OrgEvents.Activated(ctx.now, org));
        }
        return events;
    }
}
