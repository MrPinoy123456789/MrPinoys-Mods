package charter.mc.discord;

import charter.id.PlayerId;
import charter.mc.Text;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import static charter.mc.FabricSuite.check;

/**
 * One click linking (owner, 2026-11-27: "build it"): the tokens behind the web link, what Charter tells the link page,
 * what it takes back from it, the DM, and the config that keeps it all off until staff set it.
 */
public final class WebLinkTest {

    private static final long LIFE = 10 * 60_000L;

    private WebLinkTest() {
    }

    public static void run() {
        tokens();
        oldLinksStillCount();
        finishedLinks();
        theWire();
        theDm();
        theSteps();
        theConfig();
    }

    private static void tokens() {
        WebLink web = new WebLink(new Random(3), LIFE);
        PlayerId p = new PlayerId(UUID.randomUUID());
        WebLink.Issued first = web.tokenFor(p, "Steve", 0);
        String t = first.pending().token();
        check("web: a token is 8 characters with no look-alike letters", t.length() == 8
                && t.chars().allMatch(c -> LinkBook.ALPHABET.indexOf(c) >= 0) && !t.matches(".*[01OI].*"));
        check("web: a new token must be registered", first.fresh());
        check("web: it lives as long as a code", first.pending().expiresAt() == LIFE);
        WebLink.Issued again = web.tokenFor(p, "Steve", 4 * 60_000L);
        check("web: with half its life left the same link is shown again", again.pending().token().equals(t) && !again.fresh());
        WebLink.Issued later = web.tokenFor(p, "Steve", 6 * 60_000L);
        check("web: past half its life a fresh one replaces it", !later.pending().token().equals(t) && later.fresh());
        PlayerId q = new PlayerId(UUID.randomUUID());
        check("web: another player never gets the same token", !web.tokenFor(q, "Alex", 0).pending().token().equals(later.pending().token()));
        check("web: the link is the page and the token", WebLink.url("https://link.test/", "K7QM3XPA").equals("https://link.test/K7QM3XPA")
                && WebLink.url(" https://link.test ", "K7QM3XPA").equals("https://link.test/K7QM3XPA"));
    }

    private static void oldLinksStillCount() {
        WebLink web = new WebLink(new Random(5), LIFE);
        PlayerId p = new PlayerId(UUID.randomUUID());
        String old = web.tokenFor(p, "Steve", 0).pending().token();
        String fresh = web.tokenFor(p, "Steve", 6 * 60_000L).pending().token();
        List<String> asked = web.outstanding(7 * 60_000L);
        check("poll: an older link the player may still have open is still asked about", asked.contains(old) && asked.contains(fresh));
        check("poll: a token just past its end is asked about a while longer", web.outstanding(LIFE + 60_000L).contains(old));
        check("poll: long after, nothing is asked and no poll goes out", web.outstanding(LIFE + WebLink.GRACE_MILLIS + 6 * 60_000L).isEmpty());
        check("poll: each player is asked about once, for a link finished before a restart",
                twoLinks(p).outstandingPlayers().equals(List.of(p.value().toString())));
        check("wire: the poll sends tokens and players", WebLink.doneBody(List.of("A"), List.of("u"), false).toString()
                .equals("{\"tokens\":[\"A\"],\"uuids\":[\"u\"]}"));
        check("wire: the first poll after a start asks for every finished link", WebLink.doneBody(List.of(), List.of(), true).toString()
                .equals("{\"tokens\":[],\"uuids\":[],\"all\":true}"));
        check("poll: so an idle server never calls the page", new WebLink(new Random(1), LIFE).outstanding(0).isEmpty());
        check("poll: newest first, since the page reads at most 50", asked.get(0).equals(fresh));

        WebLink failed = new WebLink(new Random(8), LIFE);
        String dead = failed.tokenFor(p, "Steve", 0).pending().token();
        failed.forget(dead);
        WebLink.Issued next = failed.tokenFor(p, "Steve", 1000);
        check("poll: a token the page did not take is dropped and the next ask makes a new one",
                !failed.outstanding(1000).contains(dead) && next.fresh() && !next.pending().token().equals(dead));

        WebLink acks = new WebLink(new Random(2), LIFE);
        acks.toAck(List.of("AAAA2222", "BBBB3333"));
        acks.acked(List.of("AAAA2222"));
        check("ack: one the page did not confirm is sent again", acks.unacked().equals(List.of("BBBB3333")));
        WebLink lots = new WebLink(new Random(2), LIFE);
        List<String> sixty = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) sixty.add("T" + i);
        lots.toAck(sixty);
        check("ack: at most 50 go at once, the page's limit", lots.unacked().size() == 50 && lots.unacked().get(0).equals("T0"));
        restartKeepsHandled(p);

