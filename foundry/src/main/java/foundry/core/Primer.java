package foundry.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Primer: a written book handed to a player at race choice, one page readable on day one and the rest "not yet
 * written" until earned (docs/2026-11-04-race-hints-and-primer.md). This is the text and the fill-in rules; the item
 * itself is built on the server. Pure, so it can be tested.
 *
 * <p>Per race the book needs a few words Foundry does not know (the people's name, the kingdom, which way the keep
 * lies): built in for the six kingdoms and overridable in {@code config/foundry/primer.json}.
 */
public final class Primer {
    /** The longest page body: Bedrock's page is shorter than Java's and a longer page is cut, not scrolled. */
    public static final int PAGE_MAX = 200;
    /** A written book's title limit. */
    public static final int TITLE_MAX = 32;
    public static final String UNWRITTEN = "Not yet written.";
    public static final String NEW_PAGE = "The Primer has a new page.";
    public static final String REST = "The rest is in your Charter book.";

    /**
     * One race's words: {@code people} ("Dwarves"), {@code kingdom} ("Azrak"), {@code direction} of the keep from spawn in a
     * word or two (blank for unknown), {@code stride} (the movement control, one line), {@code strideKnown} (true when the
     * race has no movement hint, so the page is written from the start), {@code never} (the one thing the sense never
     * finds), and {@code promise}, the last line of page one.
     */
    public record Race(String node, String people, String kingdom, String direction, String stride, boolean strideKnown,
                       String never, String promise) {
        public Race withDirection(String d) {
            return new Race(node, people, kingdom, d, stride, strideKnown, never, promise);
        }
    }

    public static final String PROMISE = "Everything else, you find out.";

    private Primer() {}

    /** The six kingdoms as shipped. */
    public static Map<String, Race> defaults() {
        Map<String, Race> r = new LinkedHashMap<>();
        r.put("race:azrak", new Race("race:azrak", "Dwarves", "Azrak", "",
                "Underground you walk faster. That is all, and it is enough.", true,
                "Never diamond, never ancient debris.", PROMISE));
        r.put("race:aurelia", new Race("race:aurelia", "Humans", "Aurelia", "",
                "Sneak while sprinting to slide. A short wait between slides. Horses go faster under you.", false,
                "Never a chest somebody placed.", PROMISE));
        r.put("race:faeloria", new Race("race:faeloria", "Fae", "Faeloria", "",
                "Sneak and jump from the ground to leap. Press jump in the air to glide. Jump while gliding, up high, to beat your wings.",
                false, "Never a wild flower.", PROMISE));
        r.put("race:azurius", new Race("race:azurius", "Merfolk", "Azurius", "",
                "Sprint underwater and press jump to dash the way you look. You breathe water.", false,
                "Never the open sea.", PROMISE));
        r.put("race:everdelle", new Race("race:everdelle", "Fairies", "Everdelle", "",
                "Sneak and jump from the ground to leap. Press jump in the air to glide. Jump while gliding, up high, to beat your wings.",
                false, "Never a thing already dug up.", PROMISE));
        r.put("race:mossbeard_s_muddle", new Race("race:mossbeard_s_muddle", "Muddlefolk", "Mossbeard's Muddle", "",
                "On grass, moss and leaves you walk faster.", true, "Never a nest already robbed.", PROMISE));
        return Map.copyOf(r);
    }

    public record Parsed(Map<String, Race> races, List<String> problems) {}

