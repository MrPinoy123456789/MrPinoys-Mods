package charter.mc.book;

import java.util.function.Supplier;

/**
 * Bedrock button icons: vanilla texture paths inside Bedrock's own resource pack, so a player needs no pack of ours.
 * A wrong path shows a blank square, not an error, and none of these has been seen on a client yet: they are the
 * first thing to check in the live Bedrock pass (the Bedrock plan, Phase 6). Java dialogs ignore icons. The one that
 * can come from a pack is {@link #treasury}, and only when the currency mod says the pack is live.
 */
public final class BookIcons {

    public static final String HOME = "textures/items/bed_red";
    public static final String KEEP = "textures/blocks/lodestone_top";
    public static final String OUTPOST = "textures/items/banner_pattern";
    public static final String SPAWN = "textures/items/compass_item";
    public static final String HUB = "textures/items/ender_pearl";
    public static final String NEEDS = "textures/items/bell";
    public static final String LEADER = "textures/items/gold_ingot";
    public static final String STAND = "textures/items/book_normal";
    public static final String FACTION = "textures/items/name_tag";
    public static final String MORE = "textures/items/paper";
    public static final String WAR = "textures/items/iron_sword";
    public static final String CHRONICLE = "textures/items/book_written";
    public static final String CALENDAR = "textures/items/clock_item";
    public static final String MAP = "textures/items/map_filled";
    public static final String BORDERS = "textures/items/spyglass";
    public static final String WORDS = "textures/items/book_enchanted";
    public static final String TRINKETS = "textures/items/emerald";
    public static final String JUSTICE = "textures/items/iron_bars";
    public static final String VOTE = "textures/items/book_writable";
    public static final String JOIN = "textures/items/lead";
    public static final String LEAVE = "textures/items/door_wood";
    public static final String YES = "textures/items/emerald";
    public static final String NO = "textures/items/barrier";
    public static final String NEW_BOOK = "textures/items/book_writable";
    /** Ranks and titles: a golden helmet, the nearest thing to a crown in the vanilla pack. */
    public static final String RANKS = "textures/items/gold_helmet";
    /** Guests: a door, for the land a guest may come onto. */
    public static final String GUESTS = "textures/items/door_wood";

    private static final String NUGGET = "textures/items/gold_nugget";

    /** Asks the currency mod for its coin texture; see {@link charter.api.PaymentProvider#coinIcon}. */
    private static volatile Supplier<String> coinIcon = () -> null;

    private BookIcons() {
    }

    /** The money buttons: the currency mod's coin while it offers one, otherwise the vanilla nugget. */
    public static String treasury() {
        String coin = coinIcon.get();
        return coin == null ? NUGGET : coin;
    }

    /** Where {@link #treasury} asks. Set when the payment provider is found, so a server without one keeps the nugget. */
    public static void coinIcon(Supplier<String> source) {
        coinIcon = source;
    }
}