        WebLink longCodes = new WebLink(new Random(4), 24 * 60 * 60_000L);
        check("config: a web token lives an hour at most, whatever linkCodeMinutes says",
                longCodes.tokenFor(p, "Steve", 0).pending().expiresAt() == WebLink.MAX_LIFETIME_MILLIS);
    }

    /** A finished link handled before a restart is not handled again after it, and unconfirmed acks are kept. */
    private static void restartKeepsHandled(PlayerId p) {
        java.nio.file.Path dir;
        try {
            dir = java.nio.file.Files.createTempDirectory("weblink");
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        long now = 1_000_000L;
        WebLink before = new WebLink(new Random(3), LIFE);
        WebLink.Done d = new WebLink.Done("K7QM3XPA", p, "123456789012345678", "steve");
        before.take(List.of(d), now);
        before.toAck(List.of("K7QM3XPA"));
        before.save(dir, s -> {
        });
        WebLink after = new WebLink(new Random(3), LIFE);
        after.load(dir, s -> {
        }, now + 60_000L);
        check("restart: a link handled before is not applied again", after.take(List.of(d), now + 60_000L).isEmpty());
        check("restart: its ack is still owed", after.unacked().equals(List.of("K7QM3XPA")));
        WebLink muchLater = new WebLink(new Random(3), LIFE);
        muchLater.load(dir, s -> {
        }, now + WebLink.HANDLED_MILLIS + 1);
        check("restart: handled tokens are forgotten after two days", muchLater.take(List.of(d), now + WebLink.HANDLED_MILLIS + 1).size() == 1);
        WebLink broken = new WebLink(new Random(3), LIFE);
        try {
            java.nio.file.Files.writeString(dir.resolve(WebLink.FILE_NAME), "not json");
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        String[] warned = {null};
        broken.load(dir, s -> warned[0] = s, now);
        check("restart: a broken file is warned about and starts empty", warned[0] != null && broken.unacked().isEmpty());
    }

    private static WebLink twoLinks(PlayerId p) {
        WebLink web = new WebLink(new Random(6), LIFE);
        web.tokenFor(p, "Steve", 0);
        web.tokenFor(p, "Steve", 6 * 60_000L);
        return web;
    }

    private static void finishedLinks() {
        WebLink web = new WebLink(new Random(9), LIFE);
        PlayerId p = new PlayerId(UUID.randomUUID());
        String t = web.tokenFor(p, "Steve", 0).pending().token();
        String older = t;
        WebLink.Done done = new WebLink.Done(t, p, "123456789012345678", "steve");
        List<WebLink.Done> first = web.take(List.of(done), 1000);
        check("finish: a finished link is handled once", first.equals(List.of(done)));
        check("finish: shown again before the page forgot it, it is not handled twice", web.take(List.of(done), 2000).isEmpty());
        check("finish: the player's tokens are no longer asked about", !web.outstanding(3000).contains(older) && web.pendingCount() == 0);
        check("finish: their next link is a new one", !web.tokenFor(p, "Steve", 4000).pending().token().equals(t));
        WebLink.Done unknown = new WebLink.Done("ZZZZ2222", new PlayerId(UUID.randomUUID()), "223456789012345678", "");
        check("finish: a link from before a restart still counts (the page only takes Charter's tokens)",
                web.take(List.of(unknown), 5000).equals(List.of(unknown)));
    }

    private static void theWire() {
        PlayerId p = new PlayerId(UUID.fromString("0f8d2c4e-1a2b-4c3d-8e9f-0123456789ab"));
        JsonObject reg = WebLink.registerBody(new WebLink.Pending("K7QM3XPA", p, "Steve", 600_000L), 0);
        check("wire: register sends the token, the player, the name and a lifetime (not a clock time)",
                reg.get("token").getAsString().equals("K7QM3XPA") && reg.get("uuid").getAsString().equals(p.value().toString())
                        && reg.get("name").getAsString().equals("Steve") && reg.get("ttlSeconds").getAsLong() == 600 && !reg.has("expiresAt"));
        check("wire: a lifetime is never under the page's minute", WebLink.registerBody(new WebLink.Pending("K7QM3XPA", p, "Steve", 10_000L), 0)
                .get("ttlSeconds").getAsLong() == 60);
        check("wire: tokens go as a list", WebLink.tokensBody(List.of("A", "B")).toString().equals("{\"tokens\":[\"A\",\"B\"]}"));
        String body = "{\"done\":[{\"token\":\"k7qm3xpa\",\"uuid\":\"" + p.value() + "\",\"name\":\"Steve\",\"discord\":\"123456789012345678\",\"username\":\"Steve.Smith\"},"
                + "{\"token\":\"K7QM3XP0\",\"uuid\":\"" + p.value() + "\",\"discord\":\"123456789012345678\"},"
                + "{\"token\":\"K7QM3XPB\",\"uuid\":\"not-a-uuid\",\"discord\":\"123456789012345678\"},"
                + "{\"token\":\"K7QM3XPC\",\"uuid\":\"" + p.value() + "\",\"discord\":\"<@123>\"},"
                + "7]}";
        List<WebLink.Done> parsed = WebLink.parseDone(body);
        check("wire: a good finished link is read, its token in capitals",
                parsed.equals(List.of(new WebLink.Done("K7QM3XPA", p, "123456789012345678", "steve.smith"))));
        check("wire: a username that is not a Discord username is left blank",
                WebLink.parseDone("{\"done\":[{\"token\":\"K7QM3XPA\",\"uuid\":\"" + p.value() + "\",\"discord\":\"123456789012345678\",\"username\":\"<b>x\"}]}")
                        .get(0).username().isEmpty());
        check("wire: the ack answer lists what the page forgot", WebLink.parseAcked("{\"ok\":true,\"acked\":[\"A\",\"B\"]}").equals(List.of("A", "B"))
                && WebLink.parseAcked("{\"ok\":true,\"acked\":2}").isEmpty() && WebLink.parseAcked("oops").isEmpty());
        check("wire: an answer that is not JSON is no links", WebLink.parseDone("<html>oops</html>").isEmpty()
                && WebLink.parseDone(null).isEmpty() && WebLink.parseDone("{\"done\":5}").isEmpty());
    }

    private static void theDm() {
        String paid = WebLink.dmText("Steve", 20, false, "1565428554118860840");
        check("dm: the owner's words, with the Valor that paid and the tickets channel", paid.equals(
                "You're linked to Steve, and 20 Valor is in your bank. Next: type /charter in game and ask to join a kingdom. "
                        + "Never share a code or your email with anyone. Problems? Open a ticket in <#1565428554118860840>."));
        String unpaid = WebLink.dmText("Steve", 0, false, "1565428554118860840");
        check("dm: no reward paid leaves the Valor out", !unpaid.contains("Valor") && unpaid.startsWith("You're linked to Steve. Next:"));
        String member = WebLink.dmText("Steve", 0, true, "");
        check("dm: a kingdom member is not told to join one, and no channel set leaves the tickets line out",
                member.equals("You're linked to Steve. Never share a code or your email with anyone."));
        for (String key : List.of("discord.web.dm.linked_paid", "discord.web.dm.linked", "discord.web.dm.next", "discord.web.dm.safe",
                "discord.web.dm.tickets", "discord.web.title", "discord.web.hover", "discord.web.or_code", "discord.web.or_code_invite", "discord.join.steps_web", "discord.join.steps_web_invite",
                "discord.code.intro_or", "book.discord.web", "book.discord.web_or", "discord.web.dm.taken", "discord.web.taken_game", "discord.web.linked_to", "discord.web.swap", "discord.web.someone", "discord.web.confirm_none", "discord.web.dm.swap_wait")) {
            String t = Text.get(key);
            check("dm: " + key + " is in the lang file", !t.equals(key));
            check("dm: " + key + " has no dash punctuation", !t.contains("\u2014") && !t.contains("--"));
        }
        check("dm: the chat title is the owner's capitals", Text.get("discord.web.title").equals("LINK YOUR DISCORD"));
    }

    private static void theSteps() {
        String steps = DiscordBridge.webSteps("https://link.test/K7QM3XPA", "ABC123", "");
        check("steps: with the web link on, the link comes first and the code stays as the other way",
                steps.indexOf("https://link.test/K7QM3XPA") >= 0 && steps.indexOf("/link ABC123") > steps.indexOf("https://link.test/K7QM3XPA"));
        String withInvite = DiscordBridge.webSteps("https://link.test/K7QM3XPA", "ABC123", " https://discord.gg/mDDWyQ9Mu8 ");
        check("steps: the old way keeps the invite, since /link needs our Discord", withInvite.equals(
                "Link your Discord to join a kingdom. Open https://link.test/K7QM3XPA and sign in. "
                        + "Or join our Discord (https://discord.gg/mDDWyQ9Mu8) and type /link ABC123 there."));
        check("steps: the login line under the link keeps the code and the invite",
                DiscordBridge.orCode("https://discord.gg/mDDWyQ9Mu8", "ABC123").equals("Or join our Discord (https://discord.gg/mDDWyQ9Mu8) and type /link ABC123 there.")
                        && DiscordBridge.orCode("", "ABC123").equals("Or type /link ABC123 to Charter Bot on our Discord."));
    }

    private static void theConfig() {
        DiscordConfig c = new DiscordConfig();
        check("config: off by default, nothing to set", c.webLinkUrl.isEmpty() && c.webLinkSecret.isEmpty() && c.ticketsChannelId.isEmpty()
                && c.webLinkBase().isEmpty() && c.webLinkSecret(k -> null).isEmpty());
        check("config: defaults have no problems", c.problems().isEmpty());
        c.webLinkUrl = "https://link.test/";
        check("config: the address loses its slash", c.webLinkBase().equals("https://link.test"));
        check("config: the secret can come from the environment",
                c.webLinkSecret(k -> k.equals(DiscordConfig.WEB_LINK_SECRET_ENV) ? " s3cret " : null).equals("s3cret"));
        c.webLinkSecret = "fromfile";
        check("config: the file's secret wins", c.webLinkSecret(k -> "env").equals("fromfile"));
        c.webLinkUrl = "http://link.test";
        check("config: a plain http address is refused", c.problems().stream().anyMatch(p -> p.startsWith("webLinkUrl")));
        c.webLinkUrl = "https://link.test";
        c.ticketsChannelId = "#tickets";
        check("config: a tickets channel must be an id", c.problems().stream().anyMatch(p -> p.startsWith("ticketsChannelId")));
        c.ticketsChannelId = "1565428554118860840";
        check("config: good values pass", c.problems().isEmpty());
        check("config: no web link while Discord is off", !DiscordBridge.webOn() && DiscordBridge.webUrlFor(new PlayerId(UUID.randomUUID())) == null);
    }
}
