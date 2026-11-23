package charter.mc.cmd;

import charter.engine.Action;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.gov.Office;
import charter.gov.Preset;
import charter.gov.Vote;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.MemberRecord;
import charter.org.Organization;
import charter.org.actions.ChooseMercenaryRace;
import charter.org.actions.Found;
import charter.org.actions.InviteMember;
import charter.treasury.actions.Withdraw;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The typed surface (PLAN.md §7.3). Kept to what needs a name typed; everything
 * else is a link on a page.
 *
 * <pre>
 *   /charter                                   your faction page
 *   /charter found &lt;name&gt; &lt;commune|lordship&gt;
 *   /charter invite &lt;player&gt;
 *   /charter grant &lt;player or office&gt; &lt;power&gt;
 *   /charter book                              a fresh Charter book
 *   /charter vote                              open votes you may cast
 *   /charter vault                             the treasury
 *   /charter vault deposit|withdraw &lt;currency&gt; &lt;amount&gt;
 *   /charter act &lt;token&gt;                       what every link runs
 *   /charter admin ...                         operators (AdminCommands)
 * </pre>
 */
public final class CharterCommands {

    /** The tokens behind every link on every page. */
    static final Tokens<ServerPlayer> TOKENS = new Tokens<>();

    /** The link tokens, for gametests that click a link the way a player would. */
    public static Tokens<ServerPlayer> tokens() {
        return TOKENS;
    }

    /** What a form's submit button runs: the player, and the text the client sent (see FormValues). */
    public record Form(ServerPlayer player, String raw) {
    }

    /** The tokens behind form buttons. They run {@code /charter form <token> =<values>}. */
    static final Tokens<Form> FORMS = new Tokens<>();

    /** The form tokens, for gametests that submit a form the way a player would. */
    public static Tokens<Form> forms() {
        return FORMS;
    }

    /** Issues a one-shot token for a form's submit button. */
    public static String issueForm(ServerPlayer player, String label, java.util.function.Consumer<Form> run) {
        return FORMS.issue(player.getUUID(), label, System.currentTimeMillis(), run);
    }

    /** Issues a one-shot token bound to this player, for the buttons of the Charter book. */
    public static String issue(ServerPlayer player, String label, java.util.function.Consumer<ServerPlayer> run) {
        return TOKENS.issue(player.getUUID(), label, System.currentTimeMillis(), run);
    }

    private CharterCommands() {
    }

