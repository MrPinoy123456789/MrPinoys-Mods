package charter.mc.book;

import charter.grant.Power;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.AdminCommandRunner.Result;
import charter.mc.book.AdminPages.Page;
import charter.org.Organization;
import charter.org.Ranks;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static charter.mc.book.AdminPages.failed;
import static charter.mc.book.AdminPages.go;
import static charter.mc.book.AdminPages.onlineIds;
import static charter.mc.book.AdminPages.onlineShown;
import static charter.mc.book.AdminPages.ran;
import static charter.mc.book.AdminPages.rt;
import static charter.mc.book.AdminPages.submit;
import static charter.mc.book.AdminPages.with;

/**
 * The Admin Book's kingdom and player pages for the typed admin commands that had none (book gaps, 2026-11-09):
 * a kingdom's guests, ranks and titles, treasury and Renown, its keep lectern, a race with no kingdom; a player's
 * newcomer shield, hints, coin and Valor. Each button runs the typed command, so the rules stay there. Kingdoms are
 * passed to Charter's commands by name where those commands look up names only (guests, titles), otherwise by id.
 */
final class AdminPeoplePages {

    private static final int NAME_MAX = 64;
    private static final int NUMBER_MAX = 12;
    /** Guest pass lengths, as {@code /charter admin guests ... add} takes them. */
    static final List<String> TERMS = List.of("hour", "day", "week", "forever");

    private AdminPeoplePages() {
    }

    static Organization org(OrgId id) {
        return rt().state.org(id).filter(Organization::exists).orElse(null);
    }

    // ---- the kingdom page's new buttons ----

    static List<BookButton> kingdomButtons(ServerPlayer player, OrgId id) {
        List<BookButton> out = new ArrayList<>();
        Organization org = org(id);
        if (org == null || !org.isTopLevel()) return out;
        out.add(go(player, Text.get("admin.guests.button", "n", rt().state.guests.passes(id).size()), null, p -> guests(p, id, null)));
        out.addAll(AdminCurrencyPages.kingdomButtons(player, id));
        return out;
    }

    /** Settings gains Move its lectern here. */
    static BookButton lecternButton(ServerPlayer player, OrgId id) {
        return go(player, Text.get("admin.lectern.button"), null, p -> {
            Organization org = org(id);
            if (org == null) {
                AdminPages.kingdomList(p, null);
                return;
            }
            var at = p.blockPosition();
            AdminWorldPages.ask(p, Text.get("admin.lectern.title", "kingdom", org.name()),
                    Text.get("admin.lectern.body", "kingdom", org.name(), "x", at.getX(), "y", at.getY(), "z", at.getZ()),
                    Text.get("admin.lectern.yes"),
                    "charter admin faction lectern " + FormValues.quote(id.toString()) + " " + at.getX() + " " + at.getY() + " " + at.getZ(),
                    (pp, n) -> AdminPages.kingdom(pp, id, n));
        });
    }

    /** The Kingdoms list gains New race (no kingdom). */
    static BookButton raceButton(ServerPlayer player) {
        return go(player, Text.get("admin.newrace.button"), null, AdminPeoplePages::raceForm);
    }

