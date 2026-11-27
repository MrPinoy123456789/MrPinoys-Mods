package charter.mc.book;

import charter.mc.Text;
import charter.mc.book.AdminCommandRunner.Result;
import charter.mc.book.AdminPages.Page;
import charter.season.SeasonBook;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

import static charter.mc.book.AdminPages.failed;
import static charter.mc.book.AdminPages.go;
import static charter.mc.book.AdminPages.ran;
import static charter.mc.book.AdminPages.rt;
import static charter.mc.book.AdminPages.submit;
import static charter.mc.book.AdminPages.with;

/**
 * The Admin Book's World pages for the typed admin commands that had none (book gaps, 2026-11-09): the outpost
 * season, guild boards, map markers, the fixtures (pads, terminals, Primer lecterns), growing keeps, and Charter
 * Currency's banks, mints and shopkeepers. As everywhere in the Admin Book, each button runs the typed command
 * through {@link AdminCommandRunner}, so the rules stay in the command.
 */
final class AdminWorldPages {

    private static final int NAME_MAX = 64;
    private static final int LABEL_MAX = 80;
    /** Map marker lifetimes offered, in minutes; 0 never expires. */
    static final List<String> MARKER_MINUTES = List.of("60", "240", "1440", "10080", "0");

    private AdminWorldPages() {
    }

    /** The buttons World gains; the World page adds them after its own. */
    static List<BookButton> worldButtons(ServerPlayer player) {
        List<BookButton> out = new ArrayList<>();
        out.add(go(player, Text.get("admin.season.button"), null, p -> season(p, null)));
        out.add(go(player, Text.get("admin.guild.button"), null, p -> guild(p, null)));
        out.add(go(player, Text.get("admin.markers.button"), null, p -> markers(p, null)));
        out.add(go(player, Text.get("admin.fixtures.button"), null, p -> fixtures(p, null)));
        out.add(go(player, Text.get("admin.buildareas.button"), null, p -> buildAreas(p, null)));
        out.addAll(AdminCurrencyPages.worldButtons(player));
        return out;
    }

    static BookButton back(ServerPlayer player) {
        return BookDialogs.back(player, p -> AdminPages.world(p, null));
    }

    /** A confirm whose yes runs one command and returns to {@code then}. */
    static void ask(ServerPlayer player, String title, String body, String yes, String command, Page then) {
        BookDialogs.show(player, BookDialogs.confirm(title, List.of(BookDialogs.text(body)),
                go(player, yes, null, p -> ran(p, command, then)),
                BookDialogs.back(player, p -> then.open(p, null))));
    }

    /** The buttons Server tools gains: a map waypoint, and Charter Currency's tools when it is here. */
    static List<BookButton> toolsButtons(ServerPlayer player) {
        Page tools = AdminPages::tools;
        List<BookButton> out = new ArrayList<>();
        if (BookCommands.has(player.level().getServer(), "charter admin waypoint")) {
            out.add(go(player, Text.get("admin.waypoint.button"), null, AdminWorldPages::waypointForm));
        }
        out.addAll(AdminCurrencyPages.toolsButtons(player));
        return out;
    }

