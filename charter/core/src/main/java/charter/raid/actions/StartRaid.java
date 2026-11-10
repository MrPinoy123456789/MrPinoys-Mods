package charter.raid.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.raid.Raid;
import charter.raid.RaidBook;
import charter.raid.RaidEvents;
import charter.raid.RaidReasons;
import charter.raid.Raids;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A mercenary blows the Raid Horn on a kingdom's land. The Writ leaves their wallet now, the raid opens after the notice
 * ({@code raidNoticeMinutes}, 0 by default) and runs for the window. The cooldowns start here, so a raid cut short still
 * spends them. {@code dimension} is where the horn was blown.
 */
public record StartRaid(PlayerId raider, OrgId kingdom, String dimension) implements Action {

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
        if (!ctx.admin() && !raider.equals(ctx.player())) return Outcome.refuse(RaidReasons.NOT_YOU);
        if (charter.season.WarWeek.restDay(ctx.knobs, ctx.now)) return Outcome.refuse(RaidReasons.REST_DAY);
        Reason problem = Raids.startProblem(ctx.state, ctx.knobs, ctx.now, raider, kingdom);
        return problem == null ? Outcome.OK : Outcome.refuse(problem);
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        RaidBook book = ctx.state.raids;
        long writ = ctx.hasProvider() ? ctx.knobs.raidWritMarks : 0;
        if (writ > 0 && !ctx.state.payment.chargePlayer(raider.value(), writ, Raids.WRIT_REASON)) {
            throw new IllegalStateException("The Writ was refused after the check passed");
        }
        Raid raid = new Raid();
        raid.id = book.nextId++;
        raid.raider = raider;
        raid.kingdom = kingdom;
        raid.dimension = dimension;
        raid.startedAt = ctx.now;
        raid.opensAt = ctx.now + Durations.minutes(ctx.knobs.raidNoticeMinutes);
        raid.endsAt = raid.opensAt + Durations.minutes(ctx.knobs.raidWindowMinutes);
        raid.writ = writ;
        book.raids.add(raid);
        book.strike(raider, kingdom, ctx.now);
        book.touched();
        return List.of(new RaidEvents.RaidStarted(ctx.now, raid.id, raider, kingdom, writ, raid.opensAt, raid.endsAt));
    }
}
