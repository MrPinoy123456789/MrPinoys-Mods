package charter.mc.book;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Book buttons that run a typed command for a player, as the player, and show what it said. The command owns every
 * rule (permission, checks, the effect); the page only picks the words. This is how the book reaches commands that
 * live outside Charter's own engine (the Season, Charter Currency's money commands) without a second copy of their
 * rules. A command that is not installed (Charter Currency absent, a feature turned off) has no button at all.
 */
public final class BookCommands {

    /** A typed command in a line ("/renown catalog"): a player in the book has nothing to type, so it is left out. */
    private static final Pattern TYPED = Pattern.compile("(^|\\s)/[a-z]");

    private BookCommands() {
    }

    /** True when every word of {@code command} is a literal the server knows, so a button for it would work. */
    public static boolean has(MinecraftServer server, String command) {
        CommandNode<CommandSourceStack> node = server.getCommands().getDispatcher().getRoot();
        for (String word : command.trim().split("\\s+")) {
            node = node.getChild(word);
            if (node == null) return false;
        }
        return true;
    }

    /** Runs the command as the player and keeps what it said. */
    static AdminCommandRunner.Result run(ServerPlayer player, String command) {
        Cues.click(player);
        return AdminCommandRunner.run(player, command);
    }

    /**
     * What a command said, made fit for a book page: blank lines, ruled lines, lines that tell the player to type a
     * command and chat buttons are left out (the page has buttons of its own).
     */
    public static List<Component> lines(AdminCommandRunner.Result result) {
        List<Component> out = new ArrayList<>();
        for (Component line : result.lines()) {
            if (clickable(line)) continue;
            // A page has no hovers and no clicks: each line keeps its colour and loses the rest.
            Style style = line.getStyle().withHoverEvent(null).withClickEvent(null);
            if (style.getColor() == null) style = style.withColor(firstColour(line));
            for (String part : line.getString().split("\n")) {
                String text = part.strip();
                if (text.isEmpty() || ruled(text) || TYPED.matcher(text).find()) continue;
                out.add(Component.literal(text).withStyle(style));
            }
        }
        return out;
    }

    /** The first line of what a command said, as a green or red line for the top of a page; null when it said nothing. */
    static String notice(AdminCommandRunner.Result result) {
        List<Component> lines = lines(result);
        if (lines.isEmpty()) return null;
        String text = lines.get(0).getString();
        return result.ok() ? BookResult.ok(text) : text;
    }

    /** Every line, a paragraph each, held to the page's paragraph rule. */
    static List<Component> body(AdminCommandRunner.Result result, String empty) {
        List<Component> lines = lines(result);
        if (lines.isEmpty()) return List.of(BookDialogs.text(empty));
        return BookDialogs.fit(lines);
    }

    private static boolean ruled(String text) {
        return text.chars().allMatch(c -> c == '-' || c == '=' || c == '_' || c == '~' || c == '*' || Character.isWhitespace(c)
                || (c >= 0x2500 && c <= 0x257F));
    }

    /** The colour of the first coloured piece of a line (a chat line is often an uncoloured root holding coloured parts). */
    private static net.minecraft.network.chat.TextColor firstColour(Component line) {
        return line.visit((style, text) -> !text.isBlank() && style.getColor() != null
                ? Optional.of(style.getColor()) : Optional.<net.minecraft.network.chat.TextColor>empty(), Style.EMPTY).orElse(null);
    }

    private static boolean clickable(Component line) {
        return line.visit((style, text) -> style.getClickEvent() instanceof ClickEvent.RunCommand
                ? Optional.of(true) : Optional.<Boolean>empty(), Style.EMPTY).isPresent();
    }
}
