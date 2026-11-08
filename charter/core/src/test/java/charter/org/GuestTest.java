package charter.org;

import charter.Fixture;
import charter.engine.Outcome;
import charter.gov.Preset;
import charter.grant.GrantScope;
import charter.grant.Holder;
import charter.grant.Power;
import charter.grant.actions.GrantPower;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AddGuest;
import charter.org.actions.RemoveGuest;
import charter.org.actions.RenameGuestRole;
import charter.org.actions.SetGuestRoleRight;
import charter.siege.WarBook;
import charter.time.Durations;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/**
 * Guests of a kingdom: the five default roles with nothing stored, adding and removing a guest, who may manage
 * guests, editing a role, a timed pass running out, a war or a registered pause (a raid) taking rights away for its
 * time, and a guest who joins the kingdom no longer being one.
 */
public final class GuestTest {

    static final PlayerId HEATHER = player("Heather");
    static final PlayerId BUCK = player("Buck");
    static final PlayerId GUEST = player("Guesty");
    static final PlayerId OTHER_LORD = player("Rowan");

    private GuestTest() {
    }

    public static void run() {
        defaultRoles();
        addingAndRemoving();
        whoMayManageGuests();
        editingARole();
        timedPassesRunOut();
        warAndRaidPause();
        joiningEndsThePass();
        olderKingdomsGetThePower();
        savedRolesAreMended();
    }

    private static OrgId faeloria(Fixture f) {
        f.seen(HEATHER, BUCK, GUEST, OTHER_LORD);
        return f.found("Faeloria", Preset.LORDSHIP, HEATHER, BUCK);
    }

    private static Set<Guests.Right> rights(Fixture f, OrgId k, PlayerId p) {
        return f.state.guests.rights(f.state, k, p, f.clock.now());
    }

