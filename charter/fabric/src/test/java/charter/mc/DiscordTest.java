package charter.mc;

import charter.config.Knobs;
import charter.engine.ActionEngine;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.gov.Preset;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.discord.DiscordConfig;
import charter.mc.discord.DiscordInteractions;
import charter.mc.discord.DiscordMessages;
import charter.mc.discord.JoinDesk;
import charter.mc.discord.LinkBook;
import charter.mc.discord.NoticeGate;
import charter.mc.store.Persistence;
import charter.org.actions.AcceptInvite;
import charter.org.actions.Apply;
import charter.org.actions.Found;
import charter.org.actions.InviteMember;
import charter.state.CharterState;
import charter.time.Clock;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static charter.mc.FabricSuite.check;

/**
 * Discord: linking an account by code, the join requests a member may answer, and
 * the interactions the bot gets, driven as Discord would send them, through the
 * real engine. The network (gateway, HTTP) is not exercised here.
 */
final class DiscordTest {

    private static final long MINUTE = 60_000L;

    private DiscordTest() {
    }

    static void run() throws Exception {
        codesLinkOnceAndRunOut();
        wrongCodesSlowAnAccountDown();
        oneLinkEachWay();
        staffPasteDiscordIds();
        rolesFollowCharter();
        rolesByCharterId();
        rolesForKingdomlessRaces();
        theBookOnDiscord();
        inboxAndMembersGoBack();
        ranksOnDiscord();
        onlyStaffGetStaffPages();
        linksSurviveARestart();
        roleSyncModeIsSaved();
        theLinkRewardIsPaidOnce();
        aLordSeesAndAnswersRequests();
        aMemberWithoutThePowerCannotAnswer();
        interactionsLinkAndAnswer();
        unlinkedRepliesNameTheAddress();
        everyLinkTryIsLogged();
        theKingdomSideIsLogged();
        aLongQueueShowsFiveRows();
        configIsOffUntilTurnedOn();
        noticesAreNotSpam();
    }

    // ---- the link book ----

    private static LinkBook book() {
        return new LinkBook(new Random(7), 10 * MINUTE);
    }

    private static PlayerId player(String name) {
        return new PlayerId(UUID.nameUUIDFromBytes(("player:" + name).getBytes(StandardCharsets.UTF_8)));
    }

    static void codesLinkOnceAndRunOut() {
        LinkBook links = book();
        PlayerId alice = player("alice");
        String code = links.issue(alice, 0);
        check("link: a code is six characters from the plain alphabet", code.matches("[A-HJ-NP-Z2-9]{6}"));
        LinkBook.Result linked = links.redeem("111", code.toLowerCase().substring(0, 3) + "-" + code.substring(3), MINUTE);
        check("link: the code links, typed in lower case with a dash", linked.kind() == LinkBook.Redeemed.LINKED && alice.equals(linked.player()));
        check("link: both ways", links.discordOf(alice).orElse("").equals("111") && links.playerOf("111").orElse(null).equals(alice));
        check("link: a code works once", links.redeem("222", code, MINUTE).kind() == LinkBook.Redeemed.NO_SUCH_CODE);

        String late = links.issue(alice, 0);
        check("link: a code runs out", links.redeem("333", late, 10 * MINUTE).kind() == LinkBook.Redeemed.EXPIRED);
        check("link: a code that ran out links nobody", links.playerOf("333").isEmpty());

        String first = links.issue(alice, 0);
        String second = links.issue(alice, 0);
        check("link: asking for a code gives a brand new one", !second.equals(first));
        check("link: the old one stops working", links.redeem("444", first, 1).kind() == LinkBook.Redeemed.NO_SUCH_CODE);
        check("link: the new code works", links.redeem("444", second, 1).kind() == LinkBook.Redeemed.LINKED);
    }

    static void wrongCodesSlowAnAccountDown() {
        LinkBook links = book();
        String code = links.issue(player("bob"), 0);
        for (int i = 0; i < 5; i++) links.redeem("666", "WRONG" + i, 1);
        check("link: after five wrong codes even the right one waits", links.redeem("666", code, 2).kind() == LinkBook.Redeemed.SLOW_DOWN);
        check("link: another account is not held up", links.redeem("777", "NOPE", 2).kind() == LinkBook.Redeemed.NO_SUCH_CODE);
        check("link: after the window the account may try again", links.redeem("666", code, 2 + 15 * MINUTE).kind() == LinkBook.Redeemed.EXPIRED);
        String fresh = links.issue(player("bob"), 20 * MINUTE);
        check("link: and a fresh code links", links.redeem("666", fresh, 20 * MINUTE).kind() == LinkBook.Redeemed.LINKED);
    }

    static void staffPasteDiscordIds() {
        check("discord id: a bare id", "218460489120874498".equals(LinkBook.discordId(" 218460489120874498 ")));
        check("discord id: a mention", "218460489120874498".equals(LinkBook.discordId("<@218460489120874498>")));
        check("discord id: a nickname mention", "218460489120874498".equals(LinkBook.discordId("<@!218460489120874498>")));
        check("discord id: a username is refused", LinkBook.discordId("krisean") == null);
        check("discord id: too short is refused", LinkBook.discordId("12345") == null);
        check("discord id: a role mention is refused", LinkBook.discordId("<@&218460489120874498>") == null);
        check("discord id: blank is refused", LinkBook.discordId("") == null && LinkBook.discordId(null) == null);
        check("username: plain, @ and case", "thepiesman".equals(LinkBook.discordUsername(" @ThePiesMan ")));
        check("username: dots and underscores", "lisha_.9".equals(LinkBook.discordUsername("lisha_.9")));
        check("username: spaces are not usernames", LinkBook.discordUsername("Lisha Fairy") == null);
        com.google.gson.JsonArray found = com.google.gson.JsonParser.parseString("[{\"user\":{\"id\":\"111111111111111111\",\"username\":\"milo\"}},"
                + "{\"user\":{\"id\":\"222222222222222222\",\"username\":\"milo2\",\"global_name\":\"milo\"},\"nick\":\"milo\"}]").getAsJsonArray();
        check("username: only the exact username counts, never a nickname", LinkBook.exactUsername(found, "milo").equals(java.util.List.of("111111111111111111")));
        check("username: a failed search finds nobody", LinkBook.exactUsername(null, "milo").isEmpty());
        check("config: joining needs no link until turned on", !new charter.mc.discord.DiscordConfig().linkRequiredToJoin);
    }

    static void rolesFollowCharter() {
        charter.mc.discord.RoleMap m = charter.mc.discord.RoleMap.kingdomsOfFantasy();
        var lord = new charter.mc.discord.RoleMap.Facts("Azurius", "Azurius", "King", false, false, false, false);
        check("roles: a king gets kingdom, race and title", m.wanted(lord).equals(java.util.Set.of("Azurius", "Merfolk", "King of Azurius")));
        var commoner = new charter.mc.discord.RoleMap.Facts("faeloria", "Faeloria", "Commoner", true, false, false, false);
        check("roles: names match without case; the default rank is a Commoner",
                m.wanted(commoner).equals(java.util.Set.of("Faeloria", "Fae", "Commoners")));
        var nobody = new charter.mc.discord.RoleMap.Facts(null, null, null, false, false, false, false);
        check("roles: no kingdom is a Commoner", m.wanted(nobody).equals(java.util.Set.of("Commoners")));
        var merc = new charter.mc.discord.RoleMap.Facts(null, "Azrak", null, false, true, false, true);
        check("roles: a mercenary is no Commoner; executed shows", m.wanted(merc).equals(java.util.Set.of("Mercenary", "Dwarfs", "Executed")));
        var staff = new charter.mc.discord.RoleMap.Facts("Hey Dol Hollow", null, "Commoner", true, false, false, false);
        check("roles: a kingdom not in the file gives no Commoners", m.wanted(staff).isEmpty());
        var guard = new charter.mc.discord.RoleMap.Facts("Azrak", "Azrak", "Royal Guard", false, false, true, false);
        check("roles: an odd title name maps", m.wanted(guard).contains("Azrak Royal Guard") && m.wanted(guard).contains("Prisoner"));
        check("roles: every default role is named", m.named().contains("Commoners") && m.named().contains("High Lady of Everdelle"));

        var plan = charter.mc.discord.RoleMap.plan(java.util.Set.of("Mods", "Aurelia", "Commoners"), java.util.Set.of("Azurius", "Commoners"),
                java.util.Set.of("Aurelia", "Azurius", "Commoners"));
        check("roles: add what is missing", plan.add().equals(java.util.Set.of("Azurius")));
        check("roles: take what is named and not wanted", plan.remove().equals(java.util.Set.of("Aurelia")));
        var clear = charter.mc.discord.RoleMap.plan(java.util.Set.of("Mods", "Server Booster", "Aurelia"), java.util.Set.of(),
                java.util.Set.of("Aurelia"));
        check("roles: a role the file does not name is never taken", clear.remove().equals(java.util.Set.of("Aurelia")) && clear.add().isEmpty());

        check("config: role sync is off until set", new DiscordConfig().roleMode().equals("off") && new DiscordConfig().problems().isEmpty());
        DiscordConfig bad = new DiscordConfig();
        bad.roleSync = "dry";
        check("config: role sync needs a guild", bad.problems().stream().anyMatch(x -> x.contains("guildId")));
        bad.roleSync = "maybe";
        check("config: role sync is off, dry or on", bad.problems().stream().anyMatch(x -> x.contains("off, dry or on")));

        LinkBook links = book();
        java.util.List<String> ended = new java.util.ArrayList<>();
        links.onUnlinked((pl, u) -> ended.add(u));
        links.link(player("alice"), "1");
        links.link(player("alice"), "2");
        links.unlink(player("alice"));
        check("roles: every ended link is told, so its roles come off", ended.equals(java.util.List.of("1", "2")));
    }

