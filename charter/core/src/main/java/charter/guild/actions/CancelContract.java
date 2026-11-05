package charter.guild.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.guild.Guild;
import charter.guild.GuildReasons;
import charter.guild.HireContract;
import charter.history.HistoryEvent;
import charter.id.OrgId;

import java.util.List;
import java.util.Optional;

/**
 * The kingdom takes a contract off the board. Unfilled slots come back at once, less {@code guildCancelFeePercent};
 * mercenaries who already signed keep working to the end of the term, so a Lord cannot pull their pay away. Works with
 * the Guild switched off, so coin is never stuck.
 */
public record CancelContract(OrgId org, long contract) implements Action {

    @Override
    public OrgId actingFor() {
        return org;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.SPEND);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        HireContract c = ctx.state.guild.contract(contract).orElse(null);
        if (c == null || c.closed) return Outcome.refuse(GuildReasons.NO_CONTRACT);
        if (!c.kingdom.equals(org)) return Outcome.refuse(GuildReasons.NOT_YOURS);
        if (c.cancelled) return Outcome.refuse(GuildReasons.ALREADY_CANCELLED);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        return Guild.cancel(ctx.state, ctx.knobs, ctx.state.guild.contract(contract).orElseThrow(), ctx.now);
    }
}
