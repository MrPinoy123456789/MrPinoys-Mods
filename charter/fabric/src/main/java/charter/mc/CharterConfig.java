package charter.mc;

import charter.config.Knobs;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.InstanceCreator;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Reads {@code config/charter/charter.json} into {@link Knobs}, the suite's
 * read-or-create way (docs/DESIGN.md §4.5).
 *
 * <ul>
 * <li>Missing file: write the defaults, log it, use them.</li>
 * <li>A key missing from the file: that knob keeps its default.</li>
 * <li>A file that does not parse, or parses to unusable values: log why, run
 * on defaults, and never overwrite the file, so the operator's edit survives
 * for them to fix.</li>
 * </ul>
 */
public final class CharterConfig {

    public static final String FILE_NAME = "charter.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private CharterConfig() {
    }

    private static String profileOf(String text) {
        try {
            var root = JsonParser.parseString(text);
            if (root.isJsonObject() && root.getAsJsonObject().has("profile")) return root.getAsJsonObject().get("profile").getAsString();
        } catch (RuntimeException unreadable) {
            // The real parse reports it.
        }
        return Knobs.SHIPPED;
    }

    /** A strict read for a live reload: the knobs, or why the file is refused (then nothing changes), and notes. */
    public record Checked(Knobs knobs, List<String> refused, List<String> notes) {
    }

    /**
     * Reads charter.json for {@code /charter admin reload}. Unlike {@link #readOrCreate} nothing falls back to a default:
     * a file that is missing, does not parse, holds a value of the wrong type or breaks a rule is refused whole, so the
     * running settings stay as they are. A key that names no knob is only a note.
     */
    public static Checked check(Path dir) {
        Path file = dir.resolve(FILE_NAME);
        List<String> refused = new java.util.ArrayList<>();
        List<String> notes = new java.util.ArrayList<>();
        if (!Files.exists(file)) return new Checked(null, List.of(FILE_NAME + " is missing"), notes);
        JsonElement root;
        Knobs read;
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            root = JsonParser.parseString(text);
            read = Knobs.forProfile(profileOf(text));
        } catch (IOException | JsonParseException e) {
            return new Checked(null, List.of(FILE_NAME + " does not read: " + e.getMessage()), notes);
        }
        if (root == null || !root.isJsonObject()) return new Checked(null, List.of(FILE_NAME + " is empty or not a set of knobs"), notes);
        Knobs into = read;
        Gson merge = new GsonBuilder().registerTypeAdapter(Knobs.class, (InstanceCreator<Knobs>) type -> into).create();
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject().entrySet()) {
            JsonObject one = new JsonObject();
            one.add(entry.getKey(), entry.getValue());
            try {
                merge.fromJson(one, Knobs.class);
            } catch (RuntimeException e) {
                refused.add(FILE_NAME + ": " + entry.getKey() + " is the wrong kind of value");
            }
        }
        for (String unknown : Knobs.unknownKeys(root.getAsJsonObject().keySet())) notes.add(FILE_NAME + ": " + unknown + " is not a knob");
        for (String problem : read.problems()) refused.add(FILE_NAME + ": " + problem);
        return new Checked(refused.isEmpty() ? read : null, refused, notes);
    }

    public static Knobs readOrCreate(Path dir, Consumer<String> info, Consumer<String> warn) {
        Path file = dir.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            Knobs defaults = new Knobs();
            try {
                Files.createDirectories(dir);
                Files.writeString(file, GSON.toJson(defaults) + "\n", StandardCharsets.UTF_8);
                info.accept("Wrote default config to " + file);
            } catch (IOException e) {
                warn.accept("Could not write " + file + " (" + e.getMessage() + "); running on defaults.");
            }
            return defaults;
        }

        Knobs read;
        JsonElement root;
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            root = JsonParser.parseString(text);
            // The file names its profile; the values start from that set and the file's own keys win over it.
            read = Knobs.forProfile(profileOf(text));
        } catch (IOException | JsonParseException e) {
            warn.accept("Could not read " + file + " (" + e.getMessage() + "); running on EVERY default until it is fixed. "
                    + "The file was left as it is.");
            return new Knobs();
        }
        if (root == null || !root.isJsonObject()) {
            warn.accept(file + " is empty or not a set of knobs; running on defaults. The file was left as it is.");
            return new Knobs();
        }

        // One key at a time, so a value of the wrong type costs that knob only (review 2026-11-08, H3).
        Knobs into = read;
        Gson merge = new GsonBuilder().registerTypeAdapter(Knobs.class, (InstanceCreator<Knobs>) type -> into).create();
        int kept = 0;
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject().entrySet()) {
            JsonObject one = new JsonObject();
            one.add(entry.getKey(), entry.getValue());
            try {
                merge.fromJson(one, Knobs.class);
            } catch (RuntimeException e) {
                kept++;
                warn.accept(FILE_NAME + ": " + entry.getKey() + " could not be read (" + e.getMessage() + "). Using its default.");
            }
        }

        for (String unknown : Knobs.unknownKeys(root.getAsJsonObject().keySet())) {
            warn.accept(FILE_NAME + ": " + unknown + " is not a knob (a misspelling?), so it does nothing.");
        }
        List<String> reset = read.resetProblems(Knobs.forProfile(read.profile));
        if (reset == null) {
            for (String problem : read.problems()) warn.accept(FILE_NAME + ": " + problem);
            warn.accept("Running on defaults until " + file + " is fixed. The file was left as it is.");
            return new Knobs();
        }
        for (String line : reset) warn.accept(FILE_NAME + ": " + line);
        if (kept + reset.size() > 0) {
            warn.accept((kept + reset.size()) + " knob(s) in " + file + " fell back to their default; every other value is used. "
                    + "The file was left as it is.");
        } else {
            info.accept("Loaded " + file);
        }
        return read;
    }
}
