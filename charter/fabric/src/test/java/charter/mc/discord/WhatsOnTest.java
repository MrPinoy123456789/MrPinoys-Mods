package charter.mc.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static charter.mc.FabricSuite.check;

/**
 * The What's On card: Currency's round files, Wild's Hollow bonus, Discord's events, the message body (no pings),
 * the graph, the backoff and the saved day of samples.
 */
public final class WhatsOnTest {

    private static final long NOW = 1_763_500_000_000L; // 2025-11-18 21:06:40 UTC

    private WhatsOnTest() {
    }

    public static void run() throws Exception {
        roundsFromCurrencysFiles();
        happyHourWhenNothingRuns();
        hollowFromWildsConfig();
        eventsPickTheOneOnOrNext();
        theCardNeverPings();
        buttonsNeedTheirIds();
        theGraphIsAPng();
        failuresBackOff();
        samplesKeepADay();
    }

    private static WhatsOnCard.Facts facts(int online, List<WhatsOnCard.Round> rounds, Long happy, WhatsOnCard.Event event, String hollow) {
        return new WhatsOnCard.Facts(online, rounds, happy, event, hollow);
    }

    private static void roundsFromCurrencysFiles() {
        String state = "{\"running\":{\"looter\":{\"buyer\":\"Bo\",\"secondsLeft\":40,\"secondsTotal\":1800},"
                + "\"miner\":{\"buyer\":\"Ann\",\"secondsLeft\":0,\"secondsTotal\":1800},"
                + "\"happy\":{\"buyer\":\"the server\",\"secondsLeft\":1430,\"secondsTotal\":1800}}}";
        String settings = "{\"rounds\":[{\"key\":\"looter\",\"name\":\"Loot Goblin\",\"effect\":\"+1 Looting\",\"minutes\":30,\"enabled\":true}]}";
        List<WhatsOnCard.Round> r = WhatsOnCard.rounds(state, settings);
        check("whatson: two rounds run (an ended one is left out)", r.size() == 2);
        check("whatson: Happy Hour comes first, with Currency's default name", r.get(0).name().equals("Happy Hour") && r.get(0).secondsLeft() == 1430);
        check("whatson: rounds.json renames a round", r.get(1).name().equals("Loot Goblin"));
        check("whatson: minutes round up like the boss bar", WhatsOnCard.clock(1430).equals("24 min") && WhatsOnCard.clock(40).equals("40 s"));
        check("whatson: no state file is no round", WhatsOnCard.rounds(null, settings).isEmpty());
        check("whatson: a broken state file is no round", WhatsOnCard.rounds("{oops", null).isEmpty());
        check("whatson: broken names fall back to the defaults",
                WhatsOnCard.rounds(state, "not json").get(1).name().equals("Finders Keepers"));
        String text = WhatsOnCard.description(facts(3, r, 0L, null, "First Hollow"), "");
        String[] lines = text.split("\n");
        check("whatson: a running round sits right under the online count",
                lines[0].equals("**3 online now**") && lines[1].equals("**Happy Hour** (Haste, double XP, double crops), 24 min left"));
        check("whatson: with a round on, no Happy Hour opening line", !text.contains("quiet evenings"));
        check("whatson: one player reads as one", WhatsOnCard.description(facts(1, List.of(), null, null, ""), "").equals("**1 online now**"));
    }