    static void theBookOnDiscord() {
        World w = new World();
        charter.mc.discord.DiscordBook book = new charter.mc.discord.DiscordBook(w.state, w.engine, w.describe, k -> null, p -> false);
        String notYours = Text.get("discord.book.members.not_yours");
        check("book: a plain member has no members desk", book.members(w.member, 0, null).get("content").getAsString().equals(notYours));
        check("book: a player with no kingdom has none", book.manages(w.dave).isEmpty());
        book.release(w.member, w.lord);
        check("book: a plain member cannot release the Lord", w.state.isMember(w.lord, w.org));
        check("book: the Lord has the desk", book.manages(w.lord).isPresent());
        String roster = book.members(w.lord, 0, null).get("content").getAsString();
        check("book: the roster names every member", roster.contains("Lord") && roster.contains("Member"));

        book.invite(w.lord, "carol");
        check("book: invite by name, any case, while they are offline", w.state.invite(w.org, w.carol).isPresent());
        String inbox = book.inbox(w.carol, null).get("content").getAsString();
        check("book: the invite is in their inbox", inbox.contains("Oakvale"));
        book.accept(w.carol, w.org);
        check("book: accepting from Discord joins", w.state.isMember(w.carol, w.org));
        book.invite(w.lord, "nobody-here");
        check("book: an unknown name invites nobody", w.state.invites().isEmpty());

        book.invite(w.lord, "dave");
        book.decline(w.dave, w.org);
        check("book: an invite can be turned down from Discord", w.state.invite(w.org, w.dave).isEmpty() && !w.state.isMember(w.dave, w.org));
        w.knobs.membersCanLeave = false;
        book.leave(w.carol);
        check("book: a member asks to leave from Discord", w.state.leaveRequestOf(w.carol).isPresent());
        check("book: the Lord sees it in the inbox", book.inbox(w.lord, null).get("content").getAsString().contains("Carol"));
        book.answerLeave(w.member, w.carol, true);
        check("book: a plain member cannot answer it", w.state.isMember(w.carol, w.org));
        book.answerLeave(w.lord, w.carol, false);
        check("book: the Lord keeps them", w.state.isMember(w.carol, w.org) && w.state.leaveRequestOf(w.carol).isEmpty());
        book.release(w.lord, w.carol);
        check("book: the Lord releases an offline member", !w.state.isMember(w.carol, w.org));
        JsonObject bad = book.click(w.lord, "cb:rel:not-a-uuid", new JsonObject());
        check("book: a bad id is refused, not thrown", bad.get("content").getAsString().equals(Text.get("discord.unknown")));
        JsonObject grant = book.grant(w.member, w.dave, "MANAGE_MEMBERS");
        check("book: a plain member cannot give powers", grant.get("content").getAsString().equals(notYours));
    }

    private static JsonObject staffClick(boolean inGuild, String... roles) {
        JsonObject i = new JsonObject();
        if (inGuild) {
            JsonObject member = new JsonObject();
            JsonArray r = new JsonArray();
            for (String role : roles) r.add(role);
            member.add("roles", r);
            i.add("member", member);
        }
        return i;
    }

    static void onlyStaffGetStaffPages() {
        PlayerId op = player("op");
        java.util.Optional<PlayerId> linked = java.util.Optional.of(op);
        java.util.function.Predicate<PlayerId> isOp = p -> p.equals(op);
        String role = "555555555555555555";
        check("staff: no staff role set means no staff pages", "discord.staff.off".equals(charter.mc.discord.DiscordStaff.refusal(staffClick(true, role), "", linked, isOp)));
        check("staff: never from a DM", "discord.staff.in_server".equals(charter.mc.discord.DiscordStaff.refusal(staffClick(false), role, linked, isOp)));
        check("staff: a member without the role is refused", "discord.staff.no_role".equals(charter.mc.discord.DiscordStaff.refusal(staffClick(true, "1"), role, linked, isOp)));
        check("staff: the role without a link is refused", "discord.not_linked".equals(charter.mc.discord.DiscordStaff.refusal(staffClick(true, role), role, java.util.Optional.empty(), isOp)));
        check("staff: the role on a player who is not an operator is refused",
                "discord.staff.not_op".equals(charter.mc.discord.DiscordStaff.refusal(staffClick(true, role), role, java.util.Optional.of(player("bob")), isOp)));
        check("staff: the role and an operator get in", charter.mc.discord.DiscordStaff.refusal(staffClick(true, "1", role), role, linked, isOp) == null);
        java.util.List<String> page = java.util.List.of("------ Searching logs ------",
                "2h ago Grief broke Oak Log 10 64 -20", "2h ago Grief broke Oak Log 12 65 -22", "3h ago Grief placed TNT 11 64 -21",
                "something odd", "------- << [Page 1 of 3] >> -------");
        check("ledger: a page is finished at its footer", charter.mc.discord.LedgerSummary.finished(page));
        String sum = charter.mc.discord.LedgerSummary.summary(page);
        check("ledger: who did what, counted", sum.contains("Grief broke Oak Log x2") && sum.contains("Grief placed TNT"));
        check("ledger: the area and the pages", sum.contains("10 64 -22") && sum.contains("12 65 -20") && sum.contains("3"));
        check("ledger: odd lines are counted, not lost", sum.contains("1"));
        check("ledger: nothing found", charter.mc.discord.LedgerSummary.summary(java.util.List.of("No results for that search"))
                .equals(Text.get("discord.staff.ledger_none")));
        check("config: the book is off until turned on", !new DiscordConfig().book && new DiscordConfig().staffRoleId.isEmpty());
        check("book: its commands are only offered when on",
                DiscordMessages.commands(false).size() == 3 && DiscordMessages.commands(true).size() == 7);
    }

