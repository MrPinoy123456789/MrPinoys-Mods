package charter.mc;

import charter.gov.GovEvents;
import charter.history.History;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.npc.NpcBook;
import charter.org.OrgEvents;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * How each player got into a kingdom, read from the history: asked and let in, invited, added by an operator, seated
 * by an operator, or founding it. Written to the server log as it happens, and looked up with the {@code faction
 * joins} and {@code faction howjoined} commands. Old joins show too, because the history keeps every one.
 */
public final class JoinLog {

    /** How many {@code faction joins} shows. */
    public static final int SHOWN = 10;

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC);

    /** One way in. */
    public record Join(long at, PlayerId player, OrgId org, String how) {
    }

    private JoinLog() {
    }

    /** The newest joins first, at most {@code limit}. A null {@code org} or {@code player} means any. */
    public static List<Join> recent(History history, Describe describe, OrgId org, PlayerId player, int limit) {
        List<History.Entry> entries = history.entries();
        List<Join> out = new ArrayList<>();
        for (int i = entries.size() - 1; i >= 0 && out.size() < limit; i--) {
            Optional<Join> join = at(entries, i, describe);
            if (join.isEmpty()) continue;
            if (org != null && !org.equals(join.get().org())) continue;
            if (player != null && !player.equals(join.get().player())) continue;
            out.add(join.get());
        }
        return out;
    }

    /** The join entry {@code i} records, if it records one. */
    public static Optional<Join> at(List<History.Entry> entries, int i, Describe describe) {
        History.Entry entry = entries.get(i);
        return switch (entry.event()) {
            case OrgEvents.Joined e -> Optional.of(new Join(e.at(), e.player(), e.org(), how(entries, i, e, describe)));
            case OrgEvents.Founded e when !e.founder().equals(NpcBook.LORD) ->
                    Optional.of(new Join(e.at(), e.founder(), e.org(), Text.get("join_log.founded")));
            case GovEvents.OfficeFilled e when entry.admin() && !joinedBefore(entries, i, e.holder(), e.org()) ->
                    Optional.of(new Join(e.at(), e.holder(), e.org(), Text.get("join_log.seated", "who", name(entry.actor(), describe))));
            default -> Optional.empty();
        };
    }

    private static String how(List<History.Entry> entries, int i, OrgEvents.Joined joined, Describe describe) {
        History.Entry entry = entries.get(i);
        if (entry.admin()) return Text.get("join_log.op", "who", name(entry.actor(), describe));
        if (i > 0 && entries.get(i - 1).event() instanceof OrgEvents.Admitted a && a.player().equals(joined.player())) {
            return Text.get("join_log.admitted", "who", name(entries.get(i - 1).actor(), describe));
        }
        for (int k = i - 1; k >= 0; k--) {
            if (entries.get(k).event() instanceof OrgEvents.Invited inv && inv.org().equals(joined.org())
                    && inv.player().equals(joined.player())) {
                return Text.get("join_log.invited", "who", name(entries.get(k).actor(), describe));
            }
        }
        return Text.get("join_log.unknown");
    }

    private static boolean joinedBefore(List<History.Entry> entries, int i, PlayerId player, OrgId org) {
        for (int k = i - 1; k >= 0; k--) {
            if (entries.get(k).event() instanceof OrgEvents.Joined j && j.player().equals(player) && j.org().equals(org)) return true;
            if (entries.get(k).event() instanceof OrgEvents.Founded f && f.founder().equals(player) && f.org().equals(org)) return true;
        }
        return false;
    }

    /** A person's name from a history actor: {@code player:<uuid>} or {@code admin:<name>}. */
    private static String name(String actor, Describe describe) {
        String rest = actor.substring(actor.indexOf(':') + 1);
        if (!actor.startsWith("player:")) return rest;
        try {
            return describe.player(new PlayerId(UUID.fromString(rest)));
        } catch (IllegalArgumentException notAnId) {
            return rest;
        }
    }

    public static String line(Join join, Describe describe) {
        return Text.get("join_log.line", "when", WHEN.format(Instant.ofEpochMilli(join.at())),
                "player", describe.player(join.player()), "org", describe.org(join.org()), "how", join.how());
    }
}
