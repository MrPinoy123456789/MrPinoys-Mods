package foundry.core;

import java.util.Map;

/**
 * A furniture piece that stands for another mod's station (the Fortune machine, the Charter desk), from its
 * {@code station} JSON. Foundry knows nothing about the owning mod: placing the block runs {@code onPlace}, breaking it
 * runs {@code onBreak}, and a click runs {@code onUse}, each a command run by the server, with these placeholders
 * filled in: {@code %x% %y% %z%} (the block), {@code %dim%} (its dimension id), {@code %facing%} and {@code %player%}
 * (who placed or clicked; empty on a break). The owner keeps the station listed by position, so a click it already
 * answers needs no {@code onUse}. A placement whose {@code onPlace} fails is taken back. Only holders of
 * {@code placePermission} (ops by default) may place one; {@link #ANYONE} lets anyone try, and the owner's on_place
 * decides (a Bank: only the land's Lord). Breaking one always takes {@link #DEFAULT_PERMISSION}. Empty strings mean no
 * command.
 */
public record Station(String onPlace, String onBreak, String onUse, String placePermission) {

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