    /** Owner, 2026-11-29: Goblins were never tagged. A race with no kingdom gets a role; the kingdom races are left alone. */
    static void rolesForKingdomlessRaces() {
        charter.mc.discord.RoleMap map = charter.mc.discord.RoleMap.kingdomsOfFantasy();
        OrgId az = new OrgId(UUID.nameUUIDFromBytes("azurius".getBytes(StandardCharsets.UTF_8)));
        OrgId gob = new OrgId(UUID.nameUUIDFromBytes("goblin".getBytes(StandardCharsets.UTF_8)));
        OrgId sk = new OrgId(UUID.nameUUIDFromBytes("skarn".getBytes(StandardCharsets.UTF_8)));
        var azurius = new charter.mc.discord.RoleBook.Kingdom(az, "Azurius", 0x89CFF0, List.of(new charter.org.Ranks.Rank("commoner", "Commoner")));
        var azRace = new charter.mc.discord.RoleBook.Race(az, "Azurius", 0x89CFF0, false);
        var goblin = new charter.mc.discord.RoleBook.Race(gob, "Goblin", 0x55AA33, true);
        var skarn = new charter.mc.discord.RoleBook.Race(sk, "Skarn", -1, true);
        List<charter.mc.discord.RoleBook.GuildRole> guild = List.of(new charter.mc.discord.RoleBook.GuildRole("10", "Azurius", 64),
                new charter.mc.discord.RoleBook.GuildRole("11", "Merfolk", 46), new charter.mc.discord.RoleBook.GuildRole("15", "Commoners", 10));
        Map<String, String> names = new java.util.HashMap<>();
        for (var g : guild) names.put(g.id(), g.name());
        charter.mc.discord.RoleBook book = new charter.mc.discord.RoleBook();
        // The first run knew only the kingdom race; Goblin and Skarn came later (createrace).
        book.adopt(map, List.of(azurius), List.of(azRace), guild);
        var plan = book.plan(List.of(azurius), List.of(azRace, goblin, skarn), names);
        check("races: a race with no kingdom gets a role named after it, in its colour",
                plan.create().stream().anyMatch(c -> c.key().equals(charter.mc.discord.RoleBook.raceKey(gob)) && c.name().equals("Goblin") && c.colour() == 0x55AA33)
                        && plan.create().stream().anyMatch(c -> c.name().equals("Skarn")));
        check("races: a kingdom's race is left as staff set it up",
                "11".equals(book.role(charter.mc.discord.RoleBook.raceKey(az))) && plan.create().stream().noneMatch(c -> c.key().equals(charter.mc.discord.RoleBook.raceKey(az)))
                        && plan.rename().isEmpty());

        // Staff made a Goblin role by hand: it is adopted on the next pass, not made twice.
        var handMade = new java.util.ArrayList<>(guild);
        handMade.add(new charter.mc.discord.RoleBook.GuildRole("20", "goblin", 40));
        names.put("20", "goblin");
        check("races: a hand-made role with the race's name is adopted", book.adoptRaces(map, List.of(azRace, goblin, skarn), handMade)
                && "20".equals(book.role(charter.mc.discord.RoleBook.raceKey(gob))) && book.role(charter.mc.discord.RoleBook.raceKey(sk)) == null);
        var after = book.plan(List.of(azurius), List.of(azRace, goblin, skarn), names);
        check("races: the adopted role is not made again", after.create().size() == 1 && after.create().get(0).name().equals("Skarn"));
        check("races: adopting again changes nothing", !book.adoptRaces(map, List.of(azRace, goblin, skarn), handMade));
        var renamed = book.plan(List.of(azurius), List.of(azRace, new charter.mc.discord.RoleBook.Race(gob, "Goblins", 0x55AA33, true), skarn), names);
        check("races: a renamed race renames its role", renamed.rename().size() == 1 && renamed.rename().get(0).role().equals("20")
                && renamed.rename().get(0).to().equals("Goblins"));
        var goblinPlayer = new charter.mc.discord.RoleBook.Who(null, gob, null, null, false, true, false, false);
        check("races: a Goblin is given the Goblin role", book.wanted(goblinPlayer).contains("20"));

        // A create whose reply timed out: the role exists on the server but the book never heard. It is taken by name.
        var lost = book.plan(List.of(azurius), List.of(azRace, goblin, skarn), names).create();
        names.put("21", "Skarn");
        var left = book.adoptNamed(lost, names);
        check("races: a role made but never answered for is taken by name, not made twice", left.isEmpty()
                && "21".equals(book.role(charter.mc.discord.RoleBook.raceKey(sk))));
        check("races: nothing is left to make after it", book.plan(List.of(azurius), List.of(azRace, goblin, skarn), names).create().isEmpty());
        OrgId dr = new OrgId(UUID.nameUUIDFromBytes("drakari".getBytes(StandardCharsets.UTF_8)));
        var drakari = new charter.mc.discord.RoleBook.Race(dr, "Merfolk", -1, true);
        var clash = book.plan(List.of(azurius), List.of(azRace, goblin, skarn, drakari), names).create();
        check("races: a role another entry holds is never taken by name", book.adoptNamed(clash, names).size() == 1
                && book.role(charter.mc.discord.RoleBook.raceKey(dr)) == null);

        check("races: a create that never failed is made", charter.mc.discord.RoleSyncAccess.createDue(null, 0));
        check("races: a failed create waits", !charter.mc.discord.RoleSyncAccess.createDue(1_000L, 1_000L + 9 * MINUTE));
        check("races: and is tried again after 10 minutes", charter.mc.discord.RoleSyncAccess.createDue(1_000L, 1_000L + 10 * MINUTE));

        charter.mc.discord.RoleBook kingdomsOnly = new charter.mc.discord.RoleBook();
        kingdomsOnly.limitTo(List.of("kingdoms"));
        kingdomsOnly.adopt(map, List.of(azurius), List.of(azRace), guild);
        check("races: no race role is made when races are not synced",
                kingdomsOnly.plan(List.of(azurius), List.of(azRace, goblin), names).create().isEmpty());
    }

