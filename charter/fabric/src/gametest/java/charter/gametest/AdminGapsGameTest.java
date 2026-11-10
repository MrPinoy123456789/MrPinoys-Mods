package charter.gametest;

import charter.id.OrgId;
import charter.mc.Text;
import charter.mc.book.AdminPages;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.cmd.CharterCommands;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * The Admin Book pages that close the 2026-11-09 book gaps: each one drives the real typed command, so each test
 * checks the state that command changes.
 */
public final class AdminGapsGameTest {

    private static ServerPlayer operator(LandKit kit) {
        ServerPlayer p = kit.outsider();
        kit.server.getPlayerList().op(p.nameAndId(), java.util.Optional.of(
                net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER), java.util.Optional.empty());
        return p;
    }

    private static void deop(LandKit kit, ServerPlayer p) {
        kit.server.getPlayerList().deop(p.nameAndId());
    }

    private static BookScreen shown(ServerPlayer p) {
        return BookDialogs.LAST.get(p.getUUID());
    }

    private static List<String> labels(ServerPlayer p) {
        return BookDialogs.buttons(shown(p)).stream().map(BookButton::label).toList();
    }

    private static String body(ServerPlayer p) {
        return String.join("\n", shown(p).bodyText());
    }

    private static void press(GameTestHelper helper, ServerPlayer p, String label) {
        BookButton b = BookDialogs.buttons(shown(p)).stream().filter(x -> x.label().equals(label)).findFirst().orElse(null);
        helper.assertTrue(b != null, "No [" + label + "] on " + shown(p).title() + ": " + labels(p));
        b.run().accept(p);
    }

    private static void pressStarting(GameTestHelper helper, ServerPlayer p, String start) {
        BookButton b = BookDialogs.buttons(shown(p)).stream().filter(x -> x.label().startsWith(start)).findFirst().orElse(null);
        helper.assertTrue(b != null, "No button starting [" + start + "] on " + shown(p).title() + ": " + labels(p));
        b.run().accept(p);
    }

    /** Sends the form shown with these values, in order. */
    private static void submit(GameTestHelper helper, ServerPlayer p, String... values) {
        BookScreen form = shown(p);
        helper.assertTrue(form.kind() == BookScreen.Kind.FORM && form.submit() != null, "Not a form: " + form.title());
        form.submit().onForm().accept(new CharterCommands.Form(p, "=" + String.join(" | ", values)));
    }