    private static void happyHourWhenNothingRuns() {
        Long at = WhatsOnCard.happyHourOpens("{\"happyHour\":{\"fromHour\":18,\"toHour\":23}}", NOW);
        // NOW is 21:06 UTC, past 18:00, so the next opening is tomorrow at 18:00.
        check("whatson: Happy Hour opens at fromHour, the next one still to come",
                at != null && at > NOW && (at / 1000) % 86_400 == 18 * 3600 && at - NOW < 86_400_000L);
        Long early = WhatsOnCard.happyHourOpens("{\"happyHour\":{\"fromHour\":22}}", NOW);
        check("whatson: a window later today is today", early != null && early - NOW < 3_600_000L);
        check("whatson: no happyHour block is Currency's 18:00", ((WhatsOnCard.happyHourOpens("{}", NOW) / 1000) % 86_400) == 18 * 3600);
        check("whatson: Happy Hour turned off shows no line",
                WhatsOnCard.happyHourOpens("{\"rounds\":[{\"key\":\"happy\",\"enabled\":false}]}", NOW) == null);
        check("whatson: no rounds.json shows no line", WhatsOnCard.happyHourOpens(null, NOW) == null
                && WhatsOnCard.happyHourOpens("not json", NOW) == null);
        // Two windows (Currency 2026-11-20): the next to open. At 21:06 that is 00:00, and at 12:00 it is 16:00.
        String two = "{\"happyHour\":{\"windows\":[{\"fromHour\":16,\"toHour\":20},{\"fromHour\":0,\"toHour\":4}]}}";
        Long midnight = WhatsOnCard.happyHourOpens(two, NOW);
        check("whatson: with two windows, the next to open (00:00 tonight)",
                midnight != null && (midnight / 1000) % 86_400 == 0 && midnight > NOW && midnight - NOW < 3 * 3_600_000L);
        long noon = (NOW / 86_400_000L) * 86_400_000L + 12 * 3_600_000L;
        Long four = WhatsOnCard.happyHourOpens(two, noon);
        check("whatson: with two windows, the next to open (16:00 today)", four != null && four - noon == 4 * 3_600_000L);
        check("whatson: a windows list with none that opens shows no line",
                WhatsOnCard.happyHourOpens("{\"happyHour\":{\"windows\":[]}}", NOW) == null);
        String text = WhatsOnCard.description(facts(0, List.of(), at, null, ""), "");
        check("whatson: a quiet card says when Happy Hour opens, in Discord's local time",
                text.equals("**0 online now**\nHappy Hour: quiet evenings from <t:" + at / 1000 + ":t>"));
    }

    private static void hollowFromWildsConfig() {
        check("whatson: the Hollow line reads Wild's numbers",
                WhatsOnCard.hollowLine("{\"wildHollowDailySovereigns\":200,\"wildHollowDailyValor\":25}")
                        .equals("First Hollow of the day pays 200 Gold Sovereigns + 25 Valor"));
        check("whatson: keys Wild leaves out are Wild's defaults",
                WhatsOnCard.hollowLine("{\"wildHollows\":true}").equals("First Hollow of the day pays 150 Gold Sovereigns + 20 Valor"));
        check("whatson: no Valor half, no Valor", WhatsOnCard.hollowLine("{\"wildHollowDailyValor\":0}")
                .equals("First Hollow of the day pays 150 Gold Sovereigns"));
        check("whatson: no Sovereigns half, no Sovereigns", WhatsOnCard.hollowLine("{\"wildHollowDailySovereigns\":0}")
                .equals("First Hollow of the day pays 20 Valor"));
        check("whatson: both 0 is no line", WhatsOnCard.hollowLine("{\"wildHollowDailySovereigns\":0,\"wildHollowDailyValor\":0}").isEmpty());
        check("whatson: an unreadable file is the plain line", WhatsOnCard.hollowLine("{oops").equals("First Hollow of the day pays a bonus")
                && WhatsOnCard.hollowLine(null).equals("First Hollow of the day pays a bonus"));
        String text = WhatsOnCard.description(facts(2, List.of(), null, null, WhatsOnCard.hollowLine("{}")), "");
        check("whatson: the Hollow line sits under a gap", text.endsWith("\n\nFirst Hollow of the day pays 150 Gold Sovereigns + 20 Valor"));
    }

