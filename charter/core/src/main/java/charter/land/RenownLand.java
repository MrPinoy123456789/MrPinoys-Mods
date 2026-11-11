package charter.land;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.org.Organization;
import charter.state.CharterState;

/**
 * More land bought with Renown (the owner's catalogue, 2026-11-11): each buy adds claims to the kingdom's claim
 * cap, at most {@code renownLandMaxClaims} in all. A claim is one chunk of outlying land, the same unit the member
 * cap counts ({@link LandGraph#landCap}); keep and outpost chunks never count. Bought claims stack on top of the
 * member allowance and any staff bonus, and are kept apart from the staff bonus so staff setting {@code claimBonus}
 * never wipes a purchase. Owner's pick (A, 2026-11-11): bought claims may sit beside the keep plot even with
 * {@code keepClaims} off, as many as were bought, inside {@code keepRangeHops}; the keep's capacity grows by the same.
 *
 * <p>Charter only grants it. Charter Currency sells it (16 a buy) and runs
 * {@code charter admin land bonus "<kingdom>" <claims>}.
 */
public final class RenownLand {

    public static final Reason NOT_A_KINGDOM = new Reason("renown_land_not_a_kingdom", "Only a kingdom can buy more land.");
    public static final Reason MAXED = new Reason("renown_land_maxed", "Your kingdom already has all the extra land it can buy.");
    public static final Reason TOO_MANY = new Reason("renown_land_too_many", "That's more land than your kingdom can still buy.");

    private RenownLand() {
    }

    /** Claims bought, as the cap counts them (never past the knob). */
    public static int bonus(Organization org, Knobs knobs) {
        return Math.max(0, Math.min(org.renownLandClaims, Math.max(0, knobs.renownLandMaxClaims)));
    }

    /** Why these claims cannot be added now, or null when they can. */
    public static Reason grantProblem(CharterState state, Knobs knobs, OrgId kingdom, int claims) {
        Organization org = state.org(kingdom).orElse(null);
        if (org == null || !org.isTopLevel() || org.npc || org.raceOnly || org.adminKingdom) return NOT_A_KINGDOM;
        int left = Math.max(0, knobs.renownLandMaxClaims - org.renownLandClaims);
        if (left == 0) return MAXED;
        if (claims < 1 || claims > left) return TOO_MANY.with("That's more land than your kingdom can still buy. " + left + " claims left.");
        return null;
    }

    public static final Reason WRONG_STEP = new Reason("renown_land_wrong_step", "That land buy is out of order. Ask staff.");

    /** Buys made so far, in whole steps of {@code renownLandClaimsPerStep}. */
    public static int steps(Organization org, Knobs knobs) {
        return org.renownLandClaims / Math.max(1, knobs.renownLandClaimsPerStep);
    }

    /**
     * Why buy number {@code step} (counting from 1) cannot be granted now, or null when it can. The step must be the
     * next one, so a replayed grant is refused; land staff added by hand by a part step also refuses, which Currency
     * refunds.
     */
    public static Reason stepProblem(CharterState state, Knobs knobs, OrgId kingdom, int step) {
        Reason problem = grantProblem(state, knobs, kingdom, Math.max(1, knobs.renownLandClaimsPerStep));
        if (problem != null) return problem;
        Organization org = state.org(kingdom).orElseThrow();
        if (org.renownLandClaims % Math.max(1, knobs.renownLandClaimsPerStep) != 0 || step != steps(org, knobs) + 1) return WRONG_STEP;
        return null;
    }

    /** Adds the claims. The caller has checked {@link #grantProblem}. */
    public static void grant(CharterState state, OrgId kingdom, int claims) {
        state.org(kingdom).orElseThrow().renownLandClaims += claims;
    }
}
