package charter.gametest;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.id.VoteId;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.BreakawayPages;
import charter.mc.book.DisciplinePages;
import charter.mc.book.GuestPages;
import charter.mc.book.LeaderPages;
import charter.mc.book.MemberPages;
import charter.mc.book.MorePages;
import charter.mc.book.NeedsPages;
import charter.mc.book.NewcomerPages;
import charter.mc.book.RankPages;
import charter.mc.book.StandPages;
import charter.mc.book.WarPages;
import charter.mc.cmd.CharterCommands;
import charter.mc.hints.PrimerPage;
import charter.mc.justice.JusticePages;
import charter.org.Guests;
import charter.org.actions.AcceptInvite;
import charter.org.actions.AddGuest;
import charter.org.actions.AddRank;
import charter.org.actions.Apply;
import charter.org.actions.InviteMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

/**
 * Every page a player can reach, opened and held to the screen rules (book audit 2026-11-08, piece 2): at most 8
 * buttons, labels of 24 characters, three body paragraphs, no hover in the body, no command to type. A page added
 * later belongs here too, so it cannot break the rules unseen. Pages behind a press are reached by pressing, never by
 * pressing a button that changes something: only buttons that open another page are pressed.
 */
public final class BookCoverageGameTest {

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static void asOp(LandKit kit, String command) {
        kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack(), command);
    }

    private static ServerPlayer member(LandKit kit, OrgId org) {
        ServerPlayer p = kit.outsider();
        kit.rt.state.touch(id(p), p.getPlainTextName(), kit.rt.clock.now());
        kit.rt.engine.run(new Actor.Admin("gametest"), new InviteMember(org, id(p)));
        kit.rt.engine.run(new Actor.Player(id(p)), new AcceptInvite(id(p), org));
        asOp(kit, "charter admin age " + p.getUUID() + " 4");
        return p;
    }

    private static boolean hovers(Component c) {
        return c.visit((style, text) -> style.getHoverEvent() != null ? Optional.of(true) : Optional.<Boolean>empty(), Style.EMPTY).isPresent();
    }

    /** Opens pages and presses buttons for one player, checking every screen shown. */
    private static final class Walk {
        final GameTestHelper helper;
        final ServerPlayer player;
        int pages;

        Walk(GameTestHelper helper, ServerPlayer player) {
            this.helper = helper;
            this.player = player;
        }

        BookScreen shown() {
            return BookDialogs.LAST.get(player.getUUID());
        }

        List<String> labels() {
            return shown().buttons().stream().map(BookButton::label).toList();
        }

        /** The screen shown now obeys every rule. */
        void check(String what) {
            BookScreen screen = shown();
            helper.assertTrue(screen != null, what + " showed nothing");
            helper.assertTrue(screen.violations().isEmpty(), what + " (" + screen.title() + ") breaks the screen rules: " + screen.violations());
            for (Component line : screen.body()) {
                helper.assertTrue(!hovers(line), what + " has a hover in its body: " + line.getString());
                helper.assertTrue(!line.getString().contains("/charter"), what + " tells the player to type a command: " + line.getString());
            }
            for (BookButton b : screen.allButtons()) {
                helper.assertTrue(!b.label().contains("/"), what + " has a command in a label: " + b.label());
            }
            pages++;
        }

        void open(String what, Runnable page) {
            BookDialogs.LAST.remove(player.getUUID());
            page.run();
            check(what);
        }

        /** Presses a button on the screen shown, walking Next when the list is paged, then checks the new screen. */
        void press(String label) {
            var tokens = CharterCommands.tokens();
            for (int i = 0; i < 6 && !labels().contains(label); i++) {
                if (!labels().contains(Text.get("book.page.next"))) break;
                tokens.take(tokens.newest(player.getUUID(), Text.get("book.page.next")).orElseThrow(), player.getUUID(),
                        System.currentTimeMillis()).orElseThrow().accept(player);
                check("the next page of " + shown().title());
            }
            String token = tokens.newest(player.getUUID(), label).orElse(null);
            helper.assertTrue(token != null && labels().contains(label), "No [" + label + "] button on " + shown().title() + ": " + labels());
            tokens.take(token, player.getUUID(), System.currentTimeMillis()).orElseThrow().accept(player);
            check("[" + label + "]");
        }

        /** Presses the button when this version of the book has it (the Calendar button, for one), else does nothing. */
        void pressIf(String label) {
            var tokens = CharterCommands.tokens();
            for (int i = 0; i < 6 && !labels().contains(label); i++) {
                if (!labels().contains(Text.get("book.page.next"))) return;
                tokens.take(tokens.newest(player.getUUID(), Text.get("book.page.next")).orElseThrow(), player.getUUID(),
                        System.currentTimeMillis()).orElseThrow().accept(player);
                check("the next page of " + shown().title());
            }
            if (labels().contains(label)) press(label);
        }

        /** Presses the first button of the screen shown: for lists whose entries open a page (lengths, sections, words). */
        void pressFirst() {
            press(shown().buttons().get(0).label());
        }
    }

    @GameTest(maxTicks = 400)
    public void everyMemberPageObeysTheRules(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Every");
            OrgId org = kit.orgOf(lord);
            kit.keep(lord);
            asOp(kit, "charter admin age " + lord.getUUID() + " 4");
            ServerPlayer gil = member(kit, org);
            ServerPlayer asker = kit.outsider();
            kit.rt.state.touch(id(asker), asker.getPlainTextName(), kit.rt.clock.now());
            kit.rt.engine.run(new Actor.Player(id(asker)), new Apply(id(asker), org));
            Outcome opened = kit.rt.engine.propose(id(lord), new charter.gov.actions.CreateOffice(org, "Reeve" + System.nanoTime() % 100000));
            helper.assertTrue(opened instanceof Outcome.VoteOpened, "No vote opened: " + opened);
            VoteId vote = ((Outcome.VoteOpened) opened).vote();

            for (ServerPlayer p : List.of(lord, gil)) {
                Walk w = new Walk(helper, p);
                w.open("Home", () -> MemberPages.home(p, null));
                w.open("Needs you", () -> NeedsPages.page(p, null));
                w.open("a vote", () -> MemberPages.vote(p, vote, null));
                w.open("Where I stand", () -> StandPages.page(p, null));
                w.open("Your Rights", () -> MemberPages.rights(p, null));
                w.open("Your Freedoms", () -> MemberPages.freedoms(p, null));
                w.open("My kingdom", () -> MemberPages.faction(p, null));
                w.open("Members", () -> MemberPages.members(p, 0));
                w.open("Who decides", () -> MemberPages.whoDecides(p, null));
                w.open("the ranks list", () -> RankPages.list(p, null));
                w.open("Guests", () -> GuestPages.list(p, null));
                w.open("War", () -> WarPages.page(p, null));
                w.press(Text.get("book.war.how"));
                // Book gaps, 2026-11-09: the season, Map and links, and the Chronicle page.
                w.open("War", () -> WarPages.page(p, null));
                w.press(Text.get("book.season.button"));
                w.press(Text.get("book.season.quiet_button"));
                w.open("More", () -> MorePages.page(p, null));
                w.press(Text.get("book.links.button"));
                w.open("My kingdom", () -> MemberPages.faction(p, null));
                w.press(Text.get("book.button.chronicle"));
                w.open("More", () -> MorePages.page(p, null));
                w.pressIf(Text.get("book.button.calendar"));
                w.open("the words", () -> MorePages.glossary(p, MorePages::page));
                w.pressFirst();
                w.open("the Primer", () -> PrimerPage.open(p, null, MorePages::page));
                w.pressFirst();
                w.open("More", () -> MorePages.page(p, null));
                // Leave shows only to those who may leave alone (a Lord, or with membersCanLeave on).
                w.pressIf(Text.get("book.leave.button"));
                w.open("Break away", () -> BreakawayPages.page(p, null));
            }

            // The Lord's pages.
            kit.rt.engine.run(new Actor.Player(id(lord)), new AddRank(org, "Knight"));
            ServerPlayer visitor = kit.outsider();
            kit.rt.state.touch(id(visitor), visitor.getPlainTextName(), kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Admin("gametest"),
                    new AddGuest(org, id(visitor), Guests.TRADER, charter.time.Durations.days(1))).done(), "The guest was not added");
            String knight = kit.rt.state.ranks.ladder(org).stream().filter(r -> r.name().equals("Knight")).findFirst().orElseThrow().id();
            Walk w = new Walk(helper, lord);
            w.open("Who decides", () -> MemberPages.whoDecides(lord, null));
            w.press(Text.get("book.decides.to_council_alone"));
            w.open("Who decides (commune)", () -> MemberPages.whoDecidesMembers(lord, null));

            w.open("the Desk", () -> LeaderPages.desk(lord, null));
            w.open("Requests", () -> LeaderPages.requests(lord, null));
            w.open("a request", () -> LeaderPages.request(lord, id(asker), false));
            w.press(Text.get("book.button.reject", "player", BookDialogs.clip(kit.rt.describe.player(id(asker)), 14)));
            w.open("Invite", () -> LeaderPages.invite(lord, null));
            w.open("Give a power", () -> LeaderPages.grant(lord, null));
            for (LeaderPages.Group group : LeaderPages.GROUPS) {
                if (LeaderPages.givable(lord, org, group).isEmpty()) continue;
                w.open("Give a power", () -> LeaderPages.grant(lord, null));
                w.press(Text.get("book.grant.group." + group.key()));
                w.pressFirst();
            }
            w.open("Treasury", () -> LeaderPages.treasury(lord, null));
            w.press(Text.get("book.leader.take_other"));
            w.open("Move the Nexus", () -> LeaderPages.nexus(lord, null));
            w.open("Move Nexus or lectern", () -> LeaderPages.moves(lord));
            w.press(Text.get("book.leader.lectern"));

            w.open("Ranks", () -> RankPages.ranks(lord, null));
            w.open("the top rank", () -> RankPages.rank(lord, charter.org.Ranks.TOP, null));
            w.open("a middle rank", () -> RankPages.rank(lord, knight, null));
            w.press(Text.get("book.ranks.remove"));
            w.open("Rename a rank", () -> RankPages.rename(lord, knight, null));
            w.open("Add a rank", () -> RankPages.add(lord, null));
            w.open("Give a rank", () -> RankPages.give(lord, null));
            w.open("What it may do", () -> RankPages.powers(lord, knight, null));
            w.pressFirst();
            w.open("Lords' titles", () -> RankPages.titles(lord, null));
            w.pressFirst();
            w.press(Text.get("book.ranks.title_choose"));

            w.open("Guests", () -> GuestPages.list(lord, null));
            w.open("a guest", () -> GuestPages.guest(lord, id(visitor), null));
            w.press(Text.get("book.guests.change"));
            w.open("a guest", () -> GuestPages.guest(lord, id(visitor), null));
            w.press(Text.get("book.guests.remove"));
            w.open("Add a guest", () -> GuestPages.add(lord, null, null));
            w.open("Guest roles", () -> GuestPages.roles(lord, null));
            w.open("a guest role", () -> GuestPages.role(lord, Guests.TRADER, null));
            w.open("Rename a role", () -> GuestPages.rename(lord, Guests.TRADER, null));

            w.open("Discipline", () -> DisciplinePages.page(lord, null));
            w.open("a citizen", () -> DisciplinePages.citizen(lord, gil.getUUID(), null));
            w.press(Text.get("book.order.mute"));
            w.pressFirst();
            w.press(Text.get("book.order.reason_other"));
            w.open("Justice", () -> JusticePages.home(lord, null));
            w.press(Text.get("book.justice.cells"));
            helper.assertTrue(w.pages > 40, "The walk opened only " + w.pages + " pages");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void everyNewcomerPageObeysTheRules(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Door");
            OrgId org = kit.orgOf(lord);
            ServerPlayer alone = kit.outsider();
            kit.rt.state.touch(id(alone), alone.getPlainTextName(), kit.rt.clock.now());
            kit.rt.engine.run(new Actor.Admin("gametest"), new InviteMember(org, id(alone)));
            Walk w = new Walk(helper, alone);
            w.open("the newcomer Home", () -> NewcomerPages.home(alone, null));
            w.open("Needs you", () -> NeedsPages.page(alone, null));
            w.open("Pick a kingdom", () -> NewcomerPages.join(alone, null));
            w.open("a kingdom", () -> NewcomerPages.faction(alone, org, null));
            w.open("Mercenary", () -> NewcomerPages.mercenary(alone, null));
            w.open("Become a mercenary", () -> NewcomerPages.mercConfirm(alone, org));
            w.open("Found your own", () -> NewcomerPages.found(alone, null));
            w.open("the newcomer More", () -> NewcomerPages.more(alone, null));
            w.pressIf(Text.get("book.button.calendar"));
            w.open("the newcomer More", () -> NewcomerPages.more(alone, null));
            w.press(Text.get("book.links.button"));
            w.open("the words", () -> MorePages.glossary(alone, NewcomerPages::more));
            w.pressFirst();
            w.open("the Primer", () -> PrimerPage.open(alone, null, NewcomerPages::more));
            helper.succeed();
        }
    }
}
