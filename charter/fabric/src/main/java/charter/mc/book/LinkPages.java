package charter.mc.book;

import charter.id.PlayerId;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.discord.DiscordBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * "Map and links", under More: land borders, the land map in chat ({@code /charter map}), your keep as a map
 * waypoint ({@code /charter waypoint}) and the Discord link ({@code /charter discord ...}). The map and the waypoint
 * are chat by nature (a map mod reads the waypoint from chat), so those buttons close the book and write there.
 */
public final class LinkPages {

    private LinkPages() {
    }

    private static boolean member(ServerPlayer player) {
        return CharterServer.runtime().state.membership(new PlayerId(player.getUUID())).isPresent();
    }

    /** The More button that opens this page. */
    static BookButton button(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        return BookDialogs.act(player, Text.get("book.links.button"), null, p -> page(p, null, parent)).icon(BookIcons.BORDERS);
    }

    public static void page(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        if (!CharterServer.running()) return;
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("book.button.borders"), null, p -> {
            boolean on = charter.mc.land.Signals.toggleBorders(p.getUUID());
            page(p, BookResult.ok(Text.get(on ? "book.borders.on" : "book.borders.off")), parent);
        }).icon(BookIcons.BORDERS));
        buttons.add(BookDialogs.act(player, Text.get("book.links.map"), null, p -> {
            Cues.click(p);
            charter.mc.cmd.LandCommands.showMap(p, p.chunkPosition().x(), p.chunkPosition().z());
        }).icon(BookIcons.MAP));
        buttons.add(BookDialogs.act(player, Text.get("book.links.wand"), null, p -> {
            Cues.click(p);
            page(p, BookResult.ok(charter.mc.land.ClaimWand.give(p)), parent);
        }).icon(BookIcons.BORDERS));
        if (member(player) && BookCommands.has(player.level().getServer(), "charter waypoint")) {
            buttons.add(BookDialogs.act(player, Text.get("book.links.waypoint"), null, p -> {
                AdminCommandRunner.Result r = BookCommands.run(p, "charter waypoint");
                // The pin itself went to chat; only a refusal needs the page back.
                if (!r.ok()) page(p, BookCommands.notice(r), parent);
            }).icon(BookIcons.KEEP));
        }
        if (DiscordBridge.on()) {
            buttons.add(BookDialogs.act(player, Text.get("book.discord.button"), null, p -> discord(p, null, parent)).icon(BookIcons.WORDS));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.links.title"),
                BookDialogs.withNotice(notice, List.of(BookDialogs.text(Text.get("book.links.intro")))), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    // ---- Discord ----

    public static void discord(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        if (!DiscordBridge.on()) {
            page(player, Text.get("discord.off"), parent);
            return;
        }
        PlayerId me = new PlayerId(player.getUUID());
        boolean linked = DiscordBridge.linked(me);
        boolean told = DiscordBridge.notified(me);
        List<Component> body = new ArrayList<>();
        body.add(BookDialogs.text(Text.get(linked ? "book.discord.linked" : "book.discord.not_linked")));
        body.add(BookDialogs.text(Text.get(told ? "book.discord.notify_is_on" : "book.discord.notify_is_off")));
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get(linked ? "book.discord.relink" : "book.discord.link"), null, p -> code(p, parent)));
        if (linked) buttons.add(BookDialogs.act(player, Text.get("book.discord.unlink"), null, p -> unlinkAsk(p, parent)));
        buttons.add(BookDialogs.act(player, Text.get(told ? "book.discord.notify_off" : "book.discord.notify_on"), null, p -> {
            Cues.click(p);
            DiscordBridge.setNotified(new PlayerId(p.getUUID()), !told);
            discord(p, BookResult.ok(Text.get(told ? "discord.notify_off_book" : "discord.notify_on")), parent);
        }));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.discord.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    /** The code goes on the page, since a Bedrock player may never see the chat line. */
    private static void code(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        Cues.click(player);
        String code = DiscordBridge.newCode(new PlayerId(player.getUUID()));
        if (code == null) {
            page(player, Text.get("discord.off"), parent);
            return;
        }
        String url = DiscordBridge.webUrlFor(new PlayerId(player.getUUID()));
        List<Component> body = new ArrayList<>();
        if (url != null) {
            // The web link on the page itself: a Bedrock player may never see the chat line.
            body.add(BookDialogs.text(Text.get("book.discord.web")));
            body.add(BookDialogs.text(Component.literal(url).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
            body.add(BookDialogs.text(Text.get("book.discord.web_or")));
        }
        body.add(BookDialogs.text(Component.literal(Text.get("book.discord.code", "code", code)).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
        body.add(BookDialogs.text(Text.get("book.discord.code_how", "minutes", DiscordBridge.codeMinutes())));
        // Java players can click the link or copy the code from chat as well.
        if (url != null) player.sendSystemMessage(DiscordBridge.webLine(url));
        player.sendSystemMessage(Component.literal(Text.get("book.discord.code", "code", code)).withStyle(ChatFormatting.GOLD));
        BookDialogs.show(player, BookDialogs.notice(Text.get("book.discord.title"), body,
                BookDialogs.back(player, p -> discord(p, null, parent))));
    }

    private static void unlinkAsk(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.discord.unlink"),
                List.of(BookDialogs.text(Text.get("book.discord.unlink_ask"))),
                BookDialogs.act(player, Text.get("book.discord.unlink_yes"), null, p -> {
                    Cues.click(p);
                    boolean had = DiscordBridge.unlinkPlayer(new PlayerId(p.getUUID()));
                    discord(p, had ? BookResult.ok(Text.get("discord.unlinked_here")) : Text.get("discord.not_linked_here"), parent);
                }),
                BookDialogs.back(player, p -> discord(p, null, parent))));
    }
}
