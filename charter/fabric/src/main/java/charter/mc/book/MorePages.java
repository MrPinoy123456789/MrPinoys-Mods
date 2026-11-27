package charter.mc.book;

import charter.gov.Standing;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * "More": the pages a player seldom needs, so Home stays short. A member's More holds borders, the glossary (with
 * the calendar on it), Map and links (borders, the land map, the keep waypoint,
 * Discord), the Primer, a new book and leaving (War and the Chronicle live on My kingdom); it also holds
 * Where I stand and My kingdom when Home had no room for them ({@link MemberPages#layout}). That is eight at most, so
 * it is never paged. A newcomer's More holds the Realm Chronicle, the glossary, Map and links and My money.
 * The glossary replaces every hover: a word is explained in a screen, never in a tooltip.
 */
public final class MorePages {

    /** The glossary terms, in order: a lang key stem each (book.words.NAME and book.words.NAME_text). */
    static final List<String> TERMS = List.of("lordship", "commune", "council", "keep", "outpost", "nexus", "marks", "held");

    private MorePages() {
    }

    public static void page(ServerPlayer player, String notice) {
        if (!CharterServer.running()) return;
        CharterRuntime rt = CharterServer.runtime();
        if (rt.state.membership(new charter.id.PlayerId(player.getUUID())).isEmpty()) {
            newcomer(player, notice);
            return;
        }
        MemberPages.Layout layout = MemberPages.layout(player);
        List<BookButton> buttons = new ArrayList<>();
        if (!layout.standOnHome()) buttons.add(BookDialogs.act(player, Text.get("book.button.stand"), null, p -> StandPages.page(p, null)).icon(BookIcons.STAND));
        if (!layout.factionOnHome()) buttons.add(BookDialogs.act(player, Text.get("book.button.faction"), null, p -> MemberPages.faction(p, null)).icon(BookIcons.FACTION));
        // Borders, the land map, the keep waypoint and Discord share one page, so More stays at eight.
        buttons.add(LinkPages.button(player, MorePages::page));
        buttons.add(BookDialogs.act(player, Text.get("book.button.words"), null, p -> glossary(p, MorePages::page)).icon(BookIcons.WORDS));
        buttons.add(charter.mc.hints.PrimerPage.button(player, MorePages::page));
        buttons.add(newBook(player, MorePages::page));
        // Members are kept in unless the knob lets them leave: only a Lord sees Leave then (owner, 2026-11-11).
        boolean mayLeave = charter.mc.cmd.LeaveRule.mayLeaveAlone(rt, new charter.id.PlayerId(player.getUUID()));
        if (mayLeave) buttons.add(BookDialogs.act(player, Text.get("book.leave.button"), null, MemberPages::leaveConfirm).icon(BookIcons.LEAVE));
        else buttons.add(LeavePages.askButton(player));
        if (rt.knobs.playerFounding && rt.knobs.membersCanLeave) buttons.add(BreakawayPages.button(player));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.more.title"), BookDialogs.withNotice(notice, List.of()), buttons,
                BookDialogs.back(player, p -> MemberPages.home(p, null))));
    }

    /**
     * "Get a new Charter book": one more copy, as {@code /charter book} gives (extra copies are fine, behind a short
     * cooldown). The result shows on {@code page}.
     */
    static BookButton newBook(ServerPlayer player, java.util.function.BiConsumer<ServerPlayer, String> page) {
        return BookDialogs.act(player, Text.get("book.button.new_book"), null, p -> page.accept(p, BookMod.giveNew(p))).icon(BookIcons.NEW_BOOK);
    }

    /** A newcomer's More. With no room on their Home, the new book button is here instead. */
    public static void newcomer(ServerPlayer player, String notice) {
        List<BookButton> buttons = new ArrayList<>();
        buttons.add(BookDialogs.act(player, Text.get("book.button.realm"), null, MemberPages::realmChronicle).icon(BookIcons.CHRONICLE));
        buttons.add(BookDialogs.act(player, Text.get("book.button.words"), null, p -> glossary(p, NewcomerPages::more)).icon(BookIcons.WORDS));
        buttons.add(LinkPages.button(player, MorePages::newcomer));
        BookButton money = MoneyPages.button(player, MorePages::newcomer);
        if (money != null) buttons.add(money);
        // A Neutral picks [Neutral] or [Mercenary] by their name here (owner, 2026-11-27).
        BookButton tag = StandPages.tagButton(player, MorePages::newcomer);
        if (tag != null) buttons.add(tag);
        if (!NewcomerPages.primerOnHome(player)) buttons.add(charter.mc.hints.PrimerPage.button(player, MorePages::newcomer));
        if (!NewcomerPages.bookOnHome(player)) buttons.add(newBook(player, MorePages::newcomer));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.more.title"), BookDialogs.withNotice(notice, List.of()), buttons,
                BookDialogs.back(player, p -> NewcomerPages.home(p, null))));
    }

    /**
     * "What do these words mean?": the year in two lines on top (the calendar lives here, not behind a button of its
     * own), then a button per word, each opening one short explanation.
     */
    public static void glossary(ServerPlayer player, java.util.function.BiConsumer<ServerPlayer, String> parent) {
        List<BookButton> buttons = new ArrayList<>();
        for (String term : TERMS) {
            buttons.add(BookDialogs.act(player, Text.get("book.words." + term), null, p -> word(p, term, parent)));
        }
        List<Component> body = List.of(
                BookDialogs.text(Text.get("book.calendar.seasons", "seasons", MemberPages.seasonNames())),
                BookDialogs.text(Text.get("book.calendar.days")),
                BookDialogs.text(Text.get("book.words.intro")));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.button.words"), body, buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    private static void word(ServerPlayer player, String term, java.util.function.BiConsumer<ServerPlayer, String> parent) {
        BookDialogs.show(player, BookDialogs.notice(Text.get("book.words." + term), List.of(BookDialogs.text(Text.get("book.words." + term + "_text"))),
                BookDialogs.back(player, p -> glossary(p, parent))));
    }
}
