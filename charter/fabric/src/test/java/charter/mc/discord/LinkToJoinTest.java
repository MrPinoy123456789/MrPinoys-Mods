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
        theInviteCommand();
        theCodeIsKept();
        aRefusedJoinShowsTheSteps();
        theLinkedLine();
        theConfig();
        tagLines();
        neutralsAndMercenaries();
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
                "discord.tags.empty", "discord.tags.neutral", "discord.tags.mercenary", "discord.join.hover")) {
            String t = Text.get(key);
            check("steps: " + key + " is in the lang file", !t.equals(key));
            check("steps: " + key + " has no dash punctuation", !t.contains("\u2014") && !t.contains("--"));
        }
    }

    /** /discord (owner, 2026-11-26): the invite as readable text, the link hint for someone not linked, or no invite. */
    private static void theInviteCommand() {
        var linked = DiscordBridge.inviteLines(INVITE, "", "");
        check("invite: one line with the invite as plain text", linked.equals(List.of("Join our Discord: " + INVITE)));
        String address = DiscordBridge.addressLine("170.23.230.173:25598", "170.23.230.173:19814");
        var notLinked = DiscordBridge.inviteLines("  " + INVITE + " ", address, "ABC123");
        check("invite: then the address, then the code for a player not linked", notLinked.equals(List.of(linked.get(0), address,
                "Not linked yet? Type /link ABC123 to Charter Bot there.")));
        check("invite: a linked player sees the address and no code", DiscordBridge.inviteLines(INVITE, address, "").equals(List.of(linked.get(0), address)));
        var none = DiscordBridge.inviteLines("", "", "ABC123");
        check("invite: no invite set says so plainly", none.get(0).equals(Text.get("discord.invite.none")) && !none.get(0).contains("{invite}"));
        check("invite: a missing invite is no invite", DiscordBridge.inviteLines(null, null, null).equals(List.of(Text.get("discord.invite.none"))));
        for (String key : List.of("discord.invite.line", "discord.invite.none", "discord.invite.link_hint", "discord.address.java",
                "discord.address.bedrock", "discord.address.host_port")) {
            String t = Text.get(key);
            check("invite: " + key + " is in the lang file", !t.equals(key));
            check("invite: " + key + " has no dash punctuation", !t.contains("\u2014") && !t.contains("--"));
        }
    }

    private static void theCodeIsKept() {
        long min = 60_000L;
        LinkBook book = new LinkBook(new java.util.Random(7), 30 * min);
        PlayerId p = new PlayerId(UUID.randomUUID());
        check("code: a player starts with no code", !book.hasCode(p, 0));
        String login = book.codeFor(p, 0);
        check("code: a first login issues a code", book.hasCode(p, 0));
        // BloodOX, 2026-11-29: logged in, wrote the code down, rejoined minutes later.
        check("code: a rejoin keeps the same code", book.codeFor(p, 8 * min).equals(login));
        check("code: late in its life it is still the same code", book.codeFor(p, 35 * min).equals(login));
        check("code: the code still links after the second login", book.redeem("999000111", login, 60 * min).kind() == LinkBook.Redeemed.LINKED);

        PlayerId q = new PlayerId(UUID.randomUUID());
        String asked = book.codeFor(q, 0);
        check("code: /discord or a refused join gives the same code", book.codeFor(q, 10 * min).equals(asked));
        check("code: and pushes its life out a full lifetime", book.redeem("999000222", asked, 39 * min).kind() == LinkBook.Redeemed.LINKED);

        // /charter discord link and the book's Link button: a brand new code, so a leaked one can be cancelled.
        PlayerId s = new PlayerId(UUID.randomUUID());
        String leaked = book.codeFor(s, 0);
        String renewed = book.issue(s, 1 * min);
        check("code: asking for a code gives a brand new one", !renewed.equals(leaked));
        check("code: the leaked one stops working", book.redeem("999000444", leaked, 2 * min).kind() == LinkBook.Redeemed.NO_SUCH_CODE);
        check("code: the passive paths then show the new one", book.codeFor(s, 3 * min).equals(renewed));
        check("code: and it links", book.redeem("999000555", renewed, 4 * min).kind() == LinkBook.Redeemed.LINKED);

        PlayerId r = new PlayerId(UUID.randomUUID());
        String old = book.issue(r, 0);
        check("code: a code past its life is not live", !book.hasCode(r, 30 * min));
        String fresh = book.codeFor(r, 30 * min);
        check("code: an expired code is replaced", !fresh.equals(old));
        check("code: the old one no longer links", book.redeem("999000333", old, 31 * min).kind() == LinkBook.Redeemed.NO_SUCH_CODE);
        check("code: the new one links", book.redeem("999000333", fresh, 31 * min).kind() == LinkBook.Redeemed.LINKED);
        check("code: each player keeps their own code", !login.equals(asked) && !asked.equals(fresh));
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
        check("config: no server address by default", c.javaAddress.isEmpty() && c.bedrockAddress.isEmpty());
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

    /** The roster also lists players with a race and no kingdom: Neutral, then Mercenary (owner, 2026-11-26). */
    private static void neutralsAndMercenaries() {
        var st = new charter.state.CharterState();
        var goblin = org(st, 1, "Goblin");
        goblin.raceOnly = true;
        var aurelia = org(st, 2, "Aurelia");
        aurelia.raceName = "Elf";
        PlayerId zed = seen(st, 10, "zed"), gob = seen(st, 11, "Gob"), ann = seen(st, 12, "ann"), merc = seen(st, 13, "Merc"),
                member = seen(st, 14, "Member"), none = seen(st, 15, "None");
        for (PlayerId p : List.of(zed, gob, ann)) st.player(p).notMercenary = true;
        st.player(zed).race = goblin.id;
        st.player(gob).race = goblin.id;
        st.player(ann).race = aurelia.id;
        st.player(merc).race = aurelia.id;
        st.join(member, aurelia.id, 0);
        Map<PlayerId, String> names = Map.of(zed, "zed", gob, "Gob", ann, "ann", merc, "Merc", member, "Member", none, "None");
        var two = TagsChannel.unattached(st, names::get, p -> p.equals(merc) ? "123456789012345678" : "", "Neutral", "Mercenary");
        check("roster: two sections, Neutral then Mercenary",
                two.size() == 2 && two.get(0).name().equals("Neutral") && two.get(1).name().equals("Mercenary"));
        check("roster: neutrals in name order with their race, whatever race they have",
                two.get(0).members().stream().map(TagsBoard::line).toList().equals(List.of("• ann · Elf", "• Gob · Goblin", "• zed · Goblin")));
        check("roster: a mercenary with race and mention, no rank",
                two.get(1).members().stream().map(TagsBoard::line).toList().equals(List.of("• Merc · Elf · <@123456789012345678>")));
        boolean anywhere = two.stream().flatMap(k -> k.members().stream()).anyMatch(m -> m.name().equals("Member") || m.name().equals("None"));
        check("roster: a kingdom member and a player with no race are in neither", !anywhere);
        st.player(merc).notMercenary = true;
        var after = TagsChannel.unattached(st, names::get, p -> "", "Neutral", "Mercenary");
        check("roster: an empty section still shows", after.get(1).members().isEmpty() && after.get(0).members().size() == 4);
        // A Neutral who picked the [Mercenary] tag is listed under Mercenary, as their tag shows (owner, 2026-11-27).
        st.player(gob).showMercenary = true;
        var picked = TagsChannel.unattached(st, names::get, p -> "", "Neutral", "Mercenary");
        check("roster: a Neutral who picked Mercenary is listed there",
                picked.get(1).members().stream().map(TagsBoard.Member::name).toList().equals(List.of("Gob"))
                        && picked.get(0).members().size() == 3);
        st.player(gob).showMercenary = false;

        List<TagsBoard.Kingdom> all = new ArrayList<>(List.of(new TagsBoard.Kingdom("k1", "Aurelia", List.of())));
        all.addAll(two);
        var want = TagsBoard.render("H", "**{kingdom}** ({count})", "**{kingdom}** (more)", "No members yet.", all);
        check("roster: the two sections come after the kingdoms",
                new ArrayList<>(want.keySet()).equals(List.of("header", "k1#0", "neutral#0", "mercenary#0")));
        check("roster: Neutral reads like a kingdom", want.get("neutral#0").equals("**Neutral** (3)\n• ann · Elf\n• Gob · Goblin\n• zed · Goblin"));
        check("roster: an empty Mercenary says so", TagsBoard.render("H", "**{kingdom}** ({count})", "**{kingdom}** (more)", "No members yet.",
                after).get("mercenary#0").equals("**Mercenary** (0)\nNo members yet."));

        for (int i = 0; i < 90; i++) {
            PlayerId p = seen(st, 100 + i, "Neutral_player_" + i);
            st.player(p).race = goblin.id;
            st.player(p).notMercenary = true;
        }
        var big = TagsBoard.render("H", "**{kingdom}** ({count})", "**{kingdom}** (more)", "-",
                TagsChannel.unattached(st, p -> "Neutral_player_with_a_long_name_" + p.value(), p -> "123456789012345678", "Neutral", "Mercenary"));
        check("roster: a long Neutral list moves on to a second message", big.containsKey("neutral#1"));
        check("roster: every message fits Discord's 2,000 characters", big.values().stream().allMatch(v -> v.length() <= TagsBoard.LIMIT));
    }

    private static charter.org.Organization org(charter.state.CharterState st, long n, String name) {
        var o = new charter.org.Organization(new charter.id.OrgId(new UUID(n, n)), name, null,
                new charter.gov.Governance(charter.gov.Preset.LORDSHIP), charter.org.OrgStatus.ACTIVE, 0);
        st.addOrg(o);
        return o;
    }

    private static PlayerId seen(charter.state.CharterState st, long n, String name) {
        PlayerId p = new PlayerId(new UUID(0, n));
        st.touch(p, name, 1);
        return p;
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
