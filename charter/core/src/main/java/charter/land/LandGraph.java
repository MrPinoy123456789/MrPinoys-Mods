package charter.land;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.org.MemberRecord;
import charter.state.CharterState;
import charter.time.Durations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The rules of land (DESIGN.md §9, §10.4, §10.10, §11), over the cores and claims
 * kept in {@link CharterState}: edge adjacency, fewest-hops assignment to a core
 * (the older core wins a tie), capacity, range, the active member cap, keep
 * footprints and gaps, perimeters with open and closed sides, reassignment after
 * a core is lost, and the orphan grace.
 *
 * <p>Land is held per owning organization. A claim is connected to, and assigned
 * to, cores of the same owner; the member cap and the keep gap are per faction
 * (the root of the owner's tree).
 *
 * <p>Methods that change state return the events to record; the actions and the
 * siege simulation pass them on to the engine. Nothing here reads a clock: wall
 * time is passed in for events, and the grace runs on {@code state.siegeClock}.
 */
public final class LandGraph {

    /** Who a camp is besieging or raiding. The siege simulation supplies this; the land graph does not know it. */
    public interface Hostility {
        /** Roots of the organizations this camp is besieging or raiding. */
        Set<OrgId> targets(Core camp);

        Hostility NONE = camp -> Set.of();
    }

    private final CharterState state;
    private final Knobs knobs;

    public LandGraph(CharterState state, Knobs knobs) {
        this.state = state;
        this.knobs = knobs;
    }

    // ---- geometry ----

    public static List<ChunkKey> neighbours(ChunkKey chunk) {
        return List.of(chunk.offset(1, 0), chunk.offset(-1, 0), chunk.offset(0, 1), chunk.offset(0, -1));
    }

    /**
     * How many chunks a keep reaches from its core chunk each way: 1 is a 3 by 3, 4 is a 9 by 9.
     * The raiders' strongholds stay 3 by 3 whatever the knob says. A kingdom an operator shrank keeps its own radius.
     */
    public int radiusOf(OrgId owner) {
        var org = state.org(owner);
        if (org.map(o -> o.npc).orElse(false)) return 1;
        int own = org.map(o -> o.keepRadius).orElse(0);
        return own > 0 ? own : Math.max(1, knobs.keepRadiusChunks);
    }

    /** The core chunk and the square of chunks around it (the keep's plot). */
    public List<ChunkKey> footprint(ChunkKey center, int r) {
        List<ChunkKey> out = new ArrayList<>();
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) out.add(center.offset(dx, dz));
        }
        return out;
    }

    /** The chunks sharing an edge with a keep's plot: the ring one step out, less its four corners. */
    public List<ChunkKey> keepPerimeterChunks(ChunkKey center, int r) {
        int edge = r + 1;
        List<ChunkKey> out = new ArrayList<>();
        for (int dz = -edge; dz <= edge; dz++) {
            for (int dx = -edge; dx <= edge; dx++) {
                boolean outer = Math.max(Math.abs(dx), Math.abs(dz)) == edge;
                boolean corner = Math.abs(dx) == edge && Math.abs(dz) == edge;
                if (outer && !corner) out.add(center.offset(dx, dz));
            }
        }
        return out;
    }

    /** Empty chunks between two keep footprints, by the larger axis. Different dimensions are infinitely far apart. */
    public int gapBetween(ChunkKey a, int radiusA, ChunkKey b, int radiusB) {
        if (!a.dimension().equals(b.dimension())) return Integer.MAX_VALUE;
        return Math.max(Math.abs(a.x() - b.x()), Math.abs(a.z() - b.z())) - (radiusA + radiusB + 1);
    }

    /** Whether two cores hold land that touches: a chunk of one is beside, or at the corner of, a chunk of the other. */
    public boolean touching(Core a, Core b) {
        java.util.Set<ChunkKey> mine = new java.util.HashSet<>();
        for (Claim c : state.claims()) {
            if (a.id.equals(c.core())) mine.add(c.chunk);
        }
        for (Claim c : state.claims()) {
            if (!b.id.equals(c.core())) continue;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (mine.contains(c.chunk.offset(dx, dz))) return true;
                }
            }
        }
        return false;
    }

    /** What an admin kingdom may hold: more than any world has chunks, and safe to add one to. */
    public static final int UNLIMITED = Integer.MAX_VALUE / 4;

    public int capacity(Core core) {
        if (adminKingdom(state.root(core.owner))) return UNLIMITED;
        if (!core.isKeep()) return knobs.campCapacityClaims;
        // Keep claims off: a keep holds exactly the free claims and the land bought with Renown, nothing more, so no
        // claim can reach it some other way (a camp's land passing to the keep, a contested claim coming back).
        if (!knobs.keepClaims) return keepSideAllowance(state.root(core.owner));
        int bought = state.org(state.root(core.owner)).map(o -> RenownLand.bonus(o, knobs)).orElse(0);
        return knobs.keepCapacityClaims + bought;
    }

    private boolean adminKingdom(OrgId faction) {
        return state.org(faction).map(o -> o.adminKingdom).orElse(false);
    }

    /** Whether this kingdom's keep side is held to its allowance: keep claims off, and not an admin kingdom. */
    public boolean heldToAllowance(OrgId faction) {
        return !knobs.keepClaims && !adminKingdom(faction);
    }

    /** The free claims a kingdom gets beside its keep while keep claims are off: player kingdoms only (owner, 2026-11-13). */
    public int freeClaims(OrgId faction) {
        if (knobs.keepClaims) return 0;
        return state.org(faction).filter(o -> o.isTopLevel() && !o.npc && !o.raceOnly && !o.adminKingdom)
                .map(o -> Math.max(0, knobs.freeKeepClaims)).orElse(0);
    }

    /** How many claims may sit beside the kingdom's keep with keep claims off: the free ones plus land bought with Renown. */
    public int keepSideAllowance(OrgId faction) {
        return freeClaims(faction) + state.org(faction).map(o -> RenownLand.bonus(o, knobs)).orElse(0);
    }

    /**
     * The keep side claims the rules count against the allowance: every claim the assignment puts on a keep now,
     * contested claims that would come back included. The same count the claim check uses, so the shown line agrees.
     */
    public int keepSideUsed(OrgId faction) {
        Plan plan = plan(faction, null);
        int n = 0;
        for (Claim claim : state.claimsOf(faction)) {
            if (claim.fixed()) continue;
            CoreId to = plan.assigned.get(claim.chunk);
            if (to != null && state.core(to).map(Core::isKeep).orElse(false)) n++;
        }
        return n;
    }

    /** Claims of this faction beside a keep: outlying land assigned to one of its keeps. */
    public int keepSideClaims(OrgId faction) {
        int n = 0;
        for (Claim claim : state.claims()) {
            if (claim.fixed() || claim.core() == null || !faction(claim.owner).equals(faction)) continue;
            if (state.core(claim.core()).map(Core::isKeep).orElse(false)) n++;
        }
        return n;
    }

    public int range(Core core) {
        if (state.org(state.root(core.owner)).map(o -> o.adminKingdom).orElse(false)) return UNLIMITED;
        return core.isKeep() ? knobs.keepRangeHops : knobs.campRangeHops;
    }

    public boolean dimensionAllowed(ChunkKey chunk) {
        return knobs.claimDimensions.contains(chunk.dimension()) && !knobs.frontier(chunk.dimension());
    }

    /** The faction an organization belongs to: the root of its tree. */
    public OrgId faction(OrgId org) {
        return state.root(org);
    }

    // ---- who may hold how much ----

    /** Members of the faction (any level of the tree) seen within the active window. */
    public int activeMembers(OrgId faction, long wallNow) {
        long since = wallNow - Durations.days(knobs.activeWindowDays);
        List<OrgId> tree = new ArrayList<>();
        tree.add(faction);
        tree.addAll(state.descendants(faction));
        int active = 0;
        for (OrgId org : tree) {
            for (MemberRecord member : state.members(org)) {
                boolean seen = state.knownPlayer(member.player()).map(p -> p.lastSeen != 0 && p.lastSeen >= since).orElse(false);
                if (seen) active++;
            }
        }
        return active;
    }

    /**
     * The member cap: the allowance per active member and any staff bonus. With keep claims off, the keep side has
     * its own allowance (free and bought claims) and neither counts here; with them on, bought land adds here.
     */
    public int landCap(OrgId faction, long wallNow) {
        if (adminKingdom(faction)) return UNLIMITED;
        int bought = knobs.keepClaims ? state.org(faction).map(o -> RenownLand.bonus(o, knobs)).orElse(0) : 0;
        int bonus = state.org(faction).map(o -> o.claimBonus).orElse(0) + bought;
        return Math.max(0, knobs.claimsPerActiveMember * activeMembers(faction, wallNow) + bonus);
    }

    /**
     * Claims counted against the member cap: everything except the chunks that make up a core, and, with the keep
     * side held to its allowance, except the claims on a keep.
     */
    public int countedClaims(OrgId faction) {
        boolean held = heldToAllowance(faction);
        int n = 0;
        for (Claim claim : state.claims()) {
            if (claim.fixed() || !faction(claim.owner).equals(faction)) continue;
            if (held && claim.core() != null && state.core(claim.core()).map(Core::isKeep).orElse(false)) continue;
            n++;
        }
        return n;
    }

    // ---- placement checks ----

    public Optional<Reason> keepProblem(OrgId owner, ChunkKey center) {
        if (!dimensionAllowed(center)) return Optional.of(LandReasons.WRONG_DIMENSION);
        int r = radiusOf(owner);
        for (ChunkKey chunk : footprint(center, r)) {
            if (state.claimAt(chunk).isPresent() || buildArea.test(chunk)) return Optional.of(LandReasons.KEEP_NEEDS_ROOM);
        }
        OrgId faction = faction(owner);
        for (Core other : state.cores()) {
            if (!other.isKeep() || faction(other.owner).equals(faction)) continue;
            if (gapBetween(center, r, other.center, radiusOf(other.owner)) < knobs.keepGapChunks) return Optional.of(LandReasons.KEEP_GAP);
        }
        return Optional.empty();
    }

    /** Keep checks for a faction that does not exist yet: every existing keep is foreign. */
    public Optional<Reason> keepProblemForNew(ChunkKey center) {
        return keepProblemForNew(center, false);
    }

    /** As above; a raiders' stronghold keeps the small footprint however big a player's keep is. */
    public Optional<Reason> keepProblemForNew(ChunkKey center, boolean raiders) {
        if (!dimensionAllowed(center)) return Optional.of(LandReasons.WRONG_DIMENSION);
        int r = raiders ? 1 : Math.max(1, knobs.keepRadiusChunks);
        for (ChunkKey chunk : footprint(center, r)) {
            if (state.claimAt(chunk).isPresent() || buildArea.test(chunk)) return Optional.of(LandReasons.KEEP_NEEDS_ROOM);
        }
        for (Core other : state.cores()) {
            if (!other.isKeep()) continue;
            if (gapBetween(center, r, other.center, radiusOf(other.owner)) < knobs.keepGapChunks) return Optional.of(LandReasons.KEEP_GAP);
        }
        return Optional.empty();
    }

    /**
     * Whether an organization's keep may stand with its core chunk here instead: its own keep's land and its own keep do
     * not count against the move, everything else does.
     */
    public Optional<Reason> keepProblemForMove(OrgId org, ChunkKey center) {
        if (!dimensionAllowed(center)) return Optional.of(LandReasons.WRONG_DIMENSION);
        int r = Math.max(1, knobs.keepRadiusChunks);
        r = radiusOf(org);
        for (ChunkKey chunk : footprint(center, r)) {
            var claim = state.claimAt(chunk);
            if (buildArea.test(chunk)) return Optional.of(LandReasons.KEEP_NEEDS_ROOM);
            if (claim.isPresent() && !(claim.get().owner.equals(org) && state.core(claim.get().core()).map(Core::isKeep).orElse(false))) {
                return Optional.of(LandReasons.KEEP_NEEDS_ROOM);
            }
        }
        for (Core other : state.cores()) {
            if (!other.isKeep() || other.owner.equals(org)) continue;
            if (gapBetween(center, r, other.center, radiusOf(other.owner)) < knobs.keepGapChunks) return Optional.of(LandReasons.KEEP_GAP);
        }
        return Optional.empty();
    }

    /** Moves a keep: its land is taken up and laid down again around the new core chunk, and the rest is reconciled. */
    public List<HistoryEvent> moveKeep(OrgId owner, Core keep, ChunkKey center, long wallNow) {
        ChunkKey from = keep.center;
        for (Claim claim : List.copyOf(state.claimsOf(owner))) {
            if (keep.id.equals(claim.core()) && claim.fixed()) state.removeClaim(claim.id);
        }
        keep.center = center;
        for (ChunkKey chunk : footprint(center, radiusOf(owner))) {
            ClaimKind kind = chunk.equals(center) ? ClaimKind.KEEP_CORE : ClaimKind.KEEP_RING;
            state.addClaim(new Claim(state.ids.claim(), chunk, owner, kind, keep.id, 0, wallNow));
        }
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new LandEvents.KeepMoved(wallNow, owner, keep.id, from, center));
        events.addAll(reconcile(owner, wallNow));
        return events;
    }

    /**
     * What growing one keep out to the current {@link #radiusOf} would do: the chunks it would add, or the reason it
     * cannot. A refused plan adds nothing (no partial growth).
     */
    public record GrowPlan(OrgId owner, Core keep, int radius, List<ChunkKey> missing, Optional<Reason> refusal) {
        public boolean grows() {
            return refusal.isEmpty() && !missing.isEmpty();
        }
    }

    /**
     * Plans the growth of one keep to its current radius. Land already held is never touched and a keep never shrinks.
     * Refuses when a needed chunk is held by anything but this keep, or when the grown plot would sit closer than
     * {@code keepGapChunks} to another faction's keep (the same gap math as {@link #keepProblem}).
     */
    public GrowPlan growPlan(Core keep) {
        int r = radiusOf(keep.owner);
        List<ChunkKey> missing = new ArrayList<>();
        Optional<Reason> refusal = Optional.empty();
        for (ChunkKey chunk : footprint(keep.center, r)) {
            var claim = state.claimAt(chunk);
            if (claim.isEmpty() && buildArea.test(chunk)) {
                refusal = Optional.of(LandReasons.KEEP_NEEDS_ROOM);
                break;
            } else if (claim.isEmpty()) {
                missing.add(chunk);
            } else if (!keep.id.equals(claim.get().core())) {
                refusal = Optional.of(LandReasons.KEEP_NEEDS_ROOM);
                break;
            }
        }
        if (refusal.isEmpty() && !missing.isEmpty()) {
            OrgId faction = faction(keep.owner);
            for (Core other : state.cores()) {
                if (!other.isKeep() || other.id.equals(keep.id) || faction(other.owner).equals(faction)) continue;
                if (gapBetween(keep.center, r, other.center, radiusOf(other.owner)) < knobs.keepGapChunks) {
                    refusal = Optional.of(LandReasons.KEEP_GAP);
                    break;
                }
            }
        }
        return new GrowPlan(keep.owner, keep, r, refusal.isPresent() ? List.of() : List.copyOf(missing), refusal);
    }

    /** A plan for every player keep. The raiders' strongholds are skipped: they stay 3 by 3. */
    public List<GrowPlan> growPlans() {
        List<GrowPlan> out = new ArrayList<>();
        for (Core core : state.cores()) {
            if (!core.isKeep() || state.org(core.owner).map(o -> o.npc).orElse(false)) continue;
            out.add(growPlan(core));
        }
        return out;
    }

    /** Lays down the missing keep chunks of one keep. The caller has checked {@link #growPlan}; nothing missing is a no-op. */
    public List<HistoryEvent> growKeep(Core keep, long wallNow) {
        GrowPlan plan = growPlan(keep);
        List<HistoryEvent> events = new ArrayList<>();
        if (!plan.grows()) return events;
        for (ChunkKey chunk : plan.missing()) {
            state.addClaim(new Claim(state.ids.claim(), chunk, keep.owner, ClaimKind.KEEP_RING, keep.id, 0, wallNow));
        }
        events.add(new LandEvents.KeepGrown(wallNow, keep.owner, keep.id, plan.missing().size()));
        events.addAll(reconcile(keep.owner, wallNow));
        return events;
    }

    /**
     * The chunks a keep's placed objects stand in (its Nexus, a Primer lectern), by core. They live on the Minecraft
     * side, which sets this; the rules alone know of none.
     */
    public static java.util.function.BiFunction<CharterState, CoreId, List<ChunkKey>> fixtureChunks = (s, c) -> List.of();

    /**
     * What shrinking one keep to {@code radius} would do: the keep chunks it gives up, how much of the kingdom's other
     * land would be cut off from every keep and outpost (and so go contested), and how many of the keep's placed objects
     * would stand outside the smaller square. A shrink that would cut off land or strand an object is refused (review,
     * 2026-11-26): with keep claims off, reach runs through held chunks only, so a dropped ring can orphan everything
     * beyond it.
     */
    public record ShrinkPlan(List<ChunkKey> removed, int cutOff, int fixturesOutside, Optional<Reason> refusal) {
    }

    public ShrinkPlan shrinkPlan(Core keep, int radius) {
        Set<ChunkKey> kept = new HashSet<>(footprint(keep.center, radius));
        List<ChunkKey> removed = new ArrayList<>();
        for (Claim claim : state.claimsOf(keep.owner)) {
            if (keep.id.equals(claim.core()) && claim.fixed() && !kept.contains(claim.chunk)) removed.add(claim.chunk);
        }
        int cutOff = 0;
        if (!removed.isEmpty()) {
            Plan plan = plan(keep.owner, null, new HashSet<>(removed));
            for (ChunkKey orphan : plan.orphans) {
                if (!state.claimAt(orphan).map(Claim::contested).orElse(false)) cutOff++;
            }
        }
        int outside = 0;
        for (ChunkKey chunk : fixtureChunks.apply(state, keep.id)) {
            if (!kept.contains(chunk)) outside++;
        }
        Optional<Reason> refusal = outside > 0 ? Optional.of(LandReasons.KEEP_SHRINK_STRANDS)
                : cutOff > 0 ? Optional.of(LandReasons.KEEP_SHRINK_CUTS_OFF) : Optional.empty();
        return new ShrinkPlan(List.copyOf(removed), cutOff, outside, refusal);
    }

    /**
     * Shrinks one keep to {@code radius}: the keep chunks outside the smaller square are given up, and the kingdom keeps
     * that radius from now on. The caller has checked the radius is at least 1 and smaller than now, and that
     * {@link #shrinkPlan} is not refused.
     */
    public List<HistoryEvent> shrinkKeep(Core keep, int radius, long wallNow) {
        int given = 0;
        for (ChunkKey chunk : shrinkPlan(keep, radius).removed()) {
            state.claimAt(chunk).ifPresent(c -> state.removeClaim(c.id));
            given++;
        }
        state.org(keep.owner).ifPresent(o -> o.keepRadius = radius);
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new LandEvents.KeepShrunk(wallNow, keep.owner, keep.id, given));
        events.addAll(reconcile(keep.owner, wallNow));
        return events;
    }

    /** A camp may stand beside foreign land but never inside it. */
    public Optional<Reason> campProblem(ChunkKey center) {
        if (!dimensionAllowed(center)) return Optional.of(LandReasons.WRONG_DIMENSION);
        if (state.claimAt(center).isPresent()) return Optional.of(LandReasons.CLAIMED);
        if (buildArea.test(center)) return Optional.of(LandReasons.BUILD_AREA);
        return Optional.empty();
    }

    public Optional<Reason> claimProblem(OrgId owner, ChunkKey chunk, long wallNow) {
        // A build area is nobody's land, an admin kingdom's included.
        if (buildArea.test(chunk)) return Optional.of(LandReasons.BUILD_AREA);
        // The Frontier resets every two weeks: nobody's land, an admin kingdom's included (owner, 2026-11-21).
        if (knobs.frontier(chunk.dimension())) return Optional.of(LandReasons.WRONG_DIMENSION);
        // An admin kingdom claims any chunk anywhere, any dimension, "even owned land": no edge, range or cap (owner,
        // 2026-11-14). It only needs a keep or an outpost to hang the land on. Another kingdom's chunk passes to it,
        // except the chunks that make up a keep or outpost, or hold a cell, which would leave that kingdom broken.
        if (adminKingdom(faction(owner))) {
            Claim held = state.claimAt(chunk).orElse(null);
            if (held != null) {
                if (faction(held.owner).equals(faction(owner))) return Optional.of(LandReasons.CLAIMED);
                if (held.fixed()) return Optional.of(LandReasons.HOLDS_CORE);
                if (markedCell.test(state, chunk)) return Optional.of(LandReasons.HOLDS_CELL);
            }
            return homeCore(owner).isPresent() ? Optional.empty() : Optional.of(LandReasons.OUT_OF_RANGE);
        }
        if (!dimensionAllowed(chunk)) return Optional.of(LandReasons.WRONG_DIMENSION);
        if (state.claimAt(chunk).isPresent()) return Optional.of(LandReasons.CLAIMED);
        boolean touches = neighbours(chunk).stream().anyMatch(n -> state.claimAt(n).map(c -> c.owner.equals(owner)).orElse(false));
        if (!touches) return Optional.of(LandReasons.NOT_ADJACENT);

        OrgId faction = faction(owner);
        // Keep claims off: the keep's capacity is the allowance (free and bought claims), so the plan itself counts
        // every claim the keep would hold, contested ones coming back included (owner, 2026-11-13). An admin kingdom
        // (the spawn town) claims beside its keep freely.
        boolean held = heldToAllowance(faction);
        Plan plan = plan(owner, chunk);
        CoreId to = plan.assigned.get(chunk);
        if (to == null) {
            if (held && plan.keepReachable.contains(chunk)) {
                return Optional.of(keepSideAllowance(faction) > 0 ? LandReasons.KEEP_SIDE_FULL : LandReasons.KEEP_PLOT_ONLY);
            }
            return Optional.of(plan.reachable.contains(chunk) ? LandReasons.CORE_FULL : LandReasons.OUT_OF_RANGE);
        }
        for (ChunkKey orphan : plan.orphans) {
            boolean alreadyContested = state.claimAt(orphan).map(Claim::contested).orElse(false);
            if (!alreadyContested) return Optional.of(LandReasons.CORE_FULL);
        }
        boolean toKeep = state.core(to).map(Core::isKeep).orElse(false);
        // The keep side has its own allowance; only the rest counts against the member cap.
        if (!(held && toKeep) && countedClaims(faction) + 1 > landCap(faction, wallNow)) {
            // Held to the keep side, the member cap is only the outposts' land: say so, not "active members".
            return Optional.of(held ? LandReasons.CAMP_SIDE_FULL : LandReasons.MEMBER_CAP);
        }
        return Optional.empty();
    }

    // ---- changes ----

    /**
     * A keep's core chunk: the chunk of its plot marked {@link ClaimKind#KEEP_CORE}, which follows the Nexus when the
     * Nexus moves inside the keep (owner, 2026-11-11). {@link Core#center} stays the middle of the plot, so the plot,
     * the hops and the borders never move with it. Falls back to the center for a camp, or a keep with no mark.
     */
    public static ChunkKey coreChunk(CharterState state, Core core) {
        if (core == null) return null;
        if (!core.isKeep()) return core.center;
        for (Claim c : state.claims()) {
            if (core.id.equals(c.core()) && c.kind() == ClaimKind.KEEP_CORE) return c.chunk;
        }
        return core.center;
    }

    /**
     * Moves a keep's core chunk to {@code chunk}, a chunk of its own plot: that chunk is marked KEEP_CORE and the old
     * core chunk becomes KEEP_RING. The plot, every other claim, the hops and the center stay as they are. Returns the
     * old core chunk, or null when nothing moved (the same chunk, or not one of the keep's plot chunks).
     */
    public ChunkKey moveCoreChunk(Core keep, ChunkKey chunk) {
        if (keep == null || !keep.isKeep() || chunk == null) return null;
        Claim target = state.claimAt(chunk).orElse(null);
        if (target == null || !keep.id.equals(target.core()) || target.kind() != ClaimKind.KEEP_RING) return null;
        ChunkKey old = null;
        for (Claim c : state.claims()) {
            if (keep.id.equals(c.core()) && c.kind() == ClaimKind.KEEP_CORE) {
                c.assign(keep.id, ClaimKind.KEEP_RING, c.hops());
                old = c.chunk;
            }
        }
        target.assign(keep.id, ClaimKind.KEEP_CORE, target.hops());
        return old == null ? keep.center : old;
    }

    /** Places a keep and its nine chunks. The caller has checked {@link #keepProblem}. */
    public List<HistoryEvent> placeKeep(OrgId owner, ChunkKey center, long wallNow) {
        Core core = new Core(state.ids.core(), CoreKind.KEEP, owner, center, state.takeCoreOrder(), wallNow,
                CampPhase.ACTIVE, state.siegeClock.now());
        state.addCore(core);
        for (ChunkKey chunk : footprint(center, radiusOf(owner))) {
            ClaimKind kind = chunk.equals(center) ? ClaimKind.KEEP_CORE : ClaimKind.KEEP_RING;
            state.addClaim(new Claim(state.ids.claim(), chunk, owner, kind, core.id, 0, wallNow));
        }
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new LandEvents.NexusPlaced(wallNow, owner, core.id, center));
        events.addAll(reconcile(owner, wallNow));
        return events;
    }

    /** Plants a camp, raising. The caller has checked {@link #campProblem}. */
    public List<HistoryEvent> plantCamp(OrgId owner, ChunkKey center, long wallNow) {
        return plantCamp(owner, center, wallNow, CampPhase.RAISING);
    }

    /** Plants a camp in the given phase; the raiders' outposts stand raised from the start. */
    public List<HistoryEvent> plantCamp(OrgId owner, ChunkKey center, long wallNow, CampPhase phase) {
        Core core = new Core(state.ids.core(), CoreKind.CAMP, owner, center, state.takeCoreOrder(), wallNow,
                phase, state.siegeClock.now());
        state.addCore(core);
        state.addClaim(new Claim(state.ids.claim(), center, owner, ClaimKind.CAMP, core.id, 0, wallNow));
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new LandEvents.CampPlanted(wallNow, owner, core.id, center));
        events.addAll(reconcile(owner, wallNow));
        return events;
    }

    /**
     * Whether a kingdom's marked cell stands in a chunk. Cells live on the Minecraft side, which sets this; the rules
     * alone know of none.
     */
    public static java.util.function.BiPredicate<CharterState, ChunkKey> markedCell = (s, c) -> false;

    /**
     * Whether a chunk is in a build area: neutral land staff set aside, which no kingdom claims, keeps or outposts take.
     * Areas live on the Minecraft side, which sets this; the rules alone know of none.
     */
    public static java.util.function.Predicate<ChunkKey> buildArea = c -> false;

    /** Adds a claim and assigns it. The caller has checked {@link #claimProblem}. */
    public List<HistoryEvent> claim(OrgId owner, ChunkKey chunk, long wallNow) {
        List<HistoryEvent> events = new ArrayList<>();
        // An admin kingdom taking another kingdom's chunk: it leaves that kingdom as an unclaim would, then is claimed.
        Claim taken = state.claimAt(chunk).orElse(null);
        if (taken != null) {
            state.removeClaim(taken.id);
            events.add(new LandEvents.LandTaken(wallNow, taken.owner, faction(owner), chunk));
            events.addAll(reconcile(taken.owner, wallNow));
        }
        Plan plan = plan(owner, chunk);
        CoreId core = plan.assigned.get(chunk);
        state.addClaim(new Claim(state.ids.claim(), chunk, owner, ClaimKind.OUTLYING, core, plan.hops.get(chunk), wallNow));
        events.add(new LandEvents.Claimed(wallNow, owner, chunk, core));
        events.addAll(reconcile(owner, wallNow));
        return events;
    }

    /** Gives up a claim; land that was only linked through it goes contested. */
    public List<HistoryEvent> unclaim(OrgId owner, ChunkKey chunk, long wallNow) {
        state.claimAt(chunk).ifPresent(c -> state.removeClaim(c.id));
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new LandEvents.Unclaimed(wallNow, owner, chunk));
        events.addAll(reconcile(owner, wallNow));
        return events;
    }

    /**
     * A keep fell or a camp was destroyed (DESIGN.md §11.1). The core and the chunks
     * that made it up are gone. Every other claim of the owner is assigned afresh:
     * those still connected to another core within range and capacity move to it
     * (nearest first, so the farthest drop first), and the rest go contested.
     */
    public List<HistoryEvent> loseCore(CoreId id, long wallNow) {
        Core core = state.core(id).orElseThrow();
        List<Claim> mine = state.claimsOf(core.owner).stream().filter(c -> id.equals(c.core())).toList();
        List<HistoryEvent> events = new ArrayList<>();
        events.add(new LandEvents.CoreLost(wallNow, core.owner, id, core.kind, core.center));
        // An outpost lost any way but capture gives its deposit back (a capture takes it first, then calls this).
        if (!core.isKeep() && core.depositMarks > 0) {
            state.payment.credit(core.owner.toString(), core.depositMarks, "outpost_refund");
            core.depositMarks = 0;
        }
        for (Claim claim : mine) {
            if (claim.fixed()) state.removeClaim(claim.id);
        }
        state.removeCore(id);
        events.addAll(reconcile(core.owner, wallNow));
        return events;
    }

    /**
     * Ends the grace of contested claims whose time has run out on the siege clock:
     * they are no longer claims (DESIGN.md §11.2).
     */
    public List<HistoryEvent> expireGrace(long wallNow) {
        long siegeNow = state.siegeClock.now();
        Map<OrgId, Integer> lapsed = new LinkedHashMap<>();
        for (Claim claim : List.copyOf(state.claims())) {
            if (claim.contested() && claim.contestedUntil() <= siegeNow) {
                state.removeClaim(claim.id);
                lapsed.merge(claim.owner, 1, Integer::sum);
            }
        }
        List<HistoryEvent> events = new ArrayList<>();
        lapsed.forEach((org, n) -> events.add(new LandEvents.Lapsed(wallNow, org, n)));
        return events;
    }

    /**
     * Assigns an owner's land afresh after the store repaired a load (PLAN.md §8.4):
     * claims whose core is gone move to another core if they can, or go contested.
     */
    public List<HistoryEvent> repair(OrgId owner, long wallNow) {
        return reconcile(owner, wallNow);
    }

    // ---- assignment ----

    /** Assigns an owner's land afresh and reports what moved. */
    List<HistoryEvent> reconcile(OrgId owner, long wallNow) {
        Plan plan = plan(owner, null);
        long graceEnds = state.siegeClock.now() + Durations.minutes(knobs.orphanGraceMinutes);
        int contested = 0;
        int rescued = 0;
        Map<List<CoreId>, Integer> byPair = new LinkedHashMap<>();

        for (Claim claim : state.claimsOf(owner)) {
            if (claim.fixed()) continue;
            CoreId target = plan.assigned.get(claim.chunk);
            if (target == null) {
                if (!claim.contested()) {
                    claim.contest(graceEnds);
                    contested++;
                }
                continue;
            }
            Core core = state.core(target).orElseThrow();
            ClaimKind kind = core.isKeep() ? ClaimKind.OUTLYING : ClaimKind.CAMP;
            if (claim.contested()) rescued++;
            else if (claim.core() != null && !claim.core().equals(target)) {
                List<CoreId> pair = new ArrayList<>();
                pair.add(claim.core());
                pair.add(target);
                byPair.merge(pair, 1, Integer::sum);
            }
            claim.assign(target, kind, plan.hops.get(claim.chunk));
        }

        List<HistoryEvent> events = new ArrayList<>();
        byPair.forEach((pair, n) -> events.add(new LandEvents.Reassigned(wallNow, owner, pair.get(0), pair.get(1), n)));
        if (rescued > 0) events.add(new LandEvents.Rescued(wallNow, owner, rescued));
        if (contested > 0) events.add(new LandEvents.Contested(wallNow, owner, contested, graceEnds));
        return events;
    }

    /** A computed assignment of every chunk an owner holds, plus an optional chunk about to be added. */
    private record Plan(Map<ChunkKey, CoreId> assigned, Map<ChunkKey, Integer> hops, Set<ChunkKey> reachable,
                        Set<ChunkKey> keepReachable, List<ChunkKey> orphans) {
    }

    private Plan plan(OrgId owner, ChunkKey extra) {
        return plan(owner, extra, (Set<ChunkKey>) null);
    }

    /**
     * Whether giving up this chunk would leave other land of the owner with no keep or outpost to hang on, so it would
     * go contested (cut off from the kingdom). Land already contested does not count. Nothing changes; the claiming wand
     * asks this before it unclaims (owner, 2026-11-16). {@code /charter unclaim} does not.
     */
    public boolean unclaimCutsOff(OrgId owner, ChunkKey chunk) {
        Plan plan = plan(owner, null, Set.of(chunk));
        for (ChunkKey orphan : plan.orphans) {
            if (!state.claimAt(orphan).map(Claim::contested).orElse(false)) return true;
        }
        return false;
    }

    /** As {@link #plan(OrgId, ChunkKey)}, as if the chunks in {@code without} were not held. */
    private Plan plan(OrgId owner, ChunkKey extra, Set<ChunkKey> without) {
        Set<ChunkKey> chunks = new LinkedHashSet<>();
        Map<ChunkKey, CoreId> assigned = new LinkedHashMap<>();
        Map<ChunkKey, Integer> hops = new HashMap<>();
        List<ChunkKey> loose = new ArrayList<>();
        for (Claim claim : state.claimsOf(owner)) {
            if (without != null && without.contains(claim.chunk)) continue;
            chunks.add(claim.chunk);
            if (claim.fixed() && claim.core() != null) {
                assigned.put(claim.chunk, claim.core());
                hops.put(claim.chunk, claim.hops());
            } else {
                loose.add(claim.chunk);
            }
        }
        if (extra != null) {
            chunks.add(extra);
            loose.add(extra);
        }

        List<Core> cores = state.coresOf(owner).stream().filter(c -> c.isKeep() || c.phase() != CampPhase.PACKED).sorted(Comparator.comparingLong(c -> c.order)).toList();
        Map<CoreId, Map<ChunkKey, Integer>> distances = new HashMap<>();
        // Keep claims off: a keep's reach counts from the edge of its plot, so keepRangeHops is that many chunks
        // beyond the plot whatever the plot's size (review 2026-11-13). Otherwise, and for a camp, from its center.
        for (Core core : cores) {
            List<ChunkKey> starts = new ArrayList<>();
            if (core.isKeep() && !knobs.keepClaims) {
                for (Claim claim : state.claimsOf(owner)) {
                    if (claim.fixed() && core.id.equals(claim.core()) && (without == null || !without.contains(claim.chunk))) starts.add(claim.chunk);
                }
            }
            if (starts.isEmpty()) starts.add(core.center);
            distances.put(core.id, distancesFrom(starts, chunks));
        }

        // Candidates for each loose chunk: cores within range, nearest first, older first on a tie.
        Map<ChunkKey, List<Core>> candidates = new HashMap<>();
        Map<ChunkKey, Integer> nearest = new HashMap<>();
        Set<ChunkKey> reachable = new HashSet<>();
        Set<ChunkKey> keepReachable = new HashSet<>();
        boolean keepFirst = heldToAllowance(faction(owner));
        for (ChunkKey chunk : loose) {
            List<Core> within = new ArrayList<>();
            for (Core core : cores) {
                Integer d = distances.get(core.id).get(chunk);
                if (d != null && d >= 1 && d <= range(core)) {
                    within.add(core);
                    if (core.isKeep()) keepReachable.add(chunk);
                }
            }
            within.sort(Comparator.<Core>comparingInt(c -> distances.get(c.id).get(chunk)).thenComparingLong(c -> c.order));
            // Keep claims off: land the keep can reach is keep land, whatever camp is nearer, so a camp can never take
            // keep side claims off the keep and free its allowance for more (review 2026-11-13).
            if (keepFirst && within.stream().anyMatch(Core::isKeep)) within.removeIf(c -> !c.isKeep());
            candidates.put(chunk, within);
            if (!within.isEmpty()) {
                reachable.add(chunk);
                nearest.put(chunk, distances.get(within.get(0).id).get(chunk));
            }
        }

        // Nearest claims fill a core first, so the farthest are the ones that drop.
        List<ChunkKey> order = new ArrayList<>(reachable);
        // A chunk about to be claimed queues behind the land already held, so a claim never pushes a held one out.
        order.sort(Comparator.<ChunkKey>comparingInt(c -> c.equals(extra) ? 1 : 0).thenComparingInt(nearest::get)
                .thenComparingInt(ChunkKey::x).thenComparingInt(ChunkKey::z));
        Map<CoreId, Integer> used = new HashMap<>();
        for (ChunkKey chunk : order) {
            for (Core core : candidates.get(chunk)) {
                if (used.getOrDefault(core.id, 0) < capacity(core)) {
                    used.merge(core.id, 1, Integer::sum);
                    assigned.put(chunk, core.id);
                    hops.put(chunk, distances.get(core.id).get(chunk));
                    break;
                }
            }
        }
        // An admin kingdom's land needs no path to a core: what nothing reaches hangs on its oldest keep (owner, 2026-11-14).
        Core home = adminKingdom(faction(owner)) ? homeCore(owner).orElse(null) : null;
        if (home != null) {
            for (ChunkKey chunk : loose) {
                if (assigned.containsKey(chunk)) continue;
                assigned.put(chunk, home.id);
                // At least 1, so an outpost's land never reads as its banner chunk.
                hops.put(chunk, Math.max(1, distances.get(home.id).getOrDefault(chunk, 1)));
                reachable.add(chunk);
            }
        }
        List<ChunkKey> orphans = new ArrayList<>();
        for (ChunkKey chunk : loose) {
            if (!assigned.containsKey(chunk)) orphans.add(chunk);
        }
        // The extra chunk is reported through assigned/reachable, not as an orphan to explain away.
        if (extra != null) orphans.remove(extra);
        return new Plan(assigned, hops, reachable, keepReachable, orphans);
    }

    /** The core an admin kingdom's far land hangs on: its oldest keep, else its oldest standing outpost. */
    private Optional<Core> homeCore(OrgId owner) {
        List<Core> cores = state.coresOf(owner).stream().filter(c -> c.isKeep() || c.phase() != CampPhase.PACKED)
                .sorted(Comparator.comparingLong(c -> c.order)).toList();
        return cores.stream().filter(Core::isKeep).findFirst().or(() -> cores.stream().findFirst());
    }

    /** Edge-adjacent hop counts from the start chunks (each at 0) through the given chunks. */
    private static Map<ChunkKey, Integer> distancesFrom(List<ChunkKey> starts, Set<ChunkKey> chunks) {
        Map<ChunkKey, Integer> dist = new HashMap<>();
        Deque<ChunkKey> queue = new ArrayDeque<>();
        for (ChunkKey start : starts) {
            if (dist.putIfAbsent(start, 0) == null) queue.add(start);
        }
        while (!queue.isEmpty()) {
            ChunkKey at = queue.poll();
            for (ChunkKey next : neighbours(at)) {
                if (chunks.contains(next) && !dist.containsKey(next)) {
                    dist.put(next, dist.get(at) + 1);
                    queue.add(next);
                }
            }
        }
        return dist;
    }

    // ---- perimeters ----

    /**
     * The perimeter of a core with each side open or closed (DESIGN.md §10.4, §10.10,
     * decision D17). A keep's perimeter chunk is closed if held by a faction with an
     * active camp touching it. A camp's is closed if held by a faction the camp is
     * besieging or raiding, or one with an active camp against the camp's owner;
     * the {@code hostility} says who attacks whom. Neutral claims stay open, and so
     * do contested claims: land with no core behind it holds no side shut.
     */
    public Perimeter perimeter(Core core, Hostility hostility) {
        return core.isKeep() ? keepPerimeter(core) : campPerimeter(core, hostility);
    }

    public Perimeter perimeter(Core core) {
        return perimeter(core, Hostility.NONE);
    }

    private Perimeter keepPerimeter(Core keep) {
        List<ChunkKey> chunks = keepPerimeterChunks(keep.center, radiusOf(keep.owner));
        Set<ChunkKey> inPerimeter = new HashSet<>(chunks);
        OrgId defender = faction(keep.owner);
        Set<OrgId> besiegers = new HashSet<>();
        for (Core camp : state.cores()) {
            if (!camp.activeCamp() || faction(camp.owner).equals(defender)) continue;
            boolean touches = state.claims().stream()
                    .anyMatch(c -> camp.id.equals(c.core()) && inPerimeter.contains(c.chunk));
            if (touches) besiegers.add(faction(camp.owner));
        }
        Set<ChunkKey> closed = new LinkedHashSet<>();
        for (ChunkKey chunk : chunks) {
            state.claimAt(chunk).ifPresent(c -> {
                if (!c.contested() && besiegers.contains(faction(c.owner))) closed.add(chunk);
            });
        }
        return new Perimeter(keep.id, chunks, closed);
    }

    private Perimeter campPerimeter(Core camp, Hostility hostility) {
        Set<ChunkKey> own = new HashSet<>();
        for (Claim claim : state.claims()) {
            if (camp.id.equals(claim.core())) own.add(claim.chunk);
        }
        Set<ChunkKey> edge = new LinkedHashSet<>();
        for (ChunkKey chunk : own) {
            for (ChunkKey next : neighbours(chunk)) {
                if (!own.contains(next)) edge.add(next);
            }
        }
        OrgId home = faction(camp.owner);
        Set<OrgId> hostile = new HashSet<>(hostility.targets(camp));
        for (Core other : state.cores()) {
            if (other.activeCamp() && !faction(other.owner).equals(home) && hostility.targets(other).contains(home)) {
                hostile.add(faction(other.owner));
            }
        }
        Set<ChunkKey> closed = new LinkedHashSet<>();
        for (ChunkKey chunk : edge) {
            state.claimAt(chunk).ifPresent(c -> {
                OrgId holder = faction(c.owner);
                if (!c.contested() && !holder.equals(home) && hostile.contains(holder)) closed.add(chunk);
            });
        }
        return new Perimeter(camp.id, new ArrayList<>(edge), closed);
    }
}
