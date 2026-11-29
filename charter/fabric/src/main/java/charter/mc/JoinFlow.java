package charter.mc;

import charter.history.History;
import charter.org.OrgEvents;

import java.util.List;
import java.util.Optional;

/**
 * One server log line per step a new player takes from login to a kingdom, all under one tag so staff can grep the
 * whole flow: {@code grep "\[Join flow\]" latest.log}. Never a link code. No Minecraft types, so plain tests run it.
 */
public final class JoinFlow {

    public static final String PREFIX = "[Join flow] ";

    private JoinFlow() {
    }

    /** The player, with their Discord account when known: {@code BloodOX (Discord 123)}. */
    public static String who(String name, String discord) {
        return discord == null || discord.isBlank() ? name : name + " (Discord " + discord + ")";
    }

    /** One line: the prefix, who, and what happened. */
    public static String line(String who, String step) {
        return PREFIX + who + ": " + step;
    }

    /** What a code step did: the player's live code given back with a fresh lifetime, or a new one. */
    public static String code(boolean kept) {
        return kept ? "code kept (extended)" : "code new";
    }

    /** The kingdom side of the flow, from the history: asked, accepted, denied, lapsed, joined. Empty for anything else. */
    public static Optional<String> at(List<History.Entry> entries, int i, Describe describe) {
        History.Entry entry = entries.get(i);
        return switch (entry.event()) {
            case OrgEvents.Asked e -> Optional.of(line(describe.player(e.player()), "asked to join " + describe.org(e.org())));
            case OrgEvents.Admitted e -> Optional.of(line(describe.player(e.player()),
                    "request to join " + describe.org(e.org()) + " accepted by " + JoinLog.name(entry.actor(), describe)));
            case OrgEvents.Rejected e -> Optional.of(line(describe.player(e.player()),
                    "request to join " + describe.org(e.org()) + " denied by " + JoinLog.name(entry.actor(), describe)));
            case OrgEvents.RequestLapsed e -> Optional.of(line(describe.player(e.player()), "request to join " + describe.org(e.org()) + " lapsed"));
            default -> JoinLog.at(entries, i, describe).map(join -> line(describe.player(join.player()),
                    "joined " + describe.org(join.org()) + ", " + join.how()));
        };
    }
}