    static void rolesByCharterId() throws Exception {
        charter.mc.discord.RoleMap map = charter.mc.discord.RoleMap.kingdomsOfFantasy();
        OrgId az = new OrgId(UUID.nameUUIDFromBytes("azurius".getBytes(StandardCharsets.UTF_8)));
        java.util.function.Function<String, charter.mc.discord.RoleBook.Kingdom> azurius = name -> new charter.mc.discord.RoleBook.Kingdom(az, name, 0x89CFF0,
                List.of(new charter.org.Ranks.Rank("lord", "King"), new charter.org.Ranks.Rank("cap", "Royal Guard Captain"),
                        new charter.org.Ranks.Rank("diver", "Diver"), new charter.org.Ranks.Rank("commoner", "Commoner")));
        List<charter.mc.discord.RoleBook.GuildRole> guild = List.of(
                new charter.mc.discord.RoleBook.GuildRole("10", "Azurius", 64), new charter.mc.discord.RoleBook.GuildRole("11", "Merfolk", 46),
                new charter.mc.discord.RoleBook.GuildRole("12", "King of Azurius", 54), new charter.mc.discord.RoleBook.GuildRole("13", "Queen of Azurius", 53),
                new charter.mc.discord.RoleBook.GuildRole("14", "Royal Guard Captain of Azurius", 48), new charter.mc.discord.RoleBook.GuildRole("15", "Commoners", 10),
                new charter.mc.discord.RoleBook.GuildRole("16", "Mods", 68));
        Map<String, String> names = new java.util.HashMap<>();
        for (var g : guild) names.put(g.id(), g.name());
        charter.mc.discord.RoleBook book = new charter.mc.discord.RoleBook();
        book.adopt(map, List.of(azurius.apply("Azurius")), List.of(new charter.mc.discord.RoleBook.Race(az, "Azurius")), guild);
        check("ids: today's roles are adopted by id", "10".equals(book.role(charter.mc.discord.RoleBook.kingdomKey(az)))
                && "11".equals(book.role(charter.mc.discord.RoleBook.raceKey(az))) && "12".equals(book.role(charter.mc.discord.RoleBook.rankKey(az, "lord")))
                && "14".equals(book.role(charter.mc.discord.RoleBook.rankKey(az, "cap"))));
        check("ids: a seat title with no rank of its own is kept as a title", "13".equals(book.role(charter.mc.discord.RoleBook.titleKey(az, "queen"))));
        check("ids: the book never owns a role it was not given", !book.roleIds().contains("16"));

        var plan = book.plan(List.of(azurius.apply("Azurius")), names);
        check("ids: a rank with no role gets one, under its kingdom", plan.create().size() == 1
                && plan.create().get(0).name().equals("Diver of Azurius") && "10".equals(plan.create().get(0).under()));
        check("ids: nothing adopted is renamed or made twice", plan.rename().isEmpty());
        book.put(plan.create().get(0).key(), "17", plan.create().get(0).source());
        names.put("17", "Diver of Azurius");

        var renamedRank = List.of(new charter.mc.discord.RoleBook.Kingdom(az, "Azurius", 0, List.of(new charter.org.Ranks.Rank("lord", "King"),
                new charter.org.Ranks.Rank("cap", "Guard Captain"), new charter.org.Ranks.Rank("diver", "Diver"), new charter.org.Ranks.Rank("commoner", "Commoner"))));
        var rr = book.plan(renamedRank, names);
        check("ids: a renamed rank renames its role", rr.create().isEmpty() && rr.rename().size() == 1
                && rr.rename().get(0).role().equals("14") && rr.rename().get(0).to().equals("Guard Captain of Azurius"));

        var rk = book.plan(List.of(azurius.apply("Azuria")), names);
        check("ids: a renamed kingdom renames its role and its ranks' roles",
                rk.rename().stream().anyMatch(x -> x.role().equals("10") && x.to().equals("Azuria"))
                        && rk.rename().stream().anyMatch(x -> x.role().equals("12") && x.to().equals("King of Azuria")));

        var dropped = List.of(new charter.mc.discord.RoleBook.Kingdom(az, "Azurius", 0, List.of(new charter.org.Ranks.Rank("lord", "King"),
                new charter.org.Ranks.Rank("cap", "Royal Guard Captain"), new charter.org.Ranks.Rank("commoner", "Commoner"))));
        var dp = book.plan(dropped, names);
        check("ids: a deleted rank's role is left alone and reported", dp.create().isEmpty() && dp.rename().isEmpty()
                && dp.gone().contains(charter.mc.discord.RoleBook.rankKey(az, "diver")) && book.roleIds().contains("17"));

        names.remove("17");
        check("ids: a role deleted by hand in Discord is made again", book.plan(List.of(azurius.apply("Azurius")), names).create().size() == 1);

        var captain = new charter.mc.discord.RoleBook.Who(az, az, "cap", null, false, false, false, false);
        check("ids: a member holds kingdom, race and rank roles, and Commoners", book.wanted(captain).equals(java.util.Set.of("10", "11", "14", "15")));
        var queen = new charter.mc.discord.RoleBook.Who(az, az, "lord", "Queen", false, false, false, false);
        check("ids: a Lord with a seat title holds the title's role", book.wanted(queen).contains("13") && !book.wanted(queen).contains("12"));
        var untitled = new charter.mc.discord.RoleBook.Who(az, az, "lord", null, false, false, false, false);
        var keep = book.keep(untitled);
        check("ids: a Lord with no title in Charter keeps the King or Queen role staff gave", keep.contains("12") && keep.contains("13"));
        java.util.Set<String> managed = new java.util.LinkedHashSet<>(book.roleIds());
        managed.removeAll(keep);
        var lordPlan = charter.mc.discord.RoleMap.plan(java.util.Set.of("10", "11", "13", "15"), book.wanted(untitled), managed);
        check("ids: so the Queen keeps Queen and Commoners: nothing comes off", lordPlan.remove().isEmpty());
        check("ids: an untitled Lord is given no King role either (it might be a Queen)", !book.wanted(untitled).contains("12"));
        check("ids: a titled Lord or a member keeps nothing extra", book.keep(queen).isEmpty() && book.keep(captain).isEmpty());
        var commoner = new charter.mc.discord.RoleBook.Who(az, az, "commoner", null, true, false, false, false);
        check("ids: the default rank is the Commoners role", book.wanted(commoner).equals(java.util.Set.of("10", "11", "15")));
        var merc = new charter.mc.discord.RoleBook.Who(null, az, null, null, false, true, false, false);
        check("ids: everyone linked keeps Commoners, a mercenary too", book.wanted(merc).contains("15") && book.wanted(queen).contains("15"));
        var clear = charter.mc.discord.RoleMap.plan(java.util.Set.of("16", "10"), java.util.Set.of(), book.roleIds());
        check("ids: unlinking takes only the book's roles", clear.remove().equals(java.util.Set.of("10")));

        Path dir = Files.createTempDirectory("charter-role-ids");
        book.save(dir, w -> { });
        charter.mc.discord.RoleBook back = new charter.mc.discord.RoleBook();
        back.load(dir, w -> { });
        check("ids: the book comes back after a restart, adopted", back.adopted() && back.roleIds().equals(book.roleIds())
                && back.plan(renamedRank, names).rename().size() == book.plan(renamedRank, names).rename().size());
        check("ids: new roles stop well short of Discord's 250", charter.mc.discord.RoleBook.ROLE_CAP <= 200);

        // Owner, 2026-11-14: only kingdoms and races. Ranks, titles and the special roles are never touched.
        charter.mc.discord.RoleBook only = new charter.mc.discord.RoleBook();
        only.adopt(map, List.of(azurius.apply("Azurius")), List.of(new charter.mc.discord.RoleBook.Race(az, "Azurius")), guild);
        only.limitTo(List.of("Kingdoms", "races"));
        check("groups: a member only gets the kingdom and race roles", only.wanted(captain).equals(java.util.Set.of("10", "11"))
                && only.wanted(commoner).equals(java.util.Set.of("10", "11")) && only.wanted(queen).equals(java.util.Set.of("10", "11")));
        check("groups: rank, title and special roles are not Gord's", only.roleIds().equals(java.util.Set.of("10", "11")));
        var onlyPlan = only.plan(renamedRank, names);
        check("groups: a new or renamed rank makes or renames no role", onlyPlan.create().isEmpty() && onlyPlan.rename().isEmpty());
        check("groups: a renamed kingdom still renames its role, and only that",
                only.plan(List.of(azurius.apply("Azuria")), names).rename().stream().allMatch(x -> x.role().equals("10"))
                        && only.plan(List.of(azurius.apply("Azuria")), names).rename().size() == 1);
        var handGiven = charter.mc.discord.RoleMap.plan(java.util.Set.of("10", "11", "13", "14", "15", "16"), only.wanted(commoner), only.roleIds());
        check("groups: hand-given ranks, titles and Commoners are left on", handGiven.empty());
        var leftKingdom = charter.mc.discord.RoleMap.plan(java.util.Set.of("10", "11", "14"),
                only.wanted(new charter.mc.discord.RoleBook.Who(null, az, null, null, false, false, false, false)), only.roleIds());
        check("groups: leaving the kingdom takes only the kingdom role", leftKingdom.remove().equals(java.util.Set.of("10")) && leftKingdom.add().isEmpty());
        DiscordConfig bad = new DiscordConfig();
        bad.roleGroups = List.of("kingdoms", "titles");
        check("groups: an unknown kind is reported", bad.problems().stream().anyMatch(p -> p.contains("titles")));
        check("groups: by default every kind syncs, as before", new DiscordConfig().roleGroups.containsAll(charter.mc.discord.RoleBook.GROUPS)
                && new DiscordConfig().problems().isEmpty());

        // Faeloria, live 2026-11-12: its ladder holds ordinary ranks named King and Queen, so those roles are adopted
        // as ranks; a Lord titled Queen must still hold Queen of Faeloria.
        OrgId fa = new OrgId(UUID.nameUUIDFromBytes("faeloria".getBytes(StandardCharsets.UTF_8)));
        var faeloria = new charter.mc.discord.RoleBook.Kingdom(fa, "Faeloria", 0, List.of(new charter.org.Ranks.Rank("lord", "Lord"),
                new charter.org.Ranks.Rank("r1", "King"), new charter.org.Ranks.Rank("r2", "Queen"), new charter.org.Ranks.Rank("commoner", "Commoner")));
        charter.mc.discord.RoleBook fb = new charter.mc.discord.RoleBook();
        fb.adopt(map, List.of(faeloria), List.of(new charter.mc.discord.RoleBook.Race(fa, "Faeloria")), List.of(
                new charter.mc.discord.RoleBook.GuildRole("30", "Faeloria", 60), new charter.mc.discord.RoleBook.GuildRole("31", "King of Faeloria", 55),
                new charter.mc.discord.RoleBook.GuildRole("32", "Queen of Faeloria", 54), new charter.mc.discord.RoleBook.GuildRole("15", "Commoners", 10)));
        check("ids: a rank named Queen is adopted as that rank", "32".equals(fb.role(charter.mc.discord.RoleBook.rankKey(fa, "r2"))));
        var faQueen = new charter.mc.discord.RoleBook.Who(fa, fa, "lord", "Queen", false, false, false, false);
        check("ids: a Lord titled after a rank holds that rank's role", fb.wanted(faQueen).contains("32") && !fb.wanted(faQueen).contains("31"));
        var faKing = new charter.mc.discord.RoleBook.Who(fa, fa, "lord", "king", false, false, false, false);
        check("ids: the title match ignores case", fb.wanted(faKing).contains("31"));
        var faMember = new charter.mc.discord.RoleBook.Who(fa, fa, "r2", null, false, false, false, false);
        check("ids: a member at the Queen rank still holds it", fb.wanted(faMember).contains("32"));

        // Azurius, live 2026-11-12: Queen of Azurius is a seat title role; a Queen rank added later shares it.
        var withQueen = new charter.mc.discord.RoleBook.Kingdom(az, "Azurius", 0, List.of(new charter.org.Ranks.Rank("lord", "King"),
                new charter.org.Ranks.Rank("r5", "Queen"), new charter.org.Ranks.Rank("commoner", "Commoner")));
        charter.mc.discord.RoleBook qb = new charter.mc.discord.RoleBook();
        qb.adopt(map, List.of(azurius.apply("Azurius")), List.of(new charter.mc.discord.RoleBook.Race(az, "Azurius")), guild);
        check("ids: a new rank named after a title shares its role", qb.shareTitles(List.of(withQueen))
                && "13".equals(qb.role(charter.mc.discord.RoleBook.rankKey(az, "r5"))) && !qb.shareTitles(List.of(withQueen)));
        var qp = qb.plan(List.of(withQueen), names);
        check("ids: no second Queen role is made", qp.create().stream().noneMatch(c -> c.name().equals("Queen of Azurius")) && qp.rename().isEmpty());
        var azQueenRank = new charter.mc.discord.RoleBook.Who(az, az, "r5", null, false, false, false, false);
        check("ids: a member at that rank holds the title's role", qb.wanted(azQueenRank).contains("13"));
    }

