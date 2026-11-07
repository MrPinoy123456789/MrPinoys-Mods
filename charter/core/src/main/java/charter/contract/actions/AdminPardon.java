package charter.contract.actions;

import charter.contract.ContractEvents;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.OrgReasons;

import java.util.List;
import java.util.Optional;

/** An operator ends the wait of an {@link AdminExecute} early. A player with no such wait is refused. */
public record AdminPardon(PlayerId player) implements Action {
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
        long until = ctx.state.knownPlayer(player).map(r -> r.executedUntil).orElse(0L);
        if (!ctx.admin() || until <= ctx.now) return Outcome.refuse(OrgReasons.NOT_YOU);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        ctx.state.player(player).executedUntil = 0;
        return List.of(new ContractEvents.AdminPardoned(ctx.now, player));
    }
}
