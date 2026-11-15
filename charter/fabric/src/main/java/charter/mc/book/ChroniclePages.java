package charter.mc.book;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.chronicle.ChronicleBooks;
import charter.mc.chronicle.Chronicles;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The Chronicle page on My kingdom: your kingdom's newest volume, its older volumes ({@code /charter chronicle
 * volume <n>}) and the Realm Chronicle with its own older volumes ({@code /charter chronicle realm volume <n>}).
 * Each opens the written book to read, as the lectern does.
 */
public final class ChroniclePages {

    /** Volumes offered per Chronicle: the newest and up to three older ones, so the page holds eight at most. */
    static final int VOLUMES = 4;

    private ChroniclePages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static ChronicleBooks.Volume volume(OrgId org, int n) {
        CharterRuntime rt = rt();
        return org == null ? ChronicleBooks.realm(rt.state, Chronicles.templates(), rt.knobs.chronicleShowAdmin, n)
                : ChronicleBooks.faction(rt.state, Chronicles.templates(), rt.knobs.chronicleShowAdmin, org, n);
    }

    /** How many volumes to offer: 1, and one more for each older volume that exists, up to {@link #VOLUMES}. */
    static int volumes(OrgId org) {
        int n = 1;
        while (n < VOLUMES && volume(org, n).hasOlder()) n++;
        return n;
    }

    public static void page(ServerPlayer player, BiConsumer<ServerPlayer, String> parent) {
        if (!CharterServer.running()) return;
        var member = rt().state.membership(new PlayerId(player.getUUID()));
        if (member.isEmpty()) {
            NewcomerPages.home(player, null);
            return;
        }
        OrgId org = member.get().org();
        List<BookButton> buttons = new ArrayList<>();
        int mine = volumes(org);
        for (int n = 1; n <= mine; n++) {
            int at = n;
            buttons.add(BookDialogs.act(player, Text.get(n == 1 ? "book.chronicle.newest" : "book.chronicle.older", "n", n), null,
                    p -> read(p, org, at)).icon(BookIcons.CHRONICLE));
        }
        int realm = volumes(null);
        for (int n = 1; n <= realm; n++) {
            int at = n;
            buttons.add(BookDialogs.act(player, Text.get(n == 1 ? "book.chronicle.realm" : "book.chronicle.realm_older", "n", n), null,
                    p -> read(p, null, at)).icon(BookIcons.CHRONICLE));
        }
        buttons.add(charter.mc.duel.DuelPages.button(player, p -> page(p, parent)));
        BookDialogs.show(player, BookDialogs.list(Text.get("book.button.chronicle"),
                List.of(BookDialogs.text(Text.get("book.chronicle.intro"))), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    /** Opens a volume to read. {@code org} null is the Realm Chronicle. */
    static void read(ServerPlayer player, OrgId org, int n) {
        charter.mc.hints.Hints.learn(player, charter.gov.HintBook.CHRONICLE);
        BookReading.open(player, Chronicles.book(volume(org, n), org == null ? "realm" : "org:" + org.value()));
    }
}
