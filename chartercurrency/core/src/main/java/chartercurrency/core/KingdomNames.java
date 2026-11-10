package chartercurrency.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Kingdom names for people, kingdom ids for the machine. Charter's organization ids are codes like
 * {@code org:43484152-...}; an operator should never have to read or type one. Every reply, tab
 * suggestion and log line goes through here, so the name is what shows and the id stays for tracing.
 */
public final class KingdomNames {

    private KingdomNames() {
    }

    /** The name to show for an organization: "Commons" for the Commons, the id only when no name is known. */
    public static String name(KingdomSource source, String id) {
        if (id == null) return "nobody";
        if (Treasury.COMMONS.equals(id)) return "Commons";
        try {
            String name = source == null ? null : source.displayName(id);
            return name == null || name.isBlank() ? id : name;
        } catch (RuntimeException e) {
            return id;
        }
    }

    /** For log lines: {@code Faeloria (org:...)}, or the bare id when the name is the id. */
    public static String traced(KingdomSource source, String id) {
        String name = name(source, id);
        return name.equals(id) ? String.valueOf(id) : name + " (" + id + ")";
    }

    /**
     * What tab completion offers for a kingdom argument: each kingdom's name, quoted when it holds a space or
     * other character a bare word cannot. A name two kingdoms share, or a blank one, falls back to the id so
     * the suggestion still picks exactly one kingdom.
     */
    public static List<String> suggestions(KingdomSource source, boolean withCommons) {
        List<String> ids = new ArrayList<>(source == null ? List.of() : source.kingdomIds());
        Map<String, Integer> uses = new HashMap<>();
        for (String id : ids) uses.merge(key(name(source, id)), 1, Integer::sum);
        List<String> out = new ArrayList<>();
        for (String id : ids) {
            String name = name(source, id);
            out.add(quoteIfNeeded(uses.get(key(name)) > 1 ? id : name));
        }
        if (withCommons) out.add("Commons");
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /**
     * The suggestions that fit what has been typed so far. Quotes are ignored on both sides and case does
     * not matter, so {@code fae} and {@code "Fae} both find {@code "Fae Loria"}.
     */
    public static List<String> matching(List<String> suggestions, String typed) {
        String start = key(unquote(typed == null ? "" : typed));
        List<String> out = new ArrayList<>();
        for (String s : suggestions) if (key(unquote(s)).startsWith(start)) out.add(s);
        return out;
    }

    /**
     * The organization a typed kingdom names: its name or its id, any case, with or without quotes.
     * {@code commons} names the Commons only when {@code withCommons} is set.
     */
    public static Optional<String> resolve(KingdomSource source, String typed, boolean withCommons) {
        if (typed == null) return Optional.empty();
        String want = unquote(typed.trim());
        if (want.isEmpty()) return Optional.empty();
        if (withCommons && want.equalsIgnoreCase(Treasury.COMMONS)) return Optional.of(Treasury.COMMONS);
        Collection<String> ids = source == null ? List.of() : source.kingdomIds();
        for (String id : ids) if (id.equalsIgnoreCase(want)) return Optional.of(id);
        for (String id : ids) if (name(source, id).equalsIgnoreCase(want)) return Optional.of(id);
        return Optional.empty();
    }

    /** Wraps a word in double quotes when a bare command word could not hold it (Brigadier's rule). */
    public static String quoteIfNeeded(String word) {
        boolean bare = !word.isEmpty();
        for (int i = 0; i < word.length() && bare; i++) bare = bareChar(word.charAt(i));
        if (bare) return word;
        return '"' + word.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /** Strips one pair of surrounding quotes, or a lone opening quote, and undoes escapes inside. */
    public static String unquote(String s) {
        if (s.isEmpty() || (s.charAt(0) != '"' && s.charAt(0) != '\'')) return s;
        char q = s.charAt(0);
        String inner = s.length() > 1 && s.charAt(s.length() - 1) == q ? s.substring(1, s.length() - 1) : s.substring(1);
        return inner.replace("\\" + q, String.valueOf(q)).replace("\\\\", "\\");
    }

    private static boolean bareChar(char c) {
        return c >= '0' && c <= '9' || c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z'
                || c == '_' || c == '-' || c == '.' || c == '+';
    }

    private static String key(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
