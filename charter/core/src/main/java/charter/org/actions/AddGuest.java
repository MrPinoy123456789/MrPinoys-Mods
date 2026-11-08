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
import charter.org.Ranks;

import java.util.List;
import java.util.Optional;

/**
 * Lets an outside player onto the kingdom's land as one of its guest roles, for {@code durationMillis} (0 until
 * removed). Giving a guest a pass again changes their role and starts their time over. The end is worked out when the
 * action runs, so a vote that passes later still gives the whole time.
 */
public record AddGuest(OrgId kingdom, PlayerId player, String role, long durationMillis) implements Action {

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
        if (player == null) return Outcome.refuse(Guests.NO_PLAYER);
        if (Ranks.kingdomOf(ctx.state, player).map(kingdom::equals).orElse(false)) return Outcome.refuse(Guests.MEMBER);
        if (ctx.state.guests.role(kingdom, role).isEmpty()) return Outcome.refuse(Guests.NO_ROLE);
        if (durationMillis < 0 || durationMillis > Guests.MAX_TERM) return Outcome.refuse(Guests.BAD_TERM);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Guests book = ctx.state.guests;
        String from = book.live(ctx.state, kingdom, player, ctx.now)
                .flatMap(p -> book.role(kingdom, p.role())).map(Guests.Role::name).orElse(null);
        long until = durationMillis == 0 ? 0 : ctx.now + durationMillis;
        book.put(new Guests.Pass(kingdom, player, role, ctx.now, until));
        String name = book.role(kingdom, role).orElseThrow().name();
        return List.of(new GuestEvents.GuestAdded(ctx.now, kingdom, player, role, name, durationMillis, from));
    }
}
