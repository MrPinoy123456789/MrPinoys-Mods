package charter.mc.book;

import charter.grant.AuthorityResolver;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.GuestText;
import charter.mc.Text;
import charter.org.Guests;
import charter.org.Ranks;
import charter.org.actions.AddGuest;
import charter.org.actions.RemoveGuest;
import charter.org.actions.RenameGuestRole;
import charter.org.actions.SetGuestRoleRight;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Guests in the book, reached from My faction. Every member sees who the kingdom's guests are; whoever may manage
 * guests (the Lord, or a steward given the power) also gets Add a guest, Guest roles, and a page per guest to change
 * or take back their pass.
 *
 * <p>Adding a guest is one form of three dropdowns: who (an outsider online now), the role, and how long. A role's page
 * renames it and turns each of its four rights on or off. Nothing here decides anything: every press runs a guest
 * action through the engine, which checks the power again, and every page is rebuilt from live state.
 */
public final class GuestPages {

    private GuestPages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static PlayerId me(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    private static BookButton go(ServerPlayer player, String label, Consumer<ServerPlayer> page) {
        return BookDialogs.act(player, label, null, page);
    }

    /** The kingdom the player belongs to, or null after sending them to the newcomer home. */
    private static OrgId kingdom(ServerPlayer player) {
        Optional<OrgId> k = Ranks.kingdomOf(rt().state, me(player));
        if (k.isEmpty()) {
            NewcomerPages.home(player, null);
            return null;
        }
        return k.get();
    }

    /** Whether the player may add and remove guests now. Only decides what is shown; the engine decides the rest. */
    public static boolean manages(ServerPlayer player) {
        CharterRuntime rt = rt();
        Optional<OrgId> k = Ranks.kingdomOf(rt.state, me(player));
        return k.isPresent() && new AuthorityResolver(rt.state, rt.clock.now())
                .resolve(new Who.AsPlayer(me(player)), k.get(), Power.MANAGE_GUESTS, ScopeNeed.NONE, false).ok();
    }

    private static List<Guests.Pass> live(OrgId kingdom) {
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        return rt.state.guests.passes(kingdom).stream().filter(p -> rt.state.guests.live(rt.state, kingdom, p.guest(), now).isPresent()).toList();
    }

    private static String roleName(OrgId kingdom, String role) {
        return rt().state.guests.role(kingdom, role).map(Guests.Role::name).orElse(role);
    }

    /** The label on My faction: "Guests" or "Guests (3)". */
    public static String button(ServerPlayer player) {
        OrgId kingdom = Ranks.kingdomOf(rt().state, me(player)).orElse(null);
        int n = kingdom == null ? 0 : live(kingdom).size();
        return n == 0 ? Text.get("book.guests.title") : Text.get("book.guests.title_n", "n", n);
    }

    // ---- the list ----

    public static void list(ServerPlayer player, String notice) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        List<Guests.Pass> passes = live(kingdom);
        boolean manages = manages(player);
        List<Component> body = new ArrayList<>();
        body.add(BookDialogs.text(Text.get(passes.isEmpty() ? "book.guests.none" : "book.guests.intro")));
        List<BookButton> buttons = new ArrayList<>();
        if (manages) {
            buttons.add(go(player, Text.get("book.guests.add"), p -> add(p, null, null)).icon(BookIcons.YES));
            buttons.add(go(player, Text.get("book.guests.roles"), p -> roles(p, null)).icon(BookIcons.RANKS));
            for (Guests.Pass pass : passes) {
                PlayerId who = pass.guest();
                String label = Text.get("book.guests.entry", "player", BookDialogs.clip(rt.describe.player(who), 12),
                        "role", BookDialogs.clip(roleName(kingdom, pass.role()), 9));
                buttons.add(go(player, label, p -> guest(p, who, null)).icon(BookIcons.GUESTS));
            }
        } else if (!passes.isEmpty()) {
            List<String> lines = new ArrayList<>();
            for (Guests.Pass pass : passes.subList(0, Math.min(6, passes.size()))) {
                lines.add(Text.get("book.guests.line", "player", rt.describe.player(pass.guest()),
                        "role", roleName(kingdom, pass.role()), "left", GuestText.left(pass, now)));
            }
            if (passes.size() > 6) lines.add(Text.get("book.faction.and_more", "n", passes.size() - 6));
            body.add(Component.literal(String.join("\n", lines)));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.guests.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> MemberPages.faction(p, null))));
    }

    // ---- one guest ----

    public static void guest(ServerPlayer player, PlayerId who, String notice) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        Optional<Guests.Pass> pass = rt.state.guests.live(rt.state, kingdom, who, now);
        if (pass.isEmpty()) {
            list(player, notice != null ? notice : Text.get("book.guests.gone"));
            return;
        }
        String name = rt.describe.player(who);
        Guests.Role role = rt.state.guests.role(kingdom, pass.get().role()).orElse(null);
        List<Component> body = new ArrayList<>();
        body.add(BookDialogs.text(Text.get("book.guests.about", "player", name, "role", role == null ? pass.get().role() : role.name(),
                "rights", GuestText.rights(role == null ? java.util.Set.of() : role.rights()))));
        body.add(BookDialogs.text(GuestText.left(pass.get(), now)));
        if (Guests.paused(rt.state, kingdom, who, now)) body.add(BookDialogs.text(Text.get("book.guests.paused")));
        List<BookButton> buttons = new ArrayList<>();
        if (manages(player)) {
            buttons.add(go(player, Text.get("book.guests.change"), p -> add(p, who, null)).icon(BookIcons.RANKS));
            buttons.add(go(player, Text.get("book.guests.remove"), p -> confirmRemove(p, who)).icon(BookIcons.NO));
        }
        BookDialogs.show(player, BookDialogs.list(BookDialogs.clip(name, 32), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> list(p, null))));
    }

    private static void confirmRemove(ServerPlayer player, PlayerId who) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        String name = rt().describe.player(who);
        BookButton yes = go(player, Text.get("book.guests.remove_verb", "player", BookDialogs.clip(name, 14)), p -> {
            OrgId now = kingdom(p);
            if (now == null) return;
            BookRouter.run(p, new RemoveGuest(now, who), line -> {
                if (line != null) guest(p, who, line);
                else list(p, BookResult.ok(Text.get("book.guests.removed", "player", name)));
            });
        }).icon(BookIcons.NO);
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.guests.remove_title"),
                List.of(BookDialogs.text(Text.get("book.guests.remove_confirm", "player", name))), yes,
                BookDialogs.back(player, p -> guest(p, who, null))));
    }

    // ---- adding: who, which role, how long ----

    /** Outsiders online now: no member of the kingdom. {@code only} narrows it to one player (changing a pass). */
    private static List<ServerPlayer> outsiders(ServerPlayer player, OrgId kingdom, PlayerId only) {
        List<ServerPlayer> out = new ArrayList<>();
        var server = player.level().getServer();
        if (server == null) return out;
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            PlayerId id = new PlayerId(other.getUUID());
            if (only != null && !only.equals(id)) continue;
            if (Ranks.kingdomOf(rt().state, id).map(kingdom::equals).orElse(false)) continue;
            out.add(other);
        }
        return out;
    }

    public static void add(ServerPlayer player, PlayerId only, String notice) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        CharterRuntime rt = rt();
        BookButton back = only == null ? BookDialogs.back(player, p -> list(p, null)) : BookDialogs.back(player, p -> guest(p, only, null));
        List<String> whoIds = new ArrayList<>();
        List<String> whoShown = new ArrayList<>();
        if (only != null && outsiders(player, kingdom, only).isEmpty()) {
            // Changing the pass of a guest who is away: they are still the one choice.
            whoIds.add(only.value().toString());
            whoShown.add(BookDialogs.clip(rt.describe.player(only), 20));
        }
        for (ServerPlayer other : outsiders(player, kingdom, only)) {
            whoIds.add(other.getUUID().toString());
            whoShown.add(BookDialogs.clip(other.getPlainTextName(), 20));
        }
        if (whoIds.isEmpty()) {
            BookDialogs.show(player, BookDialogs.list(Text.get("book.guests.add"),
                    BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.guests.add_none")))), List.of(), back));
            return;
        }
        List<String> roleIds = new ArrayList<>();
        List<String> roleShown = new ArrayList<>();
        for (Guests.Role role : rt.state.guests.roles(kingdom)) {
            roleIds.add(role.id());
            roleShown.add(role.name() + ": " + GuestText.rights(role.rights()));
        }
        List<String> termIds = new ArrayList<>();
        List<String> termShown = new ArrayList<>();
        for (long term : Guests.TERMS) {
            termIds.add(Long.toString(term));
            termShown.add(GuestText.term(term));
        }
        List<BookInput> inputs = List.of(BookDialogs.choice("who", Text.get("book.guests.who"), whoIds, whoShown),
                BookDialogs.choice("role", Text.get("book.guests.role"), roleIds, roleShown),
                BookDialogs.choice("term", Text.get("book.guests.term"), termIds, termShown));
        BookButton submit = BookDialogs.submit(player, Text.get("book.guests.add_send"), null, inputs, form -> {
            ServerPlayer p = form.player();
            OrgId now = kingdom(p);
            if (now == null) return;
            Optional<List<String>> values = FormValues.split(form.raw(), 3);
            Optional<PlayerId> who = values.flatMap(v -> parse(v.get(0)));
            long term;
            try {
                term = values.isPresent() ? Long.parseLong(values.get().get(2)) : -1;
            } catch (NumberFormatException e) {
                term = -1;
            }
            if (who.isEmpty() || !Guests.TERMS.contains(term)) {
                add(p, only, Text.get("book.leader.form_bad"));
                return;
            }
            String roleId = values.get().get(1);
            String name = rt().describe.player(who.get());
            long chosen = term;
            BookRouter.run(p, new AddGuest(now, who.get(), roleId, chosen), line -> {
                if (line != null) add(p, only, line);
                else list(p, BookResult.ok(Text.get("book.guests.added", "player", name, "role", roleName(now, roleId),
                        "term", GuestText.term(chosen))));
            });
        });
        BookDialogs.show(player, BookDialogs.form(Text.get(only == null ? "book.guests.add" : "book.guests.change"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.guests.add_intro")))), inputs, submit, back));
    }

    // ---- roles: rename, and the four rights ----

    public static void roles(ServerPlayer player, String notice) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        List<BookButton> buttons = new ArrayList<>();
        for (Guests.Role role : rt().state.guests.roles(kingdom)) {
            String id = role.id();
            buttons.add(go(player, BookDialogs.clip(role.name(), 24), p -> role(p, id, null)).icon(BookIcons.RANKS));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.guests.roles"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.guests.roles_intro")))), buttons,
                BookDialogs.back(player, p -> list(p, null))));
    }

    public static void role(ServerPlayer player, String roleId, String notice) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        Optional<Guests.Role> found = rt().state.guests.role(kingdom, roleId);
        if (found.isEmpty()) {
            roles(player, Text.get("book.guests.role_gone"));
            return;
        }
        Guests.Role role = found.get();
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(go(player, Text.get("book.guests.rename"), p -> rename(p, roleId, null)).icon(BookIcons.RANKS));
        for (Guests.Right right : Guests.Right.values()) {
            boolean on = role.allows(right);
            String label = Text.get(on ? "book.guests.right_on" : "book.guests.right_off", "right", Text.get("book.guests.right." + right.key()));
            buttons.add(go(player, label, p -> toggle(p, roleId, right, !on)).icon(on ? BookIcons.YES : BookIcons.NO));
        }
        List<Component> body = List.of(BookDialogs.text(Text.get("book.guests.role_about", "role", role.name(),
                "rights", GuestText.rights(role.rights()))));
        BookDialogs.show(player, BookDialogs.list(BookDialogs.clip(role.name(), 32), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> roles(p, null))));
    }

    private static void toggle(ServerPlayer p, String roleId, Guests.Right right, boolean on) {
        OrgId kingdom = kingdom(p);
        if (kingdom == null) return;
        String what = Text.get("book.guests.right." + right.key());
        BookRouter.run(p, new SetGuestRoleRight(kingdom, roleId, right, on), line -> role(p, roleId,
                BookResult.of(line, Text.get(on ? "book.guests.right_given" : "book.guests.right_taken", "right", what))));
    }

    public static void rename(ServerPlayer player, String roleId, String notice) {
        OrgId kingdom = kingdom(player);
        if (kingdom == null) return;
        Optional<Guests.Role> found = rt().state.guests.role(kingdom, roleId);
        if (found.isEmpty()) {
            roles(player, Text.get("book.guests.role_gone"));
            return;
        }
        List<BookInput> inputs = List.of(BookDialogs.textInput("name", Text.get("book.guests.name"), found.get().name(), Ranks.MAX_NAME));
        BookButton submit = BookDialogs.submit(player, Text.get("book.guests.rename_send"), null, inputs, form -> {
            ServerPlayer p = form.player();
            OrgId now = kingdom(p);
            if (now == null) return;
            Optional<String> typed = FormValues.split(form.raw(), 1).map(v -> v.get(0)).filter(s -> !s.isBlank());
            if (typed.isEmpty()) {
                rename(p, roleId, Text.get("book.guests.no_name"));
                return;
            }
            BookRouter.run(p, new RenameGuestRole(now, roleId, typed.get()), line -> {
                if (line != null) rename(p, roleId, line);
                else role(p, roleId, BookResult.ok(Text.get("book.guests.renamed", "role", Ranks.clean(typed.get()).orElse(typed.get()))));
            });
        });
        BookDialogs.show(player, BookDialogs.form(Text.get("book.guests.rename"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.guests.name_intro")))), inputs, submit,
                BookDialogs.back(player, p -> role(p, roleId, null))));
    }

    private static Optional<PlayerId> parse(String uuid) {
        try {
            return Optional.of(new PlayerId(UUID.fromString(uuid)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
