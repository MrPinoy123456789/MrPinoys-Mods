package charter.mc.book;

import charter.id.PlayerId;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.season.SeasonBook;
import charter.season.crown.CrownMaces;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The outpost season, from War: the table and your kingdom's outposts ({@code /charter season}), the horn alerts
 * switch ({@code /charter season alerts on|off}) and quiet hours as presets ({@code /charter season quiet}), since
 * typing two hours is the hard part on Bedrock. The Crown Mace's holder also gets Stash or Take
 * ({@code /charter crownmace stash|take}). Every press runs the typed command, so the book and chat agree.
 */
public final class SeasonPages {

    /** Quiet hours offered, in UTC: from, to. */
    static final int[][] QUIET = {{22, 8}, {23, 7}, {0, 8}, {1, 9}};

    private SeasonPages() {
    }

    private static SeasonBook.Alerts alerts(ServerPlayer player) {
        return CharterServer.runtime().state.season.alerts.get(new PlayerId(player.getUUID()));
    }

    public static void page(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        if (!CharterServer.running()) return;
        List<Component> body = new ArrayList<>(BookCommands.body(AdminCommandRunner.run(player, "charter season"),
                Text.get("season.cmd.none")));
        SeasonBook.Alerts a = alerts(player);
        boolean on = a != null && a.on;
        String quiet = a == null || a.quietFrom < 0 ? Text.get("book.season.quiet_none")
                : Text.get("book.season.quiet_set", "from", a.quietFrom, "to", a.quietTo);
        body = new ArrayList<>(BookDialogs.fit(body));
        if (body.size() < BookScreen.MAX_BODY_LINES) {
            body.add(BookDialogs.text(Text.get(on ? "book.season.alerts_on" : "book.season.alerts_off") + " " + quiet));
        }
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get(on ? "book.season.alerts_off_button" : "book.season.alerts_on_button"), null,
                p -> again(p, "charter season alerts " + (on ? "off" : "on"), parent)).icon(BookIcons.NEEDS));
        buttons.add(BookDialogs.act(player, Text.get("book.season.quiet_button"), null, p -> quiet(p, parent)).icon(BookIcons.WORDS));
        SeasonBook.CrownMace mace = mace(player);
        if (mace != null) {
            String command = mace.stashed ? "charter crownmace take" : "charter crownmace stash";
            buttons.add(BookDialogs.act(player, Text.get(mace.stashed ? "book.season.mace_take" : "book.season.mace_stash"), null,
                    p -> again(p, command, parent)).icon(BookIcons.WAR));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("book.season.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    /** The live Crown Mace when this player holds it (stashed or not) and the mace is on; else null. */
    static SeasonBook.CrownMace mace(ServerPlayer player) {
        var rt = CharterServer.runtime();
        if (!rt.knobs.crownMaceEnabled) return null;
        PlayerId me = new PlayerId(player.getUUID());
        return CrownMaces.live(rt.state).filter(m -> me.equals(m.holder)).orElse(null);
    }

    private static void again(ServerPlayer player, String command, BiConsumer<ServerPlayer, String> parent) {
        page(player, BookCommands.notice(BookCommands.run(player, command)), parent);
    }

    /** Quiet hours: a few common nights, or none. */
    static void quiet(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        List<BookButton> buttons = new ArrayList<>();
        for (int[] q : QUIET) {
            buttons.add(BookDialogs.act(player, Text.get("book.season.quiet_preset", "from", q[0], "to", q[1]), null,
                    p -> again(p, "charter season quiet " + q[0] + " " + q[1], parent)));
        }
        buttons.add(BookDialogs.act(player, Text.get("book.season.quiet_off"), null, p -> again(p, "charter season quiet off", parent)));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.season.quiet_button"),
                List.of(BookDialogs.text(Text.get("book.season.quiet_intro"))), buttons,
                BookDialogs.back(player, p -> page(p, null, parent))));
    }
}
