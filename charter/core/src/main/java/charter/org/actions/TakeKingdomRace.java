package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.MemberRecord;
import charter.org.OrgReasons;
import charter.org.Organization;
import charter.org.PlayerRecord;

import java.util.List;
import java.util.Optional;

/**
 * A member whose race is not their kingdom's (a Goblin or a Shel'dorian, who keep their race in any kingdom, or anyone in
 * a kingdom that lets in every race) takes on their kingdom's race, for good (owner, 2026-11-26). Nothing else about the
 * player changes. A kingdom the operators keep for themselves has no race to take this way.
 */
public record TakeKingdomRace(PlayerId player) implements Action {

    @Override
    public OrgId actingFor() {
        return null;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    /** The kingdom whose race this member may take now, or empty when there is none to take. */
    public static Optional<OrgId> offered(charter.state.CharterState state, PlayerId player) {
        Optional<MemberRecord> membership = state.membership(player);
        if (membership.isEmpty()) return Optional.empty();
        OrgId kingdom = state.root(membership.get().org());
        Organization org = state.org(kingdom).orElse(null);
        if (org == null || !org.exists() || org.npc || org.adminKingdom || org.raceOnly) return Optional.empty();
        // Already of the kingdom's race: a newcomer's Human taken in by Aurelia has nothing to take.
        if (state.raceOf(player).map(kingdom::equals).orElse(false)) return Optional.empty();
        return Optional.of(kingdom);
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.admin() && !player.equals(ctx.player())) return Outcome.refuse(OrgReasons.NOT_YOU);
        if (ctx.state.membership(player).isEmpty()) return Outcome.refuse(OrgReasons.NOT_A_MEMBER);
        if (offered(ctx.state, player).isEmpty()) return Outcome.refuse(OrgReasons.RACE_NOT_TAKEN);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        OrgId kingdom = offered(ctx.state, player).orElseThrow();
        PlayerRecord record = ctx.state.player(player);
        record.race = kingdom;
        record.noRace = false;
        record.keepsRace = false;
        return List.of();
    }
}