    /** Every custom id on a message's buttons, row by row. */
    private static List<List<String>> ids(JsonObject message) {
        List<List<String>> rows = new ArrayList<>();
        for (JsonElement row : message.getAsJsonArray("components")) {
            List<String> ids = new ArrayList<>();
            for (JsonElement c : row.getAsJsonObject().getAsJsonArray("components")) {
                JsonObject o = c.getAsJsonObject();
                if (o.has("custom_id")) ids.add(o.get("custom_id").getAsString());
            }
            rows.add(ids);
        }
        return rows;
    }

    private static boolean backToCard(JsonObject message) {
        return ids(message).stream().anyMatch(r -> r.contains("cb:me"));
    }

    static void inboxAndMembersGoBack() {
        World w = new World();
        charter.mc.discord.DiscordBook book = new charter.mc.discord.DiscordBook(w.state, w.engine, w.describe, k -> null, p -> false);
        check("back: an empty inbox goes back to the card", backToCard(book.inbox(w.dave, null)));
        check("back: the members page goes back to the card", backToCard(book.members(w.lord, 0, null)));

        // A full inbox: five kingdoms invite Dave. Four rows of invites and the Back row, never a sixth.
        for (int i = 0; i < 5; i++) {
            PlayerId founder = player("founder" + i);
            w.state.touch(founder, "Founder" + i, w.clock.now());
            World.must(w.engine.run(new Actor.Player(founder), new Found(founder, "Hold" + i, Preset.LORDSHIP)));
            OrgId hold = w.state.orgNamed("Hold" + i).orElseThrow().id;
            World.must(w.engine.run(new Actor.Player(founder), new InviteMember(hold, w.dave)));
        }
        JsonObject full = book.inbox(w.dave, null);
        List<List<String>> rows = ids(full);
        check("back: a full inbox stays within Discord's five rows", rows.size() <= 5);
        check("back: and still ends with Back", rows.get(rows.size() - 1).contains("cb:me"));
        check("back: the hidden invite is counted", full.get("content").getAsString().contains(Text.get("discord.requests.more", "count", 1)));
    }

    /** The book's Ranks page on Discord: a Lord changes the ladder through the same actions; a plain member cannot. */
    static void ranksOnDiscord() {
        World w = new World();
        charter.mc.discord.DiscordBook book = new charter.mc.discord.DiscordBook(w.state, w.engine, w.describe, k -> null, p -> false);
        check("ranks: the members page has a Ranks button", ids(book.members(w.lord, 0, null)).stream().anyMatch(r -> r.contains("cb:ranks")));
        JsonObject page = book.ranks(w.lord, null);
        List<String> all = ids(page).stream().flatMap(List::stream).toList();
        check("ranks: a Lord may pick a rank, add one and set a title", all.contains("cb:rk") && all.contains("cb:m:radd") && all.contains("cb:m:title"));
        check("ranks: the page stays in five rows and goes back to members", ids(page).size() <= 5 && all.contains("cb:mem:0"));

        int before = w.state.ranks.ladder(w.org).size();
        check("ranks: a plain member gets no ranks page", book.ranks(w.member, null).getAsJsonArray("components").isEmpty());
        book.click(w.member, "cb:radd", modal("name", "Spy"));
        check("ranks: a plain member cannot add a rank from Discord", w.state.ranks.ladder(w.org).size() == before);

        book.click(w.lord, "cb:radd", modal("name", "Queen"));
        var queen = w.state.ranks.find(w.org, "Queen");
        check("ranks: a Lord adds a rank from Discord", queen.isPresent() && w.state.ranks.ladder(w.org).size() == before + 1);
        String id = queen.get().id();
        JsonObject rankPage = book.click(w.lord, "cb:rk", select(id));
        List<String> rankIds = ids(rankPage).stream().flatMap(List::stream).toList();
        check("ranks: a rank page renames, removes and sets powers", rankIds.contains("cb:m:rren:" + id) && rankIds.contains("cb:rrm?:" + id)
                && rankIds.contains("cb:rpow:" + id) && ids(rankPage).size() <= 5);
        book.click(w.lord, "cb:rpow:" + id, select("CLAIM"));
        check("ranks: the Lord gives the rank a power", charter.org.Ranks.powers(w.state, w.clock.now(), w.org, id).contains(charter.grant.Power.CLAIM));
        book.click(w.lord, "cb:rpow:" + id, select("CLAIM"));
        check("ranks: and takes it back with the same pick", !charter.org.Ranks.powers(w.state, w.clock.now(), w.org, id).contains(charter.grant.Power.CLAIM));
        book.setRank(w.lord, w.member, id);

        // Role sync by id: the new rank gets its role at the next pass, and a rename renames it.
        charter.mc.discord.RoleBook roles = new charter.mc.discord.RoleBook();
        roles.put(charter.mc.discord.RoleBook.kingdomKey(w.org), "900", "Oakvale");
        java.util.function.Supplier<List<charter.mc.discord.RoleBook.Kingdom>> kingdoms = () -> List.of(
                new charter.mc.discord.RoleBook.Kingdom(w.org, "Oakvale", -1, w.state.ranks.ladder(w.org)));
        var plan = roles.plan(kingdoms.get(), Map.of("900", "Oakvale"));
        check("ranks: a rank added from Discord gets a role at the next pass",
                plan.create().stream().anyMatch(c -> c.name().equals("Queen of Oakvale") && "900".equals(c.under())));
        roles.put(charter.mc.discord.RoleBook.rankKey(w.org, id), "901", "Queen|Oakvale");
        book.click(w.lord, "cb:rren:" + id, modal("name", "Duchess"));
        check("ranks: a Lord renames a rank from Discord", w.state.ranks.rank(w.org, id).map(charter.org.Ranks.Rank::name).orElse("").equals("Duchess"));
        var renamed = roles.plan(kingdoms.get(), Map.of("900", "Oakvale", "901", "Queen of Oakvale"));
        check("ranks: and its role is renamed at the next pass",
                renamed.rename().stream().anyMatch(r -> r.role().equals("901") && r.to().equals("Duchess of Oakvale")));

        check("ranks: removing asks first", ids(book.click(w.lord, "cb:rrm?:" + id, new JsonObject())).stream().anyMatch(r -> r.contains("cb:rrm:" + id)));
        book.click(w.lord, "cb:rrm:" + id, new JsonObject());
        check("ranks: a Lord removes a rank and its holder drops to the default",
                w.state.ranks.rank(w.org, id).isEmpty() && w.state.ranks.rankOf(w.state, w.member).map(charter.org.Ranks.Rank::id).orElse("").equals(charter.org.Ranks.DEFAULT));

        book.click(w.lord, "cb:title", modal("title", "King"));
        check("ranks: a Lord takes a seat title from Discord", w.state.ranks.title(w.state, w.lord).orElse("").equals("King"));
        book.click(w.lord, "cb:title", modal("title", ""));
        check("ranks: a blank title clears it", w.state.ranks.title(w.state, w.lord).isEmpty());
        check("ranks: the modals open with no game state", charter.mc.discord.DiscordBook.modal("cb:m:radd") != null
                && charter.mc.discord.DiscordBook.modal("cb:m:rren:r1").get("custom_id").getAsString().equals("cb:rren:r1")
                && charter.mc.discord.DiscordBook.modal("cb:m:title") != null);
    }

    /** A select menu's answer: one value. */
    private static JsonObject select(String value) {
        JsonArray values = new JsonArray();
        values.add(value);
        JsonObject data = new JsonObject();
        data.add("values", values);
        return data;
    }