    private static void raceForm(ServerPlayer player) {
        List<BookInput> inputs = List.of(BookDialogs.textInput("name", Text.get("admin.newrace.label"), "", NAME_MAX));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.newrace.button"),
                List.of(BookDialogs.text(Text.get("admin.newrace.intro"))), inputs,
                submit(player, Text.get("admin.newrace.yes"), inputs, (p, values) -> {
                    String name = values.get(0).strip();
                    if (name.isEmpty()) {
                        AdminPages.kingdomList(p, failed(Text.get("admin.create.bad_name")));
                        return;
                    }
                    ran(p, "charter admin faction createrace " + FormValues.quote(name), AdminPages::kingdomList);
                }),
                BookDialogs.back(player, p -> AdminPages.kingdomList(p, null))));
    }

    // ---- guests ----

    static void guests(ServerPlayer player, OrgId id, Result notice) {
        Organization org = org(id);
        if (org == null) {
            AdminPages.kingdomList(player, null);
            return;
        }
        Page again = (p, n) -> guests(p, id, n);
        String ref = FormValues.quote(org.name());
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.guests.list"), null, p -> ran(p, "charter admin guests " + ref + " list", again)));
        buttons.add(go(player, Text.get("admin.guests.add"), null, p -> guestForm(p, id)));
        for (charter.org.Guests.Pass pass : rt().state.guests.passes(id)) {
            PlayerId who = pass.guest();
            String name = rt().describe.player(who);
            buttons.add(go(player, Text.get("admin.guests.remove", "player", name, "role", pass.role()), null,
                    p -> AdminWorldPages.ask(p, Text.get("admin.guests.title", "kingdom", org.name()),
                            Text.get("admin.guests.remove_ask", "player", name, "kingdom", org.name()), Text.get("admin.guests.remove_yes"),
                            "charter admin guests " + ref + " remove " + who.value(), again)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.guests.title", "kingdom", org.name()), with(notice, List.of()), buttons,
                BookDialogs.back(player, p -> AdminPages.kingdom(p, id, null))));
    }

    /** A guest pass for a player online: who, which role, how long. */
    private static void guestForm(ServerPlayer player, OrgId id) {
        Organization org = org(id);
        List<String> online = onlineIds(player);
        List<charter.org.Guests.Role> roles = org == null ? List.of() : rt().state.guests.roles(id);
        if (org == null || online.isEmpty() || roles.isEmpty()) {
            guests(player, id, failed(Text.get(online.isEmpty() ? "admin.menu.nobody" : "admin.guests.no_roles")));
            return;
        }
        List<String> roleNames = roles.stream().map(charter.org.Guests.Role::name).toList();
        List<String> termsShown = TERMS.stream().map(t -> Text.get("admin.guests.term_" + t)).toList();
        List<BookInput> inputs = List.of(
                BookDialogs.choice("player", Text.get("admin.give.player"), online, onlineShown(player, online)),
                BookDialogs.choice("role", Text.get("admin.guests.role"), roleNames, roleNames),
                BookDialogs.choice("term", Text.get("admin.guests.term"), TERMS, termsShown));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.guests.add"),
                List.of(BookDialogs.text(Text.get("admin.guests.add_intro", "kingdom", org.name()))), inputs,
                submit(player, Text.get("admin.guests.add_yes"), inputs, (p, values) -> {
                    if (!onlineIds(p).contains(values.get(0)) || !roleNames.contains(values.get(1)) || !TERMS.contains(values.get(2))) {
                        guests(p, id, failed(Text.get("admin.menu.form_bad")));
                        return;
                    }
                    ran(p, "charter admin guests " + FormValues.quote(org.name()) + " add " + values.get(0) + " "
                            + FormValues.quote(values.get(1)) + " " + values.get(2), (pp, n) -> guests(pp, id, n));
                }),
                BookDialogs.back(player, p -> guests(p, id, null))));
    }

    // ---- ranks and titles, for any kingdom ----

    private static String title(OrgId kingdom) {
        return "charter admin faction title " + FormValues.quote(org(kingdom).name()) + " ";
    }

    /** The Ranks page's editing buttons: a page per rank, Add a rank, and a Lord's title. */
    static List<BookButton> rankButtons(ServerPlayer player, OrgId id) {
        OrgId kingdom = rt().state.root(id);
        List<BookButton> out = new ArrayList<>();
        if (org(kingdom) == null) return out;
        for (Ranks.Rank rank : rt().state.ranks.ladder(kingdom)) {
            String rankId = rank.id();
            out.add(go(player, Text.get("admin.ranks.edit", "rank", rank.name()), null, p -> rank(p, kingdom, rankId, null)));
        }
        out.add(go(player, Text.get("admin.ranks.add"), null, p -> rankText(p, kingdom, null, "add")));
        out.add(go(player, Text.get("admin.ranks.lordtitle"), null, p -> lordTitleForm(p, kingdom)));
        return out;
    }

    static void rank(ServerPlayer player, OrgId kingdom, String rankId, Result notice) {
        var found = rt().state.ranks.ladder(kingdom).stream().filter(r -> r.id().equals(rankId)).findFirst();
        if (found.isEmpty() || org(kingdom) == null) {
            AdminPages.ranks(player, kingdom);
            return;
        }
        Ranks.Rank rank = found.get();
        String name = FormValues.quote(rank.name());
        Page again = (p, n) -> rank(p, kingdom, rankId, n);
        Page toRanks = (p, n) -> AdminPages.ranks(p, kingdom);
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.ranks.rename"), null, p -> rankText(p, kingdom, rankId, "rename")));
        buttons.add(go(player, Text.get("admin.ranks.up"), null, p -> ran(p, title(kingdom) + "up " + name, again)));
        buttons.add(go(player, Text.get("admin.ranks.down"), null, p -> ran(p, title(kingdom) + "down " + name, again)));
        buttons.add(go(player, Text.get("admin.ranks.give"), null, p -> rankGive(p, kingdom, rankId)));
        buttons.add(go(player, Text.get("admin.ranks.powers"), null, p -> powers(p, kingdom, rankId, null)));
        buttons.add(go(player, Text.get("admin.ranks.remove"), null, p -> AdminWorldPages.ask(p, Text.get("admin.ranks.remove"),
                Text.get("admin.ranks.remove_ask", "rank", rank.name()), Text.get("admin.ranks.remove_yes"),
                title(kingdom) + "remove " + name, toRanks)));
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.ranks.rank_title", "rank", rank.name(), "kingdom", org(kingdom).name()),
                with(notice, List.of()), buttons, BookDialogs.back(player, p -> AdminPages.ranks(p, kingdom))));
    }

    /** Add a rank ({@code rankId} null) or rename one: the name is the one thing typed. */
    private static void rankText(ServerPlayer player, OrgId kingdom, String rankId, String what) {
        List<BookInput> inputs = List.of(BookDialogs.textInput("name", Text.get("admin.ranks.name"), "", NAME_MAX));
        Page back = rankId == null ? (p, n) -> AdminPages.ranks(p, kingdom) : (p, n) -> rank(p, kingdom, rankId, n);
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.ranks." + what), List.of(), inputs,
                submit(player, Text.get("admin.ranks." + what + "_yes"), inputs, (p, values) -> {
                    String name = values.get(0).strip();
                    var rank = rt().state.ranks.ladder(kingdom).stream().filter(r -> r.id().equals(rankId)).findFirst();
                    if (name.isEmpty() || org(kingdom) == null || (rankId != null && rank.isEmpty())) {
                        back.open(p, failed(Text.get("admin.create.bad_name")));
                        return;
                    }
                    String command = rankId == null ? title(kingdom) + "add " + name
                            : title(kingdom) + "rename " + FormValues.quote(rank.get().name()) + " " + name;
                    ran(p, command, back);
                }),
                BookDialogs.back(player, p -> back.open(p, null))));
    }

    private static void rankGive(ServerPlayer player, OrgId kingdom, String rankId) {
        var rank = rt().state.ranks.ladder(kingdom).stream().filter(r -> r.id().equals(rankId)).findFirst();
        List<String> ids = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        for (charter.org.MemberRecord m : rt().state.members(kingdom)) {
            ids.add(m.player().value().toString());
            shown.add(rt().describe.player(m.player()));
        }
        if (rank.isEmpty() || ids.isEmpty()) {
            rank(player, kingdom, rankId, failed(Text.get("admin.ranks.nobody")));
            return;
        }
        List<BookInput> inputs = List.of(BookDialogs.choice("player", Text.get("admin.give.player"), ids, shown));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.ranks.give"),
                List.of(BookDialogs.text(Text.get("admin.ranks.give_intro", "rank", rank.get().name()))), inputs,
                submit(player, Text.get("admin.ranks.give_yes"), inputs, (p, values) -> {
                    if (!ids.contains(values.get(0))) {
                        rank(p, kingdom, rankId, failed(Text.get("admin.menu.form_bad")));
                        return;
                    }
                    ran(p, title(kingdom) + "set " + values.get(0) + " " + FormValues.quote(rank.get().name()), (pp, n) -> rank(pp, kingdom, rankId, n));
                }),
                BookDialogs.back(player, p -> rank(p, kingdom, rankId, null))));
    }

    /** Every power a rank may hold, each a switch. */
    static void powers(ServerPlayer player, OrgId kingdom, String rankId, Result notice) {
        var rank = rt().state.ranks.ladder(kingdom).stream().filter(r -> r.id().equals(rankId)).findFirst();
        if (rank.isEmpty() || org(kingdom) == null) {
            AdminPages.ranks(player, kingdom);
            return;
        }
        Set<Power> has = Ranks.powers(rt().state, rt().clock.now(), kingdom, rankId);
        String name = FormValues.quote(rank.get().name());
        Page again = (p, n) -> powers(p, kingdom, rankId, n);
        List<BookButton> buttons = new ArrayList<>();
        for (Power power : Arrays.stream(Power.values()).filter(pw -> !Ranks.FORBIDDEN.contains(pw)).toList()) {
            boolean on = has.contains(power);
            String key = power.name().toLowerCase(Locale.ROOT);
            buttons.add(go(player, Text.get(on ? "admin.ranks.power_on" : "admin.ranks.power_off", "power", key), null,
                    p -> ran(p, title(kingdom) + "power " + name + " " + key + " " + (on ? "off" : "on"), again)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.ranks.powers_title", "rank", rank.get().name()),
                with(notice, List.of(BookDialogs.text(Text.get("admin.ranks.powers_intro")))), buttons,
                BookDialogs.back(player, p -> rank(p, kingdom, rankId, null))));
    }

    /** A Lord's own title: a seated Lord picked, the title typed (empty clears it). */
    private static void lordTitleForm(ServerPlayer player, OrgId kingdom) {
        List<String> ids = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        charter.gov.Deciders.of(rt().state, kingdom).ifPresent(office -> {
            for (charter.gov.Office.Seat seat : office.holders()) {
                ids.add(seat.player().value().toString());
                shown.add(rt().describe.player(seat.player()));
            }
        });
        if (ids.isEmpty()) {
            AdminPages.kingdom(player, kingdom, failed(Text.get("admin.unlord.none", "kingdom", org(kingdom).name())));
            return;
        }
        List<BookInput> inputs = List.of(
                BookDialogs.choice("player", Text.get("admin.leader.label"), ids, shown),
                BookDialogs.textInput("title", Text.get("admin.ranks.lordtitle_label"), "", NAME_MAX));
        BookDialogs.show(player, BookDialogs.form(Text.get("admin.ranks.lordtitle"),
                List.of(BookDialogs.text(Text.get("admin.ranks.lordtitle_intro"))), inputs,
                submit(player, Text.get("admin.ranks.lordtitle_yes"), inputs, (p, values) -> {
                    if (!ids.contains(values.get(0))) {
                        AdminPages.ranks(p, kingdom);
                        return;
                    }
                    String t = values.get(1).strip();
                    ran(p, title(kingdom) + "lordtitle " + values.get(0) + (t.isEmpty() ? "" : " " + t), (pp, n) -> AdminPages.kingdom(pp, kingdom, n));
                }),
                BookDialogs.back(player, p -> AdminPages.ranks(p, kingdom))));
    }

    // ---- the player page's new buttons ----

    static List<BookButton> playerButtons(ServerPlayer player, UUID uuid, String name, ServerPlayer online) {
        Page again = (p, n) -> AdminPages.playerPage(p, uuid, n);
        List<BookButton> out = new ArrayList<>();
        if (online != null) {
            out.add(go(player, Text.get("admin.shield.give"), null, p -> ran(p, "charter admin shield " + uuid + " give", again)));
            out.add(go(player, Text.get("admin.shield.take"), null, p -> ran(p, "charter admin shield " + uuid + " take", again)));
        }
        out.add(go(player, Text.get("admin.hints.button"), null, p -> hints(p, uuid, null)));
        out.addAll(AdminCurrencyPages.playerButtons(player, uuid));
        return out;
    }

    static void hints(ServerPlayer player, UUID uuid, Result notice) {
        String name = rt().describe.player(new PlayerId(uuid));
        String ref = FormValues.quote(name);
        Page again = (p, n) -> hints(p, uuid, n);
        List<Component> body = notice == null ? BookCommands.lines(AdminCommandRunner.run(player, "charter hints " + ref)) : List.of();
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("admin.hints.reset_all"), null, p -> AdminWorldPages.ask(p, Text.get("admin.hints.reset_all"),
                Text.get("admin.hints.reset_all_ask", "player", name), Text.get("admin.hints.reset_yes"), "charter hints reset " + ref, again)));
        List<String> ids = new ArrayList<>(charter.gov.HintBook.HINTS);
        ids.addAll(new java.util.TreeSet<>(charter.gov.HintBook.MARKS));
        for (String id : ids) {
            buttons.add(go(player, Text.get("admin.hints.reset_one", "id", id), null, p -> ran(p, "charter hints reset " + ref + " " + id, again)));
        }
        BookDialogs.show(player, BookDialogs.operatorList(Text.get("admin.hints.title", "player", name), with(notice, body), buttons,
                BookDialogs.back(player, p -> AdminPages.playerPage(p, uuid, null))));
    }
}
