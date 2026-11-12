package charter.mc.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Small builders for Discord's message components: a message, rows of buttons, a select menu, a modal with text
 * fields, and reading a select's choice or a modal's fields back. Discord's limits are kept here: 2000 characters of
 * text, five rows, five buttons a row, 25 options, 80 character labels, 100 character ids.
 */
public final class DiscordUi {

    public static final int PRIMARY = 1;
    public static final int SECONDARY = 2;
    public static final int SUCCESS = 3;
    public static final int DANGER = 4;

    private DiscordUi() {
    }

    /** A message being built: text, then rows. */
    public static final class Msg {
        private final StringBuilder text = new StringBuilder();
        private final JsonArray rows = new JsonArray();
        private JsonArray buttons;

        public Msg line(String s) {
            if (s == null) return this;
            if (!text.isEmpty()) text.append('\n');
            text.append(s);
            return this;
        }

        public Msg bold(String s) {
            return line("**" + s + "**");
        }

        /** A button on the current row; a sixth starts a new one. Rows past five are dropped. */
        public Msg button(int style, String label, String id) {
            if (buttons == null || buttons.size() >= 5) {
                if (rows.size() >= 5) return this;
                buttons = new JsonArray();
                rows.add(DiscordUi.row(buttons));
            }
            buttons.add(DiscordUi.button(style, label, id));
            return this;
        }

        /** A button that opens a web page. */
        public Msg link(String label, String url) {
            if (buttons == null || buttons.size() >= 5) {
                if (rows.size() >= 5) return this;
                buttons = new JsonArray();
                rows.add(DiscordUi.row(buttons));
            }
            JsonObject b = new JsonObject();
            b.addProperty("type", 2);
            b.addProperty("style", 5);
            b.addProperty("label", clip(label, 80));
            b.addProperty("url", url);
            buttons.add(b);
            return this;
        }

        /** Ends the current row of buttons, so the next one starts a new row. */
        public Msg row() {
            buttons = null;
            return this;
        }

        /** A select menu, a row of its own. Options past 25 are dropped. */
        public Msg select(String id, String placeholder, List<Option> options) {
            if (options.isEmpty() || rows.size() >= 5) return this;
            buttons = null;
            JsonObject s = new JsonObject();
            s.addProperty("type", 3);
            s.addProperty("custom_id", clip(id, 100));
            s.addProperty("placeholder", clip(placeholder, 150));
            JsonArray opts = new JsonArray();
            for (Option o : options.subList(0, Math.min(25, options.size()))) {
                JsonObject j = new JsonObject();
                j.addProperty("label", clip(o.label(), 100));
                j.addProperty("value", clip(o.value(), 100));
                if (o.description() != null && !o.description().isBlank()) j.addProperty("description", clip(o.description(), 100));
                opts.add(j);
            }
            s.add("options", opts);
            JsonArray one = new JsonArray();
            one.add(s);
            rows.add(DiscordUi.row(one));
            return this;
        }

        public int rows() {
            return rows.size();
        }

        public String text() {
            return text.toString();
        }

        public JsonObject build() {
            JsonObject m = new JsonObject();
            m.addProperty("content", clip(text.isEmpty() ? "​" : text.toString(), 2000));
            m.add("components", rows);
            return m;
        }
    }

    /** One choice in a select menu. */
    public record Option(String label, String value, String description) {
    }

    public static Msg msg() {
        return new Msg();
    }

    static JsonObject row(JsonArray components) {
        JsonObject r = new JsonObject();
        r.addProperty("type", 1);
        r.add("components", components);
        return r;
    }

    static JsonObject button(int style, String label, String id) {
        JsonObject b = new JsonObject();
        b.addProperty("type", 2);
        b.addProperty("style", style);
        b.addProperty("label", clip(label, 80));
        b.addProperty("custom_id", clip(id, 100));
        return b;
    }

    /** A modal: a title and one short text field per name, each with its label. */
    public static JsonObject modal(String id, String title, List<String[]> fields) {
        JsonObject m = new JsonObject();
        m.addProperty("custom_id", clip(id, 100));
        m.addProperty("title", clip(title, 45));
        JsonArray rows = new JsonArray();
        for (String[] f : fields) {
            JsonObject input = new JsonObject();
            input.addProperty("type", 4);
            input.addProperty("custom_id", f[0]);
            input.addProperty("label", clip(f[1], 45));
            input.addProperty("style", 1);
            input.addProperty("required", f.length < 3 || !"optional".equals(f[2]));
            input.addProperty("max_length", 64);
            JsonArray one = new JsonArray();
            one.add(input);
            rows.add(DiscordUi.row(one));
        }
        m.add("components", rows);
        return m;
    }

    /** The values a select menu sent, or none. */
    public static List<String> values(JsonObject data) {
        List<String> out = new ArrayList<>();
        if (data == null || !data.has("values")) return out;
        for (JsonElement e : data.getAsJsonArray("values")) out.add(e.getAsString());
        return out;
    }

    /** A modal field's value by its id, or null. */
    public static String field(JsonObject data, String id) {
        if (data == null || !data.has("components")) return null;
        for (JsonElement row : data.getAsJsonArray("components")) {
            if (!row.isJsonObject() || !row.getAsJsonObject().has("components")) continue;
            for (JsonElement c : row.getAsJsonObject().getAsJsonArray("components")) {
                JsonObject o = c.getAsJsonObject();
                if (o.has("custom_id") && id.equals(o.get("custom_id").getAsString()) && o.has("value")) return o.get("value").getAsString();
            }
        }
        return null;
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