    /** A modal's answer: one text field. */
    private static JsonObject modal(String field, String value) {
        JsonObject input = new JsonObject();
        input.addProperty("type", 4);
        input.addProperty("custom_id", field);
        input.addProperty("value", value);
        JsonArray inner = new JsonArray();
        inner.add(input);
        JsonObject row = new JsonObject();
        row.addProperty("type", 1);
        row.add("components", inner);
        JsonArray rows = new JsonArray();
        rows.add(row);
        JsonObject data = new JsonObject();
        data.add("components", rows);
        return data;
    }

    static void oneLinkEachWay() {
        LinkBook links = book();
        PlayerId alice = player("alice");
        PlayerId bob = player("bob");
        links.link(alice, "1");
        links.link(alice, "2");
        check("link: a player's new account replaces the old", links.playerOf("1").isEmpty() && links.discordOf(alice).orElse("").equals("2"));
        links.link(bob, "2");
        check("link: an account linked to someone new leaves the old player", links.discordOf(alice).isEmpty() && links.playerOf("2").orElse(null).equals(bob));
        check("link: unlink from either side", links.unlinkDiscord("2") && links.discordOf(bob).isEmpty() && !links.unlink(bob));
    }

    /** The reward for linking: once per player and once per Discord account, kept across a restart; and the tip. */
    static void theLinkRewardIsPaidOnce() throws Exception {
        LinkBook links = book();
        PlayerId alice = player("alice");
        PlayerId bob = player("bob");
        check("reward: nobody unlinked is owed it", !links.owed(alice));
        links.link(alice, "1");
        check("reward: a new link is owed it", links.owed(alice));
        links.paid(alice);
        check("reward: once paid, not again", !links.owed(alice));
        links.unlink(alice);
        links.link(alice, "2");
        check("reward: unlinking and linking a new account pays nothing", !links.owed(alice));
        links.link(bob, "1");
        check("reward: a paid Discord account linked to an alt pays nothing", !links.owed(bob));
        PlayerId carol = player("carol");
        links.link(carol, "3");
        Path dir = Files.createTempDirectory("charter-discord-paid");
        links.save(dir, w -> { });
        LinkBook back = book();
        back.load(dir, w -> { });
        check("reward: who was paid comes back after a restart", !back.owed(alice) && !back.owed(bob) && back.owed(carol));

        String tip = charter.mc.discord.DiscordBridge.linkTip(20).getString();
        check("tip: it says what linking gets and the Valor", tip.contains(Text.get("discord.tip.title")) && tip.contains("20 Valor"));
        check("tip: Bedrock players can type the command", tip.contains("/charter discord link"));
        boolean[] clicks = {false};
        charter.mc.discord.DiscordBridge.linkTip(20).visit((style, text) -> {
            if (style.getClickEvent() instanceof net.minecraft.network.chat.ClickEvent.RunCommand(String c) && c.equals("/charter discord link")) clicks[0] = true;
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        check("tip: the button runs the link command", clicks[0]);
        check("tip: with no reward set, no Valor is promised", !charter.mc.discord.DiscordBridge.linkTip(0).getString().contains("Valor"));
    }

    /** Switching role sync from the console writes only roleSync into discord.json; every other value stays. */
    static void roleSyncModeIsSaved() throws Exception {
        Path dir = Files.createTempDirectory("charter-discord-mode");
        Files.writeString(dir.resolve(DiscordConfig.FILE_NAME),
                "{\"enabled\": true, \"botToken\": \"keep-me\", \"guildId\": \"1\", \"roleSync\": \"dry\", \"roleGroups\": [\"kingdoms\", \"races\"], \"extra\": 5}");
        check("mode: saved", DiscordConfig.saveRoleSync(dir, "on", w -> { }));
        var root = com.google.gson.JsonParser.parseString(Files.readString(dir.resolve(DiscordConfig.FILE_NAME))).getAsJsonObject();
        check("mode: roleSync is on after a restart", root.get("roleSync").getAsString().equals("on"));
        check("mode: nothing else changes", root.get("botToken").getAsString().equals("keep-me") && root.get("enabled").getAsBoolean()
                && root.getAsJsonArray("roleGroups").size() == 2 && root.get("extra").getAsInt() == 5);
        check("mode: a missing file is reported, not made", !DiscordConfig.saveRoleSync(Files.createTempDirectory("charter-discord-none"), "on", w -> { }));
    }

    static void linksSurviveARestart() throws Exception {
        Path dir = Files.createTempDirectory("charter-discord");
        LinkBook links = book();
        links.link(player("alice"), "1");
        links.link(player("bob"), "2");
        links.save(dir, w -> { });
        LinkBook back = book();
        back.load(dir, w -> { });
        check("link: links come back after a restart", back.size() == 2 && back.playerOf("2").orElse(null).equals(player("bob")));

        Files.writeString(dir.resolve(LinkBook.FILE_NAME), "{ not json");
        List<String> warned = new ArrayList<>();
        LinkBook broken = book();
        broken.load(dir, warned::add);
        check("link: an unreadable file starts empty, says so and is left alone",
                broken.size() == 0 && warned.size() == 1 && Files.readString(dir.resolve(LinkBook.FILE_NAME)).equals("{ not json"));
    }

    // ---- the join desk ----

    /** A Lordship with its Lord and one plain member, and two players with no faction. */
    private static final class World {
        final Knobs knobs = FullState.openKnobs();
        final CharterState state = new CharterState();
        final Clock.Manual clock = new Clock.Manual(1_800_000_000_000L);
        final ActionEngine engine = new ActionEngine(state, knobs, clock);
        final Describe describe;
        final PlayerId lord = player("lord");
        final PlayerId member = player("member");
        final PlayerId carol = player("carol");
        final PlayerId dave = player("dave");
        final OrgId org;

        World() {
            Persistence.register();
            describe = new Describe(state, Persistence.ACTIONS);
            for (PlayerId p : List.of(lord, member, carol, dave)) state.touch(p, name(p), clock.now());
            must(engine.run(new Actor.Player(lord), new Found(lord, "Oakvale", Preset.LORDSHIP)));
            org = state.orgNamed("Oakvale").orElseThrow().id;
            must(engine.run(new Actor.Player(lord), new InviteMember(org, member)));
            must(engine.run(new Actor.Player(member), new AcceptInvite(member, org)));
        }

        String name(PlayerId p) {
            return p.equals(lord) ? "Lord" : p.equals(member) ? "Member" : p.equals(carol) ? "Carol" : "Dave";
        }

        void apply(PlayerId p) {
            must(engine.run(new Actor.Player(p), new Apply(p, org)));
        }

        JoinDesk desk() {
            return new JoinDesk(state, engine, describe);
        }

        static void must(Outcome o) {
            if (!o.done()) throw new IllegalStateException("setup failed: " + o);
        }
    }

    static void aLordSeesAndAnswersRequests() {
        World w = new World();
        w.apply(w.carol);
        w.clock.advance(1);
        w.apply(w.dave);
        JoinDesk desk = w.desk();
        List<JoinDesk.Entry> seen = desk.answerable(w.lord);
        check("desk: the Lord sees both requests, oldest first",
                seen.size() == 2 && seen.get(0).player().equals(w.carol) && seen.get(1).player().equals(w.dave));
        check("desk: with the names to show", seen.get(0).playerName().equals("Carol") && seen.get(0).orgName().equals("Oakvale"));
        check("desk: the Lord is told when someone asks", desk.answerers(w.org).equals(List.of(w.lord)));

        JoinDesk.Answer admitted = desk.answer(w.lord, w.org, w.carol, true);
        check("desk: admitting takes the player in", admitted.done() && w.state.isMember(w.carol, w.org));
        check("desk: and says so", admitted.line().equals(Text.get("book.faction.admitted", "player", "Carol")));

        JoinDesk.Answer rejected = desk.answer(w.lord, w.org, w.dave, false);
        check("desk: turning away ends the request", rejected.done() && w.state.joinRequestOf(w.dave).isEmpty() && !w.state.isMember(w.dave, w.org));
        check("desk: nothing is left to answer", desk.answerable(w.lord).isEmpty());

        JoinDesk.Answer again = desk.answer(w.lord, w.org, w.dave, true);
        check("desk: a settled request cannot be answered twice", !again.done() && !w.state.isMember(w.dave, w.org));
    }

    static void aMemberWithoutThePowerCannotAnswer() {
        World w = new World();
        w.apply(w.carol);
        JoinDesk desk = w.desk();
        check("desk: a plain member of a Lordship sees no requests", desk.answerable(w.member).isEmpty());
        check("desk: a player with no faction sees none", desk.answerable(w.dave).isEmpty());
        JoinDesk.Answer tried = desk.answer(w.member, w.org, w.carol, true);
        check("desk: a plain member cannot admit", !tried.done() && !w.state.isMember(w.carol, w.org));
        check("desk: the request still waits for the Lord", w.state.joinRequest(w.org, w.carol).isPresent());
    }

    // ---- interactions ----

    private static JsonObject command(String user, boolean inGuild, String name, Map<String, String> options) {
        JsonObject i = new JsonObject();
        i.addProperty("id", "9");
        i.addProperty("token", "secret");
        i.addProperty("type", 2);
        JsonObject u = new JsonObject();
        u.addProperty("id", user);
        if (inGuild) {
            JsonObject member = new JsonObject();
            member.add("user", u);
            i.add("member", member);
        } else {
            i.add("user", u);
        }
        JsonObject data = new JsonObject();
        data.addProperty("name", name);
        JsonArray opts = new JsonArray();
        options.forEach((k, v) -> {
            JsonObject o = new JsonObject();
            o.addProperty("name", k);
            o.addProperty("value", v);
            opts.add(o);
        });
        data.add("options", opts);
        i.add("data", data);
        return i;
    }

    private static JsonObject click(String user, String customId) {
        JsonObject i = command(user, false, "", Map.of());
        i.addProperty("type", 3);
        JsonObject data = new JsonObject();
        data.addProperty("custom_id", customId);
        i.add("data", data);
        return i;
    }

    private static List<String> buttonIds(JsonObject message) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : message.getAsJsonArray("components")) {
            for (JsonElement b : row.getAsJsonObject().getAsJsonArray("components")) {
                out.add(b.getAsJsonObject().get("custom_id").getAsString());
            }
        }
        return out;
    }