    /**
     * {@code {"race:azrak": {"people": "Dwarves", "kingdom": "Azrak", "direction": "north", "promise": "..."}}}: each
     * field is optional and replaces the built in one; a race not listed keeps its defaults. A bad file keeps the
     * defaults and says so.
     */
    public static Parsed parse(String json) {
        Map<String, Race> races = new LinkedHashMap<>(defaults());
        List<String> problems = new ArrayList<>();
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            return new Parsed(races, List.of("primer.json: not valid JSON (" + e.getMessage() + ")"));
        }
        if (!root.isJsonObject()) return new Parsed(races, List.of("primer.json: the top level must be an object"));
        for (var en : root.getAsJsonObject().entrySet()) {
            if (en.getKey().startsWith("_")) continue;
            if (!en.getValue().isJsonObject()) {
                problems.add("primer.json: " + en.getKey() + " must be an object");
                continue;
            }
            JsonObject o = en.getValue().getAsJsonObject();
            Race base = races.getOrDefault(en.getKey(), new Race(en.getKey(), "folk", en.getKey(), "", "", true, "", PROMISE));
            try {
                races.put(en.getKey(), new Race(en.getKey(),
                        text(o, "people", base.people()), text(o, "kingdom", base.kingdom()), text(o, "direction", base.direction()),
                        text(o, "stride", base.stride()), base.strideKnown(), text(o, "never", base.never()),
                        text(o, "promise", base.promise())));
            } catch (RuntimeException e) {
                problems.add("primer.json: " + en.getKey() + " has a value of the wrong type (" + e.getMessage() + ")");
            }
        }
        return new Parsed(Map.copyOf(races), List.copyOf(problems));
    }

    private static String text(JsonObject o, String key, String fallback) {
        return o.has(key) ? o.get(key).getAsString().trim() : fallback;
    }

    // ---- pages ----

    /** "Primer of the Dwarves", cut to the title limit. */
    public static String title(Race race) {
        String t = "Primer of the " + race.people();
        return t.length() <= TITLE_MAX ? t : t.substring(0, TITLE_MAX);
    }

    /** Page one, always written: who you are, your sense, where home is, and the promise. */
    public static String pageOne(Race race, String senseName) {
        StringBuilder b = new StringBuilder();
        b.append("You are ").append(oneOf(race.people())).append(" of ").append(race.kingdom()).append('.');
        if (senseName != null && !senseName.isBlank()) b.append(" Your sense: ").append(senseLine(senseName)).append('.');
        if (race.direction().isBlank()) b.append(" The Nexus takes you home.");
        else b.append(" Your keep is ").append(race.direction()).append("; the Nexus takes you home.");
        b.append(' ').append(race.promise());
        return b.toString();
    }

    /** "a Dwarf", "a Human", "one of the Fae": the singular of the people's name as it reads in a sentence. */
    public static String oneOf(String people) {
        String p = people.trim();
        String lower = p.toLowerCase(Locale.ROOT);
        if (lower.equals("fae") || lower.equals("merfolk") || lower.endsWith("folk")) return "one of the " + p;
        String single = p;
        if (lower.endsWith("ies")) single = p.substring(0, p.length() - 3) + "y";
        else if (lower.endsWith("ves")) single = p.substring(0, p.length() - 3) + "f";
        else if (lower.endsWith("s")) single = p.substring(0, p.length() - 1);
        String article = "aeiou".indexOf(Character.toLowerCase(single.charAt(0))) >= 0 ? "an" : "a";
        return article + " " + single;
    }

    /** "ore glows in the rock" from "Ore sense". */
    static String senseLine(String senseName) {
        String what = senseName.toLowerCase(Locale.ROOT).replace(" sense", "").trim();
        return switch (what) {
            case "ore" -> "ore glows in the rock";
            case "herb" -> "herbs glow in the green";
            case "tide" -> "the tide shows what it hides";
            case "glimmer" -> "gems glimmer through stone";
            case "treasure" -> "treasure calls from its chest";
            case "kindred" -> "nests and eggs call to you";
            default -> what + " shows itself to you";
        };
    }

    /** The sense page: what it finds, how far, and the one thing it never finds. */
    public static String sensePage(Race race, String senseName, int radius) {
        return senseName + ": " + senseLine(senseName) + " within " + radius + " blocks, with a trail of dust to the nearest. "
                + race.never();
    }

    /**
     * The blade page: the rank 1 weapon and its recipe. {@code ingredients} are item ids with duplicates for counts
     * ({@code minecraft:iron_ingot} twice is "2 iron ingots"); a {@code #tag} reads as its name.
     */
    public static String bladePage(String weaponName, List<String> ingredients, boolean shaped) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String i : ingredients) counts.merge(i, 1, Integer::sum);
        List<String> parts = new ArrayList<>();
        for (var e : counts.entrySet()) parts.add(count(e.getValue(), plain(e.getKey())));
        String list = parts.isEmpty() ? "nothing the recipe book will not show you" : join(parts);
        return weaponName + ": " + list + (shaped ? ", in the shape the recipe book shows" : "") + ". Rank 2 is made from this one.";
    }

    static String plain(String id) {
        String name = id.startsWith("#") ? id.substring(1) : id;
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        return name.replace('_', ' ').replace('/', ' ');
    }

    static String count(int n, String name) {
        if (n == 1) return ("aeiou".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
        String plural = name.endsWith("s") || name.endsWith("x") ? name : name + "s";
        return n + " " + plural;
    }

    static String join(List<String> parts) {
        if (parts.size() == 1) return parts.getFirst();
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.getLast();
    }

    /**
     * The whole book as page bodies. {@code stride}, {@code sense} and {@code blade} say which pages are earned;
     * {@code sensePage} and {@code bladePage} are built by the caller ({@link #sensePage}, {@link #bladePage}) and may be
     * null when the race has no sense or no starter weapon.
     */
    public static List<String> pages(Race race, String senseName, boolean stride, boolean sense, boolean blade,
                                     String sensePage, String bladePage) {
        List<String> pages = new ArrayList<>();
        pages.add(pageOne(race, senseName));
        pages.add(heading("Your stride", stride || race.strideKnown() ? race.stride() : UNWRITTEN));
        if (sensePage != null) pages.add(heading("Your sense", sense ? sensePage : UNWRITTEN));
        if (bladePage != null) pages.add(heading("Your blade", blade ? bladePage : UNWRITTEN));
        pages.add(REST);
        return List.copyOf(pages);
    }

    static String heading(String head, String body) {
        return head + "\n\n" + body;
    }

    /** The pages that run past the limit, for a test and for the validate command. */
    public static List<String> tooLong(List<String> pages) {
        List<String> out = new ArrayList<>();
        for (String p : pages) if (p.length() > PAGE_MAX) out.add(p);
        return out;
    }
}
