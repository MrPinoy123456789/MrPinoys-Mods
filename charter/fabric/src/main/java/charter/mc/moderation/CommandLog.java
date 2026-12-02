package charter.mc.moderation;

import charter.mc.CharterMod;
import charter.mc.land.Protection;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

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
        String word = words(command)[0];
        return word.substring(word.indexOf(':') + 1).toLowerCase(Locale.ROOT);
    }

    /** The command as logged, with one leading slash; a private message keeps only its command word and target. */
    public static String shown(String command) {
        String root = root(command);
        int kept = TARGETED.contains(root) ? 2 : UNTARGETED.contains(root) ? 1 : 0;
        String[] words = words(command);
        if (kept == 0 || words.length <= kept) return "/" + String.join(" ", words);
        String[] head = java.util.Arrays.copyOf(words, kept);
        return "/" + String.join(" ", head) + " " + HIDDEN;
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

    private static String[] words(String command) {
        String text = command.strip();
        if (text.startsWith("/")) text = text.substring(1);
        return text.split("\\s+", -1);
    }
}
