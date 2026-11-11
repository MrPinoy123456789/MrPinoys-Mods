package charter.contract.actions;

import charter.contract.ContractEvents;
import charter.contract.ContractReasons;
import charter.contract.Justice;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.PlayerRecord;

import java.util.List;
import java.util.Optional;

/** A kingdom stops hunting its fugitive before the naming runs out. Needs the judge power. */
public record ClearFugitive(OrgId faction, PlayerId player) implements Action {

    @Override
    public OrgId actingFor() {
        return faction;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.JUDGE);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        OrgId wanted = Justice.fugitiveOf(ctx.state, player, ctx.now);
        if (wanted == null || !ctx.state.root(wanted).equals(ctx.state.root(faction))) return Outcome.refuse(ContractReasons.NOT_WANTED);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        PlayerRecord record = ctx.state.player(player);
        OrgId was = record.fugitiveOf;
        record.fugitiveOf = null;
        record.fugitiveUntil = 0;
        return List.of(new ContractEvents.FugitiveCleared(ctx.now, was, player));
    }
}
