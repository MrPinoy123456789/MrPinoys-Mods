package charter.mc.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static charter.mc.FabricSuite.check;

/** The What's On card: Currency's round files, Discord's events, the message body (no pings) and the graph. */
public final class WhatsOnTest {

    private WhatsOnTest() {
    }

    public static void run() throws Exception {
        roundsFromCurrencysFiles();
        eventsPickTheOneOnOrNext();
        theCardNeverPings();
        buttonsNeedTheirIds();
        theGraphIsAPng();
        samplesKeepADay();
    }

    private static void roundsFromCurrencysFiles() {
        String state = "{\"running\":{\"happy\":{\"buyer\":\"the server\",\"secondsLeft\":1430,\"secondsTotal\":1800},"
                + "\"miner\":{\"buyer\":\"Ann\",\"secondsLeft\":0,\"secondsTotal\":1800},"
                + "\"looter\":{\"buyer\":\"Bo\",\"secondsLeft\":40,\"secondsTotal\":1800}}}";
        String settings = "{\"rounds\":[{\"key\":\"looter\",\"name\":\"Loot Goblin\",\"effect\":\"+1 Looting\",\"minutes\":30,\"enabled\":true}]}";
        List<WhatsOnCard.Round> r = WhatsOnCard.rounds(state, settings);
        check("whatson: two rounds run (an ended one is left out)", r.size() == 2);
        check("whatson: Happy Hour keeps Currency's default name", r.get(0).name().equals("Happy Hour") && r.get(0).secondsLeft() == 1430);
        check("whatson: rounds.json renames a round", r.get(1).name().equals("Loot Goblin"));
        check("whatson: minutes round up like the boss bar", WhatsOnCard.clock(1430).equals("24 min") && WhatsOnCard.clock(40).equals("40 s"));
        check("whatson: no state file is no round", WhatsOnCard.rounds(null, settings).isEmpty());
        check("whatson: a broken state file is no round", WhatsOnCard.rounds("{oops", null).isEmpty());
        check("whatson: broken names fall back to the defaults",
                WhatsOnCard.rounds(state, "not json").get(1).name().equals("Finders Keepers"));
        String text = WhatsOnCard.description(3, r, null, "");
        check("whatson: a round line has its name, meaning and time", text.contains("**Happy Hour** (Haste, double XP, double crops), 24 min left"));
        check("whatson: the Hollow line is on the card", text.contains("First Hollow of the day pays 150 Gold Sovereigns + 20 Valor"));
        check("whatson: no round says so", WhatsOnCard.description(0, List.of(), null, "").contains("No round on"));
        check("whatson: one player reads as one", WhatsOnCard.description(1, List.of(), null, "").startsWith("**1 online now**"));
    }

    private static void eventsPickTheOneOnOrNext() {
        JsonArray ev = JsonParser.parseString("["
                + "{\"id\":\"1\",\"name\":\"Later\",\"status\":1,\"scheduled_start_time\":\"2026-11-21T20:00:00+00:00\"},"
                + "{\"id\":\"2\",\"name\":\"Sooner\",\"status\":1,\"scheduled_start_time\":\"2026-11-20T20:00:00+00:00\"},"
                + "{\"id\":\"3\",\"name\":\"Done\",\"status\":3,\"scheduled_start_time\":\"2026-11-01T20:00:00+00:00\"},"
                + "{\"id\":\"4\",\"name\":\"Weird\"}]").getAsJsonArray();
        WhatsOnCard.Event next = WhatsOnCard.nextEvent(ev);
        check("whatson: the soonest planned event is next", next != null && next.name().equals("Sooner") && !next.live());
        ev.add(JsonParser.parseString("{\"id\":\"5\",\"name\":\"Five *Gates*\",\"status\":2,\"scheduled_start_time\":\"2026-11-18T20:00:00+00:00\"}"));
        WhatsOnCard.Event on = WhatsOnCard.nextEvent(ev);
        check("whatson: an event under way comes first", on != null && on.id().equals("5") && on.live());
        String text = WhatsOnCard.description(0, List.of(), on, "123456789");
        check("whatson: the event links to Discord and its markdown shows as typed",
                text.contains("On now: [Five \\*Gates\\*](https://discord.com/events/123456789/5)"));
        String later = WhatsOnCard.description(0, List.of(), next, "");
        check("whatson: a planned event shows Discord's own time", later.contains("<t:" + next.startMillis() / 1000 + ":R>"));
        check("whatson: no events says so", WhatsOnCard.nextEvent(new JsonArray()) == null
                && WhatsOnCard.description(0, List.of(), null, "").contains("No events planned yet."));
        check("whatson: events Discord would not give are none", WhatsOnCard.nextEvent(null) == null);
    }

