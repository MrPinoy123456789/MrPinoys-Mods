package charter.bounty;

import charter.engine.Reason;

/** The bounty board's refusals. Each can be reworded on a server by the text key {@code reason.<key>}. */
public final class BountyReasons {

    private BountyReasons() {
    }

    public static final Reason SHUT = new Reason("bounty_shut", "The bounty board is closed.");
    public static final Reason REST_DAY = new Reason("bounty_rest_day", "Sunday is a day of rest. The board opens again tomorrow.");
    public static final Reason NOT_YOU = new Reason("bounty_not_you", "Only a player can post a bounty, for themselves.");
    public static final Reason NO_COIN = new Reason("bounty_no_coin", "There is no bank on this server, so bounties are off.");
    public static final Reason SELF = new Reason("bounty_self", "You can't put a bounty on yourself.");
    public static final Reason UNKNOWN = new Reason("bounty_unknown", "Nobody by that name has played here.");
    public static final Reason MERCENARY = new Reason("bounty_mercenary", "Mercenaries can't have bounties on them.");
    public static final Reason TOO_NEW = new Reason("bounty_too_new", "They're new here. Give them a couple of days.");
    public static final Reason TAKEN = new Reason("bounty_taken", "They already have a bounty on them.");
    public static final Reason COOLING = new Reason("bounty_cooling", "They were claimed on lately. Try again in a few days.");
    public static final Reason TOO_SMALL = new Reason("bounty_too_small", "A bounty is at least 1 Sovereign.");
    public static final Reason TOO_BIG = new Reason("bounty_too_big", "That's more than they're worth.");
    public static final Reason SHORT = new Reason("bounty_short", "Your bank doesn't hold that much.");
    public static final Reason NONE = new Reason("bounty_none", "There is no bounty on them.");
    public static final Reason ADMIN_ONLY = new Reason("bounty_admin_only", "Only an operator can take a bounty off.");
}
