package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.org.GuestEvents;
import charter.org.Guests;
import charter.org.Ranks;

import java.util.List;
import java.util.Optional;

/** A guest role takes a new name. Names are cleaned as rank names are. */
public record RenameGuestRole(OrgId kingdom, String role, String name) implements Action {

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
        if (found.isEmpty()) return Outcome.refuse(Guests.NO_ROLE);
        Optional<String> clean = Ranks.clean(name);
        if (clean.isEmpty()) return Outcome.refuse(Guests.BAD_NAME);
        if (clean.get().equals(found.get().name())) return Outcome.refuse(Guests.UNCHANGED);
        if (ctx.state.guests.nameTaken(kingdom, clean.get(), role)) return Outcome.refuse(Guests.NAME_TAKEN);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        String clean = Ranks.clean(name).orElseThrow();
        var roles = ctx.state.guests.edit(kingdom);
        Guests.Role old = roles.get(role);
        roles.put(role, new Guests.Role(role, clean, old.rights()));
        return List.of(new GuestEvents.GuestRoleRenamed(ctx.now, kingdom, role, old.name(), clean));
    }
}
