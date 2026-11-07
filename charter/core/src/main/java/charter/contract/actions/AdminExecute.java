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

/**
 * An operator executes a player, with no prison and no sentence behind it: an execution by ticket, or one the rules
 * already allow. The fabric side kills the player once, inventory kept, and core holds the wait
 * ({@link charter.contract.Justice#respawnDelayLeft}). A wait of zero is time served: the death and nothing more.
 */
public record AdminExecute(PlayerId player, long waitMillis, String crime) implements Action {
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
        if (!ctx.admin() || waitMillis < 0) return Outcome.refuse(OrgReasons.NOT_YOU);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        ctx.state.player(player).executedUntil = waitMillis == 0 ? 0 : ctx.now + waitMillis;
        return List.of(new ContractEvents.AdminExecuted(ctx.now, player, waitMillis, crime));
    }
}
