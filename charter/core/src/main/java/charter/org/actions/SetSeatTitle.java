package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Authority;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.ScopeNeed;
import charter.grant.Who;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.RankEvents;
import charter.org.Ranks;

import java.util.List;
import java.util.Optional;

/**
 * A seat holder of the kingdom's decision office takes a title of their own, shown in place of the shared top rank's
 * name: one of two Lords reads King, the other Queen. A blank title clears it back to the top rank's name, and so does
 * the top rank's own name. A title may be the name of an ordinary rank (it carries nothing of that rank), but no two
 * seat holders of one kingdom carry the same title.
 *
 * <p>Who may: the seat holder themselves, always; another seat holder who may manage ranks, unless that power comes
 * through a council that decides together; an operator. The title is only a name, so the engine asks for no power and
 * the check here decides.
 */
public record SetSeatTitle(OrgId kingdom, PlayerId player, String title) implements Action {

    @Override
    public OrgId actingFor() {
        return kingdom;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    @Override
    public Outcome check(ActionContext ctx) {
        Outcome k = RankRules.kingdom(ctx, kingdom);
        if (k.refused()) return k;
        Outcome who = mayAct(ctx);
        if (who.refused()) return who;
        if (player == null || !Ranks.kingdomOf(ctx.state, player).map(kingdom::equals).orElse(false)
                || !Ranks.isRuler(ctx.state, player, kingdom)) return Outcome.refuse(Ranks.TITLE_NOT_SEATED);
        Optional<String> wanted = wanted(ctx);
        if (wanted == null) return Outcome.refuse(Ranks.BAD_NAME);
        if (wanted.isPresent() && ctx.state.ranks.titleTaken(ctx.state, kingdom, wanted.get(), player)) {
            return Outcome.refuse(Ranks.TITLE_TAKEN);
        }
        Optional<String> stored = ctx.state.ranks.storedTitle(player).filter(t -> t.kingdom().equals(kingdom)).map(Ranks.Title::name);
        if (wanted.equals(stored)) return Outcome.refuse(Ranks.UNCHANGED);
        return Outcome.OK;
    }

    /** OK for an operator, the seat holder themselves, or another seat holder who may manage ranks alone. */
    private Outcome mayAct(ActionContext ctx) {
        if (ctx.admin()) return Outcome.OK;
        PlayerId actor = ctx.player();
        if (actor == null) return Outcome.refuse(Reason.NO_AUTHORITY);
        if (actor.equals(player)) return Outcome.OK;
        if (!Ranks.isRuler(ctx.state, actor, kingdom)) return Outcome.refuse(Ranks.TITLE_OTHERS);
        Authority found = ctx.resolver().resolve(new Who.AsPlayer(actor), kingdom, Power.MANAGE_RANKS, ScopeNeed.NONE, false);
        if (!found.ok()) return Outcome.refuse(Ranks.TITLE_OTHERS);
        // A council that decides together acts as one: a lone member does not name another's title.
        if (found.kind() == Authority.Kind.GRANT && found.via().recipient instanceof Holder.OfOffice(var id)) {
            boolean together = ctx.state.office(id).map(o -> o.holders().size() >= 2
                    && o.deciding() == charter.gov.Office.Deciding.TOGETHER).orElse(false);
            if (together) return Outcome.refuse(Reason.NEEDS_SEATS);
        }
        return Outcome.OK;
    }

    /**
     * The title to store: empty to clear (blank, or the top rank's own name), null when it cannot be a name. It is
     * cleaned as a rank name is.
     */
    private Optional<String> wanted(ActionContext ctx) {
        if (title == null || title.isBlank()) return Optional.empty();
        Optional<String> clean = Ranks.clean(title);
        if (clean.isEmpty()) return null;
        if (clean.get().equalsIgnoreCase(ctx.state.ranks.ladder(kingdom).get(0).name())) return Optional.empty();
        return clean;
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Ranks ranks = ctx.state.ranks;
        String top = ranks.ladder(kingdom).get(0).name();
        String from = ranks.title(ctx.state, player).orElse(top);
        Optional<String> wanted = wanted(ctx);
        ranks.setTitle(player, kingdom, wanted.orElse(null));
        if (wanted.isPresent()) return List.of(new RankEvents.TitleTaken(ctx.now, kingdom, player, wanted.get(), from));
        return List.of(new RankEvents.TitleCleared(ctx.now, kingdom, player, from, top));
    }
}
