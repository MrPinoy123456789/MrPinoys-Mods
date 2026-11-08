package charter.guild.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.guild.Assignment;
import charter.guild.Guild;
import charter.guild.GuildBook;
import charter.guild.GuildEvents;
import charter.guild.GuildReasons;
import charter.guild.HireContract;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.PlayerRecord;

import java.util.List;
import java.util.Optional;

/** A mercenary signs a contract from the board. Nothing moves yet: coin moves only on a verified result. */
public record AcceptContract(PlayerId player, long contract) implements Action {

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
        if (!ctx.knobs.guildEnabled) return Outcome.refuse(GuildReasons.SHUT);
        if (!ctx.admin() && !player.equals(ctx.player())) return Outcome.refuse(GuildReasons.NOT_YOU);
        GuildBook book = ctx.state.guild;
        HireContract c = book.contract(contract).orElse(null);
        if (c == null || c.closed || c.cancelled) return Outcome.refuse(GuildReasons.NO_CONTRACT);
        if (!Guild.mercenary(ctx.state, player)) return Outcome.refuse(GuildReasons.NOT_A_MERC);
        if (c.assignment(player).isPresent()) return Outcome.refuse(GuildReasons.ALREADY_ON);
        if (c.openSlots() <= 0) return Outcome.refuse(GuildReasons.FULL);
        if (book.activeFor(player).size() >= ctx.knobs.guildActiveContractsPerMerc) return Outcome.refuse(GuildReasons.BUSY);
        PlayerRecord record = ctx.state.player(player);
        if (Guild.tenureLeft(record, ctx.knobs, ctx.now) > 0) return Outcome.refuse(GuildReasons.TOO_NEW);
        if (Guild.recentlyLeft(record, c.kingdom, ctx.knobs, ctx.now)) return Outcome.refuse(GuildReasons.FORMER_MEMBER);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        HireContract c = ctx.state.guild.contract(contract).orElseThrow();
        c.assignments.add(new Assignment(player, ctx.state.siegeClock.now()));
        ctx.state.guild.touched();
        if (c.outposts()) return List.of(new GuildEvents.OutpostContractAccepted(ctx.now, c.id, player, c.kingdom));
        return List.of(new GuildEvents.ContractAccepted(ctx.now, c.id, player, c.kingdom, c.target));
    }
}
