package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.LeaderPages;
import charter.mc.book.MemberPages;
import charter.mc.book.MorePages;
import charter.mc.book.StandPages;
import charter.mc.book.WarPages;
import charter.season.SeasonBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * The player and Lord pages that close the 2026-11-09 book gaps: commands a guide lists that the book could not do.
 * Every screen is held to the screen rules on the way (strict mode), and every press is checked against the state
 * the typed command would change.
 */
public final class BookGapsGameTest {

    private static BookScreen shown(ServerPlayer p) {
        return BookDialogs.LAST.get(p.getUUID());
    }

    private static List<String> labels(ServerPlayer p) {
        return BookDialogs.buttons(shown(p)).stream().map(BookButton::label).toList();
    }

    private static String body(ServerPlayer p) {
        return String.join("\n", shown(p).bodyText());
    }

    /** Presses a button on the screen shown, walking Next when the list is paged. */
    private static void press(GameTestHelper helper, ServerPlayer p, String label) {
        for (int i = 0; i < 6 && !labels(p).contains(label) && labels(p).contains(Text.get("book.page.next")); i++) {
            find(p, Text.get("book.page.next")).run().accept(p);
        }
        BookButton b = find(p, label);
        helper.assertTrue(b != null, "No [" + label + "] on " + shown(p).title() + ": " + labels(p));
        b.run().accept(p);
    }

    private static BookButton find(ServerPlayer p, String label) {
        return BookDialogs.buttons(shown(p)).stream().filter(b -> b.label().equals(label)).findFirst().orElse(null);
    }

    private static void strict(Runnable test) {
        BookDialogs.strict(true);
        try {
            test.run();
        } finally {
            BookDialogs.strict(false);
        }
    }