    private static void eventsPickTheOneOnOrNext() {
        JsonArray ev = JsonParser.parseString("["
                + "{\"id\":\"1\",\"name\":\"Later\",\"status\":1,\"scheduled_start_time\":\"2025-11-21T20:00:00+00:00\"},"
                + "{\"id\":\"2\",\"name\":\"Sooner\",\"status\":1,\"scheduled_start_time\":\"2025-11-20T20:00:00+00:00\"},"
                + "{\"id\":\"3\",\"name\":\"Done\",\"status\":3,\"scheduled_start_time\":\"2025-11-01T20:00:00+00:00\"},"
                + "{\"id\":\"6\",\"name\":\"Never started\",\"status\":1,\"scheduled_start_time\":\"2025-11-18T18:00:00+00:00\"},"
                + "{\"id\":\"4\",\"name\":\"Weird\"}]").getAsJsonArray();
        WhatsOnCard.Event next = WhatsOnCard.nextEvent(ev, NOW);
        check("whatson: the soonest planned event is next", next != null && next.name().equals("Sooner") && !next.live());
        check("whatson: a planned event 3 hours late is left out", !next.id().equals("6"));
        JsonArray justLate = JsonParser.parseString("[{\"id\":\"7\",\"name\":\"Starting\",\"status\":1,"
                + "\"scheduled_start_time\":\"2025-11-18T21:00:00+00:00\"}]").getAsJsonArray();
        check("whatson: a planned event a few minutes late still shows", WhatsOnCard.nextEvent(justLate, NOW) != null);
        ev.add(JsonParser.parseString("{\"id\":\"5\",\"name\":\"Five *Gates*\",\"status\":2,\"scheduled_start_time\":\"2025-11-18T19:00:00+00:00\"}"));
        WhatsOnCard.Event on = WhatsOnCard.nextEvent(ev, NOW);
        check("whatson: an event under way comes first, however long ago it started", on != null && on.id().equals("5") && on.live());
        String text = WhatsOnCard.description(facts(0, List.of(), null, on, ""), "123456789");
        check("whatson: the event links to Discord and its markdown shows as typed",
                text.contains("On now: [Five \\*Gates\\*](https://discord.com/events/123456789/5)"));
        String later = WhatsOnCard.description(facts(0, List.of(), null, next, ""), "");
        check("whatson: a planned event shows Discord's own time", later.contains("<t:" + next.startMillis() / 1000 + ":R>"));
        check("whatson: no events is no line", WhatsOnCard.nextEvent(new JsonArray(), NOW) == null
                && !WhatsOnCard.description(facts(0, List.of(), null, null, ""), "").contains("event"));
        check("whatson: events Discord would not give are none", WhatsOnCard.nextEvent(null, NOW) == null);
    }

