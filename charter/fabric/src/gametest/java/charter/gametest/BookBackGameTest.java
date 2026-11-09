package charter.gametest;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.id.VoteId;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.LeaderPages;
import charter.mc.book.MemberPages;
import charter.mc.book.MorePages;
import charter.mc.book.NeedsPages;
import charter.mc.cmd.CharterCommands;
import charter.mc.justice.JusticePages;
import charter.org.actions.AcceptInvite;
import charter.org.actions.Apply;
import charter.org.actions.InviteMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Back goes where you came from (book audit 2026-11-08, P7 to P12). Each route opens a page from one of its parents,
 * goes one page deeper, and presses Back twice: the first Back proves the page inside kept the parent, the second that
 * the page itself returns to it.
 */
public final class BookBackGameTest {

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

    private static String orgName(LandKit kit, OrgId org) {
        return kit.rt.state.org(org).orElseThrow().name();
    }

    /** Presses buttons by label, as the client would. */
    private static final class Presses {
        final GameTestHelper helper;
        final ServerPlayer player;

        Presses(GameTestHelper helper, ServerPlayer player) {
            this.helper = helper;
            this.player = player;
        }

        void press(String label) {
            var tokens = CharterCommands.tokens();
            String token = tokens.newest(player.getUUID(), label).orElse(null);
            helper.assertTrue(token != null, "No [" + label + "] button on " + shown().title() + ": " + labels());
            tokens.take(token, player.getUUID(), System.currentTimeMillis()).orElseThrow().accept(player);
        }

        void back() {
            String label = shown().exit().label();
            helper.assertTrue(label.equals(Text.get("book.button.back")), shown().title() + " has no Back: " + label);
            press(label);
        }

        BookScreen shown() {
            return BookDialogs.LAST.get(player.getUUID());
        }

        List<String> labels() {
            return shown().buttons().stream().map(BookButton::label).toList();
        }

        /** The page shown now has this title and, when given, this button. */
        void on(String title, String button, String why) {
            BookScreen screen = shown();
            helper.assertTrue(screen.title().equals(title), why + ": landed on " + screen.title() + " " + labels());
            if (button != null) helper.assertTrue(labels().contains(button), why + ": " + screen.title() + " has no " + button + ": " + labels());
        }
    }

