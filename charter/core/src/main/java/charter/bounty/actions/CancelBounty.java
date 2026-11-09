package charter.bounty.actions;

import charter.bounty.Bounties;
import charter.bounty.Bounty;
import charter.bounty.BountyReasons;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.List;
import java.util.Optional;

/** An operator takes the bounty on this player off the board. The poster gets the whole escrow back; the fee stays gone. */
public record CancelBounty(PlayerId target) implements Action {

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
        if (!ctx.admin()) return Outcome.refuse(BountyReasons.ADMIN_ONLY);
        if (ctx.state.bounties.on(target).isEmpty()) return Outcome.refuse(BountyReasons.NONE);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Bounty b = ctx.state.bounties.on(target).orElseThrow();
        return Bounties.cancel(ctx.state, b, ctx.now);
    }
}
