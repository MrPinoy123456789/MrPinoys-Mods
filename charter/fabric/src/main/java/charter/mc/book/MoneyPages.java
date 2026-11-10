package charter.mc.book;

import charter.api.Coin;
import charter.mc.CharterServer;
import charter.mc.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * "My money": Charter Currency's player commands as pages, for players who cannot type them. Pay a player
 * ({@code /pay}), the richest players ({@code /baltop}) and your Valor with pledges ({@code /valor},
 * {@code /valor pledge}). Every press runs the command itself, so the money rules live in Charter Currency alone.
 * Without Charter Currency installed there is no button.
 */
public final class MoneyPages {

    /** Valor pledges offered. */
    static final int[] PLEDGES = {10, 50, 100};
    /** The most one Pay slider offers, in Sovereigns. */
    static final int PAY_MAX = 1000;

    private MoneyPages() {
    }

    /** True when Charter Currency's commands are here. */
    public static boolean available(ServerPlayer player) {
        return CharterServer.running() && BookCommands.has(player.level().getServer(), "pay");
    }

    /** The button that opens My money, or null when there is no currency mod. */
    static BookButton button(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        if (!available(player)) return null;
        return BookDialogs.act(player, Text.get("book.money.button"), null, p -> page(p, null, parent)).icon(BookIcons.treasury());
    }

    public static void page(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        if (!available(player)) {
            parent.accept(player, null);
            return;
        }
        long marks = CharterServer.runtime().state.payment.balanceOfPlayer(player.getUUID());
        List<Component> body = List.of(BookDialogs.text(Text.get("book.money.banked", "amount", Coin.words(marks))));
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("book.money.pay"), null, p -> payForm(p, null, parent)).icon(BookIcons.treasury()));
        if (BookCommands.has(player.level().getServer(), "baltop")) {
            buttons.add(BookDialogs.act(player, Text.get("book.money.top"), null, p -> said(p, "baltop", "book.money.top", parent)).icon(BookIcons.RANKS));
            buttons.add(BookDialogs.act(player, Text.get("book.money.rank"), null, p -> said(p, "baltop me", "book.money.rank", parent)).icon(BookIcons.STAND));
        }
        if (BookCommands.has(player.level().getServer(), "valor")) {
            buttons.add(BookDialogs.act(player, Text.get("book.money.valor"), null, p -> valor(p, null, parent)).icon(BookIcons.YES));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.money.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    /** A read only page: what a command said, and Back. */
    private static void said(ServerPlayer player, String command, String titleKey, BiConsumer<ServerPlayer, String> parent) {
        AdminCommandRunner.Result r = BookCommands.run(player, command);
        BookDialogs.show(player, BookDialogs.notice(Text.get(titleKey), BookCommands.body(r, Text.get("book.money.nothing")),
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    // ---- Pay ----

    private static List<ServerPlayer> others(ServerPlayer player) {
        return player.level().getServer().getPlayerList().getPlayers().stream()
                .filter(p -> !p.getUUID().equals(player.getUUID()))
                .sorted(Comparator.comparing(ServerPlayer::getPlainTextName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** Who (players online, by UUID) and how much (a slider in whole Sovereigns, up to what the bank holds). */
    static void payForm(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        List<ServerPlayer> others = others(player);
        if (others.isEmpty()) {
            page(player, Text.get("book.money.nobody"), parent);
            return;
        }
        long sovereigns = CharterServer.runtime().state.payment.balanceOfPlayer(player.getUUID()) / Coin.MARKS_PER_SOVEREIGN;
        if (sovereigns < 1) {
            page(player, Text.get("book.money.broke"), parent);
            return;
        }
        // A slider needs two ends; with 1 Sovereign banked the top end is refused by /pay itself.
        int max = (int) Math.max(2, Math.min(sovereigns, PAY_MAX));
        List<String> ids = others.stream().map(p -> p.getUUID().toString()).toList();
        List<String> names = others.stream().map(ServerPlayer::getPlainTextName).toList();
        List<BookInput> inputs = List.of(
                BookDialogs.choice("who", Text.get("book.money.pay_who"), ids, names),
                new BookInput.Slider("amount", Text.get("book.money.pay_amount"), 1, max, 1, Math.min(10, max)));
        BookButton next = BookDialogs.submit(player, Text.get("book.money.pay_next"), null, inputs, form -> {
            ServerPlayer p = form.player();
            var values = FormValues.split(form.raw(), 2);
            if (values.isEmpty() || !values.get().stream().allMatch(FormValues::clean)) {
                payForm(p, Text.get("book.leader.form_bad"), parent);
                return;
            }
            var amount = FormValues.integer(values.get().get(1));
            ServerPlayer to = online(p, values.get().get(0));
            if (to == null || amount.isEmpty() || amount.getAsInt() < 1) {
                payForm(p, Text.get("book.leader.form_bad"), parent);
                return;
            }
            payAsk(p, to.getUUID(), amount.getAsInt(), parent);
        });
        BookDialogs.show(player, BookDialogs.form(Text.get("book.money.pay"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.money.pay_intro")))), inputs, next,
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    private static ServerPlayer online(ServerPlayer player, String uuid) {
        try {
            return player.level().getServer().getPlayerList().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The last step: the name and the amount on the button. */
    static void payAsk(ServerPlayer player, UUID to, int sovereigns, BiConsumer<ServerPlayer, String> parent) {
        ServerPlayer target = player.level().getServer().getPlayerList().getPlayer(to);
        if (target == null) {
            payForm(player, Text.get("book.money.gone"), parent);
            return;
        }
        String name = target.getPlainTextName();
        String label = BookDialogs.clip(Text.get("book.money.pay_yes", "amount", sovereigns, "player", name), BookScreen.MAX_LABEL);
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.money.pay"),
                List.of(BookDialogs.text(Text.get("book.money.pay_ask", "amount", sovereigns, "player", name))),
                BookDialogs.act(player, label, null, p -> {
                    ServerPlayer still = p.level().getServer().getPlayerList().getPlayer(to);
                    if (still == null) {
                        page(p, Text.get("book.money.gone"), parent);
                        return;
                    }
                    page(p, BookCommands.notice(BookCommands.run(p, "pay " + still.getPlainTextName() + " " + sovereigns)), parent);
                }).icon(BookIcons.YES),
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    // ---- Valor ----

    static void valor(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        AdminCommandRunner.Result r = AdminCommandRunner.run(player, "valor");
        List<BookButton> buttons = new ArrayList<>();
        for (int amount : PLEDGES) {
            buttons.add(BookDialogs.act(player, Text.get("book.money.pledge", "n", amount), null, p -> pledgeAsk(p, amount, parent)));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.money.valor"),
                BookDialogs.withNotice(notice, BookCommands.body(r, Text.get("book.money.nothing"))), buttons,
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    /**
     * A pledge cannot be taken back, so it asks first with the amount on the button. The question is the book's own:
     * the command without "confirm" pledges at once below the shop's confirm line, so only the Yes button runs it.
     */
    static void pledgeAsk(ServerPlayer player, int amount, BiConsumer<ServerPlayer, String> parent) {
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.money.valor"),
                List.of(BookDialogs.text(Text.get("book.money.pledge_ask", "n", amount))),
                BookDialogs.act(player, Text.get("book.money.pledge_yes", "n", amount), null,
                        p -> valor(p, BookCommands.notice(BookCommands.run(p, "valor pledge " + amount + " confirm")), parent)).icon(BookIcons.YES),
                BookDialogs.back(player, p -> valor(p, null, parent))));
    }
}