    @GameTest(maxTicks = 300)
    public void theSeasonPageAddsAndRemovesSpots(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer op = operator(kit);
            int before = kit.rt.state.season.spots.size();
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.world"));
            for (String key : List.of("admin.season.button", "admin.guild.button", "admin.markers.button", "admin.fixtures.button")) {
                helper.assertTrue(labels(op).contains(Text.get(key)), "World has no [" + Text.get(key) + "]: " + labels(op));
            }
            press(helper, op, Text.get("admin.season.button"));
            helper.assertTrue(shown(op).title().equals(Text.get("admin.season.title")), "The season page did not open");
            press(helper, op, Text.get("admin.season.spot_add"));
            submit(helper, op, "Gametest Ford");
            helper.assertTrue(kit.rt.state.season.spots.size() == before + 1, "Add a spot here did not add a spot");
            var spot = kit.rt.state.season.spots.get(kit.rt.state.season.spots.size() - 1);
            helper.assertTrue(spot.name.equals("Gametest Ford"), "The spot has the wrong name: " + spot.name);
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.world"));
            press(helper, op, Text.get("admin.season.button"));
            pressStarting(helper, op, Text.get("admin.season.spots", "n", before + 1));
            pressStarting(helper, op, "Remove Gametest Ford");
            helper.assertTrue(shown(op).kind() == BookScreen.Kind.CONFIRM, "Removing a spot did not ask first");
            press(helper, op, Text.get("admin.season.spot_remove_yes"));
            helper.assertTrue(kit.rt.state.season.spots.stream().noneMatch(s -> s.id == spot.id), "The spot was not removed");
            deop(kit, op);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 300)
    public void aKingdomsGuestsAreAddedAndRemovedFromTheBook(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Hosts");
            OrgId org = kit.orgOf(lord);
            ServerPlayer visitor = kit.outsider();
            ServerPlayer op = operator(kit);
            String name = kit.rt.state.org(org).orElseThrow().name();
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.kingdoms"));
            press(helper, op, name);
            press(helper, op, Text.get("admin.guests.button", "n", 0));
            press(helper, op, Text.get("admin.guests.add"));
            String role = kit.rt.state.guests.roles(org).get(0).name();
            submit(helper, op, visitor.getUUID().toString(), role, "day");
            helper.assertTrue(kit.rt.state.guests.passes(org).stream().anyMatch(p -> p.guest().value().equals(visitor.getUUID())),
                    "Add a guest gave no pass: " + body(op));
            pressStarting(helper, op, "Remove ");
            press(helper, op, Text.get("admin.guests.remove_yes"));
            helper.assertTrue(kit.rt.state.guests.passes(org).stream().noneMatch(p -> p.guest().value().equals(visitor.getUUID())),
                    "Remove did not take the pass");
            deop(kit, op);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 300)
    public void anOperatorEditsAnyKingdomsRanks(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Ranked");
            OrgId org = kit.orgOf(lord);
            ServerPlayer op = operator(kit);
            String name = kit.rt.state.org(org).orElseThrow().name();
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.kingdoms"));
            press(helper, op, name);
            pressStarting(helper, op, Text.get("admin.kingdom.button.ranks", "n", "").replace("()", "").strip());
            press(helper, op, Text.get("admin.ranks.add"));
            submit(helper, op, "Knight");
            var knight = kit.rt.state.ranks.ladder(org).stream().filter(r -> r.name().equals("Knight")).findFirst();
            helper.assertTrue(knight.isPresent(), "Add a rank did not add Knight: " + body(op));
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.kingdoms"));
            press(helper, op, name);
            pressStarting(helper, op, Text.get("admin.kingdom.button.ranks", "n", "").replace("()", "").strip());
            press(helper, op, Text.get("admin.ranks.edit", "rank", "Knight"));
            press(helper, op, Text.get("admin.ranks.powers"));
            String first = labels(op).stream().filter(l -> l.endsWith(": off")).findFirst().orElse(null);
            helper.assertTrue(first != null, "No power to switch on: " + labels(op));
            int before = charter.org.Ranks.powers(kit.rt.state, kit.rt.clock.now(), org, knight.get().id()).size();
            press(helper, op, first);
            int after = charter.org.Ranks.powers(kit.rt.state, kit.rt.clock.now(), org, knight.get().id()).size();
            helper.assertTrue(after == before + 1, "Switching " + first + " on changed nothing: " + body(op));
            press(helper, op, Text.get("book.button.back"));
            press(helper, op, Text.get("admin.ranks.remove"));
            press(helper, op, Text.get("admin.ranks.remove_yes"));
            helper.assertTrue(kit.rt.state.ranks.ladder(org).stream().noneMatch(r -> r.name().equals("Knight")), "The rank was not removed");
            deop(kit, op);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 300)
    public void aRaceWithNoKingdomIsMadeFromTheKingdomsList(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer op = operator(kit);
            String race = "Gnomes" + Long.toString(System.nanoTime() & 0xFFFF, 36);
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.kingdoms"));
            press(helper, op, Text.get("admin.newrace.button"));
            submit(helper, op, race);
            var made = kit.rt.state.orgs().stream().filter(o -> o.raceOnly && o.raceLabel().equalsIgnoreCase(race)).findFirst();
            helper.assertTrue(made.isPresent(), "New race made nothing: " + body(op));
            made.ifPresent(o -> kit.server.getCommands().performPrefixedCommand(kit.server.createCommandSourceStack(),
                    "charter admin dissolve \"" + o.id + "\""));
            deop(kit, op);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 300)
    public void mapMarkersAreAddedAndRemoved(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer op = operator(kit);
            String id = "gt" + Long.toString(System.nanoTime() & 0xFFFF, 36);
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.world"));
            press(helper, op, Text.get("admin.markers.button"));
            press(helper, op, Text.get("admin.markers.add"));
            String colour = charter.mc.map.MapMarkerCommands.COLOURS.keySet().iterator().next();
            submit(helper, op, id, "event", colour, "60", "Market day");
            helper.assertTrue(charter.api.MapMarkers.get(id).isPresent(), "Add a marker made none: " + body(op));
            pressStarting(helper, op, "Remove " + id);
            helper.assertTrue(charter.api.MapMarkers.get(id).isEmpty(), "Remove left the marker");
            // A bad id is refused before any command runs.
            press(helper, op, Text.get("admin.markers.add"));
            submit(helper, op, "two words", "event", colour, "60", "Nope");
            helper.assertTrue(body(op).contains(Text.get("admin.markers.bad")), "A bad id was not explained: " + body(op));
            deop(kit, op);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 300)
    public void thePlayerPageHasShieldHintsAndNoCoinWithoutTheCurrencyMod(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer op = operator(kit);
            ServerPlayer someone = kit.outsider();
            AdminPages.playerPage(op, someone.getUUID());
            helper.assertTrue(labels(op).contains(Text.get("admin.shield.give")), "No Give shield: " + labels(op));
            press(helper, op, Text.get("admin.shield.give"));
            helper.assertTrue(body(op).contains(someone.getPlainTextName()), "Give shield said nothing: " + body(op));
            press(helper, op, Text.get("admin.shield.take"));
            press(helper, op, Text.get("admin.hints.button"));
            helper.assertTrue(shown(op).title().startsWith(Text.get("admin.hints.title", "player", "").strip()), "Hints did not open: " + shown(op).title());
            press(helper, op, Text.get("admin.hints.reset_all"));
            helper.assertTrue(shown(op).kind() == BookScreen.Kind.CONFIRM, "Reset every hint did not ask");
            press(helper, op, Text.get("admin.hints.reset_yes"));
            AdminPages.playerPage(op, someone.getUUID());
            boolean currency = kit.server.getCommands().getDispatcher().getRoot().getChild("chartercurrency") != null;
            helper.assertTrue(labels(op).contains(Text.get("admin.money.button")) == currency, "Coin and Valor shows " + labels(op));
            deop(kit, op);
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 300)
    public void theOtherWorldPagesOpen(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Fixed");
            kit.keep(lord);
            ServerPlayer op = operator(kit);
            for (String key : List.of("admin.guild.button", "admin.fixtures.button")) {
                AdminPages.open(op);
                press(helper, op, Text.get("admin.menu.button.world"));
                press(helper, op, Text.get(key));
                helper.assertTrue(!labels(op).isEmpty(), Text.get(key) + " has no buttons");
            }
            press(helper, op, Text.get("admin.fixtures.pad_list"));
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.world"));
            press(helper, op, Text.get("admin.guild.button"));
            pressStarting(helper, op, Text.get("admin.guild.contracts", "n", "").replace("()", "").strip());
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.world"));
            press(helper, op, Text.get("admin.menu.button.keeps"));
            press(helper, op, Text.get("admin.grow.button"));
            helper.assertTrue(shown(op).title().equals(Text.get("admin.grow.title")), "Grow keeps did not open");
            helper.assertTrue(labels(op).contains(Text.get("admin.grow.apply")), "Grow keeps has no Apply");
            // The lectern move asks first, from the kingdom's settings.
            String name = kit.rt.state.org(kit.orgOf(lord)).orElseThrow().name();
            AdminPages.open(op);
            press(helper, op, Text.get("admin.menu.button.kingdoms"));
            press(helper, op, name);
            press(helper, op, Text.get("admin.kingdom.button.settings"));
            press(helper, op, Text.get("admin.lectern.button"));
            helper.assertTrue(shown(op).kind() == BookScreen.Kind.CONFIRM, "Move its lectern did not ask first");
            press(helper, op, Text.get("admin.lectern.yes"));
            helper.assertTrue(shown(op).title().equals(name), "The lectern move did not come back to the kingdom");
            deop(kit, op);
            helper.succeed();
        }
    }
}
