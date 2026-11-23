package charter.mc.discord;

import charter.id.PlayerId;
import charter.mc.ActAs;
import charter.mc.Text;
import charter.org.OrgReasons;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static charter.mc.FabricSuite.check;

/**
 * Link to join (owner, 2026-11-23): the steps a player sees at login and at a refused join, the line after a link, and
 * Gord's kingdom tags channel (what it says, how it splits, and which of its own messages it posts, edits or deletes).
 */
public final class LinkToJoinTest {

    private static final String INVITE = "https://discord.gg/mDDWyQ9Mu8";

    private LinkToJoinTest() {
    }

    public static void run() throws Exception {
        theSteps();
        theCodeIsKept();
        aRefusedJoinShowsTheSteps();
        theLinkedLine();
        theConfig();
        tagLines();
        aBigKingdomSplits();
        thePlan();
        aBusyMinuteIsOneEdit();
        mentionsNeverPing();
        theBoardSurvivesARestart();
        reviewFixes();
    }

    private static void reviewFixes() {
        check("review: a lasting refusal of an edit forgets the slot, so the next look posts it again",
                TagsChannel.afterEdit(403) == TagsChannel.After.FORGET && TagsChannel.afterEdit(400) == TagsChannel.After.FORGET
                        && TagsChannel.afterEdit(404) == TagsChannel.After.FORGET);
        check("review: a rate limit, Discord down or no answer waits instead", TagsChannel.afterEdit(429) == TagsChannel.After.PROBLEM
                && TagsChannel.afterEdit(500) == TagsChannel.After.PROBLEM && TagsChannel.afterEdit(0) == TagsChannel.After.PROBLEM);
        check("review: a good edit is sent", TagsChannel.afterEdit(200) == TagsChannel.After.SENT);
        var mine = com.google.gson.JsonParser.parseString("{\"id\":\"9\",\"author\":{\"id\":\"555\"}}");
        var theirs = com.google.gson.JsonParser.parseString("{\"id\":\"9\",\"author\":{\"id\":\"777\"}}");
        check("review: Gord deletes a message it wrote", DiscordRest.writtenBy(mine, "555"));
        check("review: and never one somebody else wrote", !DiscordRest.writtenBy(theirs, "555"));
        check("review: with its own id unknown it deletes nothing", !DiscordRest.writtenBy(mine, "") && !DiscordRest.writtenBy(null, "555"));
        String rank = TagsBoard.line(new TagsBoard.Member("Ann", "", "@everyone", ""));
        check("review: a rank named @everyone does not look like a mention", !rank.contains("@everyone") && rank.contains("@\u200Beveryone"));
        check("review: a pasted role mention in a name does not look like one", !TagsBoard.escape("<@&123>").contains("<@"));
        check("review: Gord's own mention of a member still reads as one",
                TagsBoard.line(new TagsBoard.Member("Ann", "", "", "123456789012345678")).endsWith("<@123456789012345678>"));
        Path dir;
        try {
            dir = Files.createTempDirectory("tagsgen");
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        TagsChannel.start(dir);
        int gen = currentGeneration();
        TagsChannel.start(dir);
        check("review: a restart stops an older chain from sending or saving", !TagsChannel.current(gen) && TagsChannel.current(gen + 1));
        TagsChannel.stop();
        check("review: so does a stop", !TagsChannel.current(gen + 1));
    }

    private static int currentGeneration() {
        for (int g = 0; g < 1_000_000; g++) if (TagsChannel.current(g)) return g;
        throw new IllegalStateException("no generation");
    }

    private static void theSteps() {
        String with = DiscordBridge.steps(INVITE, "ABC123");
        check("steps: the invite and the code, as plain text", with.equals(
                "Link your Discord to join a kingdom. 1. Join our Discord: https://discord.gg/mDDWyQ9Mu8 2. Type /link ABC123 there."));
        String without = DiscordBridge.steps("", "ABC123");
        check("steps: no invite set leaves it out", !without.contains("http") && !without.contains("{invite}") && without.contains("/link ABC123"));
        check("steps: a blank invite is no invite", DiscordBridge.steps("   ", "ABC123").equals(without));
        for (String key : List.of("discord.join.steps", "discord.join.steps_no_invite", "discord.linked", "discord.linked.game",
                "discord.linked_member", "discord.tip.thanks_join", "discord.tags.header", "discord.tags.title", "discord.tags.more",
                "discord.tags.empty", "discord.join.hover")) {
            String t = Text.get(key);
            check("steps: " + key + " is in the lang file", !t.equals(key));
            check("steps: " + key + " has no dash punctuation", !t.contains("\u2014") && !t.contains("--"));
        }
    }

    private static void theCodeIsKept() {
        LinkBook book = new LinkBook(new java.util.Random(7), 10 * 60_000L);
        PlayerId p = new PlayerId(UUID.randomUUID());
        String login = book.codeFor(p, 0);
        check("code: the refusal shows the code the login showed", book.codeFor(p, 4 * 60_000L).equals(login));
        String later = book.codeFor(p, 6 * 60_000L);
        check("code: one past half its life is swapped for a fresh one", !later.equals(login));
        check("code: and the fresh one works", book.redeem("999000111", later, 6 * 60_000L).kind() == LinkBook.Redeemed.LINKED);
        PlayerId q = new PlayerId(UUID.randomUUID());
        String asked = book.issue(q, 0);
        check("code: /charter discord link still gives a fresh code", !book.issue(q, 0).equals(asked));
    }

    private static void aRefusedJoinShowsTheSteps() {
        PlayerId p = new PlayerId(UUID.randomUUID());
        var was = ActAs.linkSteps;
        try {
            ActAs.linkSteps = who -> who.equals(p) ? DiscordBridge.steps(INVITE, "XYZ789") : null;
            check("refusal: an unlinked join shows the steps with their code", ActAs.refusal(OrgReasons.NOT_LINKED, p).contains("/link XYZ789")
                    && ActAs.refusal(OrgReasons.NOT_LINKED, p).contains(INVITE));
            check("refusal: another reason keeps its own line", ActAs.refusal(OrgReasons.THEY_NOT_LINKED, p).equals(ActAs.refusal(OrgReasons.THEY_NOT_LINKED)));
            ActAs.linkSteps = who -> null;
            check("refusal: with Discord off the plain line stays", ActAs.refusal(OrgReasons.NOT_LINKED, p).equals(ActAs.refusal(OrgReasons.NOT_LINKED)));
        } finally {
            ActAs.linkSteps = was;
        }
    }

    private static void theLinkedLine() {
        check("linked: Discord's reply says the next step", Text.get("discord.linked").equals("Linked! Now type /charter in game and ask to join a kingdom."));
        check("linked: in game too, without saying in game", Text.get("discord.linked.game").equals("Linked! Now type /charter and ask to join a kingdom."));
        check("linked: the reward line says the next step too", Text.get("discord.tip.thanks_join", "valor", 20).contains("+20 Valor")
                && Text.get("discord.tip.thanks_join", "valor", 20).contains("/charter"));
    }

    private static void theConfig() {
        DiscordConfig c = new DiscordConfig();
        check("config: no invite and no tags channel by default", c.inviteUrl.isEmpty() && c.tagsChannelId.isEmpty() && c.problems().isEmpty());
        c.inviteUrl = INVITE;
        c.tagsChannelId = "1564698756958527539";
        check("config: the owner's invite and channel are fine", c.problems().isEmpty());
        c.inviteUrl = "discord.gg/x";
        c.tagsChannelId = "#put-ur-tags-here";
        check("config: a bare invite and a channel name are refused", c.problems().size() == 2);
    }

    private static void tagLines() {
        check("tags: name, race, rank and mention", TagsBoard.line(new TagsBoard.Member("Steve", "Elf", "Knight", "123456789012345678"))
                .equals("• Steve · Elf · Knight · <@123456789012345678>"));
        check("tags: no link, no mention", TagsBoard.line(new TagsBoard.Member("Alex", "Dwarf", "Lord", "")).equals("• Alex · Dwarf · Lord"));
        check("tags: underscores stay underscores", TagsBoard.line(new TagsBoard.Member("Big_Steve_", "", "", "")).equals("• Big\\_Steve\\_"));
        var want = TagsBoard.render("H", "**{kingdom}** ({count})", "**{kingdom}** (more)", "No members yet.",
                List.of(new TagsBoard.Kingdom("k1", "Aurelia", List.of(new TagsBoard.Member("Steve", "Elf", "Lord", ""))),
                        new TagsBoard.Kingdom("k2", "Azurius", List.of())));
        check("tags: the header comes first, then each kingdom", new ArrayList<>(want.keySet()).equals(List.of("header", "k1#0", "k2#0")));
        check("tags: a kingdom's title and count", want.get("k1#0").equals("**Aurelia** (1)\n• Steve · Elf · Lord"));
        check("tags: an empty kingdom says so", want.get("k2#0").equals("**Azurius** (0)\nNo members yet."));
    }

    private static void aBigKingdomSplits() {
        List<TagsBoard.Member> many = new ArrayList<>();
        for (int i = 0; i < 80; i++) many.add(new TagsBoard.Member("Player_" + i + "_with_a_long_name", "Elf", "Knight", "123456789012345678"));
        var want = TagsBoard.render("H", "**{kingdom}** ({count})", "**{kingdom}** (more)", "-", List.of(new TagsBoard.Kingdom("k", "Aurelia", many)));
        check("split: eighty members need a second message", want.containsKey("k#1"));
        int lines = 0;
        for (var e : want.entrySet()) {
            if (e.getKey().equals("header")) continue;
            check("split: " + e.getKey() + " fits Discord's 2,000 characters", e.getValue().length() <= 2000 && e.getValue().length() <= TagsBoard.LIMIT);
            lines += e.getValue().split("\n").length - 1;
        }
        check("split: nobody is lost between the messages", lines == 80);
        check("split: the next message says it is more of the same kingdom", want.get("k#1").startsWith("**Aurelia** (more)\n"));
        List<String> exact = TagsBoard.split("T", "M", List.of("a".repeat(1000), "b".repeat(897)), TagsBoard.LIMIT);
        check("split: lines that just fit stay in one message", exact.size() == 1 && exact.get(0).length() == TagsBoard.LIMIT);
        List<String> over = TagsBoard.split("T", "M", List.of("a".repeat(1000), "b".repeat(898)), TagsBoard.LIMIT);
        check("split: one character more moves the line on", over.size() == 2);
    }

    private static void thePlan() {
        LinkedHashMap<String, String> want = new LinkedHashMap<>(Map.of("header", "H"));
        want.put("k1#0", "A");
        var first = TagsBoard.plan(Map.of(), Map.of(), want);
        check("plan: a fresh channel posts the header first, then the kingdoms", first.size() == 2
                && first.get(0).kind() == TagsBoard.Kind.POST && first.get(0).slot().equals("header") && first.get(1).slot().equals("k1#0"));
        Map<String, String> ids = new LinkedHashMap<>(Map.of("header", "100", "k1#0", "101", "k1#1", "102", "gone#0", "103"));
        Map<String, String> sent = new LinkedHashMap<>(Map.of("header", "H", "k1#0", "old", "k1#1", "x", "gone#0", "y"));
        var ops = TagsBoard.plan(ids, sent, want);
        check("plan: an unchanged header is left alone", ops.stream().noneMatch(o -> o.slot().equals("header")));
        check("plan: a changed kingdom is edited in place", ops.stream().anyMatch(o -> o.kind() == TagsBoard.Kind.EDIT && o.messageId().equals("101") && o.content().equals("A")));
        check("plan: a message no longer needed is deleted, by Gord's own id", ops.stream().filter(o -> o.kind() == TagsBoard.Kind.DELETE)
                .map(TagsBoard.Op::messageId).sorted().toList().equals(List.of("102", "103")));
        check("plan: deletes come last", ops.get(ops.size() - 1).kind() == TagsBoard.Kind.DELETE && ops.get(0).kind() == TagsBoard.Kind.EDIT);
        check("plan: only saved ids are ever touched", ops.stream().filter(o -> o.kind() != TagsBoard.Kind.POST).allMatch(o -> ids.containsValue(o.messageId())));
    }

    private static void aBusyMinuteIsOneEdit() {
        Map<String, String> ids = Map.of("header", "100", "k#0", "101");
        Map<String, String> sent = Map.of("header", "H", "k#0", "**Aurelia** (1)\n• Ann");
        // Two members join between two looks: the look after them is one edit carrying both.
        var after = TagsBoard.render("H", "**{kingdom}** ({count})", "**{kingdom}** (more)", "-", List.of(new TagsBoard.Kingdom("k", "Aurelia",
                List.of(new TagsBoard.Member("Ann", "", "", ""), new TagsBoard.Member("Bob", "", "", ""), new TagsBoard.Member("Cat", "", "", "")))));
        var ops = TagsBoard.plan(ids, sent, after);
        check("batch: two changes in one window are one edit", ops.size() == 1 && ops.get(0).kind() == TagsBoard.Kind.EDIT
                && ops.get(0).content().contains("Bob") && ops.get(0).content().contains("Cat"));
        check("batch: the board looks every 30 seconds", TagsChannel.REFRESH_TICKS == 600);
        check("batch: not before it is due", !TagsChannel.due(599, 600, false) && TagsChannel.due(600, 600, false));
        check("batch: never while the last look is still sending", !TagsChannel.due(10_000, 600, true));
    }

    private static void mentionsNeverPing() {
        JsonObject body = TagsChannel.body("• Steve · <@123456789012345678> @everyone");
        JsonObject m = body.getAsJsonObject("allowed_mentions");
        check("tags: nothing may ping, not the members and not everyone", m.keySet().size() == 1 && m.getAsJsonArray("parse").isEmpty());
    }

    private static void theBoardSurvivesARestart() throws Exception {
        Path dir = Files.createTempDirectory("tagsboard");
        Path file = dir.resolve(TagsChannel.FILE);
        check("restart: no file starts empty", TagsChannel.load(file).ids.isEmpty());
        TagsChannel.Saved s = new TagsChannel.Saved();
        s.channelId = "1564698756958527539";
        s.ids.put("header", "100");
        s.sent.put("header", "H");
        TagsChannel.save(s, file);
        TagsChannel.Saved back = TagsChannel.load(file);
        check("restart: the message ids and their text are kept", back.ids.get("header").equals("100") && back.sent.get("header").equals("H")
                && back.channelId.equals(s.channelId));
        Files.writeString(file, "{\"channelId\":\"1\"}");
        check("restart: an old file with no lists still reads", TagsChannel.load(file).ids.isEmpty() && TagsChannel.load(file).sent.isEmpty());
    }
}
