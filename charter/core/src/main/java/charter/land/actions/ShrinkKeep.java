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
 * An operator shrinks one kingdom's keep to a smaller square without moving it (owner, 2026-11-26: the spawn keep). The
 * keep chunks outside the new square are given up, nothing else is touched, and the kingdom keeps that size when the
 * keep grows or moves. {@code radius} counts chunks from the core chunk each way: 1 is a 3 by 3, 4 is a 9 by 9.
 */
public record ShrinkKeep(OrgId org, int radius) implements Action {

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
        if (MoveKeep.keepOf(ctx, org).isEmpty()) return Outcome.refuse(LandReasons.NO_SUCH_CORE);
        LandGraph graph = new LandGraph(ctx.state, ctx.knobs);
        if (radius < 1 || radius >= graph.radiusOf(org)) return Outcome.refuse(LandReasons.KEEP_NOT_SMALLER);
        var plan = graph.shrinkPlan(MoveKeep.keepOf(ctx, org).orElseThrow(), radius);
        if (plan.refusal().isPresent()) return Outcome.refuse(plan.refusal().get());
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Core keep = MoveKeep.keepOf(ctx, org).orElseThrow();
        return new LandGraph(ctx.state, ctx.knobs).shrinkKeep(keep, radius, ctx.now);
    }
}
