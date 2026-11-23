package charter.mc.discord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the kingdom tags channel should say, and which of Gord's own messages to post, edit or delete to get there (owner,
 * 2026-11-23: "the put-ur-tags-here channel needs to be managed by my Charter Bot so it instead reports the tags based on
 * the state of the game"). No Minecraft types, so plain tests cover it.
 *
 * <p>The channel is a list of slots: {@code header}, then each kingdom's messages ({@code <kingdom id>#0}, {@code #1}
 * when it runs past one message). A slot whose text is what was last sent is left alone, so a busy minute between two
 * looks is one edit, not one per change.
 */
final class TagsBoard {

    /** Discord's limit is 2,000 characters; a kingdom moves to a second message before this. */
    static final int LIMIT = 1900;
    static final String HEADER = "header";

    record Member(String name, String race, String rank, String discordId) {
    }

    record Kingdom(String id, String name, List<Member> members) {
    }

    enum Kind { POST, EDIT, DELETE }

    /** One call to make: the slot, the message id it has (blank for a post) and what it should say. */
    record Op(Kind kind, String slot, String messageId, String content) {
    }

    private TagsBoard() {
    }

    /**
     * Discord markdown in a name shows as itself: {@code Steve_Mc} stays one word, not italics. An {@code @} or {@code <}
     * gets a zero width space after it, so a rank named {@code @everyone} or a pasted role mention does not even look
     * like one (pings are blocked anyway).
     */
    static String escape(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if ("\\*_~`|>#[]()".indexOf(c) >= 0) b.append('\\');
            b.append(c);
            if (c == '@' || c == '<') b.append('\u200B');
        }
        return b.toString();
    }

    /** One member's line: name, race, rank and their Discord mention when they are linked. */
    static String line(Member m) {
        StringBuilder b = new StringBuilder("• ").append(escape(m.name()));
        if (m.race() != null && !m.race().isBlank()) b.append(" · ").append(escape(m.race()));
        if (m.rank() != null && !m.rank().isBlank()) b.append(" · ").append(escape(m.rank()));
        if (m.discordId() != null && !m.discordId().isBlank()) b.append(" · <@").append(m.discordId()).append('>');
        return b.toString();
    }

    /**
     * The lines under a title, cut into messages of at most {@code limit} characters at line ends. The first starts with
     * {@code title}, the rest with {@code more}.
     */
    static List<String> split(String title, String more, List<String> lines, int limit) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder(title);
        for (String l : lines) {
            if (cur.length() + 1 + l.length() > limit && cur.length() > title.length()) {
                out.add(cur.toString());
                cur = new StringBuilder(more);
            }
            cur.append('\n').append(l.length() > limit - more.length() - 1 ? l.substring(0, limit - more.length() - 1) : l);
        }
        out.add(cur.toString());
        return out;
    }

    /**
     * Every slot and its text, in channel order. {@code title} and {@code more} take the kingdom's name and member count
     * through {@code {kingdom}} and {@code {count}}; {@code empty} is the line for a kingdom with nobody in it.
     */
    static LinkedHashMap<String, String> render(String header, String title, String more, String empty, List<Kingdom> kingdoms) {
        LinkedHashMap<String, String> want = new LinkedHashMap<>();
        want.put(HEADER, header);
        for (Kingdom k : kingdoms) {
            String name = escape(k.name());
            String t = title.replace("{kingdom}", name).replace("{count}", String.valueOf(k.members().size()));
            String m = more.replace("{kingdom}", name).replace("{count}", String.valueOf(k.members().size()));
            List<String> lines = new ArrayList<>();
            for (Member member : k.members()) lines.add(line(member));
            if (lines.isEmpty()) lines.add(empty);
            List<String> parts = split(t, m, lines, LIMIT);
            for (int i = 0; i < parts.size(); i++) want.put(k.id() + "#" + i, parts.get(i));
        }
        return want;
    }

    /**
     * The calls that turn what was sent into {@code want}: a post for a slot with no message, an edit for a slot whose
     * text moved, a delete for a slot no longer wanted (a kingdom gone, or one that fits in fewer messages now). Only
     * ids in {@code ids} are ever touched, and those are Gord's own posts. Posts and edits in channel order, deletes last.
     */
    static List<Op> plan(Map<String, String> ids, Map<String, String> sent, LinkedHashMap<String, String> want) {
        List<Op> out = new ArrayList<>();
        for (var e : want.entrySet()) {
            String id = ids.getOrDefault(e.getKey(), "");
            if (id.isEmpty()) out.add(new Op(Kind.POST, e.getKey(), "", e.getValue()));
            else if (!e.getValue().equals(sent.get(e.getKey()))) out.add(new Op(Kind.EDIT, e.getKey(), id, e.getValue()));
        }
        for (var e : ids.entrySet()) {
            if (!want.containsKey(e.getKey()) && !e.getValue().isEmpty()) out.add(new Op(Kind.DELETE, e.getKey(), e.getValue(), ""));
        }
        return out;
    }
}
