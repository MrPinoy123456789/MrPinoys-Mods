package chartercurrency.core;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The console command a shop listing runs, as a template in {@code shop.json}.
 *
 * <p>A template runs with every permission the server has, so what may be one is decided
 * here at load, and a template that fails is refused there rather than at the moment a
 * player pays for it. The allow list ({@code shop.commandRoots} in {@code settings.json})
 * says which commands a listing may reach; a root is whole words, so {@code give} does
 * not admit {@code giveaway} and {@code charter admin} does not admit bare {@code charter}.
 *
 * <p>The checks beyond the root are about the one thing a template cannot be read for in
 * advance, who it lands on: a selector or a stray placeholder would run on somebody other
 * than the buyer, and a name the game could not have issued is refused before anything is
 * charged.
 *
 * <p>Use {@code %uuid%} where the target command takes one ({@code lp user}, {@code tag}):
 * it is the buyer however their name is spelled. {@code give} wants {@code %player%}: a
 * uuid reads as an entity selector to it, and it refuses that, which refunds every sale.
 */
public final class ShopCommand {

    /** The roots a fresh {@code settings.json} allows. */
    public static final List<String> DEFAULT_ROOTS =
            List.of("lp", "fortune", "valor", "charter admin", "give", "market admin");

    /** Letters, digits and what Java and Floodgate names add; never a space or a quote. */
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_.+*-]{1,32}");

    private ShopCommand() {}

    /** Why a template may not be used, or empty when it may. */
    public static Optional<String> problem(String template, List<String> roots) {
        if (template == null || template.isBlank()) return Optional.of("it is blank");
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c == ';') return Optional.of("it holds a semicolon");
            if (c == '\n' || c == '\r') return Optional.of("it holds a line break");
            if (Character.isISOControl(c)) return Optional.of("it holds a control character");
            if (c == '@') return Optional.of("it holds a selector; use %player% or %uuid%");
        }
        String rest = template.replace("%player%", "").replace("%uuid%", "");
        if (rest.indexOf('%') >= 0) {
            return Optional.of("it holds a placeholder other than %player% and %uuid%");
        }
        if (!startsWithRoot(strip(template), roots)) {
            return Optional.of("it does not start with an allowed command root");
        }
        return Optional.empty();
    }

    private static boolean startsWithRoot(String command, List<String> roots) {
        String[] words = command.trim().toLowerCase(Locale.ROOT).split(" +");
        for (String root : roots) {
            if (root == null || root.isBlank()) continue;
            String[] want = root.trim().toLowerCase(Locale.ROOT).split(" +");
            if (want.length > words.length) continue;
            boolean match = true;
            for (int i = 0; i < want.length; i++) match &= want[i].equals(words[i]);
            if (match) return true;
        }
        return false;
    }

    /** A template with its placeholders filled, or empty when the name is not safe to use. */
    public static Optional<String> expand(String template, String player, UUID uuid) {
        if (template.contains("%player%") && !safeName(player)) return Optional.empty();
        return Optional.of(strip(template).replace("%player%", player == null ? "" : player)
                .replace("%uuid%", uuid.toString()));
    }

    /** True for a name that reads as one word in a command. */
    public static boolean safeName(String name) {
        return name != null && SAFE_NAME.matcher(name).matches();
    }

    private static String strip(String template) {
        String out = template.trim();
        return out.startsWith("/") ? out.substring(1) : out;
    }
}