    private static String content(JsonObject message) {
        return message.get("content").getAsString();
    }

    /** Owner, 2026-11-26: someone who came through Discord first learns where to connect from Gord's unlinked replies. */
    static void unlinkedRepliesNameTheAddress() {
        World w = new World();
        LinkBook links = book();
        String address = charter.mc.discord.DiscordBridge.addressLine("170.23.230.173:25598", "170.23.230.173:19814");
        check("address: Java and Bedrock in one line", address.equals("Java: 170.23.230.173:25598 \u00b7 Bedrock: 170.23.230.173 port 19814"));
        check("address: either half alone", charter.mc.discord.DiscordBridge.addressLine("a.b:1", "").equals("Java: a.b:1")
                && charter.mc.discord.DiscordBridge.addressLine(" ", "play.x").equals("Bedrock: play.x"));
        check("address: nothing set, no line", charter.mc.discord.DiscordBridge.addressLine("", null).isEmpty());
        DiscordInteractions bot = new DiscordInteractions(links, w::desk, w.describe::player, w.clock, () -> { }).withAddress(() -> address);
        check("address: /requests unlinked names the address",
                content(bot.handle(command("100", true, "requests", Map.of()))).equals(Text.get("discord.not_linked") + "\n" + address));
        check("address: /unlink unlinked names it", content(bot.handle(command("100", true, "unlink", Map.of())))
                .equals(Text.get("discord.not_linked") + "\n" + address));
        check("address: a wrong code names it", content(bot.handle(command("100", true, "link", Map.of("code", "ZZZZZZ"))))
                .equals(Text.get("discord.link.wrong") + "\n" + address));
        String code = links.issue(w.carol, w.clock.now());
        w.clock.advance(11 * MINUTE);
        check("address: a code that ran out names it", content(bot.handle(command("101", true, "link", Map.of("code", code))))
                .equals(Text.get("discord.link.expired") + "\n" + address));
        String good = links.issue(w.lord, w.clock.now());
        check("address: a good link does not", !content(bot.handle(command("102", true, "link", Map.of("code", good)))).contains(address));
        DiscordInteractions blank = new DiscordInteractions(links, w::desk, w.describe::player, w.clock, () -> { }).withAddress(() -> "");
        check("address: none set leaves the reply as it was",
                content(blank.handle(command("103", true, "requests", Map.of()))).equals(Text.get("discord.not_linked")));
    }

    static void theKingdomSideIsLogged() {
        World w = new World();
        List<String> log = new ArrayList<>();
        w.state.history.listen(e -> charter.mc.JoinFlow.at(w.state.history.entries(), w.state.history.size() - 1, w.describe).ifPresent(log::add));
        w.apply(w.carol);
        check("flow: asking to join is logged", log.equals(List.of("[Join flow] Carol: asked to join Oakvale")));
        w.desk().answer(w.lord, w.org, w.carol, true);
        check("flow: an accepted request names who accepted", log.contains("[Join flow] Carol: request to join Oakvale accepted by Lord"));
        check("flow: and the join follows", log.get(log.size() - 1).startsWith("[Join flow] Carol: joined Oakvale, "));
        log.clear();
        w.apply(w.dave);
        w.desk().answer(w.lord, w.org, w.dave, false);
        check("flow: a denied request names who denied", log.contains("[Join flow] Dave: request to join Oakvale denied by Lord"));
        check("flow: one line per step", log.size() == 2);
    }

    static void everyLinkTryIsLogged() {
        World w = new World();
        LinkBook links = book();
        java.util.List<String> log = new java.util.ArrayList<>();
        DiscordInteractions bot = new DiscordInteractions(links, w::desk, w.describe::player, w.clock, () -> { }).withLog(log::add);
        bot.handle(command("100", true, "link", Map.of("code", "ZZZZZZ")));
        check("log: a wrong code is one join flow line with the account", log.size() == 1
                && log.get(0).equals("[Join flow] Discord 100: /link in a server channel, NO_SUCH_CODE"));
        bot.handle(command("100", false, "link", Map.of("code", "ZZZZZZ")));
        check("log: a try in a DM says so", log.get(1).equals("[Join flow] Discord 100: /link in a DM, NO_SUCH_CODE"));
        log.remove(1);
        String late = links.issue(w.carol, w.clock.now());
        w.clock.advance(11 * MINUTE);
        bot.handle(command("101", true, "link", Map.of("code", late)));
        check("log: a code that ran out names the player", log.get(1).contains("101") && log.get(1).contains(w.describe.player(w.carol))
                && log.get(1).endsWith("EXPIRED"));
        String good = links.issue(w.lord, w.clock.now());
        bot.handle(command("102", true, "link", Map.of("code", good)));
        check("log: a link names the player", log.get(2).equals("[Join flow] Lord (Discord 102): /link in a server channel, LINKED"));
        check("log: every line carries the tag", log.stream().allMatch(l -> l.startsWith(charter.mc.JoinFlow.PREFIX)));
        check("log: a code step says kept or new", charter.mc.JoinFlow.code(true).equals("code kept (extended)")
                && charter.mc.JoinFlow.code(false).equals("code new"));
        check("log: who without a Discord account is the name", charter.mc.JoinFlow.who("Bob", null).equals("Bob"));
        for (int i = 0; i < 5; i++) bot.handle(command("103", true, "link", Map.of("code", "WRONG" + i)));
        bot.handle(command("103", true, "link", Map.of("code", "WRONGX")));
        check("log: too many tries is logged", log.get(log.size() - 1).endsWith("SLOW_DOWN"));
        check("log: no code is ever written down", log.stream().noneMatch(l -> l.contains(late) || l.contains(good) || l.contains("ZZZZZZ")
                || l.contains("WRONG")));
        for (String key : java.util.List.of("discord.link.wrong", "discord.link.expired")) {
            String t = Text.get(key);
            check("log: " + key + " sends them to /charter discord link", t.endsWith("Type /charter discord link in game for your code."));
            check("log: " + key + " has no dash punctuation", !t.contains("\u2014") && !t.contains("--"));
        }
    }

