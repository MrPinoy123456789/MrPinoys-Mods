package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.gov.Deciders;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.org.OrgEvents;
import charter.org.Organization;

import java.util.List;
import java.util.Optional;

/**
 * Sets the banner a kingdom flies on its outposts and the hill (owner, 2026-11-12). {@code banner} is what the fabric
 * side stores ({@code {"item": id, "patterns": [...]}}); empty clears it back to a plain white banner. Who may: staff,
 * or the kingdom's deciders, as for a rename. A kingdom only, not a sub-faction.
 */
public record SetBanner(OrgId org, String banner) implements Action {

    public static final Reason NOT_KINGDOM = new Reason("banner_not_kingdom", "Only a kingdom flies a banner.");
    public static final Reason BAD = new Reason("banner_bad", "That is not a banner.");
    public static final Reason SAME = new Reason("banner_same", "That is already the banner.");

    /** Longer than any real banner's patterns; keeps junk out of the save. */
    public static final int MAX_LENGTH = 4096;

    @Override
    public OrgId actingFor() {
        return org;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.APPOINT);
    }

    @Override
    public boolean reserved(ActionContext ctx) {
        return Deciders.membersDecide(ctx.state, org);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        Optional<Organization> o = ctx.state.org(org);
        if (o.isEmpty() || !o.get().exists() || !o.get().isTopLevel()) return Outcome.refuse(NOT_KINGDOM);
        String want = banner == null ? "" : banner.strip();
        if (want.length() > MAX_LENGTH || (!want.isEmpty() && !want.startsWith("{"))) return Outcome.refuse(BAD);
        if (want.equals(o.get().people.banner == null ? "" : o.get().people.banner)) return Outcome.refuse(SAME);
        return Deciders.of(ctx.state, org).map(d -> Deciders.gate(ctx, d, false)).orElse(Outcome.OK);
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Organization o = ctx.state.org(org).orElseThrow();
        String want = banner == null ? "" : banner.strip();
        o.people.banner = want;
        return List.of(new OrgEvents.BannerSet(ctx.now, org, !want.isEmpty(), want.isEmpty()));
    }
}
