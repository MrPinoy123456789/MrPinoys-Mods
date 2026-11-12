package charter.contract.actions;

import charter.contract.Justice;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.OrgReasons;
import charter.contract.Term;

import java.util.List;
import java.util.Optional;

/**
 * Staff make a player a prisoner (confined in one of {@code kingdom}'s cells) or bonded (to its keep), as the war rules
 * decide (docs/WAR_RULES_TEMPORARY.md, "prisoner and bonded", 2026-11-10): for a war for a person, a capture staff
 * put right, or a sentence a judge could not give. No arrest is needed, and the kingdom's cooldown and the weekly
 * total do not stop staff; every term cap, the usable cell and {@code labourTerms} for a bond still apply. The
 * kingdom is the one whose cell or keep holds them, and it is named in the Chronicle as the imposer.
 */
public record AdminImprison(PlayerId prisoner, OrgId kingdom, List<Term> terms) implements Action {

    @Override
    public OrgId actingFor() {
        return null;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.admin()) return Outcome.refuse(OrgReasons.NOT_YOU);
        if (ctx.state.org(kingdom).isEmpty()) return Outcome.refuse(charter.engine.Reason.NO_SUCH_ORG);
        Justice.Plan plan = Justice.planStaff(ctx, kingdom, prisoner, terms);
        return plan.ok() ? Outcome.OK : Outcome.refuse(plan.refusal());
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        return Justice.impose(ctx, kingdom, prisoner, Justice.planStaff(ctx, kingdom, prisoner, terms)).events();
    }
}
