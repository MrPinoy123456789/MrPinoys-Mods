package charter.mc.hints;

import charter.gov.HintBook;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookIcons;
import charter.mc.cmd.OpCommands;
import charter.org.MemberRecord;
import charter.org.Ranks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The Primer page of the Charter book (docs/2026-11-04-world-hints-and-primer-tab.md, part 2): reached from Home and
 * the newcomer pages, its first line points at the race book Foundry handed the player, then four sections (Your keep,
 * The wild, War, The Chronicle), each "Not yet written." until the matching hint is learned. Each section is its own
 * short screen so it reads on a Bedrock form, and every one is built from live state on each open, so the Lord's
 * name is never stale. When a section fills in, {@link #announce} says so on the action bar with a page turn, to that
 * player alone.
 */
public final class PrimerPage {

    private static final Holder<SoundEvent> PAGE_TURN = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.BOOK_PAGE_TURN);

    private PrimerPage() {
    }

    private static CharterRuntime rt() {
        return CharterServer.runtime();
    }

    /** The Primer button for a Home or More page; {@code parent} is where Back goes. */
    public static BookButton button(ServerPlayer player, java.util.function.BiConsumer<ServerPlayer, String> parent) {
        return BookDialogs.act(player, Text.get("book.button.primer"), null, p -> open(p, null, parent)).icon(BookIcons.WORDS);
    }

    /** The page: the pointer line, which sections are written, and a button per section. */
    public static void open(ServerPlayer player, String notice, java.util.function.BiConsumer<ServerPlayer, String> parent) {
        if (!CharterServer.running()) return;
        Map<String, String> sections = sections(rt(), player);
        List<String> written = new ArrayList<>();
        for (String s : HintBook.SECTIONS) if (!sections.get(s).equals(Text.get("primer.unwritten"))) written.add(Text.get("primer.section." + s));
        List<Component> body = new ArrayList<>();
        body.add(BookDialogs.text(Text.get("primer.intro")));
        body.add(BookDialogs.text(Component.literal(written.isEmpty() ? Text.get("primer.none_written")
                : Text.get("primer.written", "list", String.join(", ", written))).withStyle(ChatFormatting.GRAY)));
        List<BookButton> buttons = new ArrayList<>();
        if (raceBookOffered(player)) {
            buttons.add(BookDialogs.act(player, Text.get("primer.race_book"), null, p -> open(p, raceBook(p), parent)).icon(BookIcons.NEW_BOOK));
        }
        for (String s : HintBook.SECTIONS) {
            buttons.add(BookDialogs.act(player, Text.get("primer.section." + s), null, p -> section(p, s, parent)).icon(BookIcons.WORDS));
        }
        BookDialogs.show(player, BookDialogs.list(Text.get("primer.title"), BookDialogs.withNotice(notice, body), buttons,
                BookDialogs.back(player, p -> parent.accept(p, null))));
    }

    /** Foundry is in and has its Primer command: the button that used to be a lectern in the keep hall. */
    static boolean raceBookOffered(ServerPlayer player) {
        var server = player.level().getServer();
        var foundry = server.getCommands().getDispatcher().getRoot().getChild("foundry");
        return foundry != null && foundry.getChild("primer") != null;
    }

    /** Hands the player their own race book, every earned page written, through Foundry. The line to show. */
    static String raceBook(ServerPlayer player) {
        var server = player.level().getServer();
        try {
            int done = server.getCommands().getDispatcher().execute("foundry primer " + player.getUUID(),
                    server.createCommandSourceStack().withSuppressedOutput());
            return done > 0 ? charter.mc.book.BookResult.ok(Text.get("primer.race_book_given")) : Text.get("primer.race_book_none");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException e) {
            return Text.get("primer.race_book_none");
        }
    }

    /** One section on its own screen; Back returns to the Primer page. */
    static void section(ServerPlayer player, String section, java.util.function.BiConsumer<ServerPlayer, String> parent) {
        if (!CharterServer.running()) return;
        String text = sections(rt(), player).get(section);
        Consumer<ServerPlayer> back = p -> open(p, null, parent);
        BookDialogs.show(player, BookDialogs.notice(Text.get("primer.section." + section), List.of(BookDialogs.text(text)),
                BookDialogs.back(player, back)));
    }

    /** Every section's text as it stands now, by section id, "Not yet written." for the ones not earned. */
    public static Map<String, String> sections(CharterRuntime rt, ServerPlayer player) {
        HintBook book = Hints.book(player.getUUID());
        Map<String, String> out = new LinkedHashMap<>();
        for (String s : HintBook.SECTIONS) out.put(s, book.written(s) ? clip(text(rt, player, s)) : Text.get("primer.unwritten"));
        return out;
    }

    private static String text(CharterRuntime rt, ServerPlayer player, String section) {
        return switch (section) {
            case HintBook.SECTION_KEEP -> keep(rt, player);
            case HintBook.SECTION_WILD -> Text.get("primer.wild");
            case HintBook.SECTION_WAR -> Text.get("primer.war", "days", rt.knobs.truceDays);
            case HintBook.SECTION_CHRONICLE -> Text.get("primer.chronicle");
            default -> Text.get("primer.unwritten");
        };
    }

    /** Ranks in one line, what the treasury is, who the Lord is today: all from live state. */
    private static String keep(CharterRuntime rt, ServerPlayer player) {
        OrgId kingdom = rt.state.membership(new PlayerId(player.getUUID())).map(MemberRecord::org).map(rt.state::root).orElse(null);
        if (kingdom == null) return Text.get("primer.keep.none");
        List<String> names = new ArrayList<>();
        for (Ranks.Rank rank : rt.state.ranks.ladder(kingdom)) names.add(rank.name());
        String ranks = names.isEmpty() ? Text.get("admin.none") : String.join(", ", names);
        return Text.get("primer.keep", "ranks", ranks, "lord", OpCommands.lords(rt, kingdom));
    }

    /** A section never passes the Bedrock page limit: a long one is cut with a mark that says so. */
    static String clip(String text) {
        if (text.length() <= HintBook.SECTION_MAX) return text;
        return text.substring(0, HintBook.SECTION_MAX - 3) + "...";
    }

    /** A section just filled in: the action bar says so and a page turns, for this player alone. */
    static void announce(ServerPlayer player) {
        player.sendSystemMessage(Component.literal(Text.get("primer.new_page")).withStyle(ChatFormatting.GOLD), true);
        if (player.connection == null) return;
        player.connection.send(new ClientboundSoundPacket(PAGE_TURN, SoundSource.PLAYERS, player.getX(), player.getY(), player.getZ(),
                1.0F, 1.1F, player.getRandom().nextLong()));
    }
}
