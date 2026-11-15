package charter.mc.duel;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Duel terms as text: what a player may type, the chat filter, and the stakes line Gord posts. The terms are the first
 * player text the bot posts, so a line is cleaned for the game first, then escaped for Discord with every mention and
 * link made inert (and the post itself sets no mentions and no embeds).
 */
public final class DuelText {

    /** The longest terms line, in characters. */
    public static final int MAX = 100;
    public static final int DAYS_DEFAULT = 7;
    public static final int DAYS_MAX = 30;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).withZone(ZoneOffset.UTC);
    private static final Pattern LINK = Pattern.compile(
            "(?i)\\b(?:https?://|www\\.)\\S+|\\b\\S+\\.(?:com|net|org|gg|io|co|xyz|me|tv|ly|link|app|dev|info|uk|us|ru|de)\\b\\S*");

    private DuelText() {
    }

    /**
     * Terms as the game keeps them: colour codes and control characters out, spaces folded, trimmed, at most
     * {@link #MAX} characters. Empty means no terms.
     */
    public static String clean(String raw) {
        if (raw == null) return "";
        // Text review, 4 and 7: composed form; every Unicode space and line or paragraph separator one space; fillers,
        // format characters and braces gone; double quotes single (terms are shown in double quotes); at most two
        // combining marks on a letter.
        int[] cps = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC).codePoints().toArray();
        StringBuilder b = new StringBuilder();
        int marks = 0;
        for (int i = 0; i < cps.length; i++) {
            int c = cps[i];
            // A colour code is the section sign and the letter after it: both go.
            if (c == '\u00a7') {
                i++;
                continue;
            }
            int type = Character.getType(c);
            if (FILLERS.contains(c) || type == Character.FORMAT || c == '{' || c == '}') continue;
            if (Character.isISOControl(c) || Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                b.append(' ');
                marks = 0;
                continue;
            }
            boolean mark = type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK;
            if (mark) {
                if (++marks > 2) continue;
            } else {
                marks = 0;
            }
            if (c == '"' || c == '\u201c' || c == '\u201d') c = '\'';
            b.appendCodePoint(c);
        }
        String s = b.toString().replaceAll(" +", " ").strip();
        if (s.codePointCount(0, s.length()) > MAX) s = s.substring(0, s.offsetByCodePoints(0, MAX)).strip();
        return s;
    }

    /** Characters that draw as nothing and would make terms look empty or slip past the filter. */
    static final java.util.Set<Integer> FILLERS = java.util.Set.of(0x3164, 0x115F, 0x1160, 0xFFA0, 0x2800, 0x180E, 0x200B, 0x2060, 0xFEFF);

    /** Terms as shown anywhere: in double quotes, so nothing in them reads as the game's own words. */
    public static String quoted(String terms) {
        return "\"" + terms + "\"";
    }

    /** Days as typed: blank is the default, anything else must be 1 to {@link #DAYS_MAX}. -1 when it does not read. */
    public static int days(String raw) {
        String s = raw == null ? "" : raw.strip();
        if (s.isEmpty()) return DAYS_DEFAULT;
        try {
            int n = Integer.parseInt(s);
            return n >= 1 && n <= DAYS_MAX ? n : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---- the chat filter ----

    private static volatile Method guard;
    private static volatile boolean looked;

    /**
     * Whether the server's chat filter lets this text through, asked of ChatGuard's {@code chatguard.api.ChatGuardApi}
     * (ChatGuard 292d90e9 on). With no ChatGuard, or one without the call, every line passes: the cap, the author's name
     * and the staff strike still stand. A filter that fails says no.
     */
    /** Whether the server's chat filter is there to ask. Without it, terms never reach Discord (text review, 3). */
    public static boolean filterFound() {
        return guardMethod() != null;
    }

    public static boolean allowed(String text) {
        if (text == null || text.isEmpty()) return true;
        Method m = guardMethod();
        if (m == null) return true;
        try {
            return Boolean.TRUE.equals(m.invoke(null, text));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static Method guardMethod() {
        if (!looked) {
            try {
                guard = Class.forName("chatguard.api.ChatGuardApi").getMethod("allowed", String.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                guard = null;
            }
            looked = true;
        }
        return guard;
    }

    /** For tests: the filter to use, or null for none. */
    public static void guardForTests(Method m) {
        guard = m;
        looked = true;
    }

    // ---- Discord ----

    /**
     * Player text made inert for a Discord message: links lose their dots so nothing embeds or clicks, every markdown
     * and mention character is escaped, and an at sign gets a zero width space after it so it never even looks like a
     * mention.
     */
    public static String discord(String text) {
        String s = LINK.matcher(text).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(
                m.group().replace("://", " ").replace(".", " dot ")));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ("\\*_~`|>#-[]()<:".indexOf(c) >= 0) b.append('\\').append(c);
            else if (c == '@') b.append("@\u200b");
            else b.append(c);
        }
        return b.toString();
    }

    public static String day(long millis) {
        return DAY.format(Instant.ofEpochMilli(millis));
    }

    /**
     * The stakes list line for one duel: "Wing beat Moss. 10 Sovereigns. Terms, 7 days: no kills on Everdelle." with
     * "Ended 22 Nov" or "Struck by staff 18 Nov" once the terms are done. Names are Minecraft names, which cannot carry
     * markdown, but go through the same escape.
     */
    static String stakesLine(DuelRecord.Result r) {
        StringBuilder b = new StringBuilder();
        if (r.backedDown()) {
            // A duel that never happened: the back down and the coin, never the terms.
            b.append(discord(r.backerName())).append(" backed down against ").append(discord(r.otherName()))
                    .append(" (").append(r.backReason).append(").");
            boolean anyTerms = !r.redTerms.isEmpty() || !r.blueTerms.isEmpty();
            if (r.redStake > 0 && r.redStake == r.blueStake) {
                b.append(' ').append(charter.api.Coin.words(charter.api.Coin.marks(r.redStake))).append(" each, returned.");
            } else if (r.pot() > 0 || anyTerms) {
                b.append(" Stakes returned.");
            }
            return b.toString();
        }
        b.append(discord(r.winnerName())).append(" beat ").append(discord(r.loserName()));
        if (r.friendly()) b.append(" (friendly)");
        b.append('.');
        if (r.pot() > 0) b.append(' ').append(charter.api.Coin.words(charter.api.Coin.marks(r.pot()))).append('.');
        if (r.term != null) {
            b.append(" Terms, ").append(r.loserDays()).append(r.loserDays() == 1 ? " day" : " days");
            if (r.loserLord) b.append(", as Lord of ").append(discord(r.loserLordOf));
            // The text goes in quotes, and never at all once struck or reversed, or with no chat filter to check it.
            if (r.term == DuelRecord.TermState.STRUCK || r.reversed) b.append(": (terms struck by staff).");
            else if (!filterFound()) b.append(": terms on record.");
            else b.append(": ").append(discord(quoted(r.loserTerms()))).append('.');
            if (r.term == DuelRecord.TermState.ENDED) b.append(" Ended ").append(day(r.termEndedAt)).append('.');
        }
        if (r.reversed) b.append(" Reversed by staff ").append(day(r.reversedAt)).append('.');
        return b.toString();
    }
}
