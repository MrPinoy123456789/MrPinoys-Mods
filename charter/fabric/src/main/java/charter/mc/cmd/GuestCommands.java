package charter.mc.cmd;

import charter.engine.Action;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.GuestText;
import charter.mc.Text;
import charter.org.Guests;
import charter.org.Organization;
import charter.org.actions.AddGuest;
import charter.org.actions.RemoveGuest;
import charter.time.Durations;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Guests for operators: the same guest actions the book runs, for any kingdom, recorded in the admin log.
 *
 * <pre>
 *   /charter admin guests &lt;kingdom&gt; [list]                          every guest, their role and time left
 *   /charter admin guests &lt;kingdom&gt; add &lt;player&gt; &lt;role&gt; [hour|day|week|forever]   (forever when left out)
 *   /charter admin guests &lt;kingdom&gt; remove &lt;player&gt;
 * </pre>
 */
public final class GuestCommands {

    /** The words for how long a pass lasts. */
    static final Map<String, Long> TERMS = Map.of("hour", Durations.hours(1), "day", Durations.days(1),
            "week", Durations.days(7), "forever", 0L);

    private GuestCommands() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(Commands.literal("charter").then(Commands.literal("admin")
                        .requires(charter.mc.CharterPerms::admin)
                        .then(Commands.literal("guests")
                                .then(Commands.argument("kingdom", StringArgumentType.string())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(kingdoms(), b))
                                        .executes(GuestCommands::list)
                                        .then(Commands.literal("list").executes(GuestCommands::list))
                                        .then(Commands.literal("add")
                                                .then(Commands.argument("player", StringArgumentType.string())
                                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                                        .then(Commands.argument("role", StringArgumentType.string())
                                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(roleNames(c), b))
                                                                .executes(c -> add(c, "forever"))
                                                                .then(Commands.argument("term", StringArgumentType.word())
                                                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(TERMS.keySet(), b))
                                                                        .executes(c -> add(c, str(c, "term")))))))
                                        .then(Commands.literal("remove")
                                                .then(Commands.argument("player", StringArgumentType.string())
                                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(guestNames(c), b))
                                                        .executes(GuestCommands::remove))))))));
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static String str(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private static Optional<OrgId> kingdom(CommandContext<CommandSourceStack> c) {
        if (!CharterServer.running()) return Optional.empty();
        String name = str(c, "kingdom");
        return rt().state.orgs().stream().filter(o -> o.isTopLevel() && !o.npc && o.name().equalsIgnoreCase(name)).map(o -> o.id).findFirst();
    }

    private static List<String> kingdoms() {
        if (!CharterServer.running()) return List.of();
        return rt().state.orgs().stream().filter(o -> o.isTopLevel() && !o.npc).map(Organization::name)
                .map(StringArgumentType::escapeIfRequired).toList();
    }

    private static List<String> roleNames(CommandContext<CommandSourceStack> c) {
        try {
            return kingdom(c).map(k -> rt().state.guests.roles(k).stream().map(r -> StringArgumentType.escapeIfRequired(r.name())).toList())
                    .orElse(List.of());
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static List<String> guestNames(CommandContext<CommandSourceStack> c) {
        try {
            return kingdom(c).map(k -> rt().state.guests.passes(k).stream()
                    .map(p -> StringArgumentType.escapeIfRequired(rt().describe.player(p.guest()))).toList()).orElse(List.of());
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static Optional<PlayerId> player(CommandContext<CommandSourceStack> c) {
        String name = str(c, "player");
        ServerPlayer online = c.getSource().getServer().getPlayerList().getPlayer(name);
        if (online != null) return Optional.of(new PlayerId(online.getUUID()));
        try {
            return Optional.of(new PlayerId(java.util.UUID.fromString(name)));
        } catch (IllegalArgumentException notUuid) {
            return rt().state.allPlayers().stream().filter(p -> p.name.equalsIgnoreCase(name)).map(p -> p.id).findFirst();
        }
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        if (!CharterServer.running()) return fail(c, Text.get("book.not_running"));
        Optional<OrgId> kingdom = kingdom(c);
        if (kingdom.isEmpty()) return fail(c, Text.get("land.admin.no_faction", "name", str(c, "kingdom")));
        CharterRuntime rt = rt();
        OrgId k = kingdom.get();
        long now = rt.clock.now();
        c.getSource().sendSuccess(() -> Chat.header(Text.get("guest.cmd.head", "kingdom", rt.describe.org(k))), false);
        List<Guests.Pass> passes = rt.state.guests.passes(k);
        if (passes.isEmpty()) c.getSource().sendSuccess(() -> Chat.line(Text.get("guest.cmd.none")), false);
        for (Guests.Pass p : passes) {
            String role = rt.state.guests.role(k, p.role()).map(Guests.Role::name).orElse(p.role());
            String state = p.expired(now) ? Text.get("guest.cmd.ran_out")
                    : Guests.paused(rt.state, k, p.guest(), now) ? Text.get("guest.cmd.on_hold") : GuestText.left(p, now);
            String line = Text.get("guest.cmd.line", "player", rt.describe.player(p.guest()), "role", role, "state", state);
            c.getSource().sendSuccess(() -> Chat.line(line), false);
        }
        for (Guests.Role r : rt.state.guests.roles(k)) {
            String line = Text.get("guest.cmd.role", "role", r.name(), "rights", GuestText.rights(r.rights()));
            c.getSource().sendSuccess(() -> Chat.line(line), false);
        }
        return 1;
    }

    private static int add(CommandContext<CommandSourceStack> c, String termWord) {
        if (!CharterServer.running()) return fail(c, Text.get("book.not_running"));
        Optional<OrgId> kingdom = kingdom(c);
        if (kingdom.isEmpty()) return fail(c, Text.get("land.admin.no_faction", "name", str(c, "kingdom")));
        Optional<PlayerId> who = player(c);
        if (who.isEmpty()) return fail(c, Text.get("land.admin.no_player", "name", str(c, "player")));
        Long term = TERMS.get(termWord.toLowerCase(java.util.Locale.ROOT));
        if (term == null) return fail(c, Text.get("guest.cmd.bad_term"));
        OrgId k = kingdom.get();
        String roleId = rt().state.guests.find(k, str(c, "role")).map(Guests.Role::id).orElse(str(c, "role"));
        return run(c, new AddGuest(k, who.get(), roleId, term), () -> Text.get("guest.cmd.added", "player", rt().describe.player(who.get()),
                "role", rt().state.guests.role(k, roleId).map(Guests.Role::name).orElse(roleId), "kingdom", rt().describe.org(k),
                "term", GuestText.term(term)));
    }

    private static int remove(CommandContext<CommandSourceStack> c) {
        if (!CharterServer.running()) return fail(c, Text.get("book.not_running"));
        Optional<OrgId> kingdom = kingdom(c);
        if (kingdom.isEmpty()) return fail(c, Text.get("land.admin.no_faction", "name", str(c, "kingdom")));
        Optional<PlayerId> who = player(c);
        if (who.isEmpty()) return fail(c, Text.get("land.admin.no_player", "name", str(c, "player")));
        OrgId k = kingdom.get();
        return run(c, new RemoveGuest(k, who.get()), () -> Text.get("guest.cmd.removed", "player", rt().describe.player(who.get()),
                "kingdom", rt().describe.org(k)));
    }

    private static int run(CommandContext<CommandSourceStack> c, Action action, java.util.function.Supplier<String> done) {
        Outcome outcome = rt().engine.run(new Actor.Admin(c.getSource().getTextName()), action);
        if (outcome instanceof Outcome.Refused(Reason reason)) return fail(c, Chat.reason(reason));
        rt().siegeLog.admin(rt().clock.now(), c.getSource().getTextName(), c.getInput());
        String text = done.get();
        c.getSource().sendSuccess(() -> Chat.good(text), true);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> c, String text) {
        c.getSource().sendFailure(Chat.bad(text));
        return 0;
    }
}