    @GameTest(maxTicks = 200)
    public void theSeasonPageSwitchesAlertsAndQuietHours(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Season");
            PlayerId me = new PlayerId(lord.getUUID());
            strict(() -> {
                WarPages.page(lord, null);
                press(helper, lord, Text.get("book.season.button"));
                helper.assertTrue(shown(lord).title().equals(Text.get("book.season.title")), "The season page did not open");
                press(helper, lord, Text.get("book.season.alerts_on_button"));
                SeasonBook.Alerts a = kit.rt.state.season.alerts.get(me);
                helper.assertTrue(a != null && a.on, "Turning horn alerts on did not turn them on");
                helper.assertTrue(labels(lord).contains(Text.get("book.season.alerts_off_button")), "The switch did not flip: " + labels(lord));
                press(helper, lord, Text.get("book.season.quiet_button"));
                press(helper, lord, Text.get("book.season.quiet_preset", "from", 22, "to", 8));
                helper.assertTrue(a.quietFrom == 22 && a.quietTo == 8, "The quiet preset was not set: " + a.quietFrom + " to " + a.quietTo);
                helper.assertTrue(shown(lord).title().equals(Text.get("book.season.title")), "The preset did not return to the season page");
                press(helper, lord, Text.get("book.season.quiet_button"));
                press(helper, lord, Text.get("book.season.quiet_off"));
                helper.assertTrue(a.quietFrom == -1, "Quiet hours did not turn off");
                press(helper, lord, Text.get("book.season.alerts_off_button"));
                helper.assertTrue(!a.on, "Turning horn alerts off did not turn them off");
                press(helper, lord, Text.get("book.button.back"));
                helper.assertTrue(shown(lord).title().equals(Text.get("book.war.title")), "Back from the season did not go to War");
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void mapAndLinksHoldsBordersTheMapAndTheWaypoint(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Links");
            kit.keep(lord);
            strict(() -> {
                MorePages.page(lord, null);
                helper.assertTrue(!labels(lord).contains(Text.get("book.button.borders")), "Borders still sit on More");
                press(helper, lord, Text.get("book.links.button"));
                helper.assertTrue(shown(lord).title().equals(Text.get("book.links.title")), "Map and links did not open");
                press(helper, lord, Text.get("book.button.borders"));
                helper.assertTrue(body(lord).contains(Text.get("book.borders.on")), "Borders did not say they are shown: " + body(lord));
                press(helper, lord, Text.get("book.button.borders"));
                helper.assertTrue(labels(lord).contains(Text.get("book.links.map")), "No land map button: " + labels(lord));
                helper.assertTrue(labels(lord).contains(Text.get("book.links.waypoint")), "No keep waypoint button: " + labels(lord));
                // Discord is off on the test server, so it has no button.
                helper.assertTrue(!labels(lord).contains(Text.get("book.discord.button")), "A Discord button shows with Discord off");
                BookScreen before = shown(lord);
                press(helper, lord, Text.get("book.links.waypoint"));
                helper.assertTrue(shown(lord) == before, "A waypoint that worked reopened the page instead of closing to chat");
                press(helper, lord, Text.get("book.links.map"));
            });
            // A player in no kingdom has the page too, without the keep waypoint.
            ServerPlayer alone = kit.outsider();
            MorePages.newcomer(alone, null);
            press(helper, alone, Text.get("book.links.button"));
            helper.assertTrue(!labels(alone).contains(Text.get("book.links.waypoint")), "A player with no keep has a keep waypoint");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void theChroniclePageOffersTheKingdomAndTheRealm(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Tales");
            strict(() -> {
                MemberPages.faction(lord, null);
                press(helper, lord, Text.get("book.button.chronicle"));
                helper.assertTrue(shown(lord).title().equals(Text.get("book.button.chronicle")), "The Chronicle page did not open");
                helper.assertTrue(labels(lord).contains(Text.get("book.chronicle.newest")), "No kingdom volume: " + labels(lord));
                helper.assertTrue(labels(lord).contains(Text.get("book.chronicle.realm")), "No Realm Chronicle for a member: " + labels(lord));
                press(helper, lord, Text.get("book.chronicle.newest"));
                press(helper, lord, Text.get("book.chronicle.realm"));
                press(helper, lord, Text.get("book.button.back"));
            });
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void theCurrencyPagesWaitForTheCurrencyMod(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Coinless");
            boolean currency = kit.server.getCommands().getDispatcher().getRoot().getChild("pay") != null;
            StandPages.page(lord, null);
            helper.assertTrue(labels(lord).contains(Text.get("book.money.button")) == currency,
                    "My money shows " + labels(lord) + " with the currency mod " + (currency ? "on" : "off"));
            MemberPages.faction(lord, null);
            boolean renown = kit.server.getCommands().getDispatcher().getRoot().getChild("renown") != null;
            boolean found = labels(lord).contains(Text.get("book.renown.button"));
            for (int i = 0; i < 3 && !found && labels(lord).contains(Text.get("book.page.next")); i++) {
                find(lord, Text.get("book.page.next")).run().accept(lord);
                found = labels(lord).contains(Text.get("book.renown.button"));
            }
            helper.assertTrue(found == renown, "Renown shows " + found + " with the currency mod " + (renown ? "on" : "off"));
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void theLeadersDeskMovesTheKeepLectern(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Lectern");
            OrgId org = kit.orgOf(lord);
            kit.keep(lord);
            strict(() -> {
                LeaderPages.desk(lord, null);
                press(helper, lord, Text.get("book.leader.move"));
                helper.assertTrue(labels(lord).contains(Text.get("book.leader.nexus")), "The move page lost the Nexus: " + labels(lord));
                press(helper, lord, Text.get("book.leader.lectern"));
                helper.assertTrue(shown(lord).kind() == BookScreen.Kind.CONFIRM, "Moving the lectern did not ask first");
                press(helper, lord, Text.get("book.leader.lectern_yes"));
                helper.assertTrue(shown(lord).title().equals(Text.get("book.leader.title")), "The move did not return to the desk");
                // Whatever the answer (moved, or the reason it could not), it is the line on top, never silence.
                helper.assertTrue(!shown(lord).bodyText().isEmpty() && !body(lord).equals(Text.get("book.leader.intro")),
                        "The desk says nothing about the move: " + body(lord));
            });
            helper.assertTrue(kit.rt.state.org(org).isPresent(), "The kingdom went missing");
            helper.succeed();
        }
    }
}
