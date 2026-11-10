package charter.mc.book;

import charter.api.Coin;
import charter.bounty.Bounties;
import charter.bounty.Bounty;
import charter.bounty.actions.PostBounty;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.bounty.BountyBoard;
import charter.mc.cmd.Chat;
import charter.mc.cmd.Resolve;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * The bounty menu, opened from a Bounty Board at spawn (and, later, from the Charter book). Wanted lists every open
 * bounty; a bounty's page hands out a Hunter's Compass; Post a bounty picks a player, shows the most and the fee, takes
 * an amount and asks before anything is paid. Every press goes through the same rules as {@code /bounty}: the Hunter's
 * Compass as {@code /bounty track}, the post as {@code PostBounty}. Every page rebuilds from live state.
 */
public final class BountyPages {

    private static final int ROW_NAME = 14;
    /** The choice that means "the name typed below" on the pick form. */
    static final String TYPED = "typed";

    private BountyPages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static PlayerId me(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    private static String title() {
        return Text.get("bounty.menu.title");
    }

    // ---- Wanted ----

    public static void board(ServerPlayer player, String notice) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = rt();
        if (!rt.knobs.bountyEnabled) {
            BookDialogs.show(player, BookDialogs.notice(title(), List.of(BookDialogs.text(Text.get("bounty.shut"))), BookDialogs.close()));
            return;
        }
        List<BookButton> buttons = new ArrayList<>();
        for (Bounty b : rt.state.bounties.open) {
            PlayerId target = b.target;
            String label = BookDialogs.clip(Text.get("bounty.menu.row", "player", BookDialogs.clip(rt.describe.player(target), ROW_NAME),
                    "amount", Coin.words(b.marks)), BookScreen.MAX_LABEL);
            buttons.add(BookDialogs.act(player, label, null, p -> wanted(p, target, null)).icon(BookIcons.WAR));
        }
        buttons.add(BookDialogs.act(player, Text.get("bounty.menu.post"), null, p -> pick(p, null)).icon(BookIcons.LEADER));
        List<Component> body = new ArrayList<>();
        body.add(BookDialogs.text(Text.get(rt.state.bounties.open.isEmpty() ? "bounty.menu.empty" : "bounty.menu.intro",
                "count", rt.state.bounties.open.size())));
        BookDialogs.show(player, BookDialogs.list(title(), BookDialogs.withNotice(notice, body), buttons, BookDialogs.close()));
    }

    /** One bounty: who, how much, how long, and the compass. */
    static void wanted(ServerPlayer player, PlayerId target, String notice) {
        CharterRuntime rt = rt();
        Bounty b = rt.state.bounties.on(target).orElse(null);
        if (b == null || !rt.knobs.bountyEnabled) {
            board(player, Text.get("bounty.menu.gone"));
            return;
        }
        long now = rt.clock.now();
        String name = rt.describe.player(target);
        List<Component> body = List.of(
                BookDialogs.text(Text.get("bounty.menu.line", "player", name, "amount", Coin.words(b.marks))),
                BookDialogs.text(Text.get("bounty.menu.time", "left", Chat.duration(Bounties.surviveLeft(b, rt.knobs)),
                        "days", Chat.duration(Bounties.windowLeft(b, rt.knobs, now)))));
        List<BookButton> buttons = new ArrayList<>();
        if (!target.equals(me(player))) {
            buttons.add(BookDialogs.act(player, Text.get("bounty.menu.compass"), null, p -> compass(p, target)).icon(BookIcons.SPAWN));
        }
        BookDialogs.show(player, BookDialogs.list(name, BookDialogs.withNotice(notice, body), buttons, BookDialogs.back(player, p -> board(p, null))));
    }

    /** The compass, exactly as /bounty track gives it. */
    static void compass(ServerPlayer player, PlayerId target) {
        CharterRuntime rt = rt();
        if (!rt.knobs.bountyEnabled || rt.state.bounties.on(target).isEmpty()) {
            board(player, Text.get("bounty.menu.gone"));
            return;
        }
        if (target.equals(me(player))) {
            wanted(player, target, Text.get("bounty.track.self"));
            return;
        }
        String name = rt.describe.player(target);
        var stack = BountyBoard.compass(target, name);
        BountyBoard.point(player.level().getServer(), rt, player, stack, target);
        BookMod.giveOrDrop(player, stack);
        Cues.click(player);
        wanted(player, target, BookResult.ok(Text.get("bounty.track.given", "player", name)));
    }

    // ---- posting ----

