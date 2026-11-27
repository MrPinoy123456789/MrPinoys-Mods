package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.guild.Guild;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.OrgReasons;

import java.util.List;
import java.util.Optional;

/**
 * A Neutral picks the tag by their name: [Mercenary] or [Neutral] (owner, 2026-11-27, "Player picks"). It changes the
 * tag and their Discord roster section only; they do not become a mercenary. Real mercenaries and members have no pick.
 */
public record PickTag(PlayerId player, boolean mercenary) implements Action {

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
        if (!ctx.admin() && !player.equals(ctx.player())) return Outcome.refuse(OrgReasons.NOT_YOU);
        if (!Guild.neutral(ctx.state, player)) return Outcome.refuse(OrgReasons.NOT_NEUTRAL);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        ctx.state.player(player).showMercenary = mercenary;
        return List.of();
    }
}
