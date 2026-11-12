package foundry.core;

import java.util.Map;

/**
 * A furniture piece that stands for another mod's station (the Fortune machine, the Charter desk), from its
 * {@code station} JSON. Foundry knows nothing about the owning mod: placing the block runs {@code onPlace}, breaking it
 * runs {@code onBreak}, and a click runs {@code onUse}, each a command run by the server, with these placeholders
 * filled in: {@code %x% %y% %z%} (the block), {@code %dim%} (its dimension id), {@code %facing%}, and {@code %player%}
 * and {@code %uuid%} (the name and UUID of who placed or clicked; empty on a break). Prefer the UUID: a Bedrock
 * player's name carries a prefix. The owner keeps the station listed by position, so a click it already
 * answers needs no {@code onUse}. A placement whose {@code onPlace} fails is taken back. Only holders of
 * {@code placePermission} (ops by default) may place one; {@link #ANYONE} lets anyone try, and the owner's on_place
 * decides (a Bank: only the land's Lord). Breaking one takes {@code breakPermission}, {@link #DEFAULT_PERMISSION}
 * unless the JSON says otherwise; {@link #ANYONE} leaves breaking to the land's protection, like any block (the Forge,
 * which players buy and place themselves). Empty strings mean no command.
 *
 * <p>{@code swapFrom} is the vanilla block an existing station of this kind stands on (a lectern terminal, a vault
 * Bank): {@code /foundry station swap} turns that block into this one in place and back, keeping the owner's
 * registration, since the spot does not move. {@code swapCheck} runs first and refuses the swap unless its result is
 * {@code swapCheckExpect} (any result above zero when that is {@link #ANY_POSITIVE}); Charter's terminal kind answers
 * 0 for no terminal, 1 for an operator's terminal and 2 for a keep terminal, which stays a lectern for now, so the desk
 * expects 1 and the Guild board 0. {@code onSwap} runs after each swap, for an owner that remembers
 * the block (Currency's rebind). Empty when unused.
 */
public record Station(String onPlace, String onBreak, String onUse, String placePermission, String swapFrom,
                      String swapCheck, int swapCheckExpect, String onSwap, String breakPermission) {

    /** A station with no swap, broken by admins only. */
    public Station(String onPlace, String onBreak, String onUse, String placePermission) {
        this(onPlace, onBreak, onUse, placePermission, "", "", ANY_POSITIVE, "", DEFAULT_PERMISSION);
    }

    /** A station broken by admins only. */
    public Station(String onPlace, String onBreak, String onUse, String placePermission, String swapFrom,
                   String swapCheck, int swapCheckExpect, String onSwap) {
        this(onPlace, onBreak, onUse, placePermission, swapFrom, swapCheck, swapCheckExpect, onSwap, DEFAULT_PERMISSION);
    }

    /** True when anyone may break it (land protection still decides, as for any block). */
    public boolean anyoneBreaks() {
        return ANYONE.equals(breakPermission);
    }

    /** A swap_check_expect meaning any result above zero (the JSON names no value). */
    public static final int ANY_POSITIVE = Integer.MIN_VALUE;

    /** True when a swap_check result lets the swap go ahead. */
    public boolean swapAllowed(int result) {
        return swapCheckExpect == ANY_POSITIVE ? result > 0 : result == swapCheckExpect;
    }

    /** True when an existing vanilla station can be swapped into this block. */
    public boolean swappable() {
        return !swapFrom.isEmpty();
    }

    /** The node that lets a player place stations when the JSON names none. Ops have it. */
    public static final String DEFAULT_PERMISSION = "foundry:place_station";

    /** A place_permission that lets anyone try to place it, leaving the yes or no to the owner's on_place. */
    public static final String ANYONE = "*";

    /** True when anyone may try to place it. */
    public boolean anyonePlaces() {
        return ANYONE.equals(placePermission);
    }

    /** A command template with its placeholders filled in, any leading slash dropped. */
    public static String fill(String template, Map<String, String> values) {
        String out = template.strip();
        if (out.startsWith("/")) out = out.substring(1);
        for (var e : values.entrySet()) out = out.replace("%" + e.getKey() + "%", e.getValue());
        return out;
    }
}
