package charter.contract.actions;

import charter.contract.ContractEvents;
import charter.contract.ContractReasons;
import charter.contract.Justice;
import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.guild.Guild;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.PlayerRecord;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A kingdom names a mercenary a fugitive (kixra's rules; owner 2026-11-11): for {@code fugitiveDays} its members with the
 * arrest power may down and capture them anywhere, not only in a war fight. One fugitive per kingdom at a time, and one
 * kingdom per fugitive. Needs the judge power, as a sentence does.
 */
public record NameFugitive(OrgId faction, PlayerId player) implements Action {

    @Override
    public OrgId actingFor() {
        return faction;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.JUDGE);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.knobs.captureEnabled) return Outcome.refuse(ContractReasons.CAPTURE_OFF);
        if (player.equals(ctx.player())) return Outcome.refuse(ContractReasons.SELF);
        if (!Guild.mercenary(ctx.state, player)) return Outcome.refuse(ContractReasons.NOT_MERCENARY);
        OrgId root = ctx.state.root(faction);
        OrgId wanted = Justice.fugitiveOf(ctx.state, player, ctx.now);
        if (wanted != null && !ctx.state.root(wanted).equals(root)) return Outcome.refuse(ContractReasons.ALREADY_WANTED);
        PlayerId current = Justice.fugitiveOfKingdom(ctx.state, root, ctx.now);
        if (current != null && !current.equals(player)) return Outcome.refuse(ContractReasons.ONE_FUGITIVE);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        OrgId root = ctx.state.root(faction);
        PlayerRecord record = ctx.state.player(player);
        record.fugitiveOf = root;
        record.fugitiveUntil = ctx.now + Durations.days(Math.max(1, ctx.knobs.fugitiveDays));
        return List.of(new ContractEvents.FugitiveNamed(ctx.now, root, player, record.fugitiveUntil));
    }
}