    private static void theCardNeverPings() {
        WhatsOnCard.Round r = new WhatsOnCard.Round("feast", "@everyone", "", 300);
        JsonObject body = WhatsOnCard.body(4, List.of(r), null, "123456789", "987654321", 1_763_500_000_000L);
        check("whatson: no mention is parsed", body.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").isEmpty());
        String desc = body.getAsJsonArray("embeds").get(0).getAsJsonObject().get("description").getAsString();
        check("whatson: an @ in a name is escaped", desc.contains("\\@everyone") && !desc.contains(" @everyone"));
        JsonObject embed = body.getAsJsonArray("embeds").get(0).getAsJsonObject();
        check("whatson: the graph is the embed's image", embed.getAsJsonObject("image").get("url").getAsString().equals("attachment://online.png"));
        check("whatson: the upload replaces the old graph", body.getAsJsonArray("attachments").size() == 1
                && body.getAsJsonArray("attachments").get(0).getAsJsonObject().get("id").getAsInt() == 0);
        check("whatson: the title says The Lost Realm", embed.get("title").getAsString().contains("The Lost Realm"));
        for (String key : List.of("title", "online", "online_one", "round", "round_plain", "no_round", "event_now", "event_next",
                "no_event", "hollow", "footer", "button_pings", "button_guide", "button_join")) {
            String t = charter.mc.Text.get("discord.whatson." + key);
            check("whatson: text " + key + " is in the lang file", !t.startsWith("discord.whatson."));
            check("whatson: text " + key + " has no dash punctuation", !t.contains("—") && !t.contains("--"));
        }
    }

    private static void buttonsNeedTheirIds() {
        JsonArray all = WhatsOnCard.body(0, List.of(), null, "123456789", "987654321", 0).getAsJsonArray("components")
                .get(0).getAsJsonObject().getAsJsonArray("components");
        check("whatson: three link buttons", all.size() == 3);
        check("whatson: Get pings opens Channels and Roles",
                all.get(0).getAsJsonObject().get("url").getAsString().equals("https://discord.com/channels/123456789/customize-community"));
        check("whatson: Guide opens the guide", all.get(1).getAsJsonObject().get("url").getAsString().equals("https://kof-guide.pages.dev/"));
        check("whatson: How to join opens the join channel",
                all.get(2).getAsJsonObject().get("url").getAsString().equals("https://discord.com/channels/123456789/987654321"));
        boolean links = true;
        for (var b : all) links &= b.getAsJsonObject().get("style").getAsInt() == 5;
        check("whatson: every button is a link", links);
        JsonArray noJoin = WhatsOnCard.body(0, List.of(), null, "123456789", "", 0).getAsJsonArray("components")
                .get(0).getAsJsonObject().getAsJsonArray("components");
        check("whatson: no join channel, no How to join", noJoin.size() == 2);
        JsonArray noGuild = WhatsOnCard.body(0, List.of(), null, "", "987654321", 0).getAsJsonArray("components")
                .get(0).getAsJsonObject().getAsJsonArray("components");
        check("whatson: no server id, only the guide", noGuild.size() == 1);
    }

    private static void theGraphIsAPng() throws Exception {
        long now = 1_763_500_000_000L;
        long slot = WhatsOnGraph.slot(now);
        Map<Long, Integer> samples = new TreeMap<>();
        samples.put(slot, 12);
        samples.put(slot - 10, 3);
        samples.put(slot - 500, 99); // older than a day: not drawn and not in the scale
        byte[] png = WhatsOnGraph.png(samples, now);
        BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
        check("whatson: the graph reads back as a PNG", img != null && img.getWidth() == WhatsOnGraph.WIDTH && img.getHeight() == WhatsOnGraph.HEIGHT);
        check("whatson: the scale ignores samples older than a day", WhatsOnGraph.scale(12) == 15 && WhatsOnGraph.scale(0) == 5);
        // The newest bar sits at the right edge of the plot, just above the base line.
        int x = WhatsOnGraph.WIDTH - 16 - 2;
        int y = WhatsOnGraph.HEIGHT - 26 - 3;
        check("whatson: the newest slot is drawn as a bar", img != null && (img.getRGB(x, y) & 0xFFFFFF) == 0x3BA55D);
        check("whatson: the graph is small", png.length < 30_000);
    }

    private static void samplesKeepADay() throws Exception {
        Path dir = Files.createTempDirectory("whatson");
        WhatsOn.start(dir);
        long now = 1_763_500_000_000L;
        WhatsOn.sample(now - 25 * 3_600_000L, 9);
        WhatsOn.sample(now, 2);
        WhatsOn.sample(now + 1000, 5);
        WhatsOn.sample(now + 2000, 3);
        WhatsOn.Saved s = WhatsOn.load(dir.resolve(WhatsOn.FILE));
        check("whatson: a slot keeps its highest count and old slots go", s.online.size() == 1
                && s.online.get(WhatsOnGraph.slot(now)) >= 2);
        WhatsOn.stop();
        WhatsOn.Saved after = WhatsOn.load(dir.resolve(WhatsOn.FILE));
        check("whatson: the day of samples survives a restart", after.online.get(WhatsOnGraph.slot(now)) == 5);
        check("whatson: a missing file starts fresh", WhatsOn.load(dir.resolve("none.json")).messageId.isEmpty());
    }
}
