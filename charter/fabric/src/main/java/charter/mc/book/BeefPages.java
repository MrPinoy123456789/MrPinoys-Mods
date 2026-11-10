package charter.mc.book;

import charter.api.Coin;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.MemberRecord;
import charter.season.SeasonBook;
import charter.season.Seasons;
import charter.season.WarWeek;
import charter.season.actions.AnswerBeef;
import charter.season.actions.DeclareBeef;
import charter.season.battle.Beefs;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * Beef wars in the book (War, then Beef wars): this kingdom's beef wars with their time and state, Accept or Back down
 * for one declared on it, and Declare: pick a kingdom, pick a Saturday time, confirm. Every press runs the same
 * actions as the rules ({@link DeclareBeef}, {@link AnswerBeef}), so the treasury checks and messages are theirs.
 */
public final class BeefPages {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ROOT);

    private BeefPages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static OrgId nation(ServerPlayer player) {
        return rt().state.membership(new PlayerId(player.getUUID())).map(MemberRecord::org).map(rt().state::root).orElse(null);
    }

    /** "Sat 12:00 Pacific". */
    static String when(CharterRuntime rt, long wall) {
        String zone = "America/Los_Angeles".equals(rt.knobs.scheduleZone) ? "Pacific" : rt.knobs.scheduleZone;
        return Instant.ofEpochMilli(wall).atZone(WarWeek.zone(rt.knobs)).format(WHEN) + " " + zone;
    }

    public static void page(ServerPlayer player, String notice, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        OrgId mine = nation(player);
        if (mine == null) {
            parent.accept(player, null);
            return;
        }
        List<Component> body = new ArrayList<>();
        List<BookButton> buttons = new ArrayList<>();
        for (SeasonBook.Beef b : Beefs.of(rt.state, mine)) {
            String them = rt.describe.org(mine.equals(b.attacker) ? b.defender : b.attacker);
            String state = switch (b.stage) {
                case Beefs.ASKED -> mine.equals(b.defender) ? Text.get("beef.page.asked_you") : Text.get("beef.page.asked_them");
                case Beefs.SET -> Text.get("beef.page.set");
                case Beefs.MUSTER -> Text.get("beef.page.muster");
                default -> Text.get("beef.page.fight");
            };
            body.add(BookDialogs.text(Text.get("beef.page.line", "them", them, "when", when(rt, b.slotAt), "state", state)));
            if (Beefs.ASKED.equals(b.stage) && mine.equals(b.defender)) {
                long id = b.id;
                buttons.add(BookDialogs.act(player, Text.get("beef.page.accept", "them", BookDialogs.clip(them, 12)), null,
                        p -> answer(p, id, true, parent)).icon(BookIcons.WAR));
                buttons.add(BookDialogs.act(player, Text.get("beef.page.back_down"), null, p -> answer(p, id, false, parent)).icon(BookIcons.WORDS));
            }
        }
        if (body.isEmpty()) body.add(BookDialogs.text(Text.get("beef.page.none")));
        buttons.add(BookDialogs.act(player, Text.get("beef.page.declare"), null, p -> pick(p, parent)).icon(BookIcons.WAR));
        BookDialogs.show(player, BookDialogs.list(Text.get("beef.page.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    /** Accept or back down, after one confirm that says what it costs. */
    private static void answer(ServerPlayer player, long beef, boolean accept, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        SeasonBook.Beef b = Beefs.byId(rt.state, beef).orElse(null);
        OrgId mine = nation(player);
        if (b == null || mine == null) {
            page(player, null, parent);
            return;
        }
        String them = rt.describe.org(b.attacker);
        String line = accept
                ? Text.get("beef.page.accept_ask", "them", them, "stake", Coin.words(b.stakeMarks), "when", when(rt, b.slotAt))
                : Text.get("beef.page.back_down_ask", "them", them, "fee", Coin.words(Beefs.backDownFee(rt.knobs)));
        BookButton yes = BookDialogs.act(player, Text.get(accept ? "beef.page.accept_yes" : "beef.page.back_down_yes"), null,
                p -> BookRouter.run(p, new AnswerBeef(mine, beef, accept),
                        out -> page(p, BookResult.of(out, Text.get(accept ? "beef.page.accepted" : "beef.page.backed_down")), parent)));
        BookDialogs.show(player, BookDialogs.confirm(Text.get("beef.page.title"), List.of(BookDialogs.text(line)), yes,
                BookDialogs.back(player, p -> page(p, null, parent))));
    }

    /** Step one: which kingdom. */
    private static void pick(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        OrgId mine = nation(player);
        List<BookButton> buttons = new ArrayList<>();
        for (OrgId k : Seasons.kingdoms(rt.state)) {
            if (k.equals(mine)) continue;
            buttons.add(BookDialogs.act(player, BookDialogs.clip(rt.describe.org(k), BookScreen.MAX_LABEL), null, p -> slots(p, k, parent)).icon(BookIcons.WAR));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("beef.page.declare"),
                List.of(BookDialogs.text(Text.get("beef.page.pick"))), buttons, BookDialogs.back(player, p -> page(p, null, parent))));
    }

    /** Step two: which Saturday time. Taken times are left out. */
    private static void slots(ServerPlayer player, OrgId target, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        long now = rt.clock.now();
        List<BookButton> buttons = new ArrayList<>();
        String[] slots = rt.knobs.beefSlots == null ? new String[0] : rt.knobs.beefSlots;
        for (int i = 0; i < slots.length; i++) {
            long at = Beefs.slotAt(rt.knobs, now, i);
            if (at < 0 || rt.state.season.beefs.stream().anyMatch(b -> Beefs.open(b) && b.slotAt == at)) continue;
            int slot = i;
            buttons.add(BookDialogs.act(player, when(rt, at), null, p -> confirm(p, target, slot, parent)).icon(BookIcons.WAR));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("beef.page.declare"),
                List.of(BookDialogs.text(Text.get(buttons.isEmpty() ? "beef.page.no_slots" : "beef.page.slots"))), buttons,
                BookDialogs.back(player, p -> pick(p, parent))));
    }

    /** The rules in a few lines, then the question. */
    private static void confirm(ServerPlayer player, OrgId target, int slot, BiConsumer<ServerPlayer, String> parent) {
        CharterRuntime rt = rt();
        long at = Beefs.slotAt(rt.knobs, rt.clock.now(), slot);
        List<Component> body = List.of(
                BookDialogs.text(Text.get("beef.page.confirm", "them", rt.describe.org(target), "when", when(rt, at))),
                BookDialogs.text(Text.get("beef.page.rules", "stake", Coin.words(Beefs.stake(rt.knobs)), "fee", Coin.words(Beefs.backDownFee(rt.knobs)),
                        "minutes", rt.knobs.beefFightMinutes)));
        BookButton yes = BookDialogs.act(player, Text.get("beef.page.declare_yes"), null, p -> {
            OrgId mine = nation(p);
            if (mine == null) {
                page(p, null, parent);
                return;
            }
            BookRouter.run(p, new DeclareBeef(mine, target, slot), out -> page(p, BookResult.of(out, Text.get("beef.page.declared")), parent));
        });
        BookDialogs.show(player, BookDialogs.confirm(Text.get("beef.page.title"), body, yes, BookDialogs.back(player, p -> slots(p, target, parent))));
    }
}
