package charter.raid;

import charter.engine.Reason;

/** Why a horn does not start a raid, or a chest refuses. Each can be reworded on a server by the text key {@code reason.<key>}. */
public final class RaidReasons {

    private RaidReasons() {
    }

    public static final Reason SHUT = new Reason("raid_shut", "Raiding is not open on this server yet.");
    public static final Reason REST_DAY = new Reason("raid_rest_day", "Sunday is a day of rest. No raids today.");
    public static final Reason NOT_YOU = new Reason("raid_not_you", "Only the raider can blow their own horn.");
    public static final Reason NOT_A_MERC = new Reason("raid_not_a_merc", "Only mercenaries raid: a race, no kingdom.");
    public static final Reason TOO_NEW = new Reason("raid_too_new", "You are too new to this. Come back in a few days.");
    public static final Reason FORMER_MEMBER = new Reason("raid_former_member", "You left this kingdom too recently to rob it.");
    public static final Reason NOT_RAIDABLE = new Reason("raid_not_raidable", "This land cannot be raided.");
    public static final Reason NEW_KEEP = new Reason("raid_new_keep", "This kingdom is too new to raid. Give them a chance.");
    public static final Reason SHIELDED = new Reason("raid_shielded", "This kingdom was raided recently. Leave them be for now.");
    public static final Reason BUSY_TARGET = new Reason("raid_busy_target", "Someone is already raiding this kingdom.");
    public static final Reason ALREADY = new Reason("raid_already", "You are already on a raid.");
    public static final Reason RESTING = new Reason("raid_resting", "One raid a day. Rest up.");
    public static final Reason SAME_TARGET = new Reason("raid_same_target", "You hit this kingdom too recently. Pick another.");
    public static final Reason NO_WRIT = new Reason("raid_no_writ", "You need the Writ in your bank to raid.");

    public static final Reason NOT_OPEN = new Reason("raid_not_open", "Not yet. Wait for the horn's warning to run out.");
    public static final Reason FULL_SLOTS = new Reason("raid_full_slots", "Your bag is full. That is all you can carry off.");
    public static final Reason FULL_COIN = new Reason("raid_full_coin", "That is more gold than you can carry off.");
    public static final Reason FULL_POWER = new Reason("raid_full_power", "You cannot carry off any more treasure.");
    public static final Reason BOXED = new Reason("raid_boxed", "Boxes and bundles stay put. Take what is inside a chest.");
}
