package charter.gates;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Actor;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.org.OrgReasons;

import java.util.List;
import java.util.Optional;

/**
 * Writes a Five Gates win into the Chronicle. Nobody chooses this: Pocket Dungeons reports the result, so it runs as
 * the rules' own act. An operator's would be marked admin, and the public feed the Herald drafts from leaves those out.
 */
public record RecordGatesWon(OrgId kingdom, int lives) implements Action {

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
        if (!(ctx.actor instanceof Actor.System)) return Outcome.refuse(OrgReasons.NOT_YOU);
        if (ctx.state.org(kingdom).isEmpty()) return Outcome.refuse(OrgReasons.NOT_YOU);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        return List.of(new GatesEvents.Won(ctx.now, kingdom, lives + (lives == 1 ? " life" : " lives")));
    }
}
