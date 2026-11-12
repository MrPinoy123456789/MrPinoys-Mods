package charter.org;

import charter.id.OrgId;
import charter.id.PlayerId;

/**
 * A member's open request to be let out of their kingdom (owner, 2026-11-12): with {@code membersCanLeave} off only a
 * Lord leaves alone, so everyone else asks. Whoever may release ({@link Release#expelProblem}) answers Release or
 * Keep. Kept in core so the book and Discord read the same list. {@code kingdom} is the root kingdom.
 */
public record LeaveRequest(OrgId kingdom, PlayerId player, long at) {
}
