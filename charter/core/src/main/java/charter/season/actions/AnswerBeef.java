package charter.season.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.season.battle.Beefs;

import java.util.List;
import java.util.Optional;

/** The kingdom a beef war was declared on accepts it (and puts up the same stake) or backs down, paying the fee. */
public record AnswerBeef(OrgId org, long beef, boolean accept) implements Action {

    @Override
    public OrgId actingFor() {
        return org;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.DECLARE_WAR);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        Reason problem = accept ? Beefs.acceptProblem(ctx.state, ctx.knobs, ctx.now, org, beef) : Beefs.backDownProblem(ctx.state, ctx.now, org, beef);
        return problem == null ? Outcome.OK : Outcome.refuse(problem);
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        return accept ? Beefs.accept(ctx.state, ctx.now, beef) : Beefs.backDown(ctx.state, ctx.knobs, ctx.now, beef, false);
    }
}
