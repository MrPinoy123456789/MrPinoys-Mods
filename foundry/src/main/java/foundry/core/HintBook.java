package foundry.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * One player's hint marks and the rules for when a hint may show (docs/2026-11-04-race-hints-and-primer.md). A hint is
 * one action bar line the first time a player is in the situation a mechanic applies. The laws: learned beats shown
 * (doing the thing marks it learned even if it never fired), one hint a minute across every hint, a hint shows three
 * times at most and thirty seconds apart, and it yields to combat and the ability bar. Pure, so it can be tested.
 *
 * <p>Marks that are not hints are kept here too, for the Primer: {@code primer_given}, and {@code stride} once any
 * movement hint is learned. Only {@code learned} and {@code shown} are saved; the tick clocks start over each run.
 */
public final class HintBook {
    /** How many times a hint shows before it gives up for good. */
    public static final int MAX_SHOWN = 3;
    /** Ticks between two shows of the same hint (thirty seconds). */
    public static final long GAP = 600;
    /** Ticks between any two hints for one player (a minute). */
    public static final long EVERY = 1200;
    /** Ticks a shown hint holds the action bar against the sense and the ability bar's idle line. */
    public static final int HOLD = 80;
    /** The longest line, so a phone's action bar does not wrap. */
    public static final int LINE_MAX = 60;

    // the hint ids
    /** The flier hint; a new id since 2026-11-15 (crouch to fly), so fliers who learned the old line see this one. */
    public static final String GLIDE = "crouch_fly";
    public static final String SENSE = "sense";
    public static final String SWIM_DASH = "swim_dash";
    /** The Human slide's old id (the slide is gone since 2026-11-21); kept so old marks in saved books read as before. */
    public static final String SLIDE = "slide";
    /** A new id since 2026-11-17 (the combo replaced the parry), so players who learned the parry line see this one. */
    public static final String OATHBLADE = "oathblade_combo";
    public static final String FIRST_BLADE = "first_blade";
    public static final String RANK_TWO = "rank_two";
    // marks that are not hints
    public static final String PRIMER_GIVEN = "primer_given";
    public static final String STRIDE = "stride";

    /** The hint lines, by id; the sense line is built per race at show time. */
    public static final Map<String, String> LINES = Map.of(
            GLIDE, "Crouch, then jump twice to fly.",
            SWIM_DASH, "Sprint underwater to dash. You breathe fine down here.",
            OATHBLADE, "Hits in a row build a combo. Hold right click to dash.",
            FIRST_BLADE, "Your first blade: the Primer shows the shape.",
            RANK_TWO, "It is wearing out. Rank 2 is crafted from this one.");

    /** The first blade hint while Primers are off (Hints.primersOn): the recipe book shows the shape instead. */
    public static final String FIRST_BLADE_NO_PRIMER = "Your first blade: it's in your recipe book.";

    /** The sense hint, built per race: "Ore sense: follow the dust. Only Dwarves have it." */
    public static String senseLine(String senseName, String people) {
        return senseName + ": follow the dust. Only " + people + " have it.";
    }

    /** The hint ids that are movement: learning any of them fills the Primer's stride page. */
    public static final java.util.Set<String> MOVEMENT = java.util.Set.of(GLIDE, SWIM_DASH);

    public record Mark(boolean learned, int shown) {
        public static final Mark NONE = new Mark(false, 0);
    }

    private final Map<String, Mark> marks = new TreeMap<>();
    private final Map<String, Long> lastShown = new LinkedHashMap<>();
    private long lastAny = Long.MIN_VALUE;

    public HintBook() {}

    public Mark mark(String id) {
        return marks.getOrDefault(id, Mark.NONE);
    }

    public Map<String, Mark> marks() {
        return Map.copyOf(marks);
    }

    public boolean learned(String id) {
        return mark(id).learned();
    }

    /** Marks the hint learned; true when that is new. A learned hint never shows again. */
    public boolean learn(String id) {
        Mark m = mark(id);
        if (m.learned()) return false;
        marks.put(id, new Mark(true, m.shown()));
        return true;
    }

    /**
     * Whether the hint shows this tick, recording it when it does. {@code busy} is combat, an open screen, a cast or the
     * ability bar speaking: the hint yields and keeps its chances.
     */
    public boolean show(String id, long now, boolean busy) {
        Mark m = mark(id);
        if (busy || m.learned() || m.shown() >= MAX_SHOWN) return false;
        if (lastAny != Long.MIN_VALUE && now - lastAny < EVERY) return false;
        Long last = lastShown.get(id);
        if (last != null && now - last < GAP) return false;
        marks.put(id, new Mark(false, m.shown() + 1));
        lastShown.put(id, now);
        lastAny = now;
        return true;
    }

    /** True while the last shown hint should still own the action bar. */
    public boolean holding(long now) {
        return lastAny != Long.MIN_VALUE && now - lastAny < HOLD;
    }

    /** Forgets one hint, or every mark when {@code id} is null. */
    public void reset(String id) {
        if (id == null) {
            marks.clear();
            lastShown.clear();
            lastAny = Long.MIN_VALUE;
        } else {
            marks.remove(id);
            lastShown.remove(id);
        }
    }

    /** Forgets the race hints and keeps the shared ones, for a player whose race changed. */
    public void raceChanged() {
        for (String id : new java.util.ArrayList<>(marks.keySet())) {
            if (!id.equals(FIRST_BLADE) && !id.equals(RANK_TWO)) reset(id);
        }
    }

    public boolean isEmpty() {
        return marks.isEmpty();
    }

    // ---- file ----

    /** {@code {"<uuid>": {"glide": {"learned": true, "shown": 2}, ...}, ...}}; a bad file gives an empty map. */
    public static Map<UUID, HintBook> parse(String json) {
        Map<UUID, HintBook> out = new LinkedHashMap<>();
        if (json == null || json.isBlank()) return out;
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            return out;
        }
        if (!root.isJsonObject()) return out;
        for (var player : root.getAsJsonObject().entrySet()) {
            UUID id;
            try {
                id = UUID.fromString(player.getKey());
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (!player.getValue().isJsonObject()) continue;
            HintBook book = new HintBook();
            for (var hint : player.getValue().getAsJsonObject().entrySet()) {
                if (!hint.getValue().isJsonObject()) continue;
                JsonObject m = hint.getValue().getAsJsonObject();
                boolean learned = m.has("learned") && m.get("learned").getAsBoolean();
                int shown = m.has("shown") ? Math.max(0, m.get("shown").getAsInt()) : 0;
                book.marks.put(hint.getKey(), new Mark(learned, shown));
            }
            out.put(id, book);
        }
        return out;
    }

    public static String json(Map<UUID, HintBook> books) {
        JsonObject root = new JsonObject();
        books.entrySet().stream().sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(UUID::toString))).forEach(e -> {
            if (e.getValue().isEmpty()) return;
            JsonObject player = new JsonObject();
            for (var m : e.getValue().marks.entrySet()) {
                JsonObject mark = new JsonObject();
                mark.addProperty("learned", m.getValue().learned());
                mark.addProperty("shown", m.getValue().shown());
                player.add(m.getKey(), mark);
            }
            root.add(e.getKey().toString(), player);
        });
        return root + "\n";
    }
}
