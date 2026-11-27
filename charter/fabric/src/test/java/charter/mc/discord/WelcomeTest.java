package charter.mc.discord;

import charter.mc.Text;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import static charter.mc.FabricSuite.check;

/**
 * Gord's welcome post (owner, 2026-11-26): who gets one, what it says, that it pings only the new member, and that a
 * refused Server Members intent drops the intent instead of taking the bot down.
 */
public final class WelcomeTest {

    private static final String INVITE = "https://discord.gg/mDDWyQ9Mu8";
    private static final String USER = "123456789012345678";

    private WelcomeTest() {
    }

    public static void run() {
        theDefaultText();
        aMissingAddress();
        whoIsWelcomed();
        onlyTheMemberIsPinged();
        theIntentAndItsFallback();
        theConfig();
    }

    private static void theDefaultText() {
        String t = Welcome.text("", USER, INVITE, "170.23.230.173:25598", "170.23.230.173:19814");
        check("welcome: the built in text mentions the member and names both addresses", t.equals(
                "Welcome to The Lost Realm, <@" + USER + ">! Co-op survival, seven races, five kingdoms.\n"
                        + "Java: 170.23.230.173:25598 · Bedrock: 170.23.230.173 port 19814\n"
                        + "In game you'll get a link code. Type /link CODE here to me, then /charter in game to join a kingdom."));
        check("welcome: fits one Discord message", t.length() < 2000);
        String own = Welcome.text("Hi {mention}, see {invite}", USER, INVITE, "", "");
        check("welcome: the owner's own text, with the invite", own.equals("Hi <@" + USER + ">, see " + INVITE));
        String d = Text.get("discord.welcome.default");
        check("welcome: the built in text has no dash punctuation", !d.contains("\u2014") && !d.contains("--") && !d.equals("discord.welcome.default"));
    }

    private static void aMissingAddress() {
        String none = Welcome.text("", USER, INVITE, "", "");
        check("welcome: no address set drops the address line", none.split("\n").length == 2 && !none.contains("Java") && !none.contains("{"));
        String javaOnly = Welcome.text("", USER, INVITE, "play.x:25565", " ");
        check("welcome: one address set shows just that one", javaOnly.split("\n")[1].equals("Java: play.x:25565"));
    }

    private static void whoIsWelcomed() {
        JsonObject person = JsonParser.parseString("{\"guild_id\":\"55555\",\"user\":{\"id\":\"" + USER + "\",\"username\":\"Ann\"}}").getAsJsonObject();
        JsonObject bot = JsonParser.parseString("{\"guild_id\":\"55555\",\"user\":{\"id\":\"9\",\"bot\":true}}").getAsJsonObject();
        JsonObject elsewhere = JsonParser.parseString("{\"guild_id\":\"77777\",\"user\":{\"id\":\"8\"}}").getAsJsonObject();
        check("welcome: a new member is welcomed", USER.equals(Welcome.target(person, "55555")) && USER.equals(Welcome.target(person, "")));
        check("welcome: a bot is not", Welcome.target(bot, "55555") == null);
        check("welcome: nor a member of another server", Welcome.target(elsewhere, "55555") == null);
        check("welcome: a broken event is skipped", Welcome.target(new JsonObject(), "") == null && Welcome.target(null, "") == null);
    }

    private static void onlyTheMemberIsPinged() {
        JsonObject body = Welcome.body("Hi <@" + USER + "> @everyone", USER);
        JsonObject mentions = body.getAsJsonObject("allowed_mentions");
        check("welcome: no @everyone, here or role pings", mentions.getAsJsonArray("parse").isEmpty() && !mentions.has("roles"));
        check("welcome: only the new member may be pinged",
                mentions.getAsJsonArray("users").size() == 1 && mentions.getAsJsonArray("users").get(0).getAsString().equals(USER));
    }

    private static void theIntentAndItsFallback() {
        int members = DiscordGateway.GUILD_MEMBERS;
        check("intent: Server Members is 1 << 1", members == 2);
        check("intent: a 4014 while asking for it drops the intent and reconnects",
                DiscordGateway.afterClose(4014, members) == DiscordGateway.Close.DROP_INTENTS);
        check("intent: a 4014 with no intents asked for still stops", DiscordGateway.afterClose(4014, 0) == DiscordGateway.Close.STOP);
        check("intent: a bad token still stops", DiscordGateway.afterClose(4004, members) == DiscordGateway.Close.STOP);
        check("intent: a session that cannot resume starts fresh", DiscordGateway.afterClose(4009, members) == DiscordGateway.Close.FRESH);
        check("intent: anything else resumes", DiscordGateway.afterClose(1006, members) == DiscordGateway.Close.RETRY);
        DiscordGateway g = new DiscordGateway("t", new DiscordGateway.Listener() {
            @Override
            public void ready(String applicationId, String botName) {
            }

            @Override
            public void interaction(JsonObject interaction) {
            }
        }, s -> { }, s -> { });
        check("intent: none asked for by default", g.intents() == 0 && g.withIntents(members).intents() == members);
    }

    private static void theConfig() {
        DiscordConfig c = new DiscordConfig();
        check("config: the welcome is off by default", c.welcomeChannelId.isEmpty() && c.welcomeMessage.isEmpty() && !Welcome.on(c));
        c.welcomeChannelId = "123456789012";
        check("config: a channel id turns it on", Welcome.on(c) && c.problems().isEmpty());
        c.welcomeChannelId = "#welcome";
        check("config: a channel name is refused", c.problems().size() == 1);
    }
}
