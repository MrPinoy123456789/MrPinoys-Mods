package charter.mc.duel;

import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookIcons;
import charter.mc.book.BookInput;
import charter.mc.book.FormValues;
import charter.mc.cmd.Resolve;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The duel record for everyone to read: in the Charter book (a Duels button on the Chronicle page), which Bedrock gets as
 * native forms, and in chat.
 *
 * <pre>
 *   /charter duel log [player]         the tally and the last five duels
 *   /charter duel terms [player]       standing terms (everyone's, or one player's)
 *   /charter admin duel strike &lt;id&gt;    staff take a term off the record (siege log, Discord edited)
 * </pre>
 *
 * Every line with a player's terms is plain text, never a click or a hover. Buttons stay under 40 characters.
 */
public final class DuelPages {

    static final int SHOWN = 10;
    private static boolean registered;

    private DuelPages() {
    }

    static void register() {
        if (registered) return;
        registered = true;
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            dispatcher.register(Commands.literal("charter").then(Commands.literal("duel")
                    .then(Commands.literal("log").executes(c -> log(c, null))
                            .then(Commands.argument("player", StringArgumentType.string()).executes(c -> log(c, StringArgumentType.getString(c, "player")))))
                    .then(Commands.literal("terms").executes(c -> terms(c, null))
                            .then(Commands.argument("player", StringArgumentType.string()).executes(c -> terms(c, StringArgumentType.getString(c, "player")))))));
            dispatcher.register(Commands.literal("charter").then(Commands.literal("admin").requires(charter.mc.CharterPerms::admin)
                    .then(Commands.literal("duel").then(Commands.literal("strike")
                            .then(Commands.argument("id", StringArgumentType.word()).suggests(DuelPages::recentIds).executes(DuelPages::strike)))
                            .then(Commands.literal("reverse")
                                    .then(Commands.argument("id", StringArgumentType.word()).suggests(DuelPages::recentIds).executes(DuelPages::reverse)
                                            .then(Commands.literal("done").executes(DuelPages::reverseDone)))))));
        });
    }

    /** The Duels button for the Chronicle page. */
    public static BookButton button(ServerPlayer player, Consumer<ServerPlayer> back) {
        return BookDialogs.act(player, Text.get("duel.book.button"), null, p -> home(p, back)).icon(BookIcons.WAR);
    }

    static void home(ServerPlayer player, Consumer<ServerPlayer> back) {
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("duel.book.recent"), null, p -> recent(p, back)).icon(BookIcons.WAR));
        buttons.add(BookDialogs.act(player, Text.get("duel.book.lookup"), null, p -> lookupForm(p, back)).icon(BookIcons.FACTION));
        buttons.add(BookDialogs.act(player, Text.get("duel.book.terms"), null, p -> termsPage(p, back)).icon(BookIcons.STAND));
        int[] t = tally(player.getUUID());
        BookDialogs.show(player, BookDialogs.list(Text.get("duel.book.title"),
                List.of(BookDialogs.text(Text.get("duel.book.mine", "w", t[0], "l", t[1], "d", t[2]) + backed(t))), buttons,
                BookDialogs.back(player, back)));
    }

    static int[] tally(UUID player) {
        return Duels.record == null ? new int[4] : Duels.record.tallyOf(player);
    }

    /** ", 2 backed down", only when above zero. */
    static String backed(int[] t) {
        return t.length > 3 && t[3] > 0 ? Text.get("duel.book.backed_count", "n", t[3]) : "";
    }

    static List<DuelRecord.Result> recentList(int n) {
        return Duels.record == null ? List.of() : Duels.record.recent(n);
    }

    static void recent(ServerPlayer player, Consumer<ServerPlayer> back) {
        List<BookButton> buttons = new ArrayList<>();
        for (DuelRecord.Result r : recentList(SHOWN)) buttons.add(resultButton(player, r, p -> recent(p, back)));
        BookDialogs.show(player, BookDialogs.list(Text.get("duel.book.recent"), List.of(), buttons, BookDialogs.back(player, p -> home(p, back))));
    }

    static void lookupForm(ServerPlayer player, Consumer<ServerPlayer> back) {
        List<BookInput> inputs = List.of(BookDialogs.textInput("player", Text.get("duel.book.lookup_name"), "", 16));
        BookDialogs.show(player, BookDialogs.form(Text.get("duel.book.lookup"), List.of(), inputs,
                BookDialogs.submit(player, Text.get("duel.book.lookup_go"), null, inputs, form -> {
                    String name = FormValues.split(form.raw(), 1).map(v -> v.get(0).strip()).orElse("");
                    var who = CharterServer.running() ? Resolve.player(form.player().level().getServer(), CharterServer.runtime(), name)
                            : java.util.Optional.<Resolve.Who>empty();
                    if (who.isEmpty()) {
                        home(form.player(), back);
                        charter.mc.book.Cues.actionBar(form.player(), Text.get("duel.book.nobody"), ChatFormatting.RED);
                        return;
                    }
                    playerPage(form.player(), who.get().id().value(), who.get().name(), back);
                }), BookDialogs.back(player, p -> home(p, back))));
    }

    static void playerPage(ServerPlayer player, UUID who, String name, Consumer<ServerPlayer> back) {
        int[] t = tally(who);
        List<BookButton> buttons = new ArrayList<>();
        if (Duels.record != null) {
            for (DuelRecord.Result r : Duels.record.of(who, SHOWN)) buttons.add(resultButton(player, r, p -> playerPage(p, who, name, back)));
        }
        BookDialogs.show(player, BookDialogs.list(name,
                List.of(BookDialogs.text(Text.get("duel.book.tally", "w", t[0], "l", t[1], "d", t[2]) + backed(t))), buttons,
                BookDialogs.back(player, p -> home(p, back))));
    }

    static void termsPage(ServerPlayer player, Consumer<ServerPlayer> back) {
        List<BookButton> buttons = new ArrayList<>();
        if (Duels.record != null) {
            for (DuelRecord.Result r : Duels.record.terms()) {
                if (buttons.size() >= 30) break;
                buttons.add(BookDialogs.act(player, termLabel(r), null, p -> detail(p, r, q -> termsPage(q, back))));
            }
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("duel.book.terms"), List.of(), buttons, BookDialogs.back(player, p -> home(p, back))));
    }

    static BookButton resultButton(ServerPlayer player, DuelRecord.Result r, Consumer<ServerPlayer> back) {
        return BookDialogs.act(player, BookDialogs.clip(shortLine(r), 24), null, p -> detail(p, r, back));
    }

    /** "Wing beat Moss, 10 Sov, 3 Nov" or "Wing and Moss drew, 3 Nov". */
    static String shortLine(DuelRecord.Result r) {
        String day = DuelText.day(r.at);
        if (r.reversed) return Text.get("duel.book.reversed", "red", r.redName, "blue", r.blueName, "day", day);
        if (r.backedDown()) return Text.get("duel.book.backed", "player", r.backerName(), "day", day);
        if (r.draw()) return Text.get("duel.book.drew", "red", r.redName, "blue", r.blueName, "day", day);
        String stake = r.pot() > 0 ? Text.get("duel.book.sov", "n", r.pot()) : Text.get("duel.book.friendly");
        return Text.get("duel.book.beat", "winner", r.winnerName(), "loser", r.loserName(), "stake", stake, "day", day);
    }

    /** "Moss owes Wing, ends 22 Nov" or "... ended 22 Nov" / "... struck". */
    static String termLabel(DuelRecord.Result r) {
        String key = r.term == DuelRecord.TermState.STANDING ? "duel.book.owes" : r.term == DuelRecord.TermState.ENDED ? "duel.book.owed" : "duel.book.struck";
        long when = r.term == DuelRecord.TermState.STANDING ? r.termUntil : r.termEndedAt;
        return BookDialogs.clip(Text.get(key, "loser", r.loserName(), "winner", r.winnerName(), "day", DuelText.day(when)), 24);
    }

    /** One duel: how it ended, the stakes, both sides' terms, and where the loser's terms stand. */
    static void detail(ServerPlayer player, DuelRecord.Result r, Consumer<ServerPlayer> back) {
        BookDialogs.show(player, BookDialogs.list(shortLine(r), lines(r).stream().map(BookDialogs::text).toList(), List.of(),
                BookDialogs.back(player, back)));
    }

    /** Three lines at most (the screen rule): how it ended with the stakes, the loser's terms and where they stand, the id. */
    static List<String> lines(DuelRecord.Result r) {
        List<String> out = new ArrayList<>();
        String how = r.backedDown()
                ? Text.get("duel.how.backdown", "player", r.backerName(), "reason", r.backReason, "other", r.otherName())
                : Text.get("duel.how." + r.how, "winner", r.winnerName(), "loser", r.loserName(), "red", r.redName, "blue", r.blueName);
        out.add(how + " " + Text.get(r.backedDown() ? "duel.book.returned" : "duel.book.stakes", "red", r.redName,
                "rs", Duels.stakeWords(r.redStake), "blue", r.blueName, "bs", Duels.stakeWords(r.blueStake)));
        if (r.term != null) {
            String state = switch (r.term) {
                case STANDING -> r.oneOff() ? Text.get("duel.book.state_once") : Text.get("duel.book.state_standing", "day", DuelText.day(r.termUntil));
                case ENDED -> Text.get("duel.book.state_ended", "day", DuelText.day(r.termEndedAt));
                case STRUCK -> Text.get("duel.book.state_struck", "day", DuelText.day(r.termEndedAt));
            };
            String who = r.loserLord ? Text.get("duel.book.as_lord", "player", r.loserName(), "kingdom", r.loserLordOf) : r.loserName();
            // Struck or reversed, the words are gone from every page; only the server's record keeps them for staff.
            String shown = r.term == DuelRecord.TermState.STRUCK || r.reversed ? Text.get("duel.book.struck_text") : DuelText.quoted(r.loserTerms());
            out.add(Text.get(r.oneOff() ? "duel.book.owes_line_once" : "duel.book.owes_line", "loser", who, "winner", r.winnerName(), "days", r.loserDays(), "state", state)
                    .replace("{terms}", shown));
        }
        out.add(Text.get("duel.book.id", "id", r.id, "day", DuelText.day(r.at)));
        return out;
    }

    // ---- chat ----

    private static int log(CommandContext<CommandSourceStack> ctx, String name) {
        if (!CharterServer.running() || Duels.record == null) return 0;
        var src = ctx.getSource();
        UUID who;
        String shown;
        if (name == null) {
            if (src.getPlayer() == null) return 0;
            who = src.getPlayer().getUUID();
            shown = src.getPlayer().getPlainTextName();
        } else {
            var found = Resolve.player(src.getServer(), CharterServer.runtime(), name);
            if (found.isEmpty()) {
                src.sendFailure(Component.literal(Text.get("duel.book.nobody")).withStyle(ChatFormatting.RED));
                return 0;
            }
            who = found.get().id().value();
            shown = found.get().name();
        }
        int[] t = tally(who);
        src.sendSystemMessage(Component.literal(Text.get("duel.chat.tally", "player", shown, "w", t[0], "l", t[1], "d", t[2]) + backed(t))
                .withStyle(ChatFormatting.GOLD));
        for (DuelRecord.Result r : Duels.record.of(who, 5)) src.sendSystemMessage(Component.literal(shortLine(r)).withStyle(ChatFormatting.GRAY));
        return 1;
    }

    /** One standing term in /charter duel terms: "Moss owes Wing until 22 Nov: ..." or, one off, "Moss owes Wing, one off: ...". */
    static String chatTerm(DuelRecord.Result r) {
        return Text.get(r.oneOff() ? "duel.chat.term_once" : "duel.chat.term", "loser", r.loserName(), "winner", r.winnerName(),
                "day", DuelText.day(r.termUntil), "id", r.id).replace("{terms}", DuelText.quoted(r.loserTerms()));
    }

    private static int terms(CommandContext<CommandSourceStack> ctx, String name) {
        if (!CharterServer.running() || Duels.record == null) return 0;
        var src = ctx.getSource();
        UUID only = null;
        if (name != null) {
            var found = Resolve.player(src.getServer(), CharterServer.runtime(), name);
            if (found.isEmpty()) {
                src.sendFailure(Component.literal(Text.get("duel.book.nobody")).withStyle(ChatFormatting.RED));
                return 0;
            }
            only = found.get().id().value();
        }
        int n = 0;
        for (DuelRecord.Result r : Duels.record.terms()) {
            if (r.term != DuelRecord.TermState.STANDING || (only != null && !r.involves(only))) continue;
            src.sendSystemMessage(Component.literal(chatTerm(r)).withStyle(ChatFormatting.YELLOW));
            if (++n >= 10) break;
        }
        if (n == 0) src.sendSystemMessage(Component.literal(Text.get("duel.chat.no_terms")).withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static int strike(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running() || Duels.record == null) return 0;
        var src = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        String result = strike(id, src.getTextName());
        if (result == null) {
            src.sendFailure(Component.literal(Text.get("duel.strike.none", "id", id)).withStyle(ChatFormatting.RED));
            return 0;
        }
        var rt = CharterServer.runtime();
        rt.siegeLog.admin(rt.clock.now(), src.getTextName(), ctx.getInput());
        src.sendSuccess(() -> Component.literal(result).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** Recent duel ids, each with who fought, for tab completion. */
    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> recentIds(
            CommandContext<CommandSourceStack> ctx, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        if (Duels.record != null) {
            for (DuelRecord.Result r : Duels.record.recent(20)) {
                if (r.id.startsWith(b.getRemaining())) b.suggest(r.id, Component.literal(shortLine(r)));
            }
        }
        return b.buildFuture();
    }

    private static int reverse(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running() || Duels.record == null) return 0;
        var src = ctx.getSource();
        var result = reverse(StringArgumentType.getString(ctx, "id"), src.getTextName());
        if (!result.done()) {
            src.sendFailure(Component.literal(result.line()).withStyle(ChatFormatting.RED));
            return 0;
        }
        var rt = CharterServer.runtime();
        rt.siegeLog.admin(rt.clock.now(), src.getTextName(), ctx.getInput());
        src.sendSuccess(() -> Component.literal(result.line()).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** Staff checked both banks after an interrupted reverse and settled it by hand: mark it reversed, move no coin. */
    private static int reverseDone(CommandContext<CommandSourceStack> ctx) {
        if (!CharterServer.running() || Duels.record == null) return 0;
        var src = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!finish(id, src.getTextName())) {
            src.sendFailure(Component.literal(Text.get("duel.reverse.not_interrupted")).withStyle(ChatFormatting.RED));
            return 0;
        }
        var rt = CharterServer.runtime();
        rt.siegeLog.admin(rt.clock.now(), src.getTextName(), ctx.getInput());
        src.sendSuccess(() -> Component.literal(Text.get("duel.reverse.finished", "id", id)).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    /** Marks an interrupted reverse done after staff settled it by hand; no coin moves. False when none was. Public for tests. */
    public static boolean finish(String id, String by) {
        DuelRecord.Result r = Duels.record == null ? null : Duels.record.byId(id);
        if (r == null || !r.reversing) return false;
        var rt = CharterServer.runtime();
        r.reversing = false;
        r.reversed = true;
        r.reversedAt = rt.clock.now();
        r.reversedBy = by;
        if (r.term == DuelRecord.TermState.STANDING) {
            r.term = DuelRecord.TermState.STRUCK;
            r.termEndedAt = r.reversedAt;
        }
        if (r.listed() && !r.messageId.isEmpty()) Duels.record.pending(r, true);
        Duels.record.unTally(r);
        Duels.record.saveNow();
        return true;
    }

    /** As a crash between the marker and the end of a reverse leaves it, for tests. */
    public static void testInterrupt(String id) {
        DuelRecord.Result r = Duels.record == null ? null : Duels.record.byId(id);
        if (r != null) r.reversing = true;
    }

    /** What a reverse did: whether it was done, and the line for staff. */
    public record Reversed(boolean done, String line) {
    }

    /**
     * Staff reverse a duel's coin (owner, 2026-11-15: "staff can reverse"), for the rare case two genuine drops gave the
     * win to whoever dropped first. Only a win has anything to reverse, and only once. Never mints: the loser's stake is
     * taken back from the winner's bank first, the bank is flushed, and only then is it paid to the loser. A winner who
     * no longer has it stops the reverse with the amount missing and nothing moved; staff decide from there. The record
     * says "reversed by staff", the duel leaves both tallies, any term the loser owed is struck, the stakes list is
     * edited, and both players are told if online. Works with either player offline. Public for tests.
     */
    public static Reversed reverse(String id, String by) {
        DuelRecord.Result r = Duels.record == null ? null : Duels.record.byId(id);
        if (r == null) return new Reversed(false, Text.get("duel.reverse.none", "id", id));
        if (r.reversed) return new Reversed(false, Text.get("duel.reverse.again", "id", r.id));
        // Text review, 6: a reverse the server stopped in the middle is never run again by itself.
        if (r.reversing) return new Reversed(false, Text.get("duel.reverse.interrupted", "id", r.id));
        if (r.draw()) return new Reversed(false, Text.get("duel.reverse.nothing", "id", r.id));
        var rt = CharterServer.runtime();
        var port = rt.state.payment;
        UUID winner = r.winner;
        UUID loser = r.loser();
        int loserStake = winner.equals(r.red) ? r.blueStake : r.redStake;
        long marks = charter.api.Coin.marks(loserStake);
        String reason = "duel reversed by staff, duel " + r.id;
        if (marks > 0) {
            long has = port.balanceOfPlayer(winner);
            if (has < marks) {
                return new Reversed(false, Text.get("duel.reverse.short", "winner", r.winnerName(), "missing",
                        Duels.stakeWords((int) Math.max(1, (marks - has + 63) / 64)), "id", r.id));
            }
            // The marker is saved before any coin moves: after a crash the reverse is refused, never run twice.
            r.reversing = true;
            if (!Duels.record.saveNow()) {
                r.reversing = false;
                return new Reversed(false, Text.get("duel.reverse.bank", "id", r.id));
            }
            if (!port.chargePlayer(winner, marks, reason)) {
                r.reversing = false;
                Duels.record.saveNow();
                return new Reversed(false, Text.get("duel.reverse.short", "winner", r.winnerName(), "missing", Duels.stakeWords(loserStake), "id", r.id));
            }
            if (!port.flushOk()) {
                port.creditPlayer(winner, marks, reason + ", undone");
                port.flushOk();
                r.reversing = false;
                Duels.record.saveNow();
                return new Reversed(false, Text.get("duel.reverse.bank", "id", r.id));
            }
            if (!port.creditPlayer(loser, marks, reason) || !port.flushOk()) {
                // The winner was charged; the loser not surely paid. The marker stays so staff look before anything else.
                return new Reversed(false, Text.get("duel.reverse.stuck", "id", r.id, "loser", r.loserName(), "stake", Duels.stakeWords(loserStake)));
            }
        }
        r.reversing = false;
        long now = rt.clock.now();
        r.reversed = true;
        r.reversedAt = now;
        r.reversedBy = by;
        if (r.term == DuelRecord.TermState.STANDING) {
            r.term = DuelRecord.TermState.STRUCK;
            r.termEndedAt = now;
            r.struckBy = by;
        }
        if (r.listed() && !r.messageId.isEmpty()) Duels.record.pending(r, true);
        Duels.record.unTally(r);
        Duels.record.saveNow();
        var server = CharterServer.server();
        for (UUID who : new UUID[] {winner, loser}) {
            ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(who);
            if (p != null) p.sendSystemMessage(Component.literal(Text.get(who.equals(winner) ? "duel.reverse.told_winner" : "duel.reverse.told_loser",
                    "stake", Duels.stakeWords(loserStake), "other", who.equals(winner) ? r.loserName() : r.winnerName())).withStyle(ChatFormatting.YELLOW));
        }
        return new Reversed(true, Text.get("duel.reverse.done", "winner", r.winnerName(), "loser", r.loserName(), "stake", Duels.stakeWords(loserStake),
                "id", r.id));
    }

    /** Strikes the terms of duel {@code id}: the line to tell staff, or null when there are none to strike. Public for tests. */
    public static String strike(String id, String by) {
        DuelRecord.Result r = Duels.record == null ? null : Duels.record.byId(id);
        if (r == null || r.term == null || r.term == DuelRecord.TermState.STRUCK) return null;
        r.term = DuelRecord.TermState.STRUCK;
        r.termEndedAt = CharterServer.runtime().clock.now();
        r.struckBy = by;
        if (r.listed() && !r.messageId.isEmpty()) Duels.record.pending(r, true);
        Duels.record.save();
        return Text.get("duel.strike.done", "loser", r.loserName(), "winner", r.winnerName(), "id", r.id);
    }
}
