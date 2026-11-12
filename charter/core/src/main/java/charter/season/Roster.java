package charter.season;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.MemberRecord;
import charter.org.Organization;
import charter.org.PlayerRecord;
import charter.state.CharterState;
import charter.time.Durations;

/**
 * The war roster (owner, 2026-11-12, docs/2026-11-12-war-roster-proposal.md option A): a member fights for their
 * kingdom only after {@code warMemberDays} in it. Fighting is any mode that scores for a side: the war hour, beef wars
 * and throne challenges, outpost caps, holds and horns, a war's attackers and the Five Gates. Everything else (building,
 * farming, supplies, open world PvP) is untouched.
 *
 * <p>Time in a kingdom is {@link MemberRecord#inKingdomSince}, which a move inside the kingdom keeps. Staff may allow a
 * player whatever their days, or deny one. Mercenaries are in no kingdom and keep their own Guild gates; only a staff
 * deny reaches them here. A kingdom founded less than the same days ago cannot be horned or declared on.
 */
public final class Roster {

    public static final String TOO_NEW_KEY = "roster_too_new";
    public static final Reason BENCHED = new Reason("roster_benched", "Staff have benched you from war.");
    public static final Reason NOT_ON_THRONE = new Reason("roster_not_throne",
            "Only those in the kingdom before the challenge started fight it.");
    public static final String NEW_KINGDOM_KEY = "roster_new_kingdom";

    private Roster() {
    }

    private static long need(Knobs knobs) {
        return Durations.days(Math.max(0, knobs.warMemberDays));
    }

    /** Milliseconds before this player may fight for their kingdom: 0 when they may, Long.MAX_VALUE with no kingdom or a deny. */
    public static long left(CharterState state, Knobs knobs, long now, PlayerId player) {
        if (state.season.rosterDeny.contains(player)) return Long.MAX_VALUE;
        MemberRecord m = state.membership(player).orElse(null);
        if (m == null) return Long.MAX_VALUE;
        if (state.season.rosterAllow.contains(player)) return 0;
        return Math.max(0, m.inKingdomSince() + need(knobs) - now);
    }

    /** Whether this member may fight for their kingdom now. False for a player in no kingdom. */
    public static boolean mayFight(CharterState state, Knobs knobs, long now, PlayerId player) {
        return left(state, knobs, now, player) == 0;
    }

    /** Why this member may not fight for their kingdom now, or null when they may (or are in no kingdom and not denied). */
    public static Reason refusal(CharterState state, Knobs knobs, long now, PlayerId player) {
        if (state.season.rosterDeny.contains(player)) return BENCHED;
        MemberRecord m = state.membership(player).orElse(null);
        if (m == null) return null;
        long left = left(state, knobs, now, player);
        if (left == 0) return null;
        String kingdom = state.org(state.root(m.org())).map(Organization::name).orElse("your kingdom");
        return new Reason(TOO_NEW_KEY, "You can fight for " + kingdom + " in " + shortTime(left) + ".");
    }

    /**
     * The side this player counts for in an outpost fight: {@link Seasons#sideOf} for a member who may fight or a
     * contracted mercenary, null for a member still too new or anyone staff denied. Who may walk into their own plot
     * stays {@link Seasons#sideOf}.
     */
    public static OrgId fighterSide(CharterState state, Knobs knobs, long now, PlayerId player) {
        OrgId side = Seasons.sideOf(state, player);
        if (side == null || state.season.rosterDeny.contains(player)) return null;
        if (state.membership(player).isPresent() && !mayFight(state, knobs, now, player)) return null;
        return side;
    }

    // ---- new kingdoms ----

    /** Milliseconds this kingdom is still too new to be horned or declared on; 0 when it may be. */
    public static long newKingdomLeft(CharterState state, Knobs knobs, long now, OrgId kingdom) {
        if (kingdom == null) return 0;
        Organization org = state.org(state.root(kingdom)).orElse(null);
        if (org == null || org.npc || org.adminKingdom) return 0;
        return Math.max(0, org.foundedAt + need(knobs) - now);
    }

    /** Why nobody may horn or declare on this kingdom yet, or null. */
    public static Reason newKingdomRefusal(CharterState state, Knobs knobs, long now, OrgId kingdom) {
        long left = newKingdomLeft(state, knobs, now, kingdom);
        if (left == 0) return null;
        String name = state.org(state.root(kingdom)).map(Organization::name).orElse("That kingdom");
        return new Reason(NEW_KINGDOM_KEY, name + " is new. It can be attacked in " + shortTime(left) + ".");
    }

    // ---- throne challenges ----

    /**
     * Takes the challenge's roster as it starts: members of the kingdom with the roster's days in it, and rebels who had
     * as long in the kingdom before they split from it. Staff allows count; nobody added later fights it.
     */
    public static void takeThroneRoster(CharterState state, Knobs knobs, SeasonBook.Throne t) {
        long need = need(knobs);
        for (MemberRecord m : state.allMemberships()) {
            OrgId root = state.root(m.org());
            boolean allowed = state.season.rosterAllow.contains(m.player());
            if (root.equals(t.kingdom)) {
                if (allowed || t.startedAt - m.inKingdomSince() >= need) t.roster.add(m.player());
            } else if (root.equals(t.rebels)) {
                if (allowed || rebelTime(state, m, t.kingdom) >= need) t.roster.add(m.player());
            }
        }
        t.rosterTaken = true;
        state.season.touched();
    }

    /** How long a rebel was in the kingdom before the split: from when they joined it to when they left it. */
    static long rebelTime(CharterState state, MemberRecord m, OrgId kingdom) {
        PlayerRecord record = state.knownPlayer(m.player()).orElse(null);
        if (record == null || !kingdom.equals(record.formerKingdom) || record.formerKingdomSince <= 0) return 0;
        // A leave with no clock: they went straight to the rebels, so the split is when they joined them.
        long split = record.formerLeftAt > 0 ? record.formerLeftAt : m.inKingdomSince();
        return Math.max(0, split - record.formerKingdomSince);
    }

    /** Whether this player may fight the beef war of this challenge. */
    public static boolean onThroneRoster(SeasonBook.Throne t, PlayerId player) {
        return !t.rosterTaken || t.roster.contains(player);
    }

    // ---- words ----

    /** "3d 4h", "5h 12m", "12m": short enough for the action bar. */
    public static String shortTime(long millis) {
        if (millis <= 0) return "0m";
        long days = millis / Durations.DAY;
        long hours = millis % Durations.DAY / Durations.HOUR;
        long minutes = (millis % Durations.HOUR + Durations.MINUTE - 1) / Durations.MINUTE;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + Math.min(59, minutes) + "m";
        return Math.max(1, minutes) + "m";
    }
}
