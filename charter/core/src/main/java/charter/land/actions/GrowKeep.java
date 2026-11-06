package charter.land.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.land.Core;
import charter.land.LandGraph;
import charter.land.LandReasons;

import java.util.List;
import java.util.Optional;

/**
 * An operator grows a kingdom's keep out to the current {@code keepRadiusChunks} without moving it. Only the missing
 * keep chunks are laid down; land already held is left alone. Refused, with nothing changed, when a needed chunk is
 * held by anyone else or the grown plot would break the keep gap. Running it again changes nothing.
 */
public record GrowKeep(OrgId org) implements Action {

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
        if (!ctx.admin()) return Outcome.refuse(LandReasons.OPERATOR_ONLY);
        if (ctx.state.org(org).isEmpty()) return Outcome.refuse(charter.engine.Reason.NO_SUCH_ORG);
        if (ctx.state.org(org).get().npc) return Outcome.refuse(LandReasons.OPERATOR_ONLY);
        Optional<Core> keep = MoveKeep.keepOf(ctx, org);
        if (keep.isEmpty()) return Outcome.refuse(LandReasons.NO_SUCH_CORE);
        var plan = new LandGraph(ctx.state, ctx.knobs).growPlan(keep.get());
        if (plan.refusal().isPresent()) return Outcome.refuse(plan.refusal().get());
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Core keep = MoveKeep.keepOf(ctx, org).orElseThrow();
        return new LandGraph(ctx.state, ctx.knobs).growKeep(keep, ctx.now);
    }
}
