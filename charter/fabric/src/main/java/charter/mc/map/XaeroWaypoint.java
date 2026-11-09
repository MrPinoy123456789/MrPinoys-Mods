package charter.mc.map;

import java.util.Locale;

/**
 * The chat text Xaero's Minimap turns into a waypoint a player can click to add (the same text its own U key share
 * writes): {@code xaero-waypoint:<name>:<initials>:<x>:<y>:<z>:<colour 0-15>:false:0:Internal-<dimension>-waypoints}.
 * Xaero does not document the format, so this copies what the minimap writes itself. A colon would end a field, so
 * names lose theirs. Pure, so it can be tested without a server.
 */
public final class XaeroWaypoint {

    private XaeroWaypoint() {
    }

    /** {@code dimension} is a dimension id such as {@code minecraft:the_nether}. {@code colour} is clamped to 0 to 15. */
    public static String text(String name, int x, int y, int z, int colour, String dimension) {
        String clean = clean(name);
        return "xaero-waypoint:" + clean + ":" + initials(clean) + ":" + x + ":" + y + ":" + z + ":"
                + Math.max(0, Math.min(15, colour)) + ":false:0:Internal-" + dimensionPart(dimension) + "-waypoints";
    }

    static String clean(String name) {
        String s = name == null ? "" : name.replace(":", " ").replace("\n", " ").strip();
        if (s.length() > 32) s = s.substring(0, 32).strip();
        return s.isEmpty() ? "Pin" : s;
    }

    /** The one or two letters Xaero shows on the waypoint: the first letters of the first two words. */
    static String initials(String name) {
        StringBuilder out = new StringBuilder();
        for (String w : name.strip().split("\\s+")) {
            if (w.isEmpty()) continue;
            out.appendCodePoint(w.codePointAt(0));
            if (out.length() >= 2) break;
        }
        return out.toString().toUpperCase(Locale.ROOT);
    }

    /** {@code minecraft:overworld} is {@code overworld}, {@code minecraft:the_nether} is {@code the-nether}. */
    static String dimensionPart(String dimension) {
        String path = dimension == null ? "overworld" : dimension.substring(dimension.indexOf(':') + 1);
        return path.replace('_', '-').replace('/', '-');
    }
}