    static void defaultRoles() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        Guests g = f.state.guests;
        check("1: roles are not stored until edited", !g.edited(k));
        eq("1: five default roles", List.of("Visitor", "Trader", "Farmhand", "Builder", "Friend"), g.roles(k).stream().map(Guests.Role::name).toList());
        eq("1: Visitor opens doors", EnumSet.of(Guests.Right.DOORS), g.role(k, Guests.VISITOR).orElseThrow().rights());
        eq("1: Trader adds chests", EnumSet.of(Guests.Right.DOORS, Guests.Right.CONTAINERS), g.role(k, Guests.TRADER).orElseThrow().rights());
        eq("1: Farmhand adds farming", EnumSet.of(Guests.Right.DOORS, Guests.Right.FARMING), g.role(k, Guests.FARMHAND).orElseThrow().rights());
        eq("1: Builder adds building", EnumSet.of(Guests.Right.DOORS, Guests.Right.BUILDING), g.role(k, Guests.BUILDER).orElseThrow().rights());
        eq("1: Friend has all four", EnumSet.allOf(Guests.Right.class), g.role(k, Guests.FRIEND).orElseThrow().rights());
        check("1: a stranger has no rights", rights(f, k, GUEST).isEmpty());
    }

    static void addingAndRemoving() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        check("2: the Lord adds a guest", f.as(HEATHER, new AddGuest(k, GUEST, Guests.TRADER, Durations.days(1))).done());
        eq("2: the guest has the Trader's rights", EnumSet.of(Guests.Right.DOORS, Guests.Right.CONTAINERS), rights(f, k, GUEST));
        check("2: the Chronicle hears it", f.state.history.entries().stream().anyMatch(e -> e.event() instanceof GuestEvents.GuestAdded a
                && a.player().equals(GUEST) && a.name().equals("Trader") && a.from() == null));
        check("2: changing the role", f.as(HEATHER, new AddGuest(k, GUEST, Guests.FRIEND, 0)).done());
        eq("2: now a Friend", EnumSet.allOf(Guests.Right.class), rights(f, k, GUEST));
        check("2: the change names the old role", f.state.history.entries().stream().anyMatch(e -> e.event() instanceof GuestEvents.GuestAdded a
                && "Trader".equals(a.from()) && a.name().equals("Friend")));
        check("2: a member cannot be a guest", f.as(HEATHER, new AddGuest(k, BUCK, Guests.VISITOR, 0)) instanceof Outcome.Refused r && r.reason().equals(Guests.MEMBER));
        check("2: an unknown role is refused", f.as(HEATHER, new AddGuest(k, OTHER_LORD, "nope", 0)) instanceof Outcome.Refused r && r.reason().equals(Guests.NO_ROLE));
        check("2: a negative term is refused", f.as(HEATHER, new AddGuest(k, OTHER_LORD, Guests.VISITOR, -5)) instanceof Outcome.Refused r && r.reason().equals(Guests.BAD_TERM));
        check("2: removing", f.as(HEATHER, new RemoveGuest(k, GUEST)).done());
        check("2: removed means no rights", rights(f, k, GUEST).isEmpty());
        check("2: removing again is refused", f.as(HEATHER, new RemoveGuest(k, GUEST)) instanceof Outcome.Refused r && r.reason().equals(Guests.NOT_A_GUEST));
    }

    static void whoMayManageGuests() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        check("3: a plain member may not add a guest", !f.as(BUCK, new AddGuest(k, GUEST, Guests.VISITOR, 0)).done());
        check("3: an outsider may not add a guest", !f.as(GUEST, new AddGuest(k, GUEST, Guests.FRIEND, 0)).done());
        check("3: the Lord gives a steward the power",
                f.as(HEATHER, new GrantPower(k, Power.MANAGE_GUESTS, new Holder.OfPlayer(BUCK), GrantScope.ANY, false, 0)).done());
        check("3: the steward adds a guest", f.as(BUCK, new AddGuest(k, GUEST, Guests.VISITOR, 0)).done());
        check("3: the steward edits a role", f.as(BUCK, new RenameGuestRole(k, Guests.VISITOR, "Wanderer")).done());
        check("3: the steward removes a guest", f.as(BUCK, new RemoveGuest(k, GUEST)).done());
        check("3: an operator may add a guest", f.admin(new AddGuest(k, GUEST, Guests.BUILDER, Durations.hours(1))).done());
    }

    static void editingARole() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        f.as(HEATHER, new AddGuest(k, GUEST, Guests.BUILDER, 0));
        check("4: rename", f.as(HEATHER, new RenameGuestRole(k, Guests.BUILDER, "Mason")).done());
        check("4: roles are stored once edited", f.state.guests.edited(k));
        eq("4: the guest's role shows the new name", Optional.of("Mason"),
                f.state.guests.roleOf(f.state, k, GUEST, f.clock.now()).map(Guests.Role::name));
        check("4: a taken name is refused", f.as(HEATHER, new RenameGuestRole(k, Guests.BUILDER, "trader")) instanceof Outcome.Refused r
                && r.reason().equals(Guests.NAME_TAKEN));
        check("4: a name with symbols is refused", f.as(HEATHER, new RenameGuestRole(k, Guests.BUILDER, "[Op]")) instanceof Outcome.Refused r
                && r.reason().equals(Guests.BAD_NAME));
        check("4: give the Mason chests", f.as(HEATHER, new SetGuestRoleRight(k, Guests.BUILDER, Guests.Right.CONTAINERS, true)).done());
        check("4: the guest has chests at once", rights(f, k, GUEST).contains(Guests.Right.CONTAINERS));
        check("4: take building away", f.as(HEATHER, new SetGuestRoleRight(k, Guests.BUILDER, Guests.Right.BUILDING, false)).done());
        check("4: building is gone at once", !rights(f, k, GUEST).contains(Guests.Right.BUILDING));
        check("4: an unchanged right is refused", f.as(HEATHER, new SetGuestRoleRight(k, Guests.BUILDER, Guests.Right.BUILDING, false))
                instanceof Outcome.Refused r && r.reason().equals(Guests.UNCHANGED));
        check("4: a role with no rights still counts as a pass", f.as(HEATHER, new SetGuestRoleRight(k, Guests.VISITOR, Guests.Right.DOORS, false)).done()
                && f.state.guests.role(k, Guests.VISITOR).orElseThrow().rights().isEmpty());
    }

    static void timedPassesRunOut() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        f.as(HEATHER, new AddGuest(k, GUEST, Guests.FARMHAND, Durations.hours(1)));
        f.as(HEATHER, new AddGuest(k, OTHER_LORD, Guests.VISITOR, 0));
        check("5: rights within the hour", rights(f, k, GUEST).contains(Guests.Right.FARMING));
        f.clock.advance(Durations.minutes(59));
        check("5: still at 59 minutes", rights(f, k, GUEST).contains(Guests.Right.FARMING));
        f.clock.advance(Durations.minutes(1));
        check("5: gone at the hour, before any sweep", rights(f, k, GUEST).isEmpty());
        List<charter.history.HistoryEvent> swept = Guests.pass(f.state, f.clock.now());
        check("5: the sweep tells of it", swept.size() == 1 && swept.get(0) instanceof GuestEvents.GuestExpired e && e.player().equals(GUEST)
                && e.name().equals("Farmhand"));
        check("5: the pass is gone", f.state.guests.pass(k, GUEST).isEmpty());
        f.clock.advance(Durations.days(400));
        check("5: an untimed pass never runs out", f.state.guests.pass(k, OTHER_LORD).isPresent() && !rights(f, k, OTHER_LORD).isEmpty());
        check("5: the sweep leaves it", Guests.pass(f.state, f.clock.now()).isEmpty());
    }

    static void warAndRaidPause() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        OrgId theirs = f.found("Ironhold", Preset.LORDSHIP, OTHER_LORD);
        f.as(HEATHER, new AddGuest(k, OTHER_LORD, Guests.FRIEND, 0));
        check("6: a friend from another kingdom has rights", rights(f, k, OTHER_LORD).size() == 4);
        WarBook.Goal goal = new WarBook.Goal();
        goal.attacker = theirs;
        goal.defender = k;
        f.state.wars.goals.add(goal);
        check("6: at war, no rights", rights(f, k, OTHER_LORD).isEmpty());
        check("6: at war, not welcome in a closed keep", !f.state.guests.welcome(f.state, k, OTHER_LORD, f.clock.now()));
        check("6: the pass itself stays", f.state.guests.live(f.state, k, OTHER_LORD, f.clock.now()).isPresent());
        f.state.wars.goals.remove(goal);
        check("6: the war over, rights come back", rights(f, k, OTHER_LORD).size() == 4);

        f.as(HEATHER, new AddGuest(k, GUEST, Guests.TRADER, 0));
        Guests.Pause raiding = (state, kingdom, guest, now) -> guest.equals(GUEST) && kingdom.equals(k);
        Guests.addPause(raiding);
        try {
            check("6: on a raid against the kingdom, no rights", rights(f, k, GUEST).isEmpty());
            check("6: the pause touches only that guest", rights(f, k, OTHER_LORD).size() == 4);
        } finally {
            Guests.removePause(raiding);
        }
        check("6: the raid over, rights come back", rights(f, k, GUEST).contains(Guests.Right.CONTAINERS));
    }

    static void joiningEndsThePass() {
        Fixture f = new Fixture();
        OrgId k = faeloria(f);
        f.as(HEATHER, new AddGuest(k, GUEST, Guests.VISITOR, 0));
        check("7: invite", f.as(HEATHER, new charter.org.actions.InviteMember(k, GUEST)).done());
        check("7: join", f.as(GUEST, new charter.org.actions.AcceptInvite(GUEST, k)).done());
        check("7: a member holds no live pass", f.state.guests.live(f.state, k, GUEST, f.clock.now()).isEmpty());
        check("7: the sweep drops it quietly", Guests.pass(f.state, f.clock.now()).isEmpty() && f.state.guests.pass(k, GUEST).isEmpty());
    }

    static void olderKingdomsGetThePower() {
        check("8: managing guests is a later Lord power", Preset.LATER_LORD_POWERS.contains(Power.MANAGE_GUESTS));
        check("8: a Lord may give it on", !Ranks.FORBIDDEN.contains(Power.MANAGE_GUESTS));
        check("8: it has a page group", charter.gov.PowerGroup.of(Power.MANAGE_GUESTS) == charter.gov.PowerGroup.MEMBERS);
    }

    static void savedRolesAreMended() {
        Guests g = new Guests();
        OrgId k = new OrgId(new java.util.UUID(9, 9));
        List<String> mended = g.restoreRoles(k, List.of(
                new Guests.Role(Guests.VISITOR, "Wanderer", EnumSet.noneOf(Guests.Right.class)),
                new Guests.Role(Guests.TRADER, "wanderer", EnumSet.of(Guests.Right.CONTAINERS)),
                new Guests.Role("ghost", "Ghost", EnumSet.allOf(Guests.Right.class))));
        eq("9: five roles come back", 5, g.roles(k).size());
        eq("9: a kept name", "Wanderer", g.role(k, Guests.VISITOR).orElseThrow().name());
        eq("9: a taken name goes back to the default", "Trader", g.role(k, Guests.TRADER).orElseThrow().name());
        eq("9: its rights are kept", EnumSet.of(Guests.Right.CONTAINERS), g.role(k, Guests.TRADER).orElseThrow().rights());
        check("9: the unknown role is dropped", g.role(k, "ghost").isEmpty());
        check("9: the mends are named", mended.size() >= 4);
    }
}
