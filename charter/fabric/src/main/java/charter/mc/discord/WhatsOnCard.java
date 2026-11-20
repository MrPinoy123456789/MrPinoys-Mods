package charter.mc.discord;

import charter.mc.Text;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the What's On card says, worked out from plain inputs so it is tested without Discord or a server: the players
 * online, the Server Rounds running (read from Currency's own files), the next Discord scheduled event, the Hollow
 * line and the link buttons. The message never pings anyone.
 */
final class WhatsOnCard {

    static final String GRAPH_FILE = "online.png";
    static final String GUIDE_URL = "https://kof-guide.pages.dev/";
    static final int COLOUR = 0xF1C40F;

    /** A Server Round running now. */
    record Round(String key, String name, String effect, long secondsLeft) {
    }

    /** A Discord scheduled event: {@code live} when it has started. */
    record Event(String id, String name, long startMillis, boolean live) {
    }

    private WhatsOnCard() {
    }

    // ---- Currency's rounds ----

    /** The fun name and plain meaning of each round, as Currency ships them, for a rounds.json that leaves one out. */
    static final Map<String, String[]> ROUND_NAMES = Map.ofEntries(
            Map.entry("miner", new String[]{"Rock and Stone!", "Haste"}),
            Map.entry("scholar", new String[]{"Big Brain Time", "Double XP"}),
            Map.entry("harvest", new String[]{"Honest Work", "Double crops"}),
            Map.entry("angler", new String[]{"Bigger Boat", "Better fishing"}),
            Map.entry("feast", new String[]{"Second Breakfast", "Everyone fed"}),
            Map.entry("lantern", new String[]{"Lumos", "Night Vision"}),
            Map.entry("skies", new String[]{"Rise and Shine", "Clear skies, all day"}),
            Map.entry("looter", new String[]{"Finders Keepers", "+1 Looting"}),
            Map.entry("prospector", new String[]{"Strike It Rich", "+1 Fortune"}),
            Map.entry("happy", new String[]{"Happy Hour", "Haste, double XP, double crops"}));

    /**
     * The rounds running, from Currency's {@code rounds_state.json} ({@code {"running": {key: {secondsLeft}}}}) and its
     * {@code rounds.json} (names). Either may be null or unreadable: no state is no rounds, no names is the defaults.
     */
    static List<Round> rounds(String stateJson, String settingsJson) {
        List<Round> out = new ArrayList<>();
        if (stateJson == null || stateJson.isBlank()) return out;
        Map<String, String[]> names = new LinkedHashMap<>(ROUND_NAMES);
        try {
            if (settingsJson != null && !settingsJson.isBlank()) {
                JsonObject s = JsonParser.parseString(settingsJson).getAsJsonObject();
                if (s.has("rounds")) for (JsonElement e : s.getAsJsonArray("rounds")) {
                    JsonObject o = e.getAsJsonObject();
                    if (!o.has("key")) continue;
                    String key = o.get("key").getAsString();
                    String[] def = names.getOrDefault(key, new String[]{key, ""});
                    names.put(key, new String[]{
                            o.has("name") ? o.get("name").getAsString() : def[0],
                            o.has("effect") ? o.get("effect").getAsString() : def[1]});
                }
            }
        } catch (RuntimeException unreadable) {
            // Names only: the defaults stand.
        }
        try {
            JsonObject root = JsonParser.parseString(stateJson).getAsJsonObject();
            if (!root.has("running") || !root.get("running").isJsonObject()) return out;
            for (var e : root.getAsJsonObject("running").entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                JsonObject r = e.getValue().getAsJsonObject();
                long left = r.has("secondsLeft") ? r.get("secondsLeft").getAsLong() : 0;
                if (left <= 0) continue;
                String[] n = names.getOrDefault(e.getKey(), new String[]{e.getKey(), ""});
                out.add(new Round(e.getKey(), n[0], n[1], left));
            }
        } catch (RuntimeException unreadable) {
            return new ArrayList<>();
        }
        // Happy Hour stands out: first, the rest in the order they were bought.
        out.sort(java.util.Comparator.comparing(r -> !r.key().equals("happy")));
        return out;
    }

    /**
     * When Happy Hour next opens its window, from {@code rounds.json} {@code happyHour.fromHour} (UTC; Currency's
     * default 18 when the file leaves it out), as epoch millis. Null when there is no rounds.json, it does not read, or
     * Happy Hour is turned off there.
     */
    static Long happyHourOpens(String settingsJson, long nowMillis) {
        if (settingsJson == null || settingsJson.isBlank()) return null;
        // Currency 2026-11-20 takes happyHour.windows [{fromHour, toHour}]; the next of them to open is shown.
        List<Integer> froms = new ArrayList<>();
        try {
            JsonObject s = JsonParser.parseString(settingsJson).getAsJsonObject();
            if (s.has("rounds")) for (JsonElement e : s.getAsJsonArray("rounds")) {
                JsonObject o = e.getAsJsonObject();
                if (o.has("key") && o.get("key").getAsString().equals("happy") && o.has("enabled") && !o.get("enabled").getAsBoolean()) return null;
            }
            JsonObject h = s.has("happyHour") ? s.getAsJsonObject("happyHour") : new JsonObject();
            if (h.has("windows")) {
                for (JsonElement e : h.getAsJsonArray("windows")) {
                    JsonObject w = e.getAsJsonObject();
                    int from = Math.floorMod(w.has("fromHour") ? w.get("fromHour").getAsInt() : 18, 24);
                    int to = Math.floorMod(w.has("toHour") ? w.get("toHour").getAsInt() : 23, 24);
                    if (from != to) froms.add(from); // equal hours never open in Currency
                }
            } else {
                froms.add(h.has("fromHour") ? Math.floorMod(h.get("fromHour").getAsInt(), 24) : 18);
            }
        } catch (RuntimeException unreadable) {
            return null;
        }
        java.time.ZonedDateTime now = Instant.ofEpochMilli(nowMillis).atZone(java.time.ZoneOffset.UTC);
        Long next = null;
        for (int from : froms) {
            java.time.ZonedDateTime at = now.toLocalDate().atTime(from, 0).atZone(java.time.ZoneOffset.UTC);
            if (!at.isAfter(now)) at = at.plusDays(1);
            long ms = at.toInstant().toEpochMilli();
            if (next == null || ms < next) next = ms;
        }
        return next;
    }

    // ---- Wild Dungeons' daily Hollow bonus ----

    /**
     * The Hollow line, from Wild Dungeons' {@code wilddungeons.json} ({@code wildHollowDailySovereigns} and
     * {@code wildHollowDailyValor}, Wild's defaults 150 and 20 when a key is left out). Unreadable: the line without
     * numbers. Both 0: no line, since there is no bonus.
     */
    static String hollowLine(String wildJson) {
        int sov = 150;
        int valor = 20;
        if (wildJson == null || wildJson.isBlank()) return Text.get("discord.whatson.hollow_plain");
        try {
            JsonObject o = JsonParser.parseString(wildJson).getAsJsonObject();
            if (o.has("wildHollowDailySovereigns")) sov = o.get("wildHollowDailySovereigns").getAsInt();
            if (o.has("wildHollowDailyValor")) valor = o.get("wildHollowDailyValor").getAsInt();
        } catch (RuntimeException unreadable) {
            return Text.get("discord.whatson.hollow_plain");
        }
        if (sov > 0 && valor > 0) return Text.get("discord.whatson.hollow", "sovereigns", sov, "valor", valor);
        if (sov > 0) return Text.get("discord.whatson.hollow_sovereigns", "sovereigns", sov);
        if (valor > 0) return Text.get("discord.whatson.hollow_valor", "valor", valor);
        return "";
    }

    /** "24 min" from a minute up, rounded up as Currency's boss bar does; "40 s" below. */
    static String clock(long seconds) {
        if (seconds < 60) return Math.max(0, seconds) + " s";
        return ((seconds + 59) / 60) + " min";
    }

    // ---- Discord's scheduled events ----

    /** A planned event this long past its start time, and still not started, is left out. */
    static final long LATE_MILLIS = 30 * 60_000L;

    /**
     * The event to show: one under way first, else the soonest still to start. A planned event whose start passed more
     * than {@link #LATE_MILLIS} ago (staff never started it) is left out. Null when there is none.
     */
    static Event nextEvent(JsonElement events, long nowMillis) {
        if (events == null || !events.isJsonArray()) return null;
        Event best = null;
        for (JsonElement e : events.getAsJsonArray()) {
            try {
                JsonObject o = e.getAsJsonObject();
                int status = o.get("status").getAsInt();
                if (status != 1 && status != 2) continue; // 1 scheduled, 2 active; 3 done, 4 cancelled
                long start = Instant.parse(o.get("scheduled_start_time").getAsString()).toEpochMilli();
                if (status == 1 && start < nowMillis - LATE_MILLIS) continue;
                Event ev = new Event(o.get("id").getAsString(), o.get("name").getAsString(), start, status == 2);
                if (best == null || (ev.live() && !best.live()) || (ev.live() == best.live() && ev.startMillis() < best.startMillis())) best = ev;
            } catch (RuntimeException skipped) {
                // An event Discord sent in a shape we do not know is left out.
            }
        }
        return best;
    }

    // ---- the message ----

    /** What goes on the card: everything worked out off the server thread. */
    record Facts(int online, List<Round> rounds, Long happyOpens, Event event, String hollow) {
    }

    /**
     * The card's text, line by line: who is online, then the rounds running (Happy Hour first), or when Happy Hour next
     * opens when none runs; then the next event, left out when there is none; then the Hollow line.
     */
    static String description(Facts f, String guildId) {
        List<String> lines = new ArrayList<>();
        lines.add(Text.get(f.online() == 1 ? "discord.whatson.online_one" : "discord.whatson.online", "count", f.online()));
        if (!f.rounds().isEmpty()) {
            for (Round r : f.rounds()) {
                lines.add(Text.get(r.effect().isBlank() ? "discord.whatson.round_plain" : "discord.whatson.round",
                        "name", clean(r.name()), "effect", clean(r.effect()), "left", clock(r.secondsLeft())));
            }
        } else if (f.happyOpens() != null) {
            lines.add(Text.get("discord.whatson.happy_next", "time", "<t:" + f.happyOpens() / 1000 + ":t>"));
        }
        List<String> later = new ArrayList<>();
        Event event = f.event();
        if (event != null) {
            String name = clean(event.name());
            if (guildId != null && !guildId.isBlank()) name = "[" + name + "](https://discord.com/events/" + guildId.strip() + "/" + event.id() + ")";
            long t = event.startMillis() / 1000;
            later.add(event.live() ? Text.get("discord.whatson.event_now", "name", name)
                    : Text.get("discord.whatson.event_next", "name", name, "when", "<t:" + t + ":f>", "in", "<t:" + t + ":R>"));
        }
        if (f.hollow() != null && !f.hollow().isBlank()) later.add(f.hollow());
        if (!later.isEmpty()) {
            lines.add("");
            lines.addAll(later);
        }
        return String.join("\n", lines);
    }

    /** Markdown in a round or event name shows as typed, never as formatting or a link. */
    static String clean(String s) {
        if (s == null) return "";
        return s.replaceAll("([\\\\*_`~|\\[\\]()<>#@])", "\\\\$1").replace("\n", " ");
    }

    /** The whole message body, with the graph as its attachment. No mentions are parsed, so nothing pings. */
    static JsonObject body(Facts facts, String guildId, String joinChannelId, long nowMillis) {
        JsonObject embed = new JsonObject();
        embed.addProperty("title", Text.get("discord.whatson.title"));
        embed.addProperty("color", COLOUR);
        embed.addProperty("description", description(facts, guildId));
        JsonObject image = new JsonObject();
        image.addProperty("url", "attachment://" + GRAPH_FILE);
        embed.add("image", image);
        JsonObject footer = new JsonObject();
        footer.addProperty("text", Text.get("discord.whatson.footer"));
        embed.add("footer", footer);
        embed.addProperty("timestamp", Instant.ofEpochMilli(nowMillis).toString());
        JsonArray embeds = new JsonArray();
        embeds.add(embed);

        JsonObject o = new JsonObject();
        o.addProperty("content", "");
        o.add("embeds", embeds);
        JsonArray buttons = new JsonArray();
        boolean guild = guildId != null && !guildId.isBlank();
        if (guild) buttons.add(link(Text.get("discord.whatson.button_pings"), "https://discord.com/channels/" + guildId.strip() + "/customize-community"));
        buttons.add(link(Text.get("discord.whatson.button_guide"), GUIDE_URL));
        if (guild && joinChannelId != null && !joinChannelId.isBlank()) {
            buttons.add(link(Text.get("discord.whatson.button_join"), "https://discord.com/channels/" + guildId.strip() + "/" + joinChannelId.strip()));
        }
        JsonObject row = new JsonObject();
        row.addProperty("type", 1);
        row.add("components", buttons);
        JsonArray rows = new JsonArray();
        rows.add(row);
        o.add("components", rows);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        o.add("allowed_mentions", mentions);
        // The upload replaces the last graph: only the attachment listed here is kept.
        JsonArray attachments = new JsonArray();
        JsonObject a = new JsonObject();
        a.addProperty("id", 0);
        a.addProperty("filename", GRAPH_FILE);
        attachments.add(a);
        o.add("attachments", attachments);
        return o;
    }

    private static JsonObject link(String label, String url) {
        JsonObject b = new JsonObject();
        b.addProperty("type", 2);
        b.addProperty("style", 5);
        b.addProperty("label", label);
        b.addProperty("url", url);
        return b;
    }
}
