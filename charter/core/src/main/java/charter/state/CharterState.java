package charter.state;

import charter.gov.Office;
import charter.gov.Vote;
import charter.grant.Grant;
import charter.history.History;
import charter.id.ChunkKey;
import charter.id.ClaimId;
import charter.id.CoreId;
import charter.id.GrantId;
import charter.land.Claim;
import charter.land.Core;
import charter.id.IdSource;
import charter.id.OfficeId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.id.VoteId;
import charter.org.Invite;
import charter.org.JoinRequest;
import charter.org.MemberRecord;
import charter.org.Organization;
import charter.org.OrgStatus;
import charter.org.PlayerRecord;
import charter.time.SiegeClock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The root aggregate (PLAN.md §2.2): every organization, membership, office,
 * grant and vote, the history and the clocks. The only mutable root, so a
 * snapshot is one object. Later milestones add their records here (cores,
 * claims, sieges, contracts) each in its own block.
 *
 * <p>Only the engine and the rules call the mutating methods; the fabric side
 * reads, and acts through {@code ActionEngine}.
 */
public final class CharterState {

    public final IdSource ids = new IdSource();
    public final History history = new History();
    public final SiegeClock siegeClock = new SiegeClock();
    /** Siege block (M5): granaries, camp stores, holds, allowances, truces, falls. */
    public final charter.siege.SiegeBook siege = new charter.siege.SiegeBook();

    /** The raiders' strongholds and outposts that stand, and the replacements waiting (NPC strongholds). */
    public final charter.npc.NpcBook npc = new charter.npc.NpcBook();
    /** Every kingdom's ranks and who holds which (charter.org.Ranks). */
    public final charter.org.Ranks ranks = new charter.org.Ranks();
    /** Every kingdom's guests and guest roles (charter.org.Guests). */
    public final charter.org.Guests guests = new charter.org.Guests();
    /** Declared wars: goals to capture outposts, truces after them, windows after a capture. */
    public final charter.siege.WarBook wars = new charter.siege.WarBook();

    /** Contracts block (M6): contracts, custody, the punishment ledger, players' own deposits, breach marks. */
    public final charter.contract.ContractBook contracts = new charter.contract.ContractBook();

    /** The Mercenary Guild: hire contracts and the escrow ledger. */
    public final charter.guild.GuildBook guild = new charter.guild.GuildBook();

    /** Mercenary raids: raids running now, shields, cooldowns and Writs owed back. */
    public final charter.raid.RaidBook raids = new charter.raid.RaidBook();

    /** The outpost season: spots, the outposts standing today, assaults, the day's hours and the season table. */
    public final charter.season.SeasonBook season = new charter.season.SeasonBook();

    /** The bounty board: open bounties, coin owed, cooldowns and the escrow ledger. */
    public final charter.bounty.BountyBook bounties = new charter.bounty.BountyBook();

    /**
     * Where every Mark moves. Never saved: the host installs a provider's port at server start, and with none the cost of
     * everything is waived ({@link charter.api.NoPayment}).
     */
    public charter.api.PaymentPort payment = new charter.api.NoPayment();

    /**
     * Who may come into a kingdom they are not already in, by asking, an invite or an answer (an admin's act is never
     * gated). Never saved: the host installs it (Charter's Discord link rule) and by default everyone may.
     */
    public java.util.function.Predicate<PlayerId> joinGate = p -> true;

    private final Map<OrgId, Organization> orgs = new LinkedHashMap<>();
    private final Map<PlayerId, PlayerRecord> players = new LinkedHashMap<>();
    private final Map<PlayerId, MemberRecord> memberships = new LinkedHashMap<>();
    private final Map<OfficeId, Office> offices = new LinkedHashMap<>();
    private final Map<GrantId, Grant> grants = new LinkedHashMap<>();
    private final Map<VoteId, Vote> votes = new LinkedHashMap<>();
    private final List<Invite> invites = new ArrayList<>();
    private final List<JoinRequest> joinRequests = new ArrayList<>();
    private final List<charter.org.LeaveRequest> leaveRequests = new ArrayList<>();
    private final List<charter.org.Breakaway> breakaways = new ArrayList<>();

    // land block (M2): cores and claims
    private final Map<CoreId, Core> cores = new LinkedHashMap<>();
    private final Map<ClaimId, Claim> claims = new LinkedHashMap<>();
    private final Map<ChunkKey, Claim> claimsByChunk = new HashMap<>();
    private long nextCoreOrder = 1;

