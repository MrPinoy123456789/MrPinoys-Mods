package charter.guild;

import charter.engine.Reason;

/** The Guild's refusals. Each can be reworded on a server by the text key {@code reason.<key>}. */
public final class GuildReasons {

    private GuildReasons() {
    }

    public static final Reason SHUT = new Reason("guild_shut", "The Mercenary Guild is not open yet.");
    public static final Reason NOT_YOU = new Reason("guild_not_you", "That has to be done by the player themselves.");
    public static final Reason NO_COIN = new Reason("guild_no_coin", "There is no coin on this server that can reach a mercenary, so the Guild cannot hold a contract.");
    public static final Reason NOT_A_KINGDOM = new Reason("guild_not_a_kingdom", "Only a kingdom posts contracts, not one of its offices or outposts.");
    public static final Reason NO_WAR = new Reason("guild_no_war", "Your kingdom has no war declared against that kingdom. Declare one first.");
    public static final Reason NO_SEASON = new Reason("guild_no_season", "No outpost season is running, so there are no outposts to hire for.");
    public static final Reason BAD_SHARE = new Reason("guild_bad_share", "Each mercenary has to be paid something.");
    public static final Reason BAD_SLOTS = new Reason("guild_bad_slots", "That is the wrong number of mercenaries for one contract.");
    public static final Reason BAD_TERM = new Reason("guild_bad_term", "That is the wrong length for a contract.");
    public static final Reason TOO_MUCH = new Reason("guild_too_much", "A contract cannot pay that much in all.");
    public static final Reason SHARE_TOO_BIG = new Reason("guild_share_too_big", "No mercenary can earn that much in a day. Pay less each and hire more of them.");
    public static final Reason TOO_MANY = new Reason("guild_too_many", "Your kingdom already has all the contracts it may post at once.");
    public static final Reason SHORT = new Reason("guild_short", "The treasury does not hold that much.");

    public static final Reason NO_CONTRACT = new Reason("guild_no_contract", "That contract is gone from the board.");
    public static final Reason NOT_A_MERC = new Reason("guild_not_a_merc", "Only a mercenary can take a contract: a player with a race and no kingdom.");
    public static final Reason TOO_NEW = new Reason("guild_too_new", "The Guild does not hire the newly arrived. Come back later.");
    public static final Reason FORMER_MEMBER = new Reason("guild_former_member", "You left that kingdom too recently to take its coin.");
    public static final Reason ALREADY_ON = new Reason("guild_already_on", "You have already signed that contract.");
    public static final Reason BUSY = new Reason("guild_busy", "You are already working a contract. Finish it first.");
    public static final Reason FULL = new Reason("guild_full", "That contract has all the mercenaries it wants.");

    public static final Reason NOT_YOURS = new Reason("guild_not_yours", "That contract belongs to another kingdom.");
    public static final Reason ALREADY_CANCELLED = new Reason("guild_already_cancelled", "That contract is already cancelled.");
}