    @GameTest(maxTicks = 200)
    public void warGoesBackWhereItWasOpened(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Banner");
            Presses presses = new Presses(helper, lord);

            LeaderPages.desk(lord, null);
            presses.press(Text.get("book.war.title"));
            presses.press(Text.get("book.war.how"));
            presses.back();
            presses.on(Text.get("book.war.title"), null, "Back from How war works");
            presses.back();
            presses.on(Text.get("book.leader.title"), null, "War opened from the Desk");

            MorePages.page(lord, null);
            presses.press(Text.get("book.button.war"));
            presses.press(Text.get("book.war.how"));
            presses.back();
            presses.back();
            presses.on(Text.get("book.more.title"), null, "War opened from More");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void ranksGoBackToTheDeskOrToTheList(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Ladder");
            OrgId org = kit.orgOf(lord);
            member(kit, org);
            Presses presses = new Presses(helper, lord);

            LeaderPages.desk(lord, null);
            presses.press(Text.get("book.ranks.title"));
            presses.press(Text.get("book.ranks.give"));
            presses.back();
            presses.on(Text.get("book.ranks.title"), Text.get("book.ranks.give"), "Back from Give a rank");
            presses.back();
            presses.on(Text.get("book.leader.title"), null, "Ranks opened from the Desk");

            MemberPages.faction(lord, null);
            presses.press(Text.get("book.ranks.title"));
            presses.press(Text.get("book.ranks.change"));
            presses.press(Text.get("book.ranks.give"));
            presses.back();
            presses.back();
            presses.on(Text.get("book.ranks.title"), Text.get("book.ranks.change"), "Change ranks opened from the ranks list");
            presses.back();
            presses.on(orgName(kit, org), null, "The ranks list opened from My kingdom");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void justiceGoesBackToDisciplineOrHome(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Bench");
            OrgId org = kit.orgOf(lord);
            Presses presses = new Presses(helper, lord);
            LeaderPages.desk(lord, null);
            presses.press(Text.get("book.order.title"));
            presses.press(Text.get("book.order.justice"));
            presses.press(Text.get("book.justice.cells"));
            presses.back();
            presses.on(Text.get("book.leader.justice"), null, "Back from Cells");
            presses.back();
            presses.on(Text.get("book.order.page_title"), null, "Justice opened from Discipline");

            // A judge with no desk: given the power to judge and nothing else. Back must not try the Desk and bounce.
            ServerPlayer judge = member(kit, org);
            kit.rt.engine.run(new Actor.Admin("gametest"),
                    new charter.grant.actions.GrantPower(org, Power.JUDGE, new Holder.OfPlayer(id(judge)), GrantScope.ANY, false, 0));
            helper.assertTrue(!LeaderPages.leads(judge), "The plain judge leads, so this does not test the judge with no desk");
            Presses theirs = new Presses(helper, judge);
            JusticePages.home(judge, null);
            theirs.back();
            theirs.on(Text.get("book.home.title", "org", orgName(kit, org)), null, "Justice for a judge with no desk");
            helper.assertTrue(theirs.shown().bodyText().stream().noneMatch(l -> l.equals(Text.get("book.leader.not_a_leader"))),
                    "Back sent the judge into the Desk refusal: " + theirs.shown().bodyText());
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void whoDecidesGoesBackToTheDeskOrMyKingdom(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Crown");
            OrgId org = kit.orgOf(lord);
            asOp(kit, "charter admin age " + lord.getUUID() + " 4");
            Presses presses = new Presses(helper, lord);

            LeaderPages.desk(lord, null);
            presses.press(Text.get("book.leader.decides"));
            presses.back();
            presses.on(Text.get("book.leader.title"), null, "Who decides opened from the Desk");

            MemberPages.faction(lord, null);
            presses.press(Text.get("book.leader.decides"));
            presses.back();
            presses.on(orgName(kit, org), null, "Who decides opened from My kingdom");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void aVoteGoesBackWhereItWasOpened(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Ballot");
            OrgId org = kit.orgOf(lord);
            ServerPlayer gil = member(kit, org);
            ServerPlayer cy = member(kit, org);
            asOp(kit, "charter admin age " + lord.getUUID() + " 4");
            Outcome opened = kit.rt.engine.propose(id(lord), new charter.gov.actions.CreateOffice(org, "Reeve" + System.nanoTime() % 100000));
            helper.assertTrue(opened instanceof Outcome.VoteOpened, "No vote opened: " + opened);
            VoteId vote = ((Outcome.VoteOpened) opened).vote();

            Presses presses = new Presses(helper, gil);
            NeedsPages.page(gil, null);
            String label = presses.labels().stream().filter(l -> l.startsWith("Vote")).findFirst().orElseThrow();
            presses.press(label);
            presses.back();
            presses.on(Text.get("book.needs.title"), null, "A vote opened from Needs you");

            // Opened from My kingdom (Hold an election): Back and the cast ballot both land there.
            Presses others = new Presses(helper, cy);
            MemberPages.vote(cy, vote, null, MemberPages::faction);
            others.back();
            others.on(orgName(kit, org), null, "A vote opened from My kingdom");
            MemberPages.vote(cy, vote, null, MemberPages::faction);
            others.press(Text.get("book.button.yes"));
            others.on(orgName(kit, org), null, "A ballot cast from My kingdom");
            helper.assertTrue(kit.rt.state.vote(vote).orElseThrow().ballots().containsKey(id(cy)), "The ballot was not cast");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void myKingdomGoesBackToWhereItsButtonIs(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Fold");
            OrgId org = kit.orgOf(lord);
            kit.keep(lord);
            ServerPlayer asker = kit.outsider();
            kit.rt.state.touch(id(asker), asker.getPlainTextName(), kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Player(id(asker)), new Apply(id(asker), org)).done(), "The applicant could not ask");
            Presses presses = new Presses(helper, lord);
            MemberPages.Layout layout = MemberPages.layout(lord);
            String home = Text.get("book.home.title", "org", orgName(kit, org));
            String faction = Text.get("book.button.faction");
            String stand = Text.get("book.button.stand");

            if (layout.factionOnHome()) MemberPages.home(lord, null); else MorePages.page(lord, null);
            presses.press(faction);
            presses.back();
            presses.on(layout.factionOnHome() ? home : Text.get("book.more.title"), faction, "My kingdom");

            if (layout.standOnHome()) MemberPages.home(lord, null); else MorePages.page(lord, null);
            presses.press(stand);
            presses.back();
            presses.on(layout.standOnHome() ? home : Text.get("book.more.title"), stand, "Where I stand");
            helper.succeed();
        }
    }
}
