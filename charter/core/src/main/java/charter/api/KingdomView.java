package charter.api;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Answers kingdom questions for outside mods. All lookups are by organization id: the string form of
 * Charter's {@code OrgId}, which is {@code "org:"} followed by the organization's UUID (for example
 * {@code org:3f2a6c1e-8b7d-4c52-9a10-5d0b7e4f1a22}). The id is permanent; a rename never changes it.
 */
public interface KingdomView {
    /** The top level organization (kingdom) the player belongs to, if any. */
    Optional<String> kingdomOf(UUID player);

    /** The Lord of an organization, if the office is filled. With two Lords, the first seated. */
    Optional<UUID> lordOf(String orgId);

    /** Every Lord of an organization, first seated first: none, one, or two when a kingdom has two Lords. */
    default java.util.List<UUID> lordsOf(String orgId) {
        return lordOf(orgId).map(java.util.List::of).orElse(java.util.List.of());
    }

    /**
     * May this player take {@code marks} of coin from the organization's treasury in one action: a Lord within
     * the Lord's limit, or a player holding a spend grant that covers the amount. The question only; the
     * withdrawal itself still goes through Charter. Default false, so an older view refuses everyone.
     */
    default boolean maySpend(String orgId, UUID player, long marks) {
        return false;
    }

    /**
     * When this player joined their kingdom, in epoch millis, or empty for a player in none. Default empty, so an
     * older view answers nothing and the caller falls back to its own record.
     */
    default java.util.OptionalLong memberSince(UUID player) {
        return java.util.OptionalLong.empty();
    }

    String displayName(String orgId);

    Collection<String> orgIds();
}
