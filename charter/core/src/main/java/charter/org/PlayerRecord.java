package charter.org;

import charter.id.PlayerId;

/**
 * What the rules know about a player outside any organization: their last known
 * name, when they were last seen (the active window, the absent Lord rule), and
 * when they last founded or seceded (the 7 day cooldown).
 */
public final class PlayerRecord {

    public final PlayerId id;
    public String name;
    public long lastSeen;
    /** Wall time of the last found or secede; 0 if never. */
    public long lastFoundedAt;
    /**
     * The kingdom whose race this player has; null until they join a kingdom or a mercenary chooses one. Kept for good:
     * leaving a kingdom does not change it, and only an operator can set it again.
     */
    public charter.id.OrgId race;
    /** True when an operator removed the player's race entirely: they have none, even while they belong to a kingdom. */
    public boolean noRace;
    /** Wall time until which a Lord's mute holds; 0 or in the past means not muted. */
    public long mutedUntil;
    /** When an operator's execution stops holding this player frozen; 0 when it is not. */
    public long executedUntil;
    /** When an operator's timed builder ends; 0 when they have none. */
    public long builderUntil;
    /** Wall time until which a Lord's suspension holds; 0 or in the past means not suspended. */
    public long suspendedUntil;
    /** The kingdom whose land a suspended player is kept out of; null when not suspended. */
    public charter.id.OrgId suspendedFrom;
    /** Wall time until which an operator's one hour Ledger grant stands; 0 when none was given. */
    public long ledgerUntil;
    /** Charter put this player in the LuckPerms Lord group and has not taken them out yet (LordGroup). */
    public boolean lordGroup;
    /** Who froze this player (staff freeze, 2026-11-13); empty when not frozen. Saved, so it outlasts a relog or restart. */
    public String frozenBy = "";
    /** Wall time of the freeze; 0 when not frozen. */
    public long frozenAt;
    /** An execution came due while frozen; it runs when staff unfreeze them. */
    public boolean executionOwed;
    /** The owed execution takes what they carry (they were not of the executing kingdom). */
    public boolean executionTakesItems;
    /** The owed execution waited because they were in a Juggernaut arena: it runs as soon as they are out of it. */
    public boolean executionArena;
    /** Wall time the rules first saw this player; 0 until the first look after this field was added. */
    public long firstSeen;
    /** Wall time they last became a mercenary (a race and no kingdom); 0 while a member, or before anyone looked. */
    public long mercSince;
    /**
     * True for a player who left a kingdom while mercenaries were closed ({@code mercenaryChoiceEnabled} off): they
     * keep their race but are no mercenary, only someone waiting for a kingdom. Cleared when they join one, or when
     * staff make them a mercenary.
     */
    public boolean notMercenary;
    /**
     * True for a player who picked their race as a newcomer from a kingdom's open race ({@code Organization.openRace}):
     * like a race with no kingdom, they keep it in any kingdom they join. Cleared when they take a kingdom's race or an
     * operator sets one.
     */
    public boolean keepsRace;
    /**
     * True for a Neutral (a race, no kingdom, no mercenary) who picked the [Mercenary] tag in the book (owner,
     * 2026-11-27). Only the tag and the Discord roster read it; they stay no mercenary. False, the default, shows [Neutral].
     */
    public boolean showMercenary;
    /** Wall time their last request to leave was kept (turned down); the wait before asking again counts from it. */
    public long leaveKeptAt;
    /** The kingdom they last left; null if none is known. */
    public charter.id.OrgId formerKingdom;
    /** When they had joined {@link #formerKingdom} (its kingdom, kept across moves inside it); 0 if not known. */
    public long formerKingdomSince;
    /** Wall time they last left {@link #formerKingdom}; 0 if not known. */
    public long formerLeftAt;
    /**
     * The state's tree version just after they last left, so a join straight after (a move inside one kingdom, in the
     * same action) can keep their time in it. Never saved: after a restart no join is "straight after".
     */
    public transient long formerLeftVersion = -1;
    /** Personal Honour from contracts honoured at the Mercenary Guild. It is never any kingdom's Renown. */
    public long honour;
    /** The kingdom that named this mercenary a fugitive; null when nobody has. Its members may capture them anywhere. */
    public charter.id.OrgId fugitiveOf;
    /** Wall time until which the fugitive naming stands; 0 or in the past means not wanted. */
    public long fugitiveUntil;

    public PlayerRecord(PlayerId id, String name, long lastSeen) {
        this.id = id;
        this.name = name;
        this.lastSeen = lastSeen;
    }
}
