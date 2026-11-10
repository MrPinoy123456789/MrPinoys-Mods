package charter.season;

import charter.engine.Reason;

/** Why a horn or a cap is refused, or a spot is not taken. Each can be reworded on a server by the text key {@code reason.<key>}. */
public final class SeasonReasons {

    private SeasonReasons() {
    }

    public static final Reason SHUT = new Reason("season_shut", "No outpost season is running.");
    public static final Reason NOT_YOU = new Reason("season_not_you", "Only you can blow your own horn.");
    public static final Reason NO_SIDE = new Reason("season_no_side", "Only a kingdom's members take outposts. Mercenaries need an outpost contract.");
    public static final Reason NO_OUTPOST = new Reason("season_no_outpost", "There is no outpost like that standing.");
    public static final Reason ASLEEP = new Reason("season_asleep", "This outpost has not woken yet.");
    public static final Reason NEUTRAL = new Reason("season_neutral", "Nobody holds this outpost. No horn needed: walk in and take it.");
    public static final Reason YOURS = new Reason("season_yours", "Your kingdom already holds this outpost.");
    public static final Reason BUSY = new Reason("season_busy", "A horn has already been blown on this outpost.");
    public static final Reason DEFENDER_BUSY = new Reason("season_defender_busy", "That kingdom is already under attack somewhere. One fight at a time.");
    public static final Reason LOCKED = new Reason("season_locked", "This outpost just had a fight. Nobody may blow a horn on it yet.");
    public static final Reason QUIET = new Reason("season_quiet", "The day's count is close. No horns until the outposts move.");
    public static final Reason TOO_FAR = new Reason("season_too_far", "Blow the horn just outside the outpost's edge.");
    public static final Reason INSIDE = new Reason("season_inside", "Step outside the outpost's edge to blow the horn.");
    public static final Reason NO_STAKE = new Reason("season_no_stake", "Blowing the horn stakes coin and your bank holds less.");
    public static final Reason GATE_SHUT = new Reason("season_gate_shut", "The gate is not open for you.");
    public static final Reason OWN_FLAG = new Reason("season_own_flag", "That's your own flag. Guard it, don't break it.");
    public static final Reason CAPTURING = new Reason("season_capturing", "This flag is turning for you. Stay in the outpost.");
    public static final Reason NO_BREAK = new Reason("season_no_break", "This flag is taken by standing at it, not by breaking it.");
    public static final Reason EARLY = new Reason("season_early", "You were inside before the gate opened. You cannot take the flag in this fight.");
    public static final Reason SPOT_DIMENSION = new Reason("season_spot_dimension", "Outposts stand only where land can be claimed.");
    public static final Reason SPOT_NEAR_KEEP = new Reason("season_spot_near_keep", "That is too close to a keep.");
    public static final Reason SPOT_NEAR_SPOT = new Reason("season_spot_near_spot", "That is too close to another spot.");
    public static final Reason SPOT_NAME = new Reason("season_spot_name", "A spot needs a name nobody else has.");
    public static final Reason RUNNING = new Reason("season_running", "A season is already running.");
    public static final Reason OFF = new Reason("season_off", "The outpost season is turned off in charter.json (seasonEnabled).");
    public static final Reason FEW_SPOTS = new Reason("season_few_spots", "There are not enough spots for the outposts a day stands.");
    public static final Reason NO_PLANTING = new Reason("season_no_planting", "Outposts belong to the season now. Take one instead of planting one.");
    public static final Reason NO_WARS = new Reason("season_no_wars", "Outposts are fought over in the season. Blow a horn instead of declaring war.");
    public static final Reason FROZEN = new Reason("season_frozen", "Outposts rest until the next fight. Monday to Thursday, or Friday's finale.");
    public static final Reason FINALE_LATE = new Reason("season_finale_late", "Too close to the bell. The gate would open after it.");
}
