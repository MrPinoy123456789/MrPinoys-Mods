package charter.mc.book;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.org.LeaveRequest;
import charter.org.actions.AnswerLeave;
import charter.org.actions.AskToLeave;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

/**
 * Asking to leave (owner, 2026-11-12). A member who may not leave alone sees "Ask to leave" under More; the request
 * waits in the Lord's Needs, where they press Release or Keep. Discord reads the same requests from core.
 */
public final class LeavePages {

    private LeavePages() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    private static PlayerId me(ServerPlayer player) {
        return new PlayerId(player.getUUID());
    }

    /** The button under More for a member who may not leave alone. */
    static BookButton askButton(ServerPlayer player) {
        boolean asked = rt().state.leaveRequestOf(me(player)).isPresent();
        if (asked) return BookDialogs.act(player, Text.get("book.leave.asked"), null, p -> MorePages.page(p, Text.get("book.leave.asked_line")))
                .icon(BookIcons.LEAVE);
        return BookDialogs.act(player, Text.get("book.leave.ask"), null, LeavePages::askConfirm).icon(BookIcons.LEAVE);
    }

    static void askConfirm(ServerPlayer player) {
        String kingdom = rt().state.membership(me(player)).map(m -> rt().describe.org(rt().state.root(m.org()))).orElse("");
        BookButton yes = BookDialogs.act(player, Text.get("book.leave.ask_yes"), null, p -> BookRouter.run(p, new AskToLeave(me(p)),
                line -> MorePages.page(p, BookResult.of(line, Text.get("book.leave.asked_line"))))).icon(BookIcons.YES);
        BookDialogs.show(player, BookDialogs.confirm(Text.get("book.leave.ask_title"),
                List.of(BookDialogs.text(Text.get("book.leave.ask_confirm", "org", kingdom))), yes,
                BookDialogs.back(player, p -> MorePages.page(p, null))));
    }

    /** The requests a Lord of this kingdom answers, oldest first. */
    public static List<LeaveRequest> waiting(CharterRuntime rt, OrgId kingdom) {
        OrgId root = rt.state.root(kingdom);
        return rt.state.leaveRequests().stream().filter(r -> r.kingdom().equals(root)).toList();
    }

    /** One request: Release or Keep. {@code back} is where both land. */
    public static void answer(ServerPlayer player, PlayerId asker, java.util.function.BiConsumer<ServerPlayer, String> back) {
        CharterRuntime rt = rt();
        Optional<LeaveRequest> request = rt.state.leaveRequestOf(asker);
        if (request.isEmpty()) {
            back.accept(player, Text.get("book.leave.answer_gone"));
            return;
        }
        OrgId kingdom = request.get().kingdom();
        String name = rt.describe.player(asker);
        String shown = BookDialogs.clip(name, 14);
        BookButton release = BookDialogs.act(player, Text.get("book.leave.release", "player", shown), null, p -> BookRouter.run(p,
                new AnswerLeave(kingdom, asker, true), line -> back.accept(p, BookResult.of(line, Text.get("book.leave.released", "player", name)))))
                .icon(BookIcons.LEAVE);
        BookButton keep = BookDialogs.act(player, Text.get("book.leave.keep", "player", shown), null, p -> BookRouter.run(p,
                new AnswerLeave(kingdom, asker, false), line -> back.accept(p, BookResult.of(line, Text.get("book.leave.kept", "player", name)))))
                .icon(BookIcons.NO);
        BookDialogs.show(player, BookDialogs.list(Text.get("book.leave.answer_title"),
                List.of(BookDialogs.text(Text.get("book.leave.answer_body", "player", name))), List.of(release, keep),
                BookDialogs.back(player, p -> back.accept(p, null))));
    }
}
