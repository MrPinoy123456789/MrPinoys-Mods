package charter.siege;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.org.Organization;
import charter.season.battle.Beefs;
import charter.state.CharterState;
import charter.time.Durations;

/**
 * War immunity bought with Renown (the owner's catalogue, 2026-11-11). While it runs nobody may declare a war or a
 * beef war on the kingdom. It cannot start while the kingdom is at war, or within {@code immunityRecentDeclareHours}
 * of a war or beef being declared on it; it ends at once if the kingdom declares one itself; and the next one waits
 * {@code immunityCooldownDays} from the moment the last one ended. All times are wall time.
 *
 * <p>Charter only grants it. Charter Currency sells it and runs {@code charter admin immunity grant "<kingdom>" <hours>}.
 */
public final class WarImmunity {

    public static final Reason NOT_A_KINGDOM = new Reason("immunity_not_a_kingdom", "Only a kingdom can buy immunity.");
    public static final Reason ALREADY = new Reason("immunity_already", "Already immune to war.");
    public static final Reason COOLDOWN = new Reason("immunity_cooldown", "Immunity is on cooldown.");
    public static final Reason AT_WAR = new Reason("immunity_at_war", "At war: immunity can't be bought now.");
    public static final Reason RECENT = new Reason("immunity_recent", "Declared on in the last day: immunity can't be bought yet.");
    /** Shown to whoever tries to declare on an immune kingdom. */
    public static final Reason TARGET_IMMUNE = new Reason("war_target_immune", "That kingdom is immune to war right now.");

    private WarImmunity() {
    }

    /** Whether the kingdom is immune to war declarations right now. */
    public static boolean active(CharterState state, OrgId kingdom, long now) {
        return state.org(state.root(kingdom)).map(o -> now < o.immuneUntil).orElse(false);
    }

    /** Wall time the next immunity may start; 0 when none has been bought. */
    public static long cooldownEnds(Organization org, Knobs knobs) {
        if (org.immuneUntil <= 0) return 0;
        return org.immuneUntil + Durations.days(Math.max(0, knobs.immunityCooldownDays));
    }

    /** Whether the kingdom is in a war, either side, declared or open: an outpost war goal or an open beef war. */
    public static boolean atWar(CharterState state, OrgId kingdom) {
        boolean goal = state.wars.goals.stream().anyMatch(g -> kingdom.equals(g.attacker) || kingdom.equals(g.defender));
        return goal || !Beefs.of(state, kingdom).isEmpty();
    }

    /** Why immunity cannot start for this kingdom now, or null when it can. */
    public static Reason buyProblem(CharterState state, Knobs knobs, long now, OrgId kingdom) {
        Organization org = state.org(kingdom).orElse(null);
        if (org == null || !org.isTopLevel() || org.npc || org.raceOnly || org.adminKingdom) return NOT_A_KINGDOM;
        if (now < org.immuneUntil) return ALREADY.with("Already immune to war for " + left(org.immuneUntil - now) + ".");
        long rest = cooldownEnds(org, knobs);
        if (now < rest) return COOLDOWN.with("Immunity is on cooldown for " + left(rest - now) + ".");
        if (atWar(state, kingdom)) return AT_WAR;
        long recent = Durations.hours(Math.max(0, knobs.immunityRecentDeclareHours));
        if (org.lastDeclaredOnAt > 0 && now - org.lastDeclaredOnAt < recent) return RECENT;
        return null;
    }

    /** Starts it. The caller has checked {@link #buyProblem}. */
    public static void start(CharterState state, Knobs knobs, long now, OrgId kingdom) {
        start(state, now, kingdom, knobs.immunityHours);
    }

    /** Starts it for this many hours (Currency names the hours it sold). The caller has checked {@link #buyProblem}. */
    public static void start(CharterState state, long now, OrgId kingdom, int hours) {
        Organization org = state.org(kingdom).orElseThrow();
        org.immuneFrom = now;
        org.immuneUntil = now + Durations.hours(Math.max(1, hours));
    }

    /**
     * A war or beef war was declared: the attacker's own immunity ends at once (its rest counts from now) and the
     * defender is marked as declared on, which holds off a purchase for {@code immunityRecentDeclareHours}.
     */
    public static void declared(CharterState state, long now, OrgId attacker, OrgId defender) {
        state.org(state.root(attacker)).ifPresent(o -> {
            if (now < o.immuneUntil) o.immuneUntil = now;
        });
        state.org(state.root(defender)).ifPresent(o -> o.lastDeclaredOnAt = now);
    }

    /** A short "2 days 3 hours" or "40 minutes", for chat. */
    public static String left(long millis) {
        long minutes = Math.max(1, (millis + 59_999) / 60_000);
        long days = minutes / (24 * 60);
        long hours = (minutes / 60) % 24;
        long mins = minutes % 60;
        if (days > 0) return days + (days == 1 ? " day" : " days") + (hours > 0 ? " " + hours + (hours == 1 ? " hour" : " hours") : "");
        if (hours > 0) return hours + (hours == 1 ? " hour" : " hours") + (mins > 0 ? " " + mins + (mins == 1 ? " minute" : " minutes") : "");
        return mins + (mins == 1 ? " minute" : " minutes");
    }
}
