package charter.contract.actions;

import charter.contract.Basis;
import charter.contract.Contract;
import charter.contract.ContractEvents;
import charter.contract.ContractReasons;
import charter.contract.Justice;
import charter.contract.Party;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.OrgReasons;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Staff clear a player's prisoner and bonded status: every live custody sentence on them ends (whoever gave it) and an
 * arrest still waiting for a sentence is let go. Each ended sentence is told as a pardon by the kingdom that gave it.
 */
public record AdminFree(PlayerId prisoner) implements Action {

    @Override
    public OrgId actingFor() {
        return null;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    private List<Contract> sentences(ActionContext ctx) {
        List<Contract> out = new ArrayList<>();
        for (Contract c : ctx.state.contracts.live()) {
            if (c.basis == Basis.CUSTODY && c.subject.equals(Party.of(prisoner))) out.add(c);
        }
        return out;
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.admin()) return Outcome.refuse(OrgReasons.NOT_YOU);
        if (sentences(ctx).isEmpty() && ctx.state.contracts.custodyOf(prisoner).isEmpty()) return Outcome.refuse(ContractReasons.NOT_HELD);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        List<HistoryEvent> events = new ArrayList<>();
        for (Contract c : sentences(ctx)) {
            Justice.endEarly(ctx.state, c, ctx.now, "freed by staff");
            events.add(new ContractEvents.Pardoned(ctx.now, c.id, prisoner, c.imposer.org()));
        }
        ctx.state.contracts.releaseCustody(prisoner);
        return events;
    }
}
