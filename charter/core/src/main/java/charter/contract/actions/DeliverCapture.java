package charter.contract.actions;

import charter.contract.Custody;
import charter.contract.ContractEvents;
import charter.contract.Justice;
import charter.contract.Term;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A captor walked a captured player into one of the kingdom's cells (owner 2026-11-11). The rules run it, not the captor,
 * who may hold no judge power: the delivery gives {@code captureSentenceMinutes} in that cell, cut to the confinement caps
 * and the prisoner's week like any sentence, and a judge can change it later. The custody it records is only the
 * bookkeeping a sentence expects; it ends at once.
 *
 * <p>A staff capture ({@code staff}, owner 2026-11-12) gives {@code captureStaffSentenceMinutes} and, like
 * {@code admin imprison}, is not stopped by the kingdom's cooldown or the prisoner's weekly total.
 */
public record DeliverCapture(OrgId faction, PlayerId prisoner, PlayerId captor, CoreId keep, String cell, boolean staff) implements Action {

    public DeliverCapture(OrgId faction, PlayerId prisoner, PlayerId captor, CoreId keep, String cell) {
        this(faction, prisoner, captor, keep, cell, false);
    }

    private Justice.Plan plan(ActionContext ctx) {
        return staff ? Justice.planStaff(ctx, faction, prisoner, terms(ctx)) : Justice.planCapture(ctx, faction, prisoner, terms(ctx));
    }

    private List<Term> terms(ActionContext ctx) {
        long minutes = Math.max(staff ? ctx.knobs.captureStaffSentenceMinutes : ctx.knobs.captureSentenceMinutes, ctx.knobs.confinementMinMinutes);
        return List.of(new Term.Confinement(charter.time.Durations.minutes(minutes), keep, cell));
    }

    @Override
    public OrgId actingFor() {
        return faction;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    @Override
    public Outcome check(ActionContext ctx) {
        Justice.Plan plan = plan(ctx);
        return plan.ok() ? Outcome.OK : Outcome.refuse(plan.refusal());
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Justice.Plan plan = plan(ctx);
        ctx.state.contracts.holdInCustody(new Custody(prisoner, faction, captor, keep, ctx.now));
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new ContractEvents.Delivered(ctx.now, ctx.state.root(faction), prisoner, captor, cell));
        events.addAll(Justice.impose(ctx, faction, prisoner, plan).events());
        return events;
    }
}