    /** Bumped on every tree or membership change; the descendant cache keys on it. */
    private long treeVersion = 0;
    private final Map<OrgId, Set<OrgId>> descendantCache = new HashMap<>();
    private long cacheVersion = -1;

    // ---- organizations and the tree ----

    public Optional<Organization> org(OrgId id) {
        Organization org = id == null ? null : orgs.get(id);
        return org == null || !org.exists() ? Optional.empty() : Optional.of(org);
    }

    /** Includes dissolved organizations, for history. */
    public Optional<Organization> orgIncludingDissolved(OrgId id) {
        return Optional.ofNullable(orgs.get(id));
    }

    public Collection<Organization> orgs() {
        return orgs.values().stream().filter(Organization::exists).toList();
    }

    public void addOrg(Organization org) {
        if (org.parent() != null && org(org.parent()).isEmpty()) {
            throw new IllegalStateException("parent does not exist: " + org.parent());
        }
        orgs.put(org.id, org);
        treeVersion++;
    }

    public Optional<Organization> orgNamed(String name) {
        return orgs().stream().filter(o -> o.name().equalsIgnoreCase(name)).findFirst();
    }

    public List<Organization> children(OrgId parent) {
        return orgs().stream().filter(o -> parent.equals(o.parent())).toList();
    }

    /** The organization at the top of this one's tree. */
    public OrgId root(OrgId id) {
        OrgId current = id;
        for (int guard = 0; guard < 1_000; guard++) {
            Organization org = orgs.get(current);
            if (org == null || org.parent() == null) return current;
            current = org.parent();
        }
        throw new IllegalStateException("cycle above " + id);
    }

    /** Every organization below this one, not including it. Cached until the tree changes. */
    public Set<OrgId> descendants(OrgId id) {
        if (cacheVersion != treeVersion) {
            descendantCache.clear();
            cacheVersion = treeVersion;
        }
        return descendantCache.computeIfAbsent(id, this::computeDescendants);
    }

