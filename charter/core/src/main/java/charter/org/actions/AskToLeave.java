package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.LeaveRequest;
import charter.org.OrgReasons;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A member asks to be let out of their kingdom (owner, 2026-11-12). Someone who may leave alone (a Lord, or anyone
 * with {@code membersCanLeave} on) just leaves instead. One open request at a time, and after a Keep the member waits
 * {@code leaveRequestCooldownHours} before asking again. No Chronicle line: the book and Discord show the request.
 */
public record AskToLeave(PlayerId player) implements Action {

    public static final Reason JUST_LEAVE = new Reason("leave_ask_just_leave", "You can leave on your own.");
    public static final Reason ALREADY = new Reason("leave_ask_already", "You already asked. Wait for your Lord.");
    public static final Reason COOLDOWN = new Reason("leave_ask_cooldown", "Your Lord said no. Ask again later.");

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
        if (ctx.state.membership(player).isEmpty()) return Outcome.refuse(OrgReasons.NOT_A_MEMBER);
        if (charter.org.Release.leaveProblem(ctx, player) == null && !ctx.admin()) return Outcome.refuse(JUST_LEAVE);
        if (ctx.state.leaveRequestOf(player).isPresent()) return Outcome.refuse(ALREADY);
        long kept = ctx.state.knownPlayer(player).map(r -> r.leaveKeptAt).orElse(0L);
        long wait = Durations.hours(Math.max(0, ctx.knobs.leaveRequestCooldownHours));
        if (kept > 0 && ctx.now - kept < wait) {
            long hours = Math.max(1, (kept + wait - ctx.now + Durations.hours(1) - 1) / Durations.hours(1));
            return Outcome.refuse(COOLDOWN.with("Your Lord said no. Ask again in " + hours + (hours == 1 ? " hour." : " hours.")));
        }
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        OrgId kingdom = ctx.state.root(ctx.state.membership(player).orElseThrow().org());
        ctx.state.addLeaveRequest(new LeaveRequest(kingdom, player, ctx.now));
        return List.of();
    }
}