    /** A map pin where the operator stands: the label typed, for them alone or for everyone. */
    private static void waypointForm(ServerPlayer player) {
        List<String> to = List.of("me", "all");
        List<BookInput> inputs = List.of(
                BookDialogs.textInput("label", Text.get("admin.waypoint.label"), "", NAME_MAX),
                BookDialogs.choice("to", Text.get("admin.waypoint.to"), to, List.of(Text.get("admin.waypoint.me"), Text.get("admin.waypoint.all"))));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.waypoint.button"),
                List.of(BookDialogs.text(Text.get("admin.waypoint.intro"))), inputs,
                submit(player, Text.get("admin.waypoint.yes"), inputs, (p, values) -> {
                    String label = values.get(0).strip();
                    if (label.isEmpty() || !to.contains(values.get(1))) {
                        AdminPages.tools(p, failed(Text.get("admin.waypoint.bad")));
                        return;
                    }
                    ran(p, "charter admin waypoint " + FormValues.quote(label) + (values.get(1).equals("all") ? " all" : ""), AdminPages::tools);
                }),
                BookDialogs.back(player, p -> AdminPages.tools(p, null))));
    }

    // ---- the outpost season ----

    static void season(ServerPlayer player, Result notice) {
        Page again = AdminWorldPages::season;
        SeasonBook book = rt().state.season;
        List<Component> body = new ArrayList<>(BookCommands.lines(AdminCommandRunner.run(player, "charter admin season status")));
        List<BookButton> buttons = new ArrayList<>();
        if (!book.running) {
            buttons.add(go(player, Text.get("admin.season.start"), null, p -> ask(p, Text.get("admin.season.start"),
                    Text.get("admin.season.start_ask", "spots", rt().state.season.spots.size()), Text.get("admin.season.start_yes"),
                    "charter admin season start", again)));
        } else {
            buttons.add(go(player, Text.get("admin.season.end"), null, p -> ask(p, Text.get("admin.season.end"),
                    Text.get("admin.season.end_ask"), Text.get("admin.season.end_yes"), "charter admin season end", again)));
        }
        buttons.add(go(player, Text.get("admin.season.spots", "n", book.spots.size()), null, p -> spots(p, null)));
        buttons.add(go(player, Text.get("admin.season.spot_add"), null, AdminWorldPages::spotForm));
        buttons.add(go(player, Text.get("admin.season.banner_here"), null, p -> ran(p, "charter admin season banner here", again)));
        buttons.add(go(player, Text.get("admin.season.banner_clear"), null, p -> ran(p, "charter admin season banner clear", again)));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.season.title"), with(notice, body), buttons, back(player)));
    }

    /** Every outpost spot, each with Remove (asked first). */
    static void spots(ServerPlayer player, Result notice) {
        Page again = AdminWorldPages::spots;
        List<BookButton> buttons = new ArrayList<>();
        for (SeasonBook.Spot spot : rt().state.season.spots) {
            long id = spot.id;
            String where = (spot.chunk.x() * 16 + 8) + ", " + (spot.chunk.z() * 16 + 8);
            buttons.add(go(player, Text.get("admin.season.spot_remove", "name", spot.name, "where", where), null,
                    p -> ask(p, Text.get("admin.season.spots", "n", rt().state.season.spots.size()),
                            Text.get("admin.season.spot_remove_ask", "name", spot.name), Text.get("admin.season.spot_remove_yes"),
                            "charter admin season spot remove " + id, again)));
        }
        List<Component> body = List.of(BookDialogs.text(Text.get(buttons.isEmpty() ? "admin.season.spots_none" : "admin.season.spots_intro")));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.season.spots", "n", buttons.size()), with(notice, body), buttons,
                BookDialogs.back(player, p -> season(p, null))));
    }

    /** A spot where the operator stands: its name is the one thing typed. */
    private static void spotForm(ServerPlayer player) {
        List<BookInput> inputs = List.of(BookDialogs.textInput("name", Text.get("admin.season.spot_name"), "", NAME_MAX));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.season.spot_add"),
                List.of(BookDialogs.text(Text.get("admin.season.spot_intro"))), inputs,
                submit(player, Text.get("admin.season.spot_add_yes"), inputs, (p, values) -> {
                    String name = values.get(0).strip();
                    if (name.isEmpty()) {
                        season(p, failed(Text.get("admin.create.bad_name")));
                        return;
                    }
                    ran(p, "charter admin season spot add " + name, AdminWorldPages::season);
                }),
                BookDialogs.back(player, p -> season(p, null))));
    }

    // ---- build areas ----

    /** Every build area, each opening its switches. Making and shaping areas stays with the wand and the typed commands. */
    static void buildAreas(ServerPlayer player, Result notice) {
        List<BookButton> buttons = new ArrayList<>();
        for (charter.mc.land.BuildAreas.Area a : charter.mc.land.BuildAreas.all()) {
            String name = a.name;
            buttons.add(go(player, name, null, p -> buildArea(p, name, null)));
        }
        List<Component> body = List.of(BookDialogs.text(Text.get(buttons.isEmpty() ? "admin.buildareas.none" : "admin.buildareas.intro")));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.buildareas.button"), with(notice, body), buttons, back(player)));
    }

    /** One area's fight and death switches: PvP, Friendly PvP, which deaths it saves, and gear drops. */
    static void buildArea(ServerPlayer player, String name, Result notice) {
        charter.mc.land.BuildAreas.Area a = charter.mc.land.BuildAreas.named(name).orElse(null);
        if (a == null) {
            buildAreas(player, failed(Text.get("area.unknown", "name", name)));
            return;
        }
        Page again = (p, n) -> buildArea(p, name, n);
        String ref = FormValues.quote(a.name);
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.buildarea.pvp", "state", word(a.pvp)), null,
                p -> ran(p, "charter admin area pvp " + ref + (a.pvp ? " off" : " on"), again)));
        buttons.add(go(player, Text.get("admin.buildarea.friendly", "state", word(a.friendly)), null,
                p -> ran(p, "charter admin area friendly " + ref + (a.friendly ? " off" : " on"), again)));
        buttons.add(go(player, Text.get(a.saveAll ? "admin.buildarea.saves_all" : "admin.buildarea.saves_players"), null,
                p -> ran(p, "charter admin area saves " + ref + (a.saveAll ? " players" : " all"), again)));
        buttons.add(go(player, Text.get("admin.buildarea.drops", "state", word(a.drops)), null,
                p -> ran(p, "charter admin area drops " + ref + (a.drops ? " off" : " on"), again)));
        List<Component> body = List.of(BookDialogs.text(charter.mc.land.BuildAreas.row(a)), BookDialogs.text(Text.get("admin.buildarea.intro")));
        BookDialogs.show(player, BookDialogs.operatorList(a.name, with(notice, body), buttons,
                BookDialogs.back(player, p -> buildAreas(p, null))));
    }

    private static String word(boolean on) {
        return Text.get(on ? "area.word_on" : "area.word_off");
    }

    // ---- guild boards and contracts ----

    static void guild(ServerPlayer player, Result notice) {
        Page again = AdminWorldPages::guild;
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.guild.give"), null, p -> ran(p, "charter admin guild board give", again)));
        buttons.add(go(player, Text.get("admin.guild.add"), null, p -> ran(p, "charter admin guild board add", again)));
        buttons.add(go(player, Text.get("admin.guild.remove"), null, p -> ran(p, "charter admin guild board remove", again)));
        buttons.add(go(player, Text.get("admin.guild.list"), null, p -> ran(p, "charter admin guild board list", again)));
        buttons.add(go(player, Text.get("admin.guild.ledger"), null, p -> ran(p, "charter admin guild ledger", again)));
        buttons.add(go(player, Text.get("admin.guild.contracts", "n", rt().state.guild.contracts.size()), null, p -> contracts(p, null)));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.guild.title"),
                with(notice, List.of(BookDialogs.text(Text.get("admin.guild.intro")))), buttons, back(player)));
    }

    /** Every contract on the boards, each with Cancel (asked first: the escrow goes back). */
    static void contracts(ServerPlayer player, Result notice) {
        Page again = AdminWorldPages::contracts;
        List<BookButton> buttons = new ArrayList<>();
        for (charter.guild.HireContract c : rt().state.guild.contracts) {
            long id = c.id;
            String target = c.outposts() ? Text.get("guild.ledger.outposts") : rt().describe.org(c.target);
            String line = Text.get("admin.guild.contract", "id", id, "kingdom", rt().describe.org(c.kingdom), "target", target);
            buttons.add(go(player, line, null, p -> ask(p, Text.get("admin.guild.cancel"), Text.get("admin.guild.cancel_ask", "contract", line),
                    Text.get("admin.guild.cancel_yes"), "charter admin guild cancel " + id, again)));
        }
        List<Component> body = List.of(BookDialogs.text(Text.get(buttons.isEmpty() ? "admin.guild.none" : "admin.guild.contracts_intro")));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.guild.contracts", "n", buttons.size()), with(notice, body), buttons,
                BookDialogs.back(player, p -> guild(p, null))));
    }

    // ---- map markers ----

    static void markers(ServerPlayer player, Result notice) {
        Page again = AdminWorldPages::markers;
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.markers.add"), null, AdminWorldPages::markerForm));
        for (charter.api.MapMarkers.Marker m : charter.api.MapMarkers.list()) {
            String id = m.id();
            buttons.add(go(player, Text.get("admin.markers.remove", "id", id, "label", m.label(), "x", m.x(), "z", m.z()), null,
                    p -> ran(p, "charter admin mapmarker remove " + id, again)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.markers.title"),
                with(notice, List.of(BookDialogs.text(Text.get("admin.markers.intro")))), buttons, back(player)));
    }

    /** A marker where the operator stands: id and label typed, kind, colour and lifetime picked. */
    private static void markerForm(ServerPlayer player) {
        List<String> colours = new ArrayList<>(charter.mc.map.MapMarkerCommands.COLOURS.keySet());
        List<String> kinds = List.of("event", "camp", "danger", "info");
        List<String> minutesShown = List.of(Text.get("admin.markers.hour"), Text.get("admin.markers.hours4"), Text.get("admin.markers.day"),
                Text.get("admin.markers.week"), Text.get("admin.markers.never"));
        List<BookInput> inputs = List.of(
                BookDialogs.textInput("id", Text.get("admin.markers.id"), "", 32),
                BookDialogs.choice("kind", Text.get("admin.markers.kind"), kinds, kinds),
                BookDialogs.choice("colour", Text.get("admin.markers.colour"), colours, colours),
                BookDialogs.choice("minutes", Text.get("admin.markers.lasts"), MARKER_MINUTES, minutesShown),
                BookDialogs.textInput("label", Text.get("admin.markers.label"), "", LABEL_MAX));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.markers.add"),
                List.of(BookDialogs.text(Text.get("admin.markers.add_intro"))), inputs,
                submit(player, Text.get("admin.markers.add_yes"), inputs, (p, values) -> {
                    String id = values.get(0).strip();
                    String label = values.get(4).strip();
                    if (!id.matches("[A-Za-z0-9_.-]{1,32}") || label.isEmpty() || !kinds.contains(values.get(1))
                            || !colours.contains(values.get(2)) || !MARKER_MINUTES.contains(values.get(3))) {
                        markers(p, failed(Text.get("admin.markers.bad")));
                        return;
                    }
                    ran(p, "charter admin mapmarker add " + id + " " + values.get(1) + " " + values.get(2) + " " + values.get(3) + " " + label,
                            AdminWorldPages::markers);
                }),
                BookDialogs.back(player, p -> markers(p, null))));
    }

    // ---- fixtures: pads, terminals, Primer lecterns ----

    static void fixtures(ServerPlayer player, Result notice) {
        Page again = AdminWorldPages::fixtures;
        List<BookButton> buttons = new ArrayList<>();
        for (String kind : charter.mc.pad.PadBook.kindNames()) {
            buttons.add(go(player, Text.get("admin.fixtures.pad_add", "kind", kind), null, p -> ran(p, "charter admin pad add " + kind, again)));
        }
        buttons.add(go(player, Text.get("admin.fixtures.pad_remove"), null, p -> ran(p, "charter admin pad remove", again)));
        buttons.add(go(player, Text.get("admin.fixtures.pad_list"), null, p -> ran(p, "charter admin pad list", again)));
        buttons.add(go(player, Text.get("admin.fixtures.pad_clear"), null, p -> ask(p, Text.get("admin.fixtures.pad_clear"),
                Text.get("admin.fixtures.pad_clear_ask"), Text.get("admin.fixtures.clear_yes"), "charter admin pad clear", again)));
        buttons.add(go(player, Text.get("admin.fixtures.terminal_add"), null, p -> ran(p, "charter admin terminal add", again)));
        buttons.add(go(player, Text.get("admin.fixtures.terminal_here"), null, p -> ran(p, "charter admin terminal here", again)));
        buttons.add(go(player, Text.get("admin.fixtures.terminal_remove"), null, p -> ran(p, "charter admin terminal remove", again)));
        buttons.add(go(player, Text.get("admin.fixtures.terminal_list"), null, p -> ran(p, "charter admin terminal list", again)));
        buttons.add(go(player, Text.get("admin.fixtures.terminal_clear"), null, p -> ask(p, Text.get("admin.fixtures.terminal_clear"),
                Text.get("admin.fixtures.terminal_clear_ask"), Text.get("admin.fixtures.clear_yes"), "charter admin terminal clear", again)));
        buttons.add(go(player, Text.get("admin.fixtures.terminal_keeps"), null, p -> ran(p, "charter admin terminal keeps", again)));
        buttons.add(go(player, Text.get("admin.fixtures.primer"), null, p -> ran(p, "charter admin primer-lecterns", again)));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.fixtures.title"),
                with(notice, List.of(BookDialogs.text(Text.get("admin.fixtures.intro")))), buttons, back(player)));
    }

    // ---- growing keeps (from the Keeps page) ----

    /** The Keeps page's Grow button: what would change first, then Apply. */
    static BookButton growButton(ServerPlayer player) {
        return go(player, Text.get("admin.grow.button"), null, p -> grow(p, null));
    }

    static void grow(ServerPlayer player, Result notice) {
        Result plan = notice != null ? notice : AdminCommandRunner.run(player, "charter admin faction grow");
        List<Component> body = new ArrayList<>(BookCommands.lines(plan));
        if (body.isEmpty()) body.add(BookDialogs.text(Text.get("admin.grow.intro")));
        List<BookButton> buttons = List.of(go(player, Text.get("admin.grow.apply"), null, p -> ask(p, Text.get("admin.grow.apply"),
                Text.get("admin.grow.apply_ask"), Text.get("admin.grow.apply_yes"), "charter admin faction grow apply", AdminWorldPages::grow)));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.grow.title"), body, buttons,
                BookDialogs.back(player, p -> AdminPages.keeps(p, null))));
    }
}
