package charter.mc.discord;

import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;

import static charter.mc.FabricSuite.check;

/** The Happy Hour ping: when it posts, that it pings only the role, and one post per round across restarts. */
public final class HappyHourPingTest {

    private static final String ROLE = "1573110258375860276";
    private static final String RUNNING = "{\"running\":{\"happy\":{\"buyer\":\"the server\",\"secondsLeft\":1790,\"secondsTotal\":1800}},"
            + "\"happyNight\":\"2026-11-19\"}";
    private static final String QUIET = "{\"running\":{\"miner\":{\"buyer\":\"Ann\",\"secondsLeft\":600,\"secondsTotal\":1800}}}";

    private HappyHourPingTest() {
    }

    public static void run() throws Exception {
        postsOnceARound();
        theLineIsTrue();
        pingsOnlyTheRole();
        aRestartDoesNotPostAgain();
        aNewRoundDeletesTheOldPost();
    }

    private static void aNewRoundDeletesTheOldPost() throws Exception {
        HappyHourPing.Saved s = new HappyHourPing.Saved();
        check("happyping: the first post has nothing to delete", HappyHourPing.posted(s, "111") == null && s.lastId.equals("111") && s.posted);
        s.posted = false;
        check("happyping: the next round's post deletes the old one by its id", "111".equals(HappyHourPing.posted(s, "222"))
                && s.lastId.equals("222"));
        check("happyping: the same id is never deleted", HappyHourPing.posted(s, "222") == null);
        Path dir = Files.createTempDirectory("happyping-id");
        Path file = dir.resolve(HappyHourPing.FILE);
        Files.writeString(file, "{\"posted\":false,\"rounds\":2}");
        HappyHourPing.Saved old = HappyHourPing.load(file);
        check("happyping: a file from before keeps no id, so the next post deletes nothing", old.lastId.isEmpty() && HappyHourPing.posted(old, "333") == null);
        Files.writeString(file, "{\"posted\":false,\"rounds\":2,\"lastId\":\"444\"}");
        HappyHourPing.start(dir);
        HappyHourPing.stop();
        check("happyping: the last post's id survives a restart", HappyHourPing.load(file).lastId.equals("444"));
    }

    private static void postsOnceARound() {
        HappyHourPing.Step first = HappyHourPing.decide(RUNNING, null, false, ROLE);
        check("happyping: Happy Hour starting posts", first.post() && !first.clear());
        HappyHourPing.Step again = HappyHourPing.decide(RUNNING, null, true, ROLE);
        check("happyping: a posted round never posts again", !again.post() && !again.clear());
        HappyHourPing.Step over = HappyHourPing.decide(QUIET, null, true, ROLE);
        check("happyping: the round ending clears it for the next one", !over.post() && over.clear());
        check("happyping: another round is not Happy Hour", !HappyHourPing.decide(QUIET, null, false, ROLE).post());
        check("happyping: a half written state file waits", !HappyHourPing.decide("{\"running\":{", null, true, ROLE).post()
                && !HappyHourPing.decide("{\"running\":{", null, true, ROLE).clear());
        check("happyping: no Currency, no post", !HappyHourPing.decide(null, null, false, ROLE).post());
    }

    private static void theLineIsTrue() {
        String line = HappyHourPing.decide(RUNNING, null, false, ROLE).line();
        check("happyping: the line names what Currency's Happy Hour gives and its time left",
                line.equals("<@&" + ROLE + "> 🍺 Happy Hour! Haste, double XP, double crops for 30 min. Get pings: <id:customize>"));
        String renamed = HappyHourPing.decide(RUNNING,
                "{\"rounds\":[{\"key\":\"happy\",\"name\":\"Happy Hour\",\"effect\":\"Haste and double XP\"}]}", false, ROLE).line();
        check("happyping: rounds.json's own effect is used", renamed.contains("Haste and double XP for 30 min"));
        String t = charter.mc.Text.get("discord.happyhour.ping");
        check("happyping: the line is in the lang file", !t.startsWith("discord."));
        check("happyping: the line has no dash punctuation", !t.contains("—") && !t.contains("--"));
    }

    private static void pingsOnlyTheRole() {
        JsonObject body = HappyHourPing.body("<@&" + ROLE + "> @everyone <@123456789012345678> hi", ROLE, 3);
        JsonObject m = body.getAsJsonObject("allowed_mentions");
        check("happyping: only the one role may ping", m.keySet().size() == 1 && m.getAsJsonArray("roles").size() == 1
                && m.getAsJsonArray("roles").get(0).getAsString().equals(ROLE));
        check("happyping: no parse list, so no everyone, here or user ping", !m.has("parse") && !m.has("users"));
        check("happyping: the nonce follows the round, so a lost answer is not posted twice",
                body.get("nonce").getAsString().equals("happyhour-3") && body.get("enforce_nonce").getAsBoolean());
    }

    private static void aRestartDoesNotPostAgain() throws Exception {
        Path dir = Files.createTempDirectory("happyping");
        Path file = dir.resolve(HappyHourPing.FILE);
        check("happyping: no file starts not posted", !HappyHourPing.load(file).posted);
        Files.writeString(file, "{\"posted\":true,\"rounds\":4}");
        HappyHourPing.start(dir);
        HappyHourPing.stop();
        HappyHourPing.Saved after = HappyHourPing.load(file);
        check("happyping: posted survives a restart", after.posted && after.rounds == 4);
        check("happyping: so the same round is not posted again after it",
                !HappyHourPing.decide(RUNNING, null, after.posted, ROLE).post());
    }
}
