package charter.grant;

import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.state.CharterState;

import java.util.ArrayList;
import java.util.List;

/**
 * A power given to a player by name belongs to their place in a kingdom: when they leave the kingdom's tree (leave,
 * expelled or released, moved to another kingdom, broken away, or their sub-faction dissolved) every grant naming
 * them inside that tree is revoked, with a {@link GrantEvents.Revoked} each, so coming back later does not bring the
 * power back (audit DO_NOW 6, CC-1; owner "Yes, fix it next", 2026-11-11). Grants to offices and organizations are
 * untouched: an office the player held is unseated by {@code CharterState.leave}. Grants derived from a revoked one
 * end with it, as they do for any revoke.
 */
public final class PersonalGrants {

    private PersonalGrants() {
    }

    /**
     * Revokes the live grants naming {@code player} whose subject lies in the tree rooted at {@code root}. Call it
     * before the membership is dropped. Returns the events, empty when there was nothing to revoke.
     */
    public static List<HistoryEvent> endInTree(CharterState state, PlayerId player, OrgId root, long now) {
        List<HistoryEvent> events = new ArrayList<>();
        if (player == null || root == null) return events;
        for (Grant g : state.grants()) {
            if (g.revoked() || !(g.recipient instanceof Holder.OfPlayer(var p)) || !p.equals(player)) continue;
            if (!root.equals(state.root(g.subject))) continue;
            g.revoke(now);
            events.add(new GrantEvents.Revoked(now, g.id, g.subject, g.power));
        }
        return events;
    }

    /**
     * Live grants naming a player who is no longer in the grant's kingdom tree: left over from before grants ended
     * with membership (2026-11-11). Expired grants are not live. Oldest first.
     */
    public static List<Grant> orphans(CharterState state, long now) {
        List<Grant> out = new ArrayList<>();
        for (Grant g : state.grants()) {
            if (g.revoked() || (g.expiresAt > 0 && g.expiresAt <= now)) continue;
            if (!(g.recipient instanceof Holder.OfPlayer(var p))) continue;
            OrgId root = state.root(g.subject);
            boolean inTree = state.membership(p).map(m -> state.root(m.org()).equals(root)).orElse(false);
            if (!inTree) out.add(g);
        }
        return out;
    }

    /** Revokes every orphan ({@link #orphans}), with a Revoked each. */
    public static List<HistoryEvent> clearOrphans(CharterState state, long now) {
        List<HistoryEvent> events = new ArrayList<>();
        for (Grant g : orphans(state, now)) {
            g.revoke(now);
            events.add(new GrantEvents.Revoked(now, g.id, g.subject, g.power));
        }
        return events;
    }

    /** As {@link #endInTree}, for the tree the player is a member of now; empty when they are in none. */
    public static List<HistoryEvent> endForMember(CharterState state, PlayerId player, long now) {
        return state.membership(player).map(m -> endInTree(state, player, state.root(m.org()), now)).orElseGet(ArrayList::new);
    }
}
