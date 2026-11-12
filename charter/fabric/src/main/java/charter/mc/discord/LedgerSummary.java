package charter.mc.discord;

import charter.mc.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sums up a page of Ledger search results for Discord: who did what to what, how often, and the area it covers.
 * Ledger (an outside mod) writes one line per action, "{time} ago {who} {did} {what} {where}", a header and a
 * footer "[Page 1 of N]". Lines that do not read that way are counted, not dropped silently.
 */
public final class LedgerSummary {

    private static final Pattern ACTION = Pattern.compile(
            "^(.+? ago) (\\S+) (placed|broke|changed|added|removed|picked up|dropped|killed|mounted|dismounted) (.+?)"
                    + "(?:\\s+\\(?(-?\\d+),?\\s+(-?\\d+),?\\s+(-?\\d+)\\)?)?$");
    private static final Pattern PAGES = Pattern.compile("Page (\\d+) of (\\d+)");

    private LedgerSummary() {
    }

    /** True once Ledger's answer is in: its footer, or its no results line. */
    public static boolean finished(List<String> lines) {
        for (String l : lines) {
            if (PAGES.matcher(l).find() || l.contains("No results")) return true;
        }
        return false;
    }

    public static String summary(List<String> lines) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int unread = 0;
        int pages = 0;
        boolean none = false;
        Integer minX = null, maxX = null, minY = null, maxY = null, minZ = null, maxZ = null;
        String newest = null, oldest = null;
        for (String raw : lines) {
            String l = raw.strip();
            if (l.isEmpty() || l.startsWith("---")) {
                Matcher p = PAGES.matcher(l);
                if (p.find()) pages = Integer.parseInt(p.group(2));
                continue;
            }
            if (l.contains("No results")) {
                none = true;
                continue;
            }
            Matcher m = ACTION.matcher(l);
            if (!m.matches()) {
                unread++;
                continue;
            }
            if (newest == null) newest = m.group(1);
            oldest = m.group(1);
            counts.merge(m.group(2) + " " + m.group(3) + " " + m.group(4), 1, Integer::sum);
            if (m.group(5) != null) {
                int x = Integer.parseInt(m.group(5)), y = Integer.parseInt(m.group(6)), z = Integer.parseInt(m.group(7));
                minX = minX == null ? x : Math.min(minX, x);
                maxX = maxX == null ? x : Math.max(maxX, x);
                minY = minY == null ? y : Math.min(minY, y);
                maxY = maxY == null ? y : Math.max(maxY, y);
                minZ = minZ == null ? z : Math.min(minZ, z);
                maxZ = maxZ == null ? z : Math.max(maxZ, z);
            }
        }
        if (none) return Text.get("discord.staff.ledger_none");
        if (counts.isEmpty() && unread == 0) return Text.get("discord.staff.ledger_silent");
        List<String> out = new ArrayList<>();
        counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(12)
                .forEach(e -> out.add(e.getValue() > 1 ? e.getKey() + " x" + e.getValue() : e.getKey()));
        if (minX != null) {
            out.add(Text.get("discord.staff.ledger_area", "from", minX + " " + minY + " " + minZ, "to", maxX + " " + maxY + " " + maxZ));
        }
        if (newest != null) out.add(Text.get("discord.staff.ledger_when", "newest", newest, "oldest", oldest));
        if (pages > 1) out.add(Text.get("discord.staff.ledger_pages", "pages", pages));
        if (unread > 0) out.add(Text.get("discord.staff.ledger_unread", "count", unread));
        return String.join("\n", out);
    }
}
