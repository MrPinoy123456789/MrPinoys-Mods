package charter.mc.book;

import charter.mc.CharterServer;
import charter.mc.Text;
import com.mojang.brigadier.suggestion.Suggestion;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * Renown on My kingdom: the balance and what it bought ({@code /renown}), the catalogue, the top kingdoms and the
 * ledger, read only; and for a Lord, a Buy button per catalogue entry ({@code /renown buy <key>}) with a confirm.
 * Charter Currency owns Renown, so every press runs its command; the catalogue keys come from that command's own
 * suggestions. Without Charter Currency there is no button.
 */
public final class RenownPages {

    private RenownPages() {
    }

    public static boolean available(ServerPlayer player) {
        return CharterServer.running() && BookCommands.has(player.level().getServer(), "renown");
    }

    static BookButton button(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        if (!available(player)) return null;
        return BookDialogs.act(player, Text.get("book.renown.button"), null, p -> page(p, null, parent)).icon(BookIcons.RANKS);
    }

    public static void page(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        if (!available(player)) {
            parent.accept(player, null);
            return;
        }
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("book.renown.catalog"), null, p -> said(p, "renown catalog", "book.renown.catalog", parent)).icon(BookIcons.WORDS));
        buttons.add(BookDialogs.act(player, Text.get("book.renown.top"), null, p -> said(p, "renown top", "book.renown.top", parent)).icon(BookIcons.RANKS));
        buttons.add(BookDialogs.act(player, Text.get("book.renown.ledger"), null, p -> said(p, "renown ledger", "book.renown.ledger", parent)).icon(BookIcons.VOTE));
        if (LeaderPages.leads(player) && !keys(player).isEmpty()) {
            buttons.add(BookDialogs.act(player, Text.get("book.renown.buy"), null, p -> buyList(p, parent)).icon(BookIcons.YES));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.renown.title"),
                BookDialogs.withNotice(notice, BookCommands.body(AdminCommandRunner.run(player, "renown"), Text.get("book.money.nothing"))),
                buttons, BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    private static void said(ServerPlayer player, String command, String titleKey, BiConsumer<ServerPlayer, String> parent) {
        AdminCommandRunner.Result r = BookCommands.run(player, command);
        BookDialogs.show(player, BookDialogs.notice(Text.get(titleKey), BookCommands.body(r, Text.get("book.money.nothing")),
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    /** The catalogue keys, as {@code /renown buy} suggests them. */
    static List<String> keys(ServerPlayer player) {
        try {
            var dispatcher = player.level().getServer().getCommands().getDispatcher();
            var parsed = dispatcher.parse("renown buy ", player.createCommandSourceStack());
            return dispatcher.getCompletionSuggestions(parsed).join().getList().stream().map(Suggestion::getText).toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** A key as a label: "war_banner" reads "War banner". */
    static String shown(String key) {
        String words = key.replace('_', ' ').replace('-', ' ').strip();
        if (words.isEmpty()) return key;
        return words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    static void buyList(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        List<BookButton> buttons = new ArrayList<>();
        for (String key : keys(player)) {
            buttons.add(BookDialogs.act(player, BookDialogs.clip(shown(key), BookScreen.MAX_LABEL), null, p -> buyAsk(p, key, parent)));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.renown.buy"),
                List.of(BookDialogs.text(Text.get("book.renown.buy_intro"))), buttons,
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    /**
     * {@code /renown buy <key>} without "confirm" only asks (it names the cost and the balance), so its answer is the
     * question on this page; a refusal (not the Lord, already bought) comes back red instead.
     */
    static void buyAsk(ServerPlayer player, String key, BiConsumer<ServerPlayer, String> parent) {
        if (!key.matches("[A-Za-z0-9_.-]+")) {
            page(player, Text.get("book.leader.form_bad"), parent);
            return;
        }
        AdminCommandRunner.Result ask = AdminCommandRunner.run(player, "renown buy " + key);
        if (!ask.ok()) {
            page(player, BookCommands.notice(ask), parent);
            return;
        }
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.renown.buy"),
                BookCommands.body(ask, Text.get("book.renown.buy_ask", "item", shown(key))),
                BookDialogs.act(player, BookDialogs.clip(Text.get("book.renown.buy_yes", "item", shown(key)), BookScreen.MAX_LABEL), null,
                        p -> page(p, BookCommands.notice(BookCommands.run(p, "renown buy " + key + " confirm")), parent)).icon(BookIcons.YES),
                BookDialogs.back(player, p -> buyList(p, parent))));
    }
}
