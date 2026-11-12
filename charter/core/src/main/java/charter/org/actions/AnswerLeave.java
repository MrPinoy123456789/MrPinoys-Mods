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
import charter.org.OrgEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The answer to a request to leave: Release lets the member out, as an expel does (their personal grants end, and
 * with mercenaries closed they are no mercenary); Keep turns it down and starts the member's wait before they ask
 * again. Only those who may release answer: the kingdom's Lords (as players or their council's seats) and staff,
 * by {@link charter.org.Release#expelProblem}. {@code kingdom} is the root kingdom.
 */
public record AnswerLeave(OrgId kingdom, PlayerId player, boolean release) implements Action {

    public static final Reason NO_REQUEST = new Reason("leave_answer_none", "There is no such request to leave.");

    @Override
    public OrgId actingFor() {
        return kingdom;
    }

    @Override
    public Optional<Power> power() {
        return Optional.of(Power.MANAGE_MEMBERS);
    }

    private Optional<LeaveRequest> request(ActionContext ctx) {
        return ctx.state.leaveRequestOf(player).filter(r -> r.kingdom().equals(ctx.state.root(kingdom)));
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (request(ctx).isEmpty() || ctx.state.membership(player).isEmpty()) return Outcome.refuse(NO_REQUEST);
        Reason lordsOnly = charter.org.Release.expelProblem(ctx, kingdom);
        if (lordsOnly != null) return Outcome.refuse(lordsOnly);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        ctx.state.removeLeaveRequest(player);
        if (!release) {
            ctx.state.player(player).leaveKeptAt = ctx.now;
            return List.of();
        }
        OrgId org = ctx.state.membership(player).orElseThrow().org();
        List<HistoryEvent> events = new ArrayList<>(charter.grant.PersonalGrants.endForMember(ctx.state, player, ctx.now));
        ctx.state.leave(player, ctx.now);
        charter.org.Release.afterLeaving(ctx.state, ctx.knobs, player);
        events.add(new OrgEvents.Left(ctx.now, org, player));
        return events;
    }
}