    static void interactionsLinkAndAnswer() {
        World w = new World();
        LinkBook links = book();
        int[] saved = {0};
        DiscordInteractions bot = new DiscordInteractions(links, w::desk, w.describe::player, w.clock, () -> saved[0]++);

        JsonObject notLinked = bot.handle(command("100", true, "requests", Map.of()));
        check("bot: an unlinked account is told how to link", content(notLinked).equals(Text.get("discord.not_linked")));

        String code = links.issue(w.lord, w.clock.now());
        JsonObject linked = bot.handle(command("100", true, "link", Map.of("code", code)));
        check("bot: /link links and names the player", content(linked).equals(Text.get("discord.linked", "player", "Lord")));
        check("bot: and the links are saved", saved[0] == 1);
        links.link(w.member, "200");

        JsonObject empty = bot.handle(command("100", false, "requests", Map.of()));
        check("bot: in a DM, with nobody asking", content(empty).equals(Text.get("discord.requests.none")) && buttonIds(empty).isEmpty());

        w.apply(w.carol);
        w.apply(w.dave);
        JsonObject list = bot.handle(command("100", true, "requests", Map.of()));
        List<String> ids = buttonIds(list);
        check("bot: the Lord gets Admit and Turn away for each request", ids.size() == 4);
        check("bot: every button id fits Discord's 100 characters", ids.stream().allMatch(id -> id.length() <= 100));
        DiscordMessages.Click admitCarol = DiscordMessages.parse(ids.get(0));
        check("bot: the first button admits Carol to Oakvale",
                admitCarol != null && admitCarol.admit() && admitCarol.player().equals(w.carol) && admitCarol.org().equals(w.org));
        check("bot: a stranger's id is not a click", DiscordMessages.parse("charter:join:x:1:2") == null && DiscordMessages.parse("other") == null);

        JsonObject forged = bot.handle(click("200", ids.get(0)));
        check("bot: a member without the power pressing the Lord's button admits nobody",
                !w.state.isMember(w.carol, w.org) && w.state.joinRequest(w.org, w.carol).isPresent());
        check("bot: and is told why", !content(forged).contains(Text.get("book.faction.admitted", "player", "Carol")));

        JsonObject after = bot.handle(click("100", ids.get(0)));
        check("bot: the Lord's click admits Carol", w.state.isMember(w.carol, w.org));
        check("bot: the list comes back with the line and Dave's buttons",
                content(after).startsWith(Text.get("book.faction.admitted", "player", "Carol")) && buttonIds(after).size() == 2);

        JsonObject confirm = bot.handle(click("100", buttonIds(after).get(1)));
        check("bot: Turn away asks first", content(confirm).equals(Text.get("book.reject.confirm", "player", "Dave"))
                && w.state.joinRequest(w.org, w.dave).isPresent());
        DiscordMessages.Click yes = DiscordMessages.parse(buttonIds(confirm).get(0));
        check("bot: the confirm button turns away", yes != null && yes.reject());
        bot.handle(click("100", buttonIds(confirm).get(0)));
        check("bot: Dave is turned away", w.state.joinRequestOf(w.dave).isEmpty() && !w.state.isMember(w.dave, w.org));

        JsonObject unlinked = bot.handle(command("100", true, "unlink", Map.of()));
        check("bot: /unlink", content(unlinked).equals(Text.get("discord.unlinked")) && links.discordOf(w.lord).isEmpty() && saved[0] == 2);
        JsonObject stale = bot.handle(click("100", ids.get(2)));
        check("bot: an old button does nothing once unlinked", content(stale).equals(Text.get("discord.not_linked")));

        DiscordInteractions down = new DiscordInteractions(links, () -> null, w.describe::player, w.clock, () -> { });
        check("bot: while Charter is not running it says so",
                content(down.handle(command("200", true, "requests", Map.of()))).equals(Text.get("discord.not_running")));
    }

    static void aLongQueueShowsFiveRows() {
        List<JoinDesk.Entry> many = new ArrayList<>();
        OrgId org = new OrgId(new UUID(1, 1));
        for (int i = 0; i < 7; i++) {
            many.add(new JoinDesk.Entry(org, "Oakvale", player("p" + i), "Player" + i + "WithAVeryLongNameIndeedForALabel", i));
        }
        JsonObject m = DiscordMessages.requests(many, null);
        check("messages: at most five rows", m.getAsJsonArray("components").size() == DiscordMessages.ROWS_MAX);
        check("messages: the rest are counted", content(m).contains(Text.get("discord.requests.more", "count", 2)));
        boolean labelsFit = true;
        for (JsonElement row : m.getAsJsonArray("components")) {
            for (JsonElement b : row.getAsJsonObject().getAsJsonArray("components")) {
                labelsFit &= b.getAsJsonObject().get("label").getAsString().length() <= 80;
            }
        }
        check("messages: every label fits Discord's 80 characters", labelsFit);
        JsonArray commands = DiscordMessages.commands();
        List<String> names = new ArrayList<>();
        commands.forEach(c -> names.add(c.getAsJsonObject().get("name").getAsString()));
        check("messages: the bot's commands", names.equals(List.of("link", "unlink", "requests")));
    }

    static void noticesAreNotSpam() throws Exception {
        long min = 60_000L;
        PlayerId lord = new PlayerId(UUID.randomUUID());
        PlayerId other = new PlayerId(UUID.randomUUID());
        PlayerId applicant = new PlayerId(UUID.randomUUID());
        OrgId org = new OrgId(UUID.randomUUID());
        NoticeGate gate = new NoticeGate(60, 10);
        check("notices: a first request is told", gate.worthTelling(applicant, org, 0));
        check("notices: the same player asking again is not", !gate.worthTelling(applicant, org, 5 * min));
        check("notices: after the cooldown they are told again", gate.worthTelling(applicant, org, 61 * min));
        check("notices: a different faction is told", gate.worthTelling(applicant, new OrgId(UUID.randomUUID()), 62 * min));
        check("notices: the first message to a member is sent", gate.forMember(lord, 0) == NoticeGate.Verdict.SEND);
        check("notices: the next within the quiet window is held", gate.forMember(lord, 2 * min) == NoticeGate.Verdict.HELD);
        check("notices: and the next", gate.forMember(lord, 3 * min) == NoticeGate.Verdict.HELD);
        check("notices: nothing is due inside the window", gate.due(5 * min).isEmpty());
        var due = gate.due(11 * min);
        check("notices: one digest when the window ends, counting both", due.size() == 1 && due.get(lord) == 2);
        check("notices: the digest is only sent once", gate.due(12 * min).isEmpty());
        check("notices: a request right after a digest is held", gate.forMember(lord, 12 * min) == NoticeGate.Verdict.HELD);
        check("notices: another member has their own window", gate.forMember(other, 12 * min) == NoticeGate.Verdict.SEND);
        gate.setMuted(lord, true);
        check("notices: a muted member is skipped", gate.forMember(lord, 100 * min) == NoticeGate.Verdict.SKIP);
        check("notices: muting drops what was waiting", gate.due(200 * min).get(lord) == null);
        Path dir = Files.createTempDirectory("charter-mutes");
        gate.save(dir, m -> check("notices: saves cleanly: " + m, false));
        NoticeGate again = new NoticeGate(60, 10);
        again.load(dir, m -> check("notices: loads cleanly: " + m, false));
        check("notices: a mute survives a restart", again.isMuted(lord) && !again.isMuted(other));
        check("notices: unmuting says it changed", again.setMuted(lord, false) && !again.setMuted(lord, false));
        NoticeGate off = new NoticeGate(0, 0);
        check("notices: zero settings tell everything", off.worthTelling(applicant, org, 0) && off.worthTelling(applicant, org, 1)
                && off.forMember(lord, 0) == NoticeGate.Verdict.SEND && off.forMember(lord, 1) == NoticeGate.Verdict.SEND);
        DiscordConfig bad = new DiscordConfig();
        bad.quietMinutes = -1;
        check("notices: a bad quiet window is a problem", !bad.problems().isEmpty());
    }

    static void configIsOffUntilTurnedOn() throws Exception {
        Path dir = Files.createTempDirectory("charter-discord-config");
        DiscordConfig fresh = DiscordConfig.readOrCreate(dir, i -> { }, w -> { });
        check("config: off by default, and the file is written", !fresh.enabled && Files.exists(dir.resolve(DiscordConfig.FILE_NAME)));
        check("config: the token can come from the environment", fresh.token(k -> k.equals(DiscordConfig.TOKEN_ENV) ? " abc " : null).equals("abc"));
        Files.writeString(dir.resolve(DiscordConfig.FILE_NAME), "{\"enabled\": true, \"guildId\": \"my server\"}");
        List<String> warned = new ArrayList<>();
        DiscordConfig bad = DiscordConfig.readOrCreate(dir, i -> { }, warned::add);
        check("config: a bad guild id keeps Discord off and says why", !bad.enabled && !warned.isEmpty());
        Files.writeString(dir.resolve(DiscordConfig.FILE_NAME), "{\"enabled\": true, \"botToken\": \"t\", \"guildId\": \"123456789012345678\"}");
        DiscordConfig good = DiscordConfig.readOrCreate(dir, i -> { }, w -> { });
        check("config: a good file turns it on", good.enabled && good.token(k -> null).equals("t"));
    }
}
