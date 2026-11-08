package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.org.GuestEvents;
import charter.org.Guests;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

/** Turns one of the four rights on or off for a guest role. Every guest holding the role has the change at once. */
public record SetGuestRoleRight(OrgId kingdom, String role, Guests.Right right, boolean on) implements Action {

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
        Optional<Guests.Role> found = ctx.state.guests.role(kingdom, role);
        if (found.isEmpty() || right == null) return Outcome.refuse(Guests.NO_ROLE);
        if (found.get().allows(right) == on) return Outcome.refuse(Guests.UNCHANGED);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        var roles = ctx.state.guests.edit(kingdom);
        Guests.Role old = roles.get(role);
        EnumSet<Guests.Right> rights = EnumSet.noneOf(Guests.Right.class);
        rights.addAll(old.rights());
        if (on) rights.add(right);
        else rights.remove(right);
        roles.put(role, new Guests.Role(role, old.name(), rights));
        return List.of(new GuestEvents.GuestRoleRightSet(ctx.now, kingdom, role, old.name(), right, on));
    }
}
