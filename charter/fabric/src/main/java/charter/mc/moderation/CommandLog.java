package charter.mc.moderation;

import charter.mc.CharterMod;
import charter.mc.land.Protection;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Writes every command a player runs to the server log, so staff use of tools that log nothing themselves (invrestore,
 * invsee) can be checked later, and for debugging: {@code grep "\[Command\]" latest.log}. Called from Mixin 11 before
 * {@code CommandGate}, so a blocked or failing command is logged too. The console and command blocks are not logged.
 * A private message keeps its command word and target and hides the text.
 */
public final class CommandLog {

    public static final String PREFIX = "[Command] ";
    public static final String HIDDEN = "<message hidden>";

    /** Private messages with a target player as their first argument. */
    static final Set<String> TARGETED = Set.of("msg", "tell", "w", "whisper");

    /** Private messages with no target: a reply or a team message. */
    static final Set<String> UNTARGETED = Set.of("r", "reply", "teammsg", "tm");

    private CommandLog() {
    }

    /** The command's first word, lower case, without a leading slash or a namespace such as {@code minecraft:}. */
    public static String root(String command) {
        List<int[]> words = words(command);
        return words.isEmpty() ? "" : bare(word(command, words.getFirst()));
    }

    /**
     * The command as logged: a slash and the command as typed. A private message keeps its command word and target, and
     * its text is hidden. Inside {@code execute} or {@code return}, any private message word after a {@code run} counts,
     * so a score holder named {@code run} hides too much rather than too little.
     */
    public static String shown(String command) {
        List<int[]> words = words(command);
        if (words.isEmpty()) return "/" + command;
        String first = bare(word(command, words.getFirst()));
        boolean wraps = first.equals("execute") || first.equals("return");
        for (int i = 0; i < words.size(); i++) {
            if (i > 0 && !(wraps && word(command, words.get(i - 1)).equalsIgnoreCase("run"))) continue;
            String root = bare(word(command, words.get(i)));
            int kept = TARGETED.contains(root) ? i + 1 : UNTARGETED.contains(root) ? i : -1;
            if (kept >= 0 && kept + 1 < words.size()) return "/" + command.substring(0, words.get(kept)[1]) + " " + HIDDEN;
        }
        return "/" + command;
    }

    /** The log line: {@code [Command] Name (uuid) at x y z in minecraft:overworld: /invsee Alex}. */
    public static String line(String name, String uuid, int x, int y, int z, String dimension, String command) {
        return PREFIX + name + " (" + uuid + ") at " + x + " " + y + " " + z + " in " + dimension + ": " + shown(command);
    }

    /** Logs this command if a player ran it. */
    public static void note(CommandSourceStack source, String command) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return;
        CharterMod.LOG.info(line(player.getPlainTextName(), player.getUUID().toString(), player.getBlockX(),
                player.getBlockY(), player.getBlockZ(), Protection.dimension(player.level()), command));
    }

    private static String bare(String word) {
        if (word.startsWith("/")) word = word.substring(1);
        return word.substring(word.indexOf(':') + 1).toLowerCase(Locale.ROOT);
    }

    private static String word(String command, int[] span) {
        return command.substring(span[0], span[1]);
    }

    /**
     * The start and end of each word. A selector such as {@code @a[name=Bob, limit=1]} is one word; one whose bracket
     * never closes is split at its spaces like any other text.
     */
    private static List<int[]> words(String command) {
        List<int[]> out = new ArrayList<>();
        int start = -1;
        int depth = 0;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (Character.isWhitespace(c) && depth == 0) {
                if (start >= 0) out.add(new int[] {start, i});
                start = -1;
                continue;
            }
            if (start < 0) start = i;
            if (command.charAt(start) != '@') continue;
            if (c == '[') depth++;
            else if (c == ']' && depth > 0) depth--;
        }
        if (start < 0) return out;
        if (depth == 0) {
            out.add(new int[] {start, command.length()});
            return out;
        }
        for (int i = start; i < command.length(); i++) {
            boolean space = Character.isWhitespace(command.charAt(i));
            if (!space && (i == start || Character.isWhitespace(command.charAt(i - 1)))) out.add(new int[] {i, i});
            if (!space) out.getLast()[1] = i + 1;
        }
        return out;
    }
}
