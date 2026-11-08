package charter.org;

import charter.engine.Reason;
import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Guests of a kingdom: outside players a kingdom lets onto its land with a set of rights, for an hour, a day, a week
 * or until removed (owner decision 2026-11-07).
 *
 * <p>A guest holds one {@link Role}, and a role is a bundle of the four {@link Right}s. Every kingdom starts with the
 * five default roles (Visitor, Trader, Farmhand, Builder, Friend); a kingdom that renames one or changes its rights
 * gets a stored copy of all five, so an old save needs nothing and nothing is written until a role is edited.
 *
 * <p>Rights are worked out at the moment of asking ({@link #rights}), never cached on the player: a pass that ran out,
 * a guest who joined the kingdom, a kingdom that is gone, a war between the guest's kingdom and this one, or any
 * registered {@link Pause} (a mercenary raid against the kingdom) all mean no rights at once. No right ever covers a
 * keep's core fixtures or the kingdom's governance; the host side refuses those whatever the role says.
 */
public final class Guests {

    /** What a guest may do on the kingdom's land. */
    public enum Right {
        /** Doors, trapdoors, gates, buttons, levers and the crafting stations. */
        DOORS,
        /** Chests, barrels and anything else that holds items. */
        CONTAINERS,
        /** Crops and animals: plant, harvest, breed, shear. */
        FARMING,
        /** Place and break blocks. */
        BUILDING;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Optional<Right> parse(String raw) {
            if (raw == null) return Optional.empty();
            for (Right r : values()) if (r.key().equalsIgnoreCase(raw.strip())) return Optional.of(r);
            return Optional.empty();
        }
    }

    /** One role of a kingdom. The id never changes; the name is what players see. */
    public record Role(String id, String name, Set<Right> rights) {
        public Role {
            rights = rights.isEmpty() ? Collections.unmodifiableSet(EnumSet.noneOf(Right.class))
                    : Collections.unmodifiableSet(EnumSet.copyOf(rights));
        }

        public boolean allows(Right right) {
            return rights.contains(right);
        }
    }

    /**
     * A guest pass: {@code guest} may come onto {@code kingdom}'s land as {@code role} from {@code since} until
     * {@code until} (wall time), or until removed when {@code until} is 0.
     */
    public record Pass(OrgId kingdom, PlayerId guest, String role, long since, long until) {
        public boolean expired(long now) {
            return until > 0 && now >= until;
        }

        public boolean untimed() {
            return until <= 0;
        }
    }

    /**
     * A reason a guest's rights are paused for now, beside war (which is built in). The mercenary raids register one
     * that pauses a guest on a raid against the kingdom. Asked live; never stored.
     */
    public interface Pause {
        boolean paused(CharterState state, OrgId kingdom, PlayerId guest, long now);
    }

    public static final String VISITOR = "visitor";
    public static final String TRADER = "trader";
    public static final String FARMHAND = "farmhand";
    public static final String BUILDER = "builder";
    public static final String FRIEND = "friend";

    /** The choices of how long a pass lasts in the book; 0 is until removed. */
    public static final List<Long> TERMS = List.of(Durations.hours(1), Durations.days(1), Durations.days(7), 0L);
    /** The longest timed pass anyone may give, an operator included. */
    public static final long MAX_TERM = Durations.days(365);

    public static final Reason NOT_A_KINGDOM = new Reason("guest_not_a_kingdom", "Guests belong to a kingdom, not to a sub-faction.");
    public static final Reason MEMBER = new Reason("guest_member", "That player already belongs to this kingdom.");
    public static final Reason NO_PLAYER = new Reason("guest_no_player", "There is no such player.");
    public static final Reason NO_ROLE = new Reason("guest_no_role", "There is no such guest role.");
    public static final Reason NOT_A_GUEST = new Reason("guest_not_a_guest", "That player is not a guest here.");
    public static final Reason BAD_TERM = new Reason("guest_bad_term", "A pass lasts an hour, a day, a week, or until removed.");
    public static final Reason BAD_NAME = new Reason("guest_bad_name",
            "A role name is 1 to " + Ranks.MAX_NAME + " letters, digits and spaces, with no colour codes, brackets or symbols.");
    public static final Reason NAME_TAKEN = new Reason("guest_name_taken", "Another guest role already has that name.");
    public static final Reason UNCHANGED = new Reason("guest_unchanged", "Nothing would change.");

    private static final List<Pause> PAUSES = new CopyOnWriteArrayList<>();

    private final Map<OrgId, Map<String, Role>> roles = new LinkedHashMap<>();
    private final Map<OrgId, Map<PlayerId, Pass>> passes = new LinkedHashMap<>();

    /** The five roles every kingdom starts with. */
    public static List<Role> defaults() {
        return List.of(
                new Role(VISITOR, "Visitor", EnumSet.of(Right.DOORS)),
                new Role(TRADER, "Trader", EnumSet.of(Right.DOORS, Right.CONTAINERS)),
                new Role(FARMHAND, "Farmhand", EnumSet.of(Right.DOORS, Right.FARMING)),
                new Role(BUILDER, "Builder", EnumSet.of(Right.DOORS, Right.BUILDING)),
                new Role(FRIEND, "Friend", EnumSet.allOf(Right.class)));
    }

    // ---- pauses ----

    public static void addPause(Pause pause) {
        PAUSES.add(pause);
    }

    public static void removePause(Pause pause) {
        PAUSES.remove(pause);
    }

    // ---- reading ----

    /** The kingdom's roles, in order: the stored ones, or the defaults when none was ever edited. */
    public List<Role> roles(OrgId kingdom) {
        Map<String, Role> stored = roles.get(kingdom);
        return stored == null ? defaults() : List.copyOf(stored.values());
    }

    public boolean edited(OrgId kingdom) {
        return roles.containsKey(kingdom);
    }

    public Optional<Role> role(OrgId kingdom, String id) {
        if (id == null) return Optional.empty();
        return roles(kingdom).stream().filter(r -> r.id().equals(id)).findFirst();
    }

    /** A role by its id, or by its name in any case. */
    public Optional<Role> find(OrgId kingdom, String idOrName) {
        if (idOrName == null) return Optional.empty();
        Optional<Role> byId = role(kingdom, idOrName.strip());
        if (byId.isPresent()) return byId;
        String wanted = idOrName.strip();
        return roles(kingdom).stream().filter(r -> r.name().equalsIgnoreCase(wanted)).findFirst();
    }

    public boolean nameTaken(OrgId kingdom, String name, String except) {
        return roles(kingdom).stream().anyMatch(r -> !r.id().equals(except) && r.name().equalsIgnoreCase(name));
    }

    /** The stored pass, whether or not it counts now. */
    public Optional<Pass> pass(OrgId kingdom, PlayerId guest) {
        Map<PlayerId, Pass> of = passes.get(kingdom);
        return of == null ? Optional.empty() : Optional.ofNullable(of.get(guest));
    }

    /** Every stored pass of the kingdom, in the order they were given. */
    public List<Pass> passes(OrgId kingdom) {
        Map<PlayerId, Pass> of = passes.get(kingdom);
        return of == null ? List.of() : List.copyOf(of.values());
    }

    /** Every stored pass this player holds, in any kingdom. */
    public List<Pass> passesOf(PlayerId guest) {
        List<Pass> out = new ArrayList<>();
        for (Map<PlayerId, Pass> of : passes.values()) {
            Pass p = of.get(guest);
            if (p != null) out.add(p);
        }
        return out;
    }

    /**
     * The pass that counts now: stored, not run out, for a kingdom that still exists, held by a player who has not
     * since joined that kingdom. A paused pass still counts here (the guest may see it); {@link #rights} is what pauses.
     */
    public Optional<Pass> live(CharterState state, OrgId kingdom, PlayerId guest, long now) {
        Optional<Pass> p = pass(kingdom, guest);
        if (p.isEmpty() || p.get().expired(now)) return Optional.empty();
        if (!Ranks.isKingdom(state, kingdom)) return Optional.empty();
        if (Ranks.kingdomOf(state, guest).map(kingdom::equals).orElse(false)) return Optional.empty();
        return p;
    }

    /** True when the guest's rights here are paused: their kingdom is at war with this one, or a registered pause says so. */
    public static boolean paused(CharterState state, OrgId kingdom, PlayerId guest, long now) {
        Optional<OrgId> theirs = Ranks.kingdomOf(state, guest);
        if (theirs.isPresent() && state.wars.between(theirs.get(), kingdom)) return true;
        for (Pause pause : PAUSES) {
            if (pause.paused(state, kingdom, guest, now)) return true;
        }
        return false;
    }

    /** The role a live pass gives, or empty. */
    public Optional<Role> roleOf(CharterState state, OrgId kingdom, PlayerId guest, long now) {
        return live(state, kingdom, guest, now).flatMap(p -> role(kingdom, p.role()));
    }

    /** What the player may do on the kingdom's land as a guest right now: nothing without a live, unpaused pass. */
    public Set<Right> rights(CharterState state, OrgId kingdom, PlayerId guest, long now) {
        Optional<Role> role = roleOf(state, kingdom, guest, now);
        if (role.isEmpty() || paused(state, kingdom, guest, now)) return EnumSet.noneOf(Right.class);
        return role.get().rights();
    }

    /** True for a guest with a live pass that is not paused: they may walk into a closed keep. */
    public boolean welcome(CharterState state, OrgId kingdom, PlayerId guest, long now) {
        return live(state, kingdom, guest, now).isPresent() && !paused(state, kingdom, guest, now);
    }

    // ---- changing (the guest actions and the sim pass only) ----

    public void put(Pass pass) {
        passes.computeIfAbsent(pass.kingdom(), k -> new LinkedHashMap<>()).put(pass.guest(), pass);
    }

    public Optional<Pass> remove(OrgId kingdom, PlayerId guest) {
        Map<PlayerId, Pass> of = passes.get(kingdom);
        if (of == null) return Optional.empty();
        Pass gone = of.remove(guest);
        if (of.isEmpty()) passes.remove(kingdom);
        return Optional.ofNullable(gone);
    }

    /** The kingdom's stored roles, made from the defaults the first time one is edited. */
    public Map<String, Role> edit(OrgId kingdom) {
        return roles.computeIfAbsent(kingdom, k -> {
            Map<String, Role> fresh = new LinkedHashMap<>();
            for (Role r : defaults()) fresh.put(r.id(), r);
            return fresh;
        });
    }

    /**
     * The sim's guest pass: a pass that ran out goes, with an event so the guest hears of it; a pass whose holder has
     * since joined the kingdom, or whose kingdom is gone, goes quietly.
     */
    public static List<HistoryEvent> pass(CharterState state, long now) {
        Guests book = state.guests;
        List<HistoryEvent> events = new ArrayList<>();
        for (OrgId kingdom : List.copyOf(book.passes.keySet())) {
            boolean gone = !Ranks.isKingdom(state, kingdom);
            for (Pass p : book.passes(kingdom)) {
                if (gone || Ranks.kingdomOf(state, p.guest()).map(kingdom::equals).orElse(false)) {
                    book.remove(kingdom, p.guest());
                } else if (p.expired(now)) {
                    book.remove(kingdom, p.guest());
                    String name = book.role(kingdom, p.role()).map(Role::name).orElse(p.role());
                    events.add(new GuestEvents.GuestExpired(now, kingdom, p.guest(), name));
                }
            }
        }
        return events;
    }

    // ---- the store ----

    public Map<OrgId, Map<String, Role>> storedRoles() {
        return Collections.unmodifiableMap(roles);
    }

    public List<Pass> allPasses() {
        List<Pass> out = new ArrayList<>();
        for (Map<PlayerId, Pass> of : passes.values()) out.addAll(of.values());
        return out;
    }

    /**
     * Puts saved roles back. The five default ids are always there: a missing one comes back as its default, an unknown
     * id is dropped, and a name that cannot be one or is taken goes back to the default name. Returns what was mended.
     */
    public List<String> restoreRoles(OrgId kingdom, List<Role> saved) {
        List<String> mended = new ArrayList<>();
        Map<String, Role> byId = new LinkedHashMap<>();
        for (Role r : saved) {
            if (r == null || r.id() == null) continue;
            if (defaults().stream().noneMatch(d -> d.id().equals(r.id()))) {
                mended.add("unknown role " + r.id() + " was dropped");
                continue;
            }
            byId.putIfAbsent(r.id(), r);
        }
        Map<String, Role> out = new LinkedHashMap<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Role d : defaults()) {
            Role r = byId.get(d.id());
            if (r == null) {
                mended.add("role " + d.id() + " was missing");
                r = d;
            }
            String name = Ranks.clean(r.name()).orElse(null);
            if (name == null || !names.add(name.toLowerCase(Locale.ROOT))) {
                if (name != null) mended.add("role " + d.id() + " had a taken name");
                else mended.add("role " + d.id() + " had no usable name");
                name = d.name();
                names.add(name.toLowerCase(Locale.ROOT));
            }
            out.put(d.id(), new Role(d.id(), name, r.rights()));
        }
        roles.put(kingdom, out);
        return mended;
    }

    /** Puts a saved pass back without checking it: {@link #live} ignores one that no longer applies. */
    public void restorePass(Pass p) {
        if (p != null && p.kingdom() != null && p.guest() != null && p.role() != null) put(p);
    }
}
