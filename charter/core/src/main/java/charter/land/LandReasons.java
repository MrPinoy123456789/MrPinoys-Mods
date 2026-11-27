package charter.land;

import charter.engine.Reason;

/** Refusals for land actions. */
public final class LandReasons {

    private LandReasons() {
    }

    public static final Reason WRONG_DIMENSION = new Reason("wrong_dimension", "Land cannot be claimed in this dimension.");
    public static final Reason CLAIMED = new Reason("claimed", "That chunk is already inside a claim.");
    public static final Reason KEEP_PLOT_ONLY = new Reason("keep_plot_only", "A keep is its plot and cannot grow. Extra land comes from an outpost.");
    public static final Reason KEEP_SIDE_FULL = new Reason("keep_side_full", "All your claims are used. Your Lord can buy More Land in /renown shop.");
    public static final Reason KEEP_NEEDS_ROOM = new Reason("keep_needs_room", "A keep needs a free square of chunks around it, and part of that is already claimed.");
    public static final Reason SUB_NO_KEEP = new Reason("sub_no_keep", "A sub-faction cannot hold a keep. Its nation does; or it breaks away and founds one of its own.");
    public static final Reason ONE_KEEP = new Reason("one_keep", "A nation has one keep. Yours stands, or its claim must lapse before you place another.");
    public static final Reason ONE_OUTPOST = new Reason("one_outpost", "Your organization already has an outpost. Each organization has one.");
    public static final Reason OUTPOST_TOO_SMALL = new Reason("outpost_too_small", "A sub-faction needs more members before it may place an outpost.");
    public static final Reason WINDOW_HELD = new Reason("window_held", "That ground was just taken in a war. Only the nation that took it may plant there for now.");
    public static final Reason KEEP_SHRINK_CUTS_OFF = new Reason("keep_shrink_cuts_off", "Shrinking the keep that far would cut the kingdom's other land off from it. Unclaim that land first, or shrink less.");
    public static final Reason KEEP_SHRINK_STRANDS = new Reason("keep_shrink_strands", "The keep's Nexus or Primer lectern stands outside the smaller keep. Move it closer to the middle first.");
    public static final Reason KEEP_NOT_SMALLER = new Reason("keep_not_smaller", "A keep can only shrink to a smaller size, and never below 3 by 3.");
    public static final Reason KEEP_GAP = new Reason("keep_gap", "That is too close to another faction's keep.");
    public static final Reason HOLDS_CORE = new Reason("holds_core", "That chunk is part of a keep or outpost.");
    public static final Reason HOLDS_CELL = new Reason("holds_cell", "That chunk has a kingdom's cell in it.");
    public static final Reason BUILD_AREA = new Reason("build_area", "That chunk is a build area.");
    public static final Reason NOT_ADJACENT = new Reason("not_adjacent", "A claim must share an edge with land your faction already holds.");
    public static final Reason OUT_OF_RANGE = new Reason("out_of_range", "That chunk is too far from any of your keeps or camps.");
    public static final Reason CORE_FULL = new Reason("core_full", "The keeps and camps in reach of that chunk cannot support any more land.");
    public static final Reason CAMP_SIDE_FULL = new Reason("camp_side_full", "Your outpost can't hold more land. Claim beside your keep instead.");
    public static final Reason MEMBER_CAP = new Reason("member_cap", "Your faction holds as much land as its active members allow.");
    public static final Reason NO_FUNDS = new Reason("no_funds", "The treasury cannot pay for that.");
    public static final Reason NOT_YOUR_CLAIM = new Reason("not_your_claim", "That chunk is not yours.");
    public static final Reason PART_OF_CORE = new Reason("part_of_core", "That chunk is part of a keep or camp and cannot be given up on its own.");
    public static final Reason NO_SUCH_CORE = new Reason("no_such_core", "That keep or camp no longer exists.");
    public static final Reason OPERATOR_ONLY = new Reason("operator_only", "Only the rules or an operator can do that.");
}
