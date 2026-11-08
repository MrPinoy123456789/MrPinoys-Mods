package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.GuestEvents;
import charter.org.Guests;

import java.util.List;
import java.util.Optional;

/** Takes a guest's pass away: they are an outsider on the kingdom's land again. */
public record RemoveGuest(OrgId kingdom, PlayerId player) implements Action {

    @Override
    public OrgId actingFor() {
        return kingdom;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.MANAGE_GUESTS);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        Outcome k = GuestRules.kingdom(ctx, kingdom);
        if (k.refused()) return k;
        if (ctx.state.guests.pass(kingdom, player).isEmpty()) return Outcome.refuse(Guests.NOT_A_GUEST);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Guests book = ctx.state.guests;
        Guests.Pass gone = book.remove(kingdom, player).orElseThrow();
        String name = book.role(kingdom, gone.role()).map(Guests.Role::name).orElse(gone.role());
        return List.of(new GuestEvents.GuestRemoved(ctx.now, kingdom, player, name));
    }
}
