package charter.org;

import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.Set;

/**
 * A player's direct membership. In v0 a player has at most one (DESIGN.md §6.2).
 * Roles are labels and grant nothing.
 *
 * <p>{@code joinedAt} is when they joined this organization. {@code kingdomSince} is when they joined its kingdom, kept
 * across moves inside one kingdom (a sub-faction, an appointment), so the war roster and other tenure rules are not
 * reset by a promotion. 0, as on saves from before it existed, means {@code joinedAt}.
 */
public record MemberRecord(PlayerId player, OrgId org, long joinedAt, Set<String> roles, long kingdomSince) {
    public MemberRecord {
        roles = java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(roles));
    }

    public MemberRecord(PlayerId player, OrgId org, long joinedAt, Set<String> roles) {
        this(player, org, joinedAt, roles, joinedAt);
    }

    public static MemberRecord of(PlayerId player, OrgId org, long joinedAt) {
        return new MemberRecord(player, org, joinedAt, Set.of(), joinedAt);
    }

    /** When they joined their kingdom: {@code kingdomSince}, or {@code joinedAt} on a record saved before it existed. */
    public long inKingdomSince() {
        return kingdomSince > 0 ? kingdomSince : joinedAt;
    }
}
