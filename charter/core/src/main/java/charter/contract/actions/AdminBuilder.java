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
 * An operator gives a player builder for some minutes, or ends it with zero. Core holds when it ends; the fabric side
 * grants the LuckPerms group, and at the end puts the player back in survival, which LuckPerms does not do.
 */
public record AdminBuilder(PlayerId player, int minutes) implements Action {
    private static final long MINUTE = 60_000L;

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
        if (!ctx.admin() || minutes < 0) return Outcome.refuse(OrgReasons.NOT_YOU);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        ctx.state.player(player).builderUntil = minutes == 0 ? 0 : ctx.now + minutes * MINUTE;
        return List.of(new ContractEvents.AdminBuilderSet(ctx.now, player, minutes));
    }
}