    private Set<OrgId> computeDescendants(OrgId id) {
        Set<OrgId> out = new LinkedHashSet<>();
        Deque<OrgId> todo = new ArrayDeque<>(List.of(id));
        while (!todo.isEmpty()) {
            for (Organization child : children(todo.pop())) {
                if (out.add(child.id)) todo.push(child.id);
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * Moves an organization under a new parent, or to the top with null. Refuses a
     * move that would make a cycle; every organization keeps at most one parent.
     */
    public boolean setParent(OrgId child, OrgId newParent) {
        Organization org = orgs.get(child);
        if (org == null) return false;
        if (newParent != null) {
            if (newParent.equals(child) || descendants(child).contains(newParent) || org(newParent).isEmpty()) {
                return false;
            }
        }
        org.setParent(newParent);
        treeVersion++;
        return true;
    }

    public void setStatus(OrgId id, OrgStatus status) {
        org(id).ifPresent(o -> o.setStatus(status));
        if (status == OrgStatus.DISSOLVED) {
            joinRequests.removeIf(r -> r.org().equals(id));
            breakaways.removeIf(b -> b.org().equals(id));
        }
        treeVersion++;
    }

    // ---- players and membership ----

    public PlayerRecord player(PlayerId id) {
        return players.computeIfAbsent(id, p -> new PlayerRecord(p, "", 0));
    }

    public Optional<PlayerRecord> knownPlayer(PlayerId id) {
        return Optional.ofNullable(players.get(id));
    }

    /** Marks a player as seen now. Called by the fabric side on join and while online. */
    public void touch(PlayerId id, String name, long now) {
        PlayerRecord record = player(id);
        if (name != null && !name.isEmpty()) record.name = name;
        record.lastSeen = Math.max(record.lastSeen, now);
        // The Guild's clocks: an old save has neither, so everyone starts counting at their first look.
        if (record.firstSeen == 0) record.firstSeen = now;
        boolean mercenary = membership(id).isEmpty() && raceOf(id).isPresent() && !record.notMercenary;
        if (!mercenary) record.mercSince = 0;
        else if (record.mercSince == 0) record.mercSince = now;
    }

    public Optional<MemberRecord> membership(PlayerId player) {
        MemberRecord record = memberships.get(player);
        return record == null || org(record.org()).isEmpty() ? Optional.empty() : Optional.of(record);
    }

    public boolean isMember(PlayerId player, OrgId org) {
        return membership(player).map(m -> m.org().equals(org)).orElse(false);
    }

    /**
     * When this player joined their kingdom, in epoch millis, or empty for a player in none: the war roster's
     * {@link MemberRecord#inKingdomSince}, kept across moves inside the kingdom.
     */
    public java.util.OptionalLong memberSince(PlayerId player) {
        return membership(player).map(m -> java.util.OptionalLong.of(m.inKingdomSince())).orElse(java.util.OptionalLong.empty());
    }

    public List<MemberRecord> members(OrgId org) {
        return memberships.values().stream().filter(m -> m.org().equals(org)).toList();
    }

    public void join(PlayerId player, OrgId org, long now) {
        PlayerRecord record = player(player);
        long kingdomSince = kingdomSinceOnJoin(record, player, org, now);
        // Joining a kingdom that is not mixed makes the player of its race; a mixed kingdom lets them keep their own.
        // A race with no kingdom (the Goblins, the Shel'dorian) is kept in any kingdom (owner, 2026-11-14).
        // So is a kingdom's open race picked as a newcomer (Human, owner 2026-11-26), but not the same race got by joining.
        boolean kingdomless = raceOf(player).flatMap(this::org).map(o -> o.raceOnly).orElse(false)
                || (record.keepsRace && raceOf(player).isPresent());
        if (!kingdomless && (raceOf(player).isEmpty() || !org(root(org)).map(o -> o.mixedRace).orElse(false))) {
            record.race = root(org);
            record.noRace = false;
        }
        record.mercSince = 0;
        record.notMercenary = false;
        memberships.put(player, new MemberRecord(player, org, now, java.util.Set.of(), kingdomSince));
        // Whoever joins a kingdom, by any route, has nothing left to ask for.
        joinRequests.removeIf(r -> r.player().equals(player));
        treeVersion++;
    }

    /** The name of a kingdom's race, as players see it. */
    public String raceLabel(OrgId kingdom) {
        return org(kingdom).map(Organization::raceLabel).orElse("?");
    }

    /** The kingdom whose race this player has: the one they were given, else the kingdom they belong to now. */
    public Optional<OrgId> raceOf(PlayerId player) {
        PlayerRecord record = players.get(player);
        if (record != null && record.noRace) return Optional.empty();
        if (record != null && record.race != null && orgs.containsKey(record.race)) return Optional.of(record.race);
        return membership(player).map(m -> root(m.org()));
    }


    /**
     * When a player joining {@code org} now joined its kingdom. A move inside one kingdom keeps the time: an appointment
     * over their current membership, or a leave straight before this join in the same action. Any other join starts it.
     */
    private long kingdomSinceOnJoin(PlayerRecord record, PlayerId player, OrgId org, long now) {
        OrgId kingdom = root(org);
        MemberRecord current = memberships.get(player);
        if (current != null) return root(current.org()).equals(kingdom) ? current.inKingdomSince() : now;
        boolean moved = kingdom.equals(record.formerKingdom) && record.formerLeftVersion == treeVersion && record.formerLeftAt == now
                && record.formerKingdomSince > 0;
        return moved ? record.formerKingdomSince : now;
    }

    public void leave(PlayerId player) {
        leave(player, 0L);
    }

    /** Leaves, noting when; {@code now} 0 when the caller has no clock (the time left is then unknown, and no move keeps tenure). */
    public void leave(PlayerId player, long now) {
        MemberRecord gone = memberships.get(player);
        if (gone != null) {
            // A member keeps their race when they leave.
            PlayerRecord record = player(player);
            if (!record.noRace && (record.race == null || !orgs.containsKey(record.race))) record.race = root(gone.org());
            record.formerKingdom = root(gone.org());
            record.formerKingdomSince = gone.inKingdomSince();
            record.formerLeftAt = now;
            memberships.remove(player);
            leaveRequests.removeIf(r -> r.player().equals(player));
            // A rank belongs to the kingdom; whoever comes back starts at its default rank.
            ranks.forget(player);
            for (Office office : offices(gone.org())) {
                office.unseat(player);
                // One of two Lords leaving leaves the other ruling alone, on one seat.
                charter.gov.Deciders.settleLords(this, office, 0L);
            }
            invites.removeIf(i -> i.player().equals(player) && i.org().equals(gone.org()));
            treeVersion++;
            record.formerLeftVersion = treeVersion;
        }
    }

    // ---- invites ----

    public List<Invite> invites() {
        return Collections.unmodifiableList(invites);
    }

    public void addInvite(Invite invite) {
        invites.removeIf(i -> i.org().equals(invite.org()) && i.player().equals(invite.player()));
        invites.add(invite);
    }

    public Optional<Invite> invite(OrgId org, PlayerId player) {
        return invites.stream().filter(i -> i.org().equals(org) && i.player().equals(player)).findFirst();
    }

    public void removeInvite(OrgId org, PlayerId player) {
        invites.removeIf(i -> i.org().equals(org) && i.player().equals(player));
    }

    // ---- join requests ----

    /** Open requests to be let out of a kingdom, oldest first (AskToLeave, AnswerLeave). */
    public List<charter.org.LeaveRequest> leaveRequests() {
        return Collections.unmodifiableList(leaveRequests);
    }

    public Optional<charter.org.LeaveRequest> leaveRequestOf(PlayerId player) {
        return leaveRequests.stream().filter(r -> r.player().equals(player)).findFirst();
    }

    public void addLeaveRequest(charter.org.LeaveRequest request) {
        leaveRequests.removeIf(r -> r.player().equals(request.player()));
        leaveRequests.add(request);
    }

    public void removeLeaveRequest(PlayerId player) {
        leaveRequests.removeIf(r -> r.player().equals(player));
    }

    public List<JoinRequest> joinRequests() {
        return Collections.unmodifiableList(joinRequests);
    }

    public void addJoinRequest(JoinRequest request) {
        joinRequests.removeIf(r -> r.org().equals(request.org()) && r.player().equals(request.player()));
        joinRequests.add(request);
    }

    public Optional<JoinRequest> joinRequest(OrgId org, PlayerId player) {
        return joinRequests.stream().filter(r -> r.org().equals(org) && r.player().equals(player)).findFirst();
    }

    /** The one open request a player has, to any faction. */
    public Optional<JoinRequest> joinRequestOf(PlayerId player) {
        return joinRequests.stream().filter(r -> r.player().equals(player)).findFirst();
    }

    public void removeJoinRequest(OrgId org, PlayerId player) {
        joinRequests.removeIf(r -> r.org().equals(org) && r.player().equals(player));
    }

    /** Every request a player has open, gone when they join somewhere. */
    public void removeJoinRequestsOf(PlayerId player) {
        joinRequests.removeIf(r -> r.player().equals(player));
    }

    // ---- break aways ----

    public List<charter.org.Breakaway> breakaways() {
        return Collections.unmodifiableList(breakaways);
    }

    public void addBreakaway(charter.org.Breakaway b) {
        breakaways.add(b);
    }

    public void removeBreakaway(charter.org.Breakaway b) {
        breakaways.remove(b);
    }

    public void replaceBreakaway(charter.org.Breakaway old, charter.org.Breakaway fresh) {
        int at = breakaways.indexOf(old);
        if (at >= 0) breakaways.set(at, fresh);
    }

    /** The sub-faction that voted to secede and has yet to place its Nexus, if this one has. */
    public Optional<charter.org.Breakaway> pendingSecession(OrgId org) {
        return breakaways.stream().filter(b -> b.kind() == charter.org.Breakaway.Kind.SUBFACTION && b.org().equals(org)).findFirst();
    }

    /** The group gathering to leave this faction. */
    public Optional<charter.org.Breakaway> groupLeaving(OrgId org) {
        return breakaways.stream().filter(b -> b.kind() == charter.org.Breakaway.Kind.GROUP && b.org().equals(org)).findFirst();
    }

    /** The group this player started. */
    public Optional<charter.org.Breakaway> groupStartedBy(PlayerId player) {
        return breakaways.stream().filter(b -> b.kind() == charter.org.Breakaway.Kind.GROUP && player.equals(b.starter())).findFirst();
    }

    // ---- offices ----

    public Optional<Office> office(OfficeId id) {
        Office office = id == null ? null : offices.get(id);
        return office == null || org(office.org).isEmpty() ? Optional.empty() : Optional.of(office);
    }

    public List<Office> offices(OrgId org) {
        return offices.values().stream().filter(o -> o.org.equals(org)).toList();
    }

    public Collection<Office> allOffices() {
        return Collections.unmodifiableCollection(offices.values());
    }

    public Optional<Office> officeNamed(OrgId org, String name) {
        return offices(org).stream().filter(o -> o.name.equalsIgnoreCase(name)).findFirst();
    }

    public void addOffice(Office office) {
        offices.put(office.id, office);
    }

    // ---- grants ----

    public Optional<Grant> grant(GrantId id) {
        return Optional.ofNullable(id == null ? null : grants.get(id));
    }

    public Collection<Grant> grants() {
        return Collections.unmodifiableCollection(grants.values());
    }

    public void addGrant(Grant grant) {
        grants.put(grant.id, grant);
    }

    // ---- land: cores and claims (the rules live in charter.land.LandGraph) ----

    public Optional<Core> core(CoreId id) {
        return Optional.ofNullable(id == null ? null : cores.get(id));
    }

    /** Every core, oldest first. */
    public Collection<Core> cores() {
        return Collections.unmodifiableCollection(cores.values());
    }

    public List<Core> coresOf(OrgId owner) {
        return cores.values().stream().filter(c -> c.owner.equals(owner)).toList();
    }

    /** The order number the next core placed takes; lower is older. */
    public long takeCoreOrder() {
        return nextCoreOrder++;
    }

    public void addCore(Core core) {
        cores.put(core.id, core);
        nextCoreOrder = Math.max(nextCoreOrder, core.order + 1);
    }

    /**
     * Removes a core and, at the same moment, every siege record keyed by it, so the
     * state never holds records of a site that is gone (repair on load would drop
     * them, and a save taken in between would not reload the same, INVARIANTS 21).
     */
    public void removeCore(CoreId id) {
        cores.remove(id);
        siege.stores.remove(id);
        siege.keeps.remove(id);
        // A war goal that names this outpost stays: the siege step ends it with an event, a truce and the stake settled.
    }

    public Optional<Claim> claim(ClaimId id) {
        return Optional.ofNullable(id == null ? null : claims.get(id));
    }

    public Optional<Claim> claimAt(ChunkKey chunk) {
        return Optional.ofNullable(claimsByChunk.get(chunk));
    }

    public Collection<Claim> claims() {
        return Collections.unmodifiableCollection(claims.values());
    }

    public List<Claim> claimsOf(OrgId owner) {
        return claims.values().stream().filter(c -> c.owner.equals(owner)).toList();
    }

    public void addClaim(Claim claim) {
        if (claimsByChunk.containsKey(claim.chunk)) throw new IllegalStateException("chunk already claimed: " + claim.chunk);
        claims.put(claim.id, claim);
        claimsByChunk.put(claim.chunk, claim);
    }

    public void removeClaim(ClaimId id) {
        Claim gone = claims.remove(id);
        if (gone != null) claimsByChunk.remove(gone.chunk);
    }

    // ---- votes ----

    public Optional<Vote> vote(VoteId id) {
        return Optional.ofNullable(id == null ? null : votes.get(id));
    }

    public Collection<Vote> votes() {
        return Collections.unmodifiableCollection(votes.values());
    }

    public void addVote(Vote vote) {
        votes.put(vote.id, vote);
    }

    // ---- persistence (M7): the store reads everything and restores it exactly ----

    /** Every organization, dissolved ones included, in creation order. For the store. */
    public Collection<Organization> allOrgs() {
        return Collections.unmodifiableCollection(orgs.values());
    }

    /** Every player the rules have seen, in the order first seen. For the store. */
    public Collection<PlayerRecord> allPlayers() {
        return Collections.unmodifiableCollection(players.values());
    }

    /** Every membership record, including those of dissolved organizations. For the store. */
    public Collection<MemberRecord> allMemberships() {
        return Collections.unmodifiableCollection(memberships.values());
    }

    /** Puts a saved membership back as it was, roles and join time included. Store and admin tools only. */
    public void restoreMembership(MemberRecord record) {
        memberships.put(record.player(), record);
        treeVersion++;
    }

    /** The order number the next core will take, for saving. */
    public long nextCoreOrder() {
        return nextCoreOrder;
    }

    /** Restores the core order counter after loading. Never moves it backwards. */
    public void restoreCoreOrder(long value) {
        nextCoreOrder = Math.max(nextCoreOrder, value);
    }
}
