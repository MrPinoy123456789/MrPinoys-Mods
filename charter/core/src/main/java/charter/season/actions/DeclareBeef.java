package charter.season.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.season.battle.Beefs;

import java.util.List;
import java.util.Optional;

/** A kingdom declares a Saturday beef war on another, for one of the fight times, and puts up its stake (Beefs). */
public record DeclareBeef(OrgId org, OrgId target, int slot) implements Action {

    @Override
    public OrgId actingFor() {
        return org;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.DECLARE_WAR);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (charter.siege.WarImmunity.active(ctx.state, target, ctx.now)) return Outcome.refuse(charter.siege.WarImmunity.TARGET_IMMUNE);
        // The war roster: a new kingdom cannot fight yet, so nobody may declare on it either.
        Reason young = charter.season.Roster.newKingdomRefusal(ctx.state, ctx.knobs, ctx.now, target);
        if (young != null) return Outcome.refuse(young);
        Reason problem = Beefs.declareProblem(ctx.state, ctx.knobs, ctx.now, org, target, slot);
        return problem == null ? Outcome.OK : Outcome.refuse(problem);
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        charter.siege.WarImmunity.declared(ctx.state, ctx.now, org, target);
        return Beefs.declare(ctx.state, ctx.knobs, ctx.now, org, target, slot);
    }
}
