package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.OrgReasons;
import charter.org.Organization;

import java.util.List;
import java.util.Optional;

/**
 * A player with no organization chooses the race of an ordinary kingdom and becomes a mercenary: they may wield that
 * race's weapons, but belong to no kingdom, hold no land and answer to no one. Kingdoms the operators have marked as
 * admin kingdoms cannot be chosen. Someone who already has a race (a former member) can be a mercenary of that race, but
 * cannot choose another;  the race changes only when they join a kingdom that
 * is not mixed (they take on its race; a race with no kingdom is kept), or when an operator sets it.
 */
public record ChooseMercenaryRace(PlayerId player, OrgId kingdom) implements Action {

    @Override
    public OrgId actingFor() {
        return null;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    /**
     * A race a newcomer may pick without a kingdom: one with no kingdom (the Shel'dorian, the Goblins) or a kingdom's open
     * race (Human). The only races to pick while mercenaries are closed, and the only ones open before linking Discord.
     */
    public static boolean kingdomless(ActionContext ctx, OrgId id) {
        return kingdomless(ctx.state, id);
    }

    /** As above, from the state alone: the one test the book's race page and this action share. */
    public static boolean kingdomless(charter.state.CharterState state, OrgId id) {
        return state.org(id).map(o -> o.exists() && (o.raceOnly || (o.openRace && o.isTopLevel() && !o.npc && !o.adminKingdom))).orElse(false);
    }

    /** True when this player's own pick may make a mercenary: Discord linked, as joining a kingdom needs (owner, 2026-11-26). */
    static boolean linked(ActionContext ctx, PlayerId player) {
        return ctx.admin() || ctx.state.joinGate.test(player);
    }

    /** True when a mercenary may take the race of this organization. */
    public static boolean choosable(ActionContext ctx, OrgId id) {
        Organization org = ctx.state.org(id).orElse(null);
        return org != null && org.isTopLevel() && org.exists() && !org.npc && !org.adminKingdom;
    }

    @Override
    public Outcome check(ActionContext ctx) {
        if (!ctx.admin() && !player.equals(ctx.player())) return Outcome.refuse(OrgReasons.NOT_YOU);
        if (ctx.state.membership(player).isPresent()) return Outcome.refuse(OrgReasons.MERC_IN_ORG);
        // Closed (owner, 2026-11-12): only a kingdomless race may still be picked, and it makes a guest, not a mercenary.
        if (!ctx.knobs.mercenaryChoiceEnabled && !ctx.admin() && !kingdomless(ctx, kingdom)) return Outcome.refuse(OrgReasons.MERC_CLOSED);
        // Becoming a mercenary needs a linked Discord, as joining a kingdom does; a kingdomless race is open before linking.
        if (!kingdomless(ctx, kingdom) && !linked(ctx, player)) return Outcome.refuse(OrgReasons.NOT_LINKED);
        // A player who already has a race becomes a mercenary of that race, whatever it is.
        if (ctx.state.raceOf(player).map(kingdom::equals).orElse(false)) return Outcome.OK;
        if (!choosable(ctx, kingdom)) return Outcome.refuse(OrgReasons.MERC_NOT_A_RACE);
        if (!ctx.admin() && ctx.state.raceOf(player).isPresent()) return Outcome.refuse(OrgReasons.RACE_CHOSEN);
        return Outcome.OK;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        var record = ctx.state.player(player);
        record.race = kingdom;
        record.noRace = false;
        // While mercenaries are closed a player's own pick makes a guest waiting for a kingdom; staff still make mercenaries.
        // Without a Discord link the pick makes a guest too, never a mercenary.
        record.notMercenary = (!ctx.knobs.mercenaryChoiceEnabled && !ctx.admin()) || !linked(ctx, player);
        // A kingdom's open race picked this way is kept in any kingdom, as a race with no kingdom is.
        record.keepsRace = kingdomless(ctx, kingdom);
        // A player who signs on as a mercenary is no longer waiting on a kingdom.
        ctx.state.removeJoinRequestsOf(player);
        return List.of();
    }
}