    /** Step one: whose head. Online players to pick from, or a name typed in. */
    static void pick(ServerPlayer player, String notice) {
        CharterRuntime rt = rt();
        if (!rt.knobs.bountyEnabled) {
            board(player, null);
            return;
        }
        List<String> ids = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        for (ServerPlayer p : player.level().getServer().getPlayerList().getPlayers()) {
            if (p == player) continue;
            ids.add(p.getUUID().toString());
            shown.add(p.getPlainTextName());
        }
        ids.add(TYPED);
        shown.add(Text.get("bounty.menu.form_typed"));
        List<BookInput> inputs = List.of(
                BookDialogs.choice("target", Text.get("bounty.menu.form_target"), ids, shown),
                BookDialogs.textInput("name", Text.get("bounty.menu.form_name"), "", 16));
        BookDialogs.show(player, BookDialogs.form(Text.get("bounty.menu.post"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("bounty.menu.form_intro", "fee", rt.knobs.bountyFeePercent)))),
                inputs,
                BookDialogs.submit(player, Text.get("bounty.menu.form_next"), null, inputs, form -> picked(form.player(), form.raw())),
                BookDialogs.back(player, p -> board(p, null))));
    }

    private static void picked(ServerPlayer player, String raw) {
        CharterRuntime rt = rt();
        var values = FormValues.split(raw, 2).orElse(null);
        if (values == null) {
            pick(player, Text.get("bounty.menu.form_bad"));
            return;
        }
        String wanted = TYPED.equals(values.get(0)) ? values.get(1).strip() : values.get(0);
        Resolve.Who who = Resolve.player(player.level().getServer(), rt, wanted).orElse(null);
        if (who == null) {
            pick(player, Text.get("bounty.menu.form_unknown"));
            return;
        }
        amount(player, who.id(), null);
    }

    /** Step two: how much, with the most this target can carry and the fee. */
    static void amount(ServerPlayer player, PlayerId target, String notice) {
        CharterRuntime rt = rt();
        String name = rt.describe.player(target);
        long most = Bounties.most(rt.state, rt.knobs, target);
        if (most < Math.max(1, rt.knobs.bountyMinMarks)) {
            pick(player, Text.get("bounty.preview.none", "player", name));
            return;
        }
        int top = (int) Math.max(1, most / Coin.MARKS_PER_SOVEREIGN);
        // A slider of one value cannot be drawn, so a target worth exactly 1 Sovereign gets a slider of 1 to 2 that is checked again.
        List<BookInput> inputs = List.of(new BookInput.Slider("sovereigns", Text.get("bounty.menu.form_amount"), 1, Math.max(2, top), 1, 1));
        BookDialogs.show(player, BookDialogs.form(Text.get("bounty.menu.post"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("bounty.menu.form_most", "player", name,
                        "most", Coin.words(most), "fee", rt.knobs.bountyFeePercent)))),
                inputs,
                BookDialogs.submit(player, Text.get("bounty.menu.form_next"), null, inputs, form -> confirm(form.player(), target, form.raw())),
                BookDialogs.back(player, p -> pick(p, null))));
    }

    /** Step three: what it costs, and the question. Nothing is paid before Yes. */
    private static void confirm(ServerPlayer player, PlayerId target, String raw) {
        CharterRuntime rt = rt();
        var values = FormValues.split(raw, 1).orElse(null);
        var n = values == null ? java.util.OptionalInt.empty() : FormValues.integer(values.get(0));
        if (n.isEmpty() || n.getAsInt() < 1) {
            amount(player, target, Text.get("bounty.menu.form_bad"));
            return;
        }
        long marks = Coin.marks(n.getAsInt());
        long fee = Bounties.fee(rt.knobs, marks);
        String name = rt.describe.player(target);
        BookButton yes = BookDialogs.act(player, Text.get("bounty.menu.post_yes"), null, p -> post(p, target, marks)).icon(BookIcons.YES);
        BookDialogs.show(player, BookDialogs.confirm(Text.get("bounty.menu.post"), List.of(
                BookDialogs.text(Text.get("bounty.menu.confirm", "player", name, "amount", Coin.words(marks), "fee", Coin.words(fee),
                        "total", Coin.words(marks + fee)))),
                yes, BookDialogs.back(player, p -> amount(p, target, null))));
    }

    /** The post, through the same action as /bounty post. */
    private static void post(ServerPlayer player, PlayerId target, long marks) {
        CharterRuntime rt = rt();
        PlayerId me = me(player);
        rt.state.touch(me, player.getPlainTextName(), rt.clock.now());
        Outcome outcome = rt.engine.run(new Actor.Player(me), new PostBounty(me, target, marks));
        Cues.click(player);
        if (outcome instanceof Outcome.Refused(var reason)) {
            amount(player, target, Chat.reason(reason));
            return;
        }
        String name = rt.describe.player(target);
        board(player, BookResult.ok(Text.get("bounty.posted", "player", name, "amount", Coin.words(marks),
                "fee", Coin.words(Bounties.fee(rt.knobs, marks)))));
    }
}
