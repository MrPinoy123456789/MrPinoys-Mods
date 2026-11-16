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
    /** Terms with no days are a one off (owner, 2026-11-16: "the days should be optional too"); a blank box means that. */
    public static final int DAYS_DEFAULT = 0;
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

    /**
     * Days as typed: blank or 0 is a one off (0), anything else must be 1 to {@link #DAYS_MAX}. -1 when it does not read.
     * Before 2026-11-16 a blank box meant 7 and 0 was refused, so no saved terms have 0 days: old records never read as
     * a one off by accident.
     */
    public static int days(String raw) {
        String s = raw == null ? "" : raw.strip();
        if (s.isEmpty()) return 0;
        try {
            int n = Integer.parseInt(s);
            return n >= 0 && n <= DAYS_MAX ? n : -1;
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

    private static final String SWORDS = "\u2694\uFE0F";
    private static final String COIN = "\uD83D\uDCB0";
    private static final String SCROLL = "\uD83D\uDCDC";
    private static final String HOURGLASS = "\u23F3";
    private static final String FLAG = "\uD83C\uDFF3\uFE0F";

    /** A Discord timestamp: every reader sees it in their own time zone. {@code style} is D (date), R (relative) or f. */
    static String when(long millis, char style) {
        return "<t:" + Math.floorDiv(millis, 1000L) + ":" + style + ">";
    }

    /** "10 Sovereigns", bold. */
    private static String coinBold(int sovereigns) {
        return "**" + charter.api.Coin.words(charter.api.Coin.marks(sovereigns)) + "**";
    }

    private static String number(int sovereigns) {
        return charter.api.Coin.sovereigns(charter.api.Coin.marks(sovereigns));
    }

    /** How the loser lost, in a few words, when it was not a plain kill. */
    private static String how(String how) {
        if (how == null) return "";
        return switch (how) {
            case "yield" -> "yielded";
            case "ringout" -> "knocked out of the pit";
            case "pearl" -> "left the pit";
            case "logout" -> "disconnected";
            case "forfeit" -> "left the fight";
            default -> "";
        };
    }

    /**
     * The stakes post for one duel (owner, 2026-11-16: "format the stake posts better"): a short block that reads at a
     * glance on a phone. The result, the coin when there was any, the terms when owed, when they end, and a small line
     * with the duel id (staff need it to strike or reverse) and when it was fought. Made fresh at every post and edit,
     * so an old post takes this shape the next time it is edited.
     *
     * <p>Every name and every word a player typed goes through {@link #discord}, inside the bold too. Times are Discord
     * timestamps.
     */
    static String stakesLine(DuelRecord.Result r) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (r.backedDown()) {
            // A duel that never happened: the back down and the coin, never the terms.
            lines.add(FLAG + " **" + discord(r.backerName()) + "** backed down against **" + discord(r.otherName()) + "**"
                    + (r.backReason == null || r.backReason.isEmpty() ? "" : " (" + discord(r.backReason) + ")"));
            if (r.pot() > 0) {
                lines.add(COIN + " Stakes returned" + (r.redStake == r.blueStake
                        ? " (" + charter.api.Coin.words(charter.api.Coin.marks(r.redStake)) + " each)" : ""));
            }
            footer(lines, r);
            return String.join("\n", lines);
        }
        if (r.draw()) {
            // Draws are never posted; a line for one still reads (staff pages and tests ask for any result).
            lines.add(SWORDS + " **" + discord(r.redName) + "** and **" + discord(r.blueName) + "** drew");
            footer(lines, r);
            return String.join("\n", lines);
        }
        boolean winnerRed = r.winner.equals(r.red);
        String note = how(r.how);
        if (r.friendly()) note = note.isEmpty() ? "friendly" : note + ", friendly";
        lines.add(SWORDS + " **" + discord(r.winnerName()) + "** beat **" + discord(r.loserName()) + "**"
                + (note.isEmpty() ? "" : " (" + note + ")"));
        if (r.pot() > 0) {
            int won = winnerRed ? r.redStake : r.blueStake;
            int lost = winnerRed ? r.blueStake : r.redStake;
            String split = won == lost ? charter.api.Coin.words(charter.api.Coin.marks(won)) + " each"
                    : discord(r.winnerName()) + " " + number(won) + " v " + discord(r.loserName()) + " " + number(lost);
            String coin = coinBold(r.pot()) + " to the winner (" + split + ")";
            // A reversed duel keeps the line, struck through: the coin went back.
            lines.add(COIN + " " + (r.reversed ? "~~" + coin + "~~" : coin));
        }
        if (r.term != null) {
            String who = "**" + discord(r.loserName()) + " owes"
                    + (r.loserLord && r.loserLordOf != null && !r.loserLordOf.isEmpty() ? " as Lord of " + discord(r.loserLordOf) : "")
                    + (r.oneOff() ? "" : ", " + r.loserDays() + (r.loserDays() == 1 ? " day" : " days")) + ":**";
            String what;
            // The text goes in quotes, and never at all once struck or reversed, or with no chat filter to check it.
            if (r.term == DuelRecord.TermState.STRUCK || r.reversed) {
                long at = r.reversed && r.reversedAt > 0 ? r.reversedAt : r.termEndedAt;
                what = "struck by staff" + (at > 0 ? " " + when(at, 'D') : "");
            } else if (!filterFound()) {
                what = "terms on record";
            } else {
                what = discord(quoted(r.loserTerms()));
            }
            lines.add(SCROLL + " " + who + " " + what);
            if (!r.reversed && r.term == DuelRecord.TermState.STANDING && !r.oneOff() && r.termUntil > 0) {
                lines.add(HOURGLASS + " Ends " + when(r.termUntil, 'D') + " (" + when(r.termUntil, 'R') + ")");
            } else if (!r.reversed && r.term == DuelRecord.TermState.ENDED && r.termEndedAt > 0) {
                lines.add(HOURGLASS + " Ended " + when(r.termEndedAt, 'D'));
            }
        }
        if (r.reversed) lines.add("Reversed by staff" + (r.reversedAt > 0 ? " " + when(r.reversedAt, 'D') : ""));
        footer(lines, r);
        return String.join("\n", lines);
    }

    /** The small last line: the duel id and when it was fought. */
    private static void footer(java.util.List<String> lines, DuelRecord.Result r) {
        lines.add("-# Duel " + discord(r.id == null ? "" : r.id) + (r.at > 0 ? " \u00b7 " + when(r.at, 'f') : ""));
    }
}