    private static void theCardNeverPings() {
        WhatsOnCard.Round r = new WhatsOnCard.Round("feast", "@everyone", "", 300);
        JsonObject body = WhatsOnCard.body(facts(4, List.of(r), null, null, ""), "123456789", "987654321", NOW);
        check("whatson: no mention is parsed", body.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").isEmpty());
        String desc = body.getAsJsonArray("embeds").get(0).getAsJsonObject().get("description").getAsString();
        check("whatson: an @ in a name is escaped", desc.contains("\\@everyone") && !desc.contains(" @everyone"));
        JsonObject embed = body.getAsJsonArray("embeds").get(0).getAsJsonObject();
        check("whatson: the graph is the embed's image", embed.getAsJsonObject("image").get("url").getAsString().equals("attachment://online.png"));
        check("whatson: the upload replaces the old graph", body.getAsJsonArray("attachments").size() == 1
                && body.getAsJsonArray("attachments").get(0).getAsJsonObject().get("id").getAsInt() == 0);
        check("whatson: the title says The Lost Realm", embed.get("title").getAsString().contains("The Lost Realm"));
        for (String key : List.of("title", "online", "online_one", "round", "round_plain", "happy_next", "event_now", "event_next",
                "hollow", "hollow_sovereigns", "hollow_valor", "hollow_plain", "footer", "button_pings", "button_guide", "button_join")) {
            String t = charter.mc.Text.get("discord.whatson." + key);
            check("whatson: text " + key + " is in the lang file", !t.startsWith("discord.whatson."));
            check("whatson: text " + key + " has no dash punctuation", !t.contains("—") && !t.contains("--"));
        }
    }

    private static void buttonsNeedTheirIds() {
        JsonArray all = WhatsOnCard.body(facts(0, List.of(), null, null, ""), "123456789", "987654321", 0).getAsJsonArray("components")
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
        JsonArray noJoin = WhatsOnCard.body(facts(0, List.of(), null, null, ""), "123456789", "", 0).getAsJsonArray("components")
                .get(0).getAsJsonObject().getAsJsonArray("components");
        check("whatson: no join channel, no How to join", noJoin.size() == 2);
        JsonArray noGuild = WhatsOnCard.body(facts(0, List.of(), null, null, ""), "", "987654321", 0).getAsJsonArray("components")
                .get(0).getAsJsonObject().getAsJsonArray("components");
        check("whatson: no server id, only the guide", noGuild.size() == 1);
    }

    private static void theGraphIsAPng() throws Exception {
        long slot = WhatsOnGraph.slot(NOW);
        Map<Long, Integer> samples = new TreeMap<>();
        samples.put(slot, 12);
        samples.put(slot - 10, 3);
        samples.put(slot - 500, 99); // older than a day: not drawn and not in the scale
        byte[] png = WhatsOnGraph.png(samples, NOW);
        BufferedImage img = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
        check("whatson: the graph reads back as a PNG", img != null && img.getWidth() == WhatsOnGraph.WIDTH && img.getHeight() == WhatsOnGraph.HEIGHT);
        check("whatson: the scale tops at a whole ten, so the middle mark is whole",
                WhatsOnGraph.scale(12) == 20 && WhatsOnGraph.scale(0) == 10 && WhatsOnGraph.scale(20) == 20 && WhatsOnGraph.scale(21) == 30);
        // The newest bar sits at the right edge of the plot, just above the base line.
        int x = WhatsOnGraph.WIDTH - 20 - 2;
        int y = WhatsOnGraph.HEIGHT - 40 - 3;
        check("whatson: the newest slot is drawn as a bar", img != null && (img.getRGB(x, y) & 0xFFFFFF) == 0x3BA55D);
        check("whatson: the graph is small", png.length < 30_000);
        String[] n = WhatsOnGraph.glyph('N');
        String[] w = WhatsOnGraph.glyph('W');
        check("whatson: N and W look different, so NOW never reads WOW",
                n != null && w != null && n[0].length() != w[0].length() && !String.join("", n).equals(String.join("", w)));
        check("whatson: labels are drawn big enough for a phone", WhatsOnGraph.DOT >= 4);
    }

    private static void failuresBackOff() {
        List<String> said = new ArrayList<>();
        WhatsOn.Backoff b = new WhatsOn.Backoff("card");
        long first = b.failed("403 Missing Access", said::add);
        long second = b.failed("403 Missing Access", said::add);
        long third = b.failed("403 Missing Access", said::add);
        long fourth = b.failed("403 Missing Access", said::add);
        check("whatson: the first two failures keep the normal pace", first == WhatsOn.REFRESH_TICKS && second == WhatsOn.REFRESH_TICKS);
        check("whatson: then the wait doubles", third == 2L * WhatsOn.REFRESH_TICKS && fourth == 4L * WhatsOn.REFRESH_TICKS);
        check("whatson: the same problem is said once", said.size() == 1);
        long longest = 0;
        for (int i = 0; i < 30; i++) longest = b.failed("403 Missing Access", said::add);
        check("whatson: the wait stops at an hour", longest == WhatsOn.MAX_WAIT_TICKS);
        b.failed("404 Unknown Channel", said::add);
        check("whatson: a new problem is said", said.size() == 2);
        b.ok(said::add);
        check("whatson: getting better is said once, and resets the pace", said.size() == 3 && b.fails == 0
                && b.failed("403 Missing Access", said::add) == WhatsOn.REFRESH_TICKS);
        WhatsOn.Backoff quiet = new WhatsOn.Backoff("quiet");
        quiet.ok(said::add);
        check("whatson: a success with nothing wrong says nothing", said.size() == 4);
    }

    private static void samplesKeepADay() throws Exception {
        Path dir = Files.createTempDirectory("whatson");
        WhatsOn.start(dir);
        WhatsOn.sample(NOW - 25 * 3_600_000L, 9);
        WhatsOn.sample(NOW, 2);
        WhatsOn.sample(NOW + 1000, 5);
        WhatsOn.sample(NOW + 2000, 3);
        WhatsOn.Saved s = WhatsOn.load(dir.resolve(WhatsOn.FILE));
        check("whatson: a slot keeps its highest count and old slots go", s.online.size() == 1
                && s.online.get(WhatsOnGraph.slot(NOW)) >= 2);
        WhatsOn.stop();
        WhatsOn.Saved after = WhatsOn.load(dir.resolve(WhatsOn.FILE));
        check("whatson: the day of samples survives a restart", after.online.get(WhatsOnGraph.slot(NOW)) == 5);
        check("whatson: a missing file starts fresh", WhatsOn.load(dir.resolve("none.json")).messageId.isEmpty());
    }
}
