package charter.org.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.gov.Governance;
import charter.gov.Office;
import charter.gov.Preset;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.org.OrgReasons;
import charter.org.OrgStatus;
import charter.org.Organization;

import java.util.List;
import java.util.Optional;

/**
 * An operator adds a race with no kingdom: an organization that only gives the race a name to point at. It has no land,
 * no keep and a Lord's office with no seats (so no election ever opens and the save repair has nothing to do), and
 * {@link Organization#raceOnly} keeps it closed and off every list of kingdoms. Nothing goes in the Chronicle: nothing
 * was founded. Operators only.
 */
public record CreateRace(String name) implements Action {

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
        if (!ctx.admin()) return Outcome.refuse(OrgReasons.NOT_YOU);
        return Found.checkName(ctx, name);
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        Organization org = new Organization(ctx.state.ids.org(), name.strip(), null, new Governance(Preset.LORDSHIP),
                OrgStatus.ACTIVE, ctx.now);
        org.people.name = name.strip();
        org.raceOnly = true;
        ctx.state.addOrg(org);
        Office lord = new Office(ctx.state.ids.office(), org.id, Preset.LORD, true, true, 0);
        ctx.state.addOffice(lord);
        org.governance.deciders = lord.id;
        return List.of();
    }
}
