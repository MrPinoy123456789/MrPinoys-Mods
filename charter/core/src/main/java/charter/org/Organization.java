package charter.org;

import charter.gov.Governance;
import charter.id.OrgId;
import charter.treasury.Ledger;

/**
 * The entity that holds power (DESIGN.md §6.1). A leader exercises authority an
 * organization grants; nothing here belongs to any player. A subordinate is a
 * full organization with its own members, treasury and governance.
 */
public final class Organization {

    public final OrgId id;
    public final long foundedAt;
    public final Governance governance;
    /** The old item treasury. Saved and loaded as it was, never read or spent: balances live in the payment provider. */
    @Deprecated
    public final Ledger ledger = new Ledger();
    public final People people = new People();

    /**
     * A stronghold or outpost of the raiders (NPC strongholds, N1): a normal organization that cannot be joined,
     * invited to, make war or plant camps, and can only be razed. Never raids players in this version (N6);
     * camps against player keeps come later with the Ragnarok season work, and nobody should wire them in early.
     */
    public boolean npc;

    /** Extra claims an operator granted to this faction on top of its member allowance (top level organizations only). */
    public int claimBonus;

    /** Claims bought with Renown (RenownLand), 0 to {@code renownLandMaxClaims}; kept apart from {@link #claimBonus}. */
    public int renownLandClaims;

    /** War immunity bought with Renown (WarImmunity): wall times it started and ends (or ended early); 0 when never bought. */
    public long immuneFrom;
    public long immuneUntil;

    /** Wall time a war or beef war was last declared on this kingdom; 0 when never. Holds off buying immunity. */
    public long lastDeclaredOnAt;

    /**
     * An operator's own kingdom (for example the one that guards spawn): closed to new members, no claim cap, no keep upkeep, and its outposts
     * cannot be named in a war. Set with {@code /charter admin faction admin}; top level organizations only.
     */
    public boolean adminKingdom;

    /**
     * A race with no kingdom (the Goblins): this organization exists only so a race has something to point at, because
     * {@code PlayerRecord.race} and the {@code race:<name>} node both read an organization. It has no members, land, keep
     * or Lord, cannot be joined, and is offered only as a mercenary's race. Made with {@code /charter admin faction createrace}.
     * Hook for the Mercenary Guild: everyone of such a race is a mercenary (a race and no kingdom), so the Guild needs no case for it.
     */
    public boolean raceOnly;

    /** True when the kingdom takes members of any race. Otherwise it takes only its own. Set with the mixed option of the admin faction command. */
    public boolean mixedRace;

    /**
     * How far this kingdom's keep reaches from its core chunk, in chunks; 0 means {@code keepRadiusChunks}. Set smaller by
     * an operator's shrink (owner, 2026-11-26: the spawn keep), and kept when the keep grows or moves.
     */
    public int keepRadius;

    /**
     * True when a newcomer may pick this kingdom's race without joining it, beside the races with no kingdom (owner,
     * 2026-11-26: Human, Aurelia's race, beside Goblin and Shel'dorian). Whoever picks it this way keeps it in any kingdom.
     * The kingdom itself is unchanged. Set with the openrace option of the admin faction command.
     */
    public boolean openRace;

    /** What the kingdom's race is called (Dwarf, Fae); blank means the kingdom's own name. */
    public String raceName = "";

    /** The name of this kingdom's race, as players see it. */
    public String raceLabel() {
        return raceName == null || raceName.isBlank() ? name() : raceName;
    }

    /** The plural of the race, for "land of the ..."; a kingdom with no race name of its own keeps its name as it is. */
    public String racePlural() {
        return raceName == null || raceName.isBlank() ? name() : RaceNames.plural(raceName);
    }

    private String name;
    private String description = "";
    private OrgId parent;
    private OrgStatus status;

    public Organization(OrgId id, String name, OrgId parent, Governance governance, OrgStatus status, long foundedAt) {
        this.id = id;
        this.name = name;
        this.parent = parent;
        this.governance = governance;
        this.status = status;
        this.foundedAt = foundedAt;
    }

    public String name() { return name; }
    public void rename(String newName) { name = newName; }
    public String description() { return description; }
    public void describe(String text) { description = text; }

    /** The parent organization, or null at the top of a tree. */
    public OrgId parent() { return parent; }

    /** Use {@code CharterState.setParent}, which refuses cycles. */
    public void setParent(OrgId newParent) { parent = newParent; }

    public OrgStatus status() { return status; }
    public void setStatus(OrgStatus newStatus) { status = newStatus; }

    public boolean isTopLevel() { return parent == null; }

    /** Forming and active organizations can act; dissolved ones are history. */
    public boolean exists() { return status != OrgStatus.DISSOLVED; }
}