    public static void register() {
        RankCommands.register();
        GuestCommands.register();
        ShieldCommands.register();
        RenownHookCommands.register();
        GrantAdminCommands.register();
        KeepCoreCommands.register();
        MercenaryCommands.register();
        ReloadCommands.register();
        TpaCommands.register();
        BannerCommands.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
                Commands.literal("charter")
                        .executes(CharterCommands::menu)
                        .then(Commands.literal("page").requires(Gate::devTools).executes(ctx -> page(ctx, Pages::faction)))
                        .then(Commands.literal("found").requires(Gate::founding)
                                .then(Commands.argument("name", StringArgumentType.string())
                                        .then(Commands.argument("preset", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"commune", "lordship"}, b))
                                                .executes(CharterCommands::found))))
                        .then(Commands.literal("invite")
                                .then(Commands.argument("player", StringArgumentType.string())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                                        .executes(CharterCommands::invite)))
                        .then(Commands.literal("borders").executes(CharterCommands::borders))
                        .then(Commands.literal("book").executes(CharterCommands::book))
                        .then(Commands.literal("wand").executes(CharterCommands::wand))
                        .then(charter.mc.season.SeasonCommands.player())
                        .then(charter.mc.season.crown.CrownMaceCommands.player())
                        .then(Commands.literal("nexus").then(Commands.literal("move").executes(CharterCommands::moveNexus)))
                        .then(Commands.literal("merc")
                                .then(Commands.argument("race", StringArgumentType.string())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(mercenaryRaces(), b))
                                        .executes(CharterCommands::mercenary)))
                        .then(Commands.literal("grant")
                                .then(Commands.argument("to", StringArgumentType.string())
                                        .then(Commands.argument("power", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                        Arrays.stream(Power.values()).map(p -> p.name().toLowerCase(Locale.ROOT)), b))
                                                .executes(CharterCommands::grant))))
                        .then(Commands.literal("vote").executes(ctx -> page(ctx, Pages::votes)))
                        .then(Commands.literal("vault")
                                .executes(ctx -> page(ctx, Pages::vault))
                                .then(Commands.literal("deposit").executes(CharterCommands::depositElsewhere))
                                .then(Commands.literal("withdraw").then(withdrawAmount())))
                        .then(Commands.literal("act")
                                .then(Commands.argument("token", StringArgumentType.word())
                                        .executes(CharterCommands::act)))
                        .then(Commands.literal("form")
                                .then(Commands.argument("token", StringArgumentType.word())
                                        .then(Commands.argument("values", StringArgumentType.greedyString())
                                                .executes(CharterCommands::form))))
                        .then(AdminCommands.tree())));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, Integer> withdrawAmount() {
        // Whole Sovereigns: 1 to a million (64 million Marks), so the Marks never overflow.
        return Commands.argument("amount", IntegerArgumentType.integer(1, 1_000_000)).executes(CharterCommands::withdraw);
    }

    // ---- shared ----

    interface PageFn {
        void show(ServerPlayer player, CharterRuntime rt);
    }

    /** The Charter menu: the book's screens, for a player with or without a faction. */
    private static int menu(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        charter.mc.book.CharterMenu.open(ctx.getSource().getPlayerOrException());
        return 1;
    }

    private static int page(CommandContext<CommandSourceStack> ctx, PageFn page) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return 0;
        page.show(player, CharterServer.runtime());
        return 1;
    }

    static PlayerId id(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    public static Optional<OrgId> orgOf(CharterRuntime rt, ServerPlayer player) {
        return rt.state.membership(id(player)).map(MemberRecord::org);
    }

    /**
     * Runs an action as the player and says what happened. A refusal that a vote
     * could get past comes with a link to propose it as one.
     */
    static int perform(ServerPlayer player, Action action, String doneText) {
        CharterRuntime rt = CharterServer.runtime();
        rt.state.touch(id(player), player.getPlainTextName(), rt.clock.now());
        Outcome outcome = rt.engine.run(new Actor.Player(id(player)), action);
        if (outcome instanceof Outcome.Refused(Reason reason)) {
            player.sendSystemMessage(Chat.bad(charter.mc.ActAs.refusal(reason, id(player))));
            boolean voteCould = reason.key().equals(Reason.NEEDS_VOTE.key()) || reason.key().equals(Reason.RESERVED.key());
            if (voteCould) {
                player.sendSystemMessage(Component.literal("  ").append(Chat.act(player, Text.get("link.propose"),
                        Text.get("link.propose_hover", "about", rt.describe.action(action)), p -> propose(p, action))));
            }
            return 0;
        }
        player.sendSystemMessage(Chat.good(doneText));
        return 1;
    }

    static void propose(ServerPlayer player, Action action) {
        CharterRuntime rt = CharterServer.runtime();
        Outcome outcome = rt.engine.propose(id(player), action);
        switch (outcome) {
            case Outcome.Refused(Reason reason) -> player.sendSystemMessage(Chat.bad(Chat.reason(reason)));
            case Outcome.VoteOpened(var vote) -> {
                Vote v = rt.state.vote(vote).orElseThrow();
                String text = v.open()
                        ? Text.get("vote.opened", "number", Pages.number(v), "about", rt.describe.action(action))
                        : Text.get("vote.settled_at_once", "number", Pages.number(v), "result", Pages.result(v));
                player.sendSystemMessage(Chat.good(text));
                player.sendSystemMessage(Component.literal("  ").append(Chat.run(Text.get("link.votes"), "/charter vote")));
            }
            default -> {
            }
        }
    }

    private static int act(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return 0;
        var run = TOKENS.take(StringArgumentType.getString(ctx, "token"), player.getUUID(), System.currentTimeMillis());
        if (run.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("link.expired")));
            return 0;
        }
        run.get().accept(player);
        return 1;
    }

    /** A submitted form: the token says which page asked, the text after it is what was typed or picked. */
    private static int form(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return 0;
        var run = FORMS.take(StringArgumentType.getString(ctx, "token"), player.getUUID(), System.currentTimeMillis());
        if (run.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("link.expired")));
            return 0;
        }
        // A Java dialog escapes quotes and backslashes in what it sends; the value is the plain text the player typed.
        run.get().accept(new Form(player, charter.mc.book.FormValues.unescape(StringArgumentType.getString(ctx, "values"))));
        return 1;
    }

    // ---- found, invite, grant ----

    private static int found(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "name");
        Preset preset;
        try {
            preset = Preset.valueOf(StringArgumentType.getString(ctx, "preset").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("found.bad_preset")));
            return 0;
        }
        int done = perform(player, new Found(id(player), name, preset), Text.get("found.done", "name", name.strip()));
        if (done == 1) Pages.faction(player, CharterServer.runtime());
        return done;
    }

    /** {@code /charter nexus move}: the kingdom's lodestone moves to where the Lord stands, inside the keep. */
    private static int moveNexus(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String problem = charter.mc.land.NexusMove.move(player);
        if (problem != null) {
            player.sendSystemMessage(Chat.bad(problem));
            return 0;
        }
        player.sendSystemMessage(Chat.good(Text.get("nexus_move.done")));
        return 1;
    }

    /** {@code /charter book}: one fresh Charter book, the login line's button. A short cooldown stops a spam click. */
    private static int book(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return 0;
        String result = charter.mc.book.BookMod.giveNew(player);
        boolean given = charter.mc.book.BookResult.isOk(result);
        String line = charter.mc.book.BookResult.text(result);
        player.sendSystemMessage(given ? Chat.good(line) : Chat.bad(line));
        return given ? 1 : 0;
    }

    /** {@code /charter wand}: a claiming wand, free, for anyone; a lost one is simply got again. */
    private static int wand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!CharterServer.running()) return 0;
        player.sendSystemMessage(Chat.good(charter.mc.land.ClaimWand.give(player)));
        return 1;
    }

    private static int borders(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        boolean on = charter.mc.land.Signals.toggleBorders(player.getUUID());
        player.sendSystemMessage(Chat.good(Text.get(on ? "borders.on" : "borders.off")));
        return 1;
    }

    /** The kingdoms a mercenary may take the race of. */
    private static List<String> mercenaryRaces() {
        if (!CharterServer.running()) return List.of();
        return CharterServer.runtime().state.orgs().stream()
                .filter(o -> o.isTopLevel() && o.exists() && !o.npc && !o.adminKingdom).map(Organization::raceLabel).toList();
    }

    private static int mercenary(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CharterRuntime rt = CharterServer.runtime();
        String name = StringArgumentType.getString(ctx, "race");
        Optional<Organization> org = rt.state.orgs().stream()
                .filter(o -> o.isTopLevel() && (o.raceLabel().equalsIgnoreCase(name) || o.name().equalsIgnoreCase(name))).findFirst();
        if (org.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("book.merc.unknown", "race", name)));
            return 0;
        }
        return perform(player, new ChooseMercenaryRace(id(player), org.get().id), Text.get("book.merc.done", "race", org.get().raceLabel()));
    }

    private static int invite(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CharterRuntime rt = CharterServer.runtime();
        Optional<OrgId> org = orgOf(rt, player);
        if (org.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("page.no_org")));
            return 0;
        }
        String name = StringArgumentType.getString(ctx, "player");
        Optional<PlayerId> target = player(rt, name, ctx.getSource());
        if (target.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("invite.no_player", "name", name)));
            return 0;
        }
        return perform(player, new InviteMember(org.get(), target.get()), Text.get("invite.done", "player", rt.describe.player(target.get())));
    }

    /** A player online by name or UUID, else one the rules have seen by that name or UUID, so offline players can be named. */
    static Optional<PlayerId> player(CharterRuntime rt, String name, CommandSourceStack source) {
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(name);
        if (online == null) {
            try {
                online = source.getServer().getPlayerList().getPlayer(java.util.UUID.fromString(name));
            } catch (IllegalArgumentException notAUuid) {
                // a name, then
            }
        }
        if (online != null) {
            rt.state.touch(id(online), online.getPlainTextName(), rt.clock.now());
            return Optional.of(id(online));
        }
        return rt.state.allPlayers().stream()
                .filter(p -> p.name.equalsIgnoreCase(name) || p.id.value().toString().equalsIgnoreCase(name))
                .findFirst().map(p -> p.id);
    }

    private static int grant(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CharterRuntime rt = CharterServer.runtime();
        Optional<OrgId> org = orgOf(rt, player);
        if (org.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("page.no_org")));
            return 0;
        }
        Power power;
        try {
            power = Power.valueOf(StringArgumentType.getString(ctx, "power").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("grant.bad_power")));
            return 0;
        }
        String to = StringArgumentType.getString(ctx, "to");
        Optional<Holder> holder = holder(rt, org.get(), to, ctx.getSource());
        if (holder.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("grant.no_target", "name", to)));
            return 0;
        }
        return perform(player, new charter.grant.actions.GrantPower(org.get(), power, holder.get(), GrantScope.ANY, false, 0),
                Text.get("grant.done", "to", rt.describe.holder(holder.get()), "power", charter.mc.Describe.power(power)));
    }

    /** An office of the organization by name, else a player online or known by name. */
    private static Optional<Holder> holder(CharterRuntime rt, OrgId org, String name, CommandSourceStack source) {
        Optional<Office> office = rt.state.officeNamed(org, name);
        if (office.isPresent()) return Optional.of(new Holder.OfOffice(office.get().id));
        return player(rt, name, source).map(Holder.OfPlayer::new);
    }

    // ---- the vault ----

    private static int depositElsewhere(CommandContext<CommandSourceStack> ctx) {
        ctx.getSource().sendFailure(Chat.bad(Text.get("vault.deposit_elsewhere")));
        return 0;
    }

    private static int withdraw(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        CharterRuntime rt = CharterServer.runtime();
        Optional<OrgId> org = orgOf(rt, player);
        // Typed in whole Sovereigns (owner, 2026-11-04); the treasury is asked in Marks.
        long amount = charter.api.Coin.marks(IntegerArgumentType.getInteger(ctx, "amount"));
        if (org.isEmpty()) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("page.no_org")));
            return 0;
        }
        if (!charter.mc.Treasury.available(rt)) {
            ctx.getSource().sendFailure(Chat.bad(Text.get("vault.no_currency")));
            return 0;
        }
        // The coin reaches the player through the WithdrawnMarks event (Notices), the same way a vote's payout does.
        return perform(player, new Withdraw(org.get(), amount, id(player)), Text.get("vault.withdrawn", "amount", charter.api.Coin.words(amount)));
    }
}
