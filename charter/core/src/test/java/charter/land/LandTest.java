package charter.land;

import charter.Fixture;
import charter.engine.Outcome;
import charter.gov.Preset;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.actions.ClaimLand;
import charter.land.actions.LoseCore;
import charter.land.actions.PlaceNexus;
import charter.land.actions.PlantCamp;
import charter.land.actions.Unclaim;
import charter.time.Durations;
import charter.treasury.Currency;
import charter.treasury.actions.Deposit;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/**
 * The land graph (PLAN.md M2): placement refusals, hop assignment, capacity and
 * range, the member cap, perimeters and their open and closed sides, and keep
 * loss (acceptance tests P and the graph half of L). Everything goes through the
 * real engine.
 */
public final class LandTest {

    static final PlayerId KRIS = player("Kris");
    static final PlayerId BOB = player("Bob");
    static final PlayerId HAL = player("Hal");
    static final PlayerId GIL = player("Gil");
    static final PlayerId ZED = player("Zed");
    static final PlayerId ANN = player("Ann");
    static final PlayerId DEN = player("Den");

    private LandTest() {
    }

    public static void run() {
        freeClaimBesideTheKeep();
        freeClaimAtLiveSize();
        keepAndPerimeter();
        bigPlotKeep();
        opsSetKingdoms();
        outpostOnlyClaims();
        anAdminKingdomClaimsBesideItsKeep();
        boughtLandSitsBesideTheKeep();
        placementRefusals();
        rangeCapacityAndMemberCap();
        hopAssignmentOlderCoreWinsTies();
        testPKeepLoss();
        graceLapses();
        unclaimingContestsAndReclaimingRescues();
        testLEncirclementGraph();
        campPerimeterFollowsHostility();
    }

    // ---- helpers ----

    static ChunkKey ch(int x, int z) {
        return new ChunkKey("minecraft:overworld", x, z);
    }

    /** Ashfall, a Lordship with four members and a funded treasury, and Brinewatch, a smaller rival. */
    record World(Fixture f, OrgId ashfall, OrgId brine) {
    }

    static World world() {
        Fixture f = new Fixture();
        OrgId ashfall = f.found("Ashfall", Preset.LORDSHIP, KRIS, BOB, HAL, GIL);
        f.admin(new Deposit(ashfall, 500));
        OrgId brine = f.found("Brinewatch", Preset.LORDSHIP, ZED, ANN, DEN);
        f.admin(new Deposit(brine, 500));
        return new World(f, ashfall, brine);
    }

    static Outcome keep(World w, int x, int z) {
        return w.f.as(KRIS, new PlaceNexus(w.ashfall, ch(x, z)));
    }

    /**
     * A second keep for one nation, which PlaceNexus no longer allows (protected keeps, K3) but old saves may hold:
     * placed straight through the land graph, for the tests of the hop assignment.
     */
    static void legacyCamp(World w, OrgId org, int x, int z) {
        new LandGraph(w.f.state, w.f.knobs).plantCamp(org, ch(x, z), w.f.clock.now());
    }

    static void legacyKeep(World w, int x, int z) {
        new LandGraph(w.f.state, w.f.knobs).placeKeep(w.ashfall, ch(x, z), w.f.clock.now());
    }

    static Outcome claim(World w, int x, int z) {
        return w.f.as(KRIS, new ClaimLand(w.ashfall, ch(x, z)));
    }

    /** Claims a run of chunks along the x axis at z = 0. */
    static void claimRow(World w, int fromX, int toX) {
        for (int x = fromX; x <= toX; x++) {
            Outcome out = claim(w, x, 0);
            if (!out.done()) throw new IllegalStateException("claim " + x + " failed: " + out);
        }
    }

    static Claim at(World w, int x, int z) {
        return w.f.state.claimAt(ch(x, z)).orElse(null);
    }

    static Core coreOf(World w, OrgId org, ChunkKey center) {
        return w.f.state.coresOf(org).stream().filter(c -> c.center.equals(center)).findFirst().orElseThrow();
    }

    static boolean has(Outcome out, Class<? extends HistoryEvent> type) {
        return out instanceof Outcome.Done d && d.events().stream().anyMatch(type::isInstance);
    }

    static Set<ChunkKey> chunksOf(List<ChunkKey> list) {
        return new HashSet<>(list);
    }

    // ---- tests ----

    static void keepAndPerimeter() {
        World w = world();
        Outcome placed = keep(w, 0, 0);
        check("keep: a Lord with the power places a nexus", placed.done());
        check("keep: the placement is recorded", has(placed, LandEvents.NexusPlaced.class));
        eq("keep: the price comes out of the treasury", 500L - w.f.knobs.keepPriceMarks, w.f.marks(w.ashfall));
        eq("keep: nine chunks are claimed", 9, w.f.state.claimsOf(w.ashfall).size());
        eq("keep: the middle chunk holds the nexus", ClaimKind.KEEP_CORE, at(w, 0, 0).kind());
        eq("keep: the other eight are the ring", 8L, w.f.state.claimsOf(w.ashfall).stream().filter(c -> c.kind() == ClaimKind.KEEP_RING).count());

        Core core = coreOf(w, w.ashfall, ch(0, 0));
        Perimeter perimeter = new LandGraph(w.f.state, w.f.knobs).perimeter(core);
        eq("keep: the perimeter is twelve chunks", 12, perimeter.chunks().size());
        check("keep: it has no corner chunks", !chunksOf(perimeter.chunks()).contains(ch(2, 2)) && !chunksOf(perimeter.chunks()).contains(ch(-2, -2)));
        check("keep: it has the chunks beside the ring", chunksOf(perimeter.chunks()).containsAll(List.of(ch(-2, 0), ch(2, 1), ch(0, -2), ch(-1, 2))));
        eq("keep: with no besiegers every side is open", 12, perimeter.open().size());
        check("keep: the keep's own farms there stay open", claim(w, 2, 0).done() && !new LandGraph(w.f.state, w.f.knobs).perimeter(core).isClosed(ch(2, 0)));
    }

    static void bigPlotKeep() {
        World w = world();
        w.f.knobs.keepRadiusChunks = 4;
        w.f.knobs.keepCapacityClaims = 40;
        check("plot: a keep places with a nine by nine plot", keep(w, 0, 0).done());
        eq("plot: eighty one chunks are claimed", 81, w.f.state.claimsOf(w.ashfall).size());
        eq("plot: the middle chunk holds the nexus", ClaimKind.KEEP_CORE, at(w, 0, 0).kind());
        check("plot: the far corner is the keep's", at(w, 4, -4) != null && at(w, -4, 4) != null);
        check("plot: one past the edge is not", at(w, 5, 0) == null && at(w, 0, -5) == null);
        check("plot: the plot chunks do not count against the member cap", new LandGraph(w.f.state, w.f.knobs).countedClaims(w.ashfall) == 0);
        Core core = coreOf(w, w.ashfall, ch(0, 0));
        Perimeter perimeter = new LandGraph(w.f.state, w.f.knobs).perimeter(core);
        eq("plot: the perimeter is the thirty six chunks beside it", 36, perimeter.chunks().size());
        check("plot: it has no corners", !chunksOf(perimeter.chunks()).contains(ch(5, 5)) && chunksOf(perimeter.chunks()).contains(ch(5, 4)));
        eq("plot: a rival keep too close is refused", "keep_needs_room", w.f.as(ZED, new PlaceNexus(w.brine, ch(8, 0))).reasonKey());
        eq("plot: and one inside the gap", "keep_gap", w.f.as(ZED, new PlaceNexus(w.brine, ch(12, 0))).reasonKey());
        check("plot: a rival keep beyond the gap is fine", w.f.as(ZED, new PlaceNexus(w.brine, ch(14, 0))).done());
    }

    static void outpostOnlyClaims() {
        World w = world();
        w.f.knobs.keepClaims = false;
        check("outposts only: the keep is placed", keep(w, 0, 0).done());
        eq("outposts only: land beside the keep cannot be claimed", "keep_plot_only", claim(w, 2, 0).reasonKey());
        legacyCamp(w, w.ashfall, 20, 0);
        check("outposts only: land beside an outpost can " + claim(w, 21, 0), at(w, 21, 0) != null);
        check("outposts only: and it belongs to the outpost, not the keep",
                at(w, 21, 0).core() != null && w.f.state.core(at(w, 21, 0).core()).map(c -> !c.isKeep()).orElse(false));
        w.f.knobs.keepClaims = true;
        check("outposts only: with the setting off a claim beside the keep works again", claim(w, 2, 0).done());
    }

    /**
     * Owner, 2026-11-13: an admin kingdom (the spawn town) claims beside its keep with keep claims off; an ordinary
     * kingdom is still held to its plot, and nobody claims another kingdom's chunk. Owner, 2026-11-14: "admin kingdoms
     * shouldn't need to claim next to already owned spots. they should have no restrictions."
     */
    static void anAdminKingdomClaimsBesideItsKeep() {
        World w = world();
        w.f.knobs.keepClaims = false;
        check("admin keep claims: the keep is placed", keep(w, 0, 0).done());
        eq("admin keep claims: an ordinary kingdom is held to its plot", "keep_plot_only", claim(w, 2, 0).reasonKey());
        w.f.state.org(w.ashfall).orElseThrow().adminKingdom = true;
        try {
            check("admin keep claims: the admin kingdom claims beside its keep", claim(w, 2, 0).done() && at(w, 2, 0) != null);
            check("admin keep claims: and the land is the keep's", w.f.state.core(at(w, 2, 0).core()).map(Core::isKeep).orElse(false));
            check("admin keep claims: then the next chunk out", claim(w, 3, 0).done());
            check("admin keep claims: a chunk far from its land is claimed", claim(w, 40, 40).done() && at(w, 40, 40) != null);
            check("admin keep claims: and hangs on its keep", w.f.state.core(at(w, 40, 40).core()).map(Core::isKeep).orElse(false)
                    && !at(w, 40, 40).contested());
            check("admin keep claims: and the chunk beside it", claim(w, 41, 40).done() && !at(w, 41, 40).contested());
            ChunkKey nether = new ChunkKey("minecraft:the_nether", 3, 3);
            check("admin keep claims: a nether chunk is claimed", w.f.as(KRIS, new ClaimLand(w.ashfall, nether)).done());
            check("admin keep claims: and hangs on its keep", w.f.state.claimAt(nether).map(c -> !c.contested() && c.core() != null).orElse(false));
            check("admin keep claims: another kingdom's keep is placed", w.f.as(ZED, new PlaceNexus(w.brine, ch(14, 0))).done());
            for (int x = 4; x <= 12; x++) claim(w, x, 0);
            eq("admin keep claims: another kingdom's keep chunk is refused", "holds_core", claim(w, 13, 0).reasonKey());
            eq("admin keep claims: its own chunk is already claimed", "claimed", claim(w, 2, 0).reasonKey());
            // Owner, 2026-11-14, "even owned land": another kingdom's plain claim passes to the admin kingdom.
            int br = new LandGraph(w.f.state, w.f.knobs).radiusOf(w.brine);
            ChunkKey theirs = ch(14 + br + 1, 0);
            w.f.knobs.keepClaims = true;
            check("admin keep claims: the other kingdom claims beside its keep", w.f.as(ZED, new ClaimLand(w.brine, theirs)).done());
            w.f.knobs.keepClaims = false;
            int told = w.f.state.history.of(charter.land.LandEvents.LandTaken.class).size();
            check("admin keep claims: the admin kingdom takes it", w.f.as(KRIS, new ClaimLand(w.ashfall, theirs)).done());
            check("admin keep claims: and holds it", w.f.state.claimAt(theirs).map(c -> c.owner.equals(w.ashfall) && !c.contested()).orElse(false));
            var line = w.f.state.history.of(charter.land.LandEvents.LandTaken.class);
            check("admin keep claims: the other kingdom is told", line.size() == told + 1 && line.get(line.size() - 1).org().equals(w.brine)
                    && line.get(line.size() - 1).by().equals(w.ashfall));
            // A chunk with a kingdom's cell in it is not taken.
            w.f.knobs.keepClaims = true;
            w.f.as(ZED, new ClaimLand(w.brine, theirs.offset(0, 1)));
            w.f.knobs.keepClaims = false;
            var cellWas = LandGraph.markedCell;
            LandGraph.markedCell = (s, c) -> c.equals(theirs.offset(0, 1));
            try {
                eq("admin keep claims: a chunk with a cell is refused", "holds_cell", claim(w, theirs.x(), 1).reasonKey());
            } finally {
                LandGraph.markedCell = cellWas;
            }
            check("admin keep claims: an unclaim gives it back", w.f.as(KRIS, new charter.land.actions.Unclaim(w.ashfall, ch(12, 0))).done() && at(w, 12, 0) == null);
            // Cutting the strip in two leaves the far end held, not contested.
            check("admin keep claims: the strip is cut", w.f.as(KRIS, new charter.land.actions.Unclaim(w.ashfall, ch(5, 0))).done());
            check("admin keep claims: the land past the cut stays held", at(w, 8, 0) != null && !at(w, 8, 0).contested() && at(w, 8, 0).core() != null);
        } finally {
            w.f.state.org(w.ashfall).orElseThrow().adminKingdom = false;
        }
        eq("admin keep claims: an ordinary kingdom still needs to touch its land", "not_adjacent", claim(w, 60, 60).reasonKey());
        eq("admin keep claims: and stays out of the nether", "wrong_dimension",
                w.f.as(KRIS, new ClaimLand(w.ashfall, new ChunkKey("minecraft:the_nether", 9, 9))).reasonKey());
        // An admin kingdom with no keep or outpost has nothing to hang land on.
        World bare = world();
        bare.f.state.org(bare.ashfall).orElseThrow().adminKingdom = true;
        try {
            eq("admin keep claims: no keep, no claim", "out_of_range", claim(bare, 5, 5).reasonKey());
        } finally {
            bare.f.state.org(bare.ashfall).orElseThrow().adminKingdom = false;
        }
    }

    /**
     * Land bought with Renown (owner's pick A, 2026-11-11): with keep claims off, a kingdom may claim as many chunks
     * beside its keep plot as it bought, and no more. The live knobs: keep claims off, the member cap well clear.
     */
    static void freeClaimBesideTheKeep() {
        World w = world();
        w.f.knobs.keepClaims = false;
        w.f.knobs.claimsPerActiveMember = 0;
        w.f.knobs.freeKeepClaims = 1;
        LandGraph g = new LandGraph(w.f.state, w.f.knobs);
        check("free claim: the keep is placed", keep(w, 0, 0).done());
        eq("free claim: one allowed, none used", 1, g.keepSideAllowance(w.ashfall));
        check("free claim: one chunk beside the keep", claim(w, 2, 0).done());
        eq("free claim: a second is refused", "keep_side_full", claim(w, 3, 0).reasonKey());
        RenownLand.grant(w.f.state, w.ashfall, 4);
        eq("free claim: bought land is kept apart from it", 4, w.f.state.org(w.ashfall).orElseThrow().renownLandClaims);
        for (int x = 3; x <= 6; x++) check("free claim: bought chunk " + x, claim(w, x, 0).done());
        eq("free claim: one free and four bought", 5, g.keepSideClaims(w.ashfall));
        eq("free claim: the sixth is refused", "keep_side_full", claim(w, 7, 0).reasonKey());
        var org = w.f.state.org(w.ashfall).orElseThrow();
        org.raceOnly = true;
        eq("free claim: a race only kingdom gets none", 0, g.freeClaims(w.ashfall));
        org.raceOnly = false;
        org.adminKingdom = true;
        eq("free claim: an admin kingdom gets none (it claims freely)", 0, g.freeClaims(w.ashfall));
        org.adminKingdom = false;
    }

    /**
     * The review of 2026-11-13, at the live keep size (13 by 13, range 8): the reach counts from the plot's edge, the
     * keep holds exactly its allowance, a plain member cannot claim, the shown count is the rule's count, contested
     * claims come back within the allowance, and the member cap at 0 blocks nothing on the keep side.
     */
    static void freeClaimAtLiveSize() {
        World w = world();
        w.f.knobs.keepClaims = false;
        w.f.knobs.claimsPerActiveMember = 0;
        w.f.knobs.freeKeepClaims = 1;
        w.f.knobs.keepRadiusChunks = 6;
        w.f.knobs.keepRangeHops = 8;
        LandGraph g = new LandGraph(w.f.state, w.f.knobs);
        check("live size: the 13 by 13 keep is placed", keep(w, 0, 0).done());
        eq("live size: 0 of 1 used", 0, g.keepSideUsed(w.ashfall));
        check("live size: a plain member cannot claim", w.f.as(BOB, new ClaimLand(w.ashfall, ch(7, 6))).refused());
        check("live size: a plain member's try changed nothing", at(w, 7, 6) == null);
        check("live size: beside the plot's far corner, one hop from its edge", claim(w, 7, 6).done());
        eq("live size: 1 of 1 used", 1, g.keepSideUsed(w.ashfall));
        eq("live size: a second is refused", "keep_side_full", claim(w, 7, 5).reasonKey());
        RenownLand.grant(w.f.state, w.ashfall, 20);
        eq("live size: 1 of 21", 21, g.keepSideAllowance(w.ashfall));
        check("live size: the other corners reach too", claim(w, -7, -6).done() && claim(w, 6, -7).done() && claim(w, -6, 7).done());
        for (int x = 7; x <= 14; x++) {
            Outcome o = claim(w, x, 0);
            check("live size: " + (x - 6) + " hops beyond the plot is held: " + o, o.done());
        }
        eq("live size: nine hops beyond the plot is too far", "out_of_range", claim(w, 15, 0).reasonKey());
        int used = g.keepSideUsed(w.ashfall);
        eq("live size: the shown count is every keep side claim", 12, used);
        check("live size: the member cap at 0 blocked nothing on the keep side", g.countedClaims(w.ashfall) == 0);

        check("live size: unclaim gives one back", w.f.as(KRIS, new charter.land.actions.Unclaim(w.ashfall, ch(14, 0))).done() && at(w, 14, 0) == null);
        eq("live size: 11 used", 11, g.keepSideUsed(w.ashfall));
        check("live size: and it can be claimed again", claim(w, 14, 0).done());

        // Fewer allowed than held (a staff change): the far ones go contested, never more than allowed on the keep.
        w.f.state.org(w.ashfall).orElseThrow().renownLandClaims = 4;
        g.reconcile(w.ashfall, w.f.clock.now());
        eq("contested: the keep keeps exactly its allowance", 5, g.keepSideClaims(w.ashfall));
        eq("contested: the shown count matches", 5, g.keepSideUsed(w.ashfall));
        check("contested: a new claim is refused while full", !claim(w, -7, 0).done());
        w.f.state.org(w.ashfall).orElseThrow().renownLandClaims = 20;
        g.reconcile(w.ashfall, w.f.clock.now());
        check("contested: with the allowance back they come back, within it",
                g.keepSideClaims(w.ashfall) == 12 && g.keepSideClaims(w.ashfall) <= g.keepSideAllowance(w.ashfall));

        // Land the keep can reach is keep land even beside a camp, so a camp never frees keep slots; past the
        // allowance a Lord is told the keep side is full, not about a member cap.
        World c = world();
        c.f.knobs.keepClaims = false;
        c.f.knobs.freeKeepClaims = 1;
        c.f.knobs.claimsPerActiveMember = 0;
        LandGraph cg = new LandGraph(c.f.state, c.f.knobs);
        check("camp: the keep is placed", keep(c, 0, 0).done());
        legacyCamp(c, c.ashfall, 4, 0);
        check("camp: the free claim beside the keep", claim(c, 2, 0).done());
        eq("camp: a chunk nearer the camp but in the keep's reach is the keep's, and it is full", "keep_side_full", claim(c, 3, 0).reasonKey());
        eq("camp: the camp holds nothing of the keep's", 1, cg.keepSideClaims(c.ashfall));
        legacyCamp(c, c.ashfall, 40, 40);
        eq("camp: land only an outpost reaches, with no member allowance", "camp_side_full", claim(c, 41, 40).reasonKey());
        Core camp = c.f.state.coresOf(c.ashfall).stream().filter(k -> !k.isKeep()).findFirst().orElseThrow();
        c.f.state.removeCore(camp.id);
        cg.reconcile(c.ashfall, c.f.clock.now());
        check("camp: with a camp gone the keep takes only its allowance", cg.keepSideClaims(c.ashfall) <= cg.keepSideAllowance(c.ashfall));

        // NPC and race only kingdoms get no free claim; with keep claims on nobody does.
        var org = w.f.state.org(w.ashfall).orElseThrow();
        org.npc = true;
        eq("npc: no free claim", 0, g.freeClaims(w.ashfall));
        org.npc = false;
        w.f.knobs.keepClaims = true;
        eq("keep claims on: the free claim does not apply", 0, g.freeClaims(w.ashfall));
        w.f.knobs.keepClaims = false;
    }

    static void boughtLandSitsBesideTheKeep() {
        World w = world();
        w.f.knobs.keepClaims = false;
        w.f.knobs.claimsPerActiveMember = 100;
        check("bought land: the keep is placed", keep(w, 0, 0).done());
        eq("bought land: none bought, none beside the keep", "keep_plot_only", claim(w, 2, 0).reasonKey());
        RenownLand.grant(w.f.state, w.ashfall, 16);
        // The ring of sixteen around the 3 by 3 plot: edges first, so every chunk touches land already held.
        List<int[]> ring = new java.util.ArrayList<>();
        for (int i = -1; i <= 1; i++) {
            ring.add(new int[]{2, i});
            ring.add(new int[]{-2, i});
            ring.add(new int[]{i, 2});
            ring.add(new int[]{i, -2});
        }
        ring.add(new int[]{2, 2});
        ring.add(new int[]{2, -2});
        ring.add(new int[]{-2, 2});
        ring.add(new int[]{-2, -2});
        for (int[] c : ring) {
            Outcome done = claim(w, c[0], c[1]);
            check("bought land: " + c[0] + "," + c[1] + " beside the keep: " + done, done.done());
        }
        eq("bought land: sixteen beside the keep", 16, new LandGraph(w.f.state, w.f.knobs).keepSideClaims(w.ashfall));
        eq("bought land: the seventeenth is refused", "keep_side_full", claim(w, 3, 0).reasonKey());
        RenownLand.grant(w.f.state, w.ashfall, 16);
        check("bought land: a second buy opens sixteen more", claim(w, 3, 0).done());
        eq("bought land: the claims stay the keep's after a reconcile", 17,
                new LandGraph(w.f.state, w.f.knobs).keepSideClaims(w.ashfall));

        World live = world();
        live.f.knobs.keepClaims = false;
        live.f.knobs.claimsPerActiveMember = 100;
        live.f.knobs.keepRadiusChunks = 6;
        live.f.knobs.keepRangeHops = 8;
        check("bought land, live sizes: a 13 by 13 keep", keep(live, 0, 0).done());
        RenownLand.grant(live.f.state, live.ashfall, 16);
        check("bought land, live sizes: a chunk beside the plot " + claim(live, 7, 0), at(live, 7, 0) != null);
        check("bought land, live sizes: and one more out", claim(live, 8, 0).done());
    }

    static void opsSetKingdoms() {
        Fixture f = new Fixture();
        f.knobs.playerFounding = false;
        f.knobs.keepRadiusChunks = 4;
        PlayerId newbie = player("Newbie");
        PlayerId lead = player("Lead");
        eq("ops only: a player cannot found a kingdom", "founding_closed",
                f.as(newbie, new charter.org.actions.Found(newbie, "Nowhere", Preset.LORDSHIP)).reasonKey());
        eq("ops only: nor found a keep", "founding_closed",
                f.as(newbie, new charter.org.actions.FoundKeep(newbie, "Nowhere", "", ch(0, 0), 64)).reasonKey());
        eq("ops only: a player cannot set one through the operator action", "not_you",
                f.as(newbie, new charter.org.actions.CreateKingdom("Nowhere", ch(0, 0))).reasonKey());

        Outcome made = f.admin(new charter.org.actions.CreateKingdom("Azrak", ch(-44, -105)));
        check("ops only: an operator sets a kingdom " + made, made.done());
        var azrak = f.state.orgNamed("Azrak").orElseThrow();
        eq("ops only: with its whole plot", 81, f.state.claimsOf(azrak.id).size());
        check("ops only: it is active with no members and nobody in the Lord's seat",
                azrak.status() == charter.org.OrgStatus.ACTIVE && f.state.members(azrak.id).isEmpty()
                        && f.state.office(azrak.governance.deciders).orElseThrow().vacant());
        // What a newcomer's book reads for a kingdom nobody leads yet must not throw.
        var seen = charter.gov.Standing.asNewcomer(f.state, f.engine, azrak.id, f.clock.now());
        check("ops only: a newcomer can read a kingdom with no leader", seen != null);
        eq("ops only: a leaderless kingdom takes no applications until a leader is named is not enforced, it just waits",
                true, f.as(newbie, new charter.org.actions.Apply(newbie, azrak.id)).done());
        eq("ops only: a second kingdom may not overlap the first", "keep_needs_room",
                f.admin(new charter.org.actions.CreateKingdom("Overlap", ch(-44, -103))).reasonKey());
        eq("ops only: nor reuse a name", "name_taken",
                f.admin(new charter.org.actions.CreateKingdom("Azrak", ch(250, 46))).reasonKey());

        Outcome named = f.admin(new charter.org.actions.AppointLeader(azrak.id, lead));
        check("ops only: an operator names the leader " + named, named.done());
        check("ops only: the leader is a member and holds the Lord's seat",
                f.state.isMember(lead, azrak.id) && f.state.office(azrak.governance.deciders).orElseThrow().holds(lead));
        eq("ops only: a player cannot name a leader", "not_you",
                f.as(newbie, new charter.org.actions.AppointLeader(azrak.id, newbie)).reasonKey());

        check("ops only: the leader invites a citizen", f.as(lead, new charter.org.actions.InviteMember(azrak.id, BOB)).done());
        check("ops only: who accepts", f.as(BOB, new charter.org.actions.AcceptInvite(BOB, azrak.id)).done());
        check("ops only: the leader can send them away again", f.as(lead, new charter.org.actions.Expel(azrak.id, BOB)).done());

        check("ops only: a second kingdom", f.admin(new charter.org.actions.CreateKingdom("Aurelia", ch(250, 46))).done());
        var aurelia = f.state.orgNamed("Aurelia").orElseThrow();
        eq("ops only: a leader of one kingdom cannot lead another", "leader_elsewhere",
                f.admin(new charter.org.actions.AppointLeader(aurelia.id, lead)).reasonKey());
        PlayerId successor = player("Successor");
        check("ops only: an operator can replace a leader", f.admin(new charter.org.actions.AppointLeader(azrak.id, successor)).done()
                && f.state.office(azrak.governance.deciders).orElseThrow().holds(successor)
                && !f.state.office(azrak.governance.deciders).orElseThrow().holds(lead));

        // Switched back on, players found kingdoms as before.
        f.knobs.playerFounding = true;
        check("ops only: with founding open a player can found again",
                f.as(newbie, new charter.org.actions.Found(newbie, "Opened", Preset.LORDSHIP)).done());
    }

    static void placementRefusals() {
        World w = world();
        check("setup: Ashfall's keep is placed", keep(w, 0, 0).done());

        // dimension
        ChunkKey nether = new ChunkKey("minecraft:the_nether", 40, 40);
        eq("wrong dimension: a keep in the nether is refused", "wrong_dimension", w.f.as(KRIS, new PlaceNexus(w.ashfall, nether)).reasonKey());
        eq("wrong dimension: a camp in the nether is refused", "wrong_dimension", w.f.as(KRIS, new PlantCamp(w.ashfall, nether)).reasonKey());
        eq("wrong dimension: a claim in the nether is refused", "wrong_dimension", w.f.as(KRIS, new ClaimLand(w.ashfall, nether)).reasonKey());
        w.f.knobs.claimDimensions.add("minecraft:the_nether");
        check("wrong dimension: the knob lists where claims may be made", w.f.as(KRIS, new PlantCamp(w.ashfall, nether)).done());
        w.f.knobs.claimDimensions.remove("minecraft:the_nether");

        // inside another claim
        eq("inside a claim: a keep overlapping the ring is refused", "keep_needs_room", keep(w, 2, 0).reasonKey());
        eq("inside a claim: claiming a held chunk is refused", "claimed", claim(w, 1, 1).reasonKey());
        eq("inside a claim: a camp cannot stand inside a claim", "claimed", w.f.as(KRIS, new PlantCamp(w.ashfall, ch(0, 0))).reasonKey());
        eq("inside a claim: nor can a rival's camp", "claimed", w.f.as(ZED, new PlantCamp(w.brine, ch(-1, 1))).reasonKey());
        check("inside a claim: beside it is fine for a rival's camp", w.f.as(ZED, new PlantCamp(w.brine, ch(-2, 0))).done());
        eq("inside a claim: the rival camp is raising", CampPhase.RAISING, coreOf(w, w.brine, ch(-2, 0)).phase());
                eq("inside a claim: and the outpost holds it", (long) w.f.knobs.outpostDepositMarks, coreOf(w, w.brine, ch(-2, 0)).depositMarks);

        // not adjacent
        eq("not adjacent: a claim away from your land is refused", "not_adjacent", claim(w, 10, 10).reasonKey());
        eq("not adjacent: a diagonal does not count", "not_adjacent", claim(w, 2, 2).reasonKey());
        eq("not adjacent: land held by a rival does not link", "not_adjacent", w.f.as(KRIS, new ClaimLand(w.ashfall, ch(-3, 0))).reasonKey());

        // keep gap between factions
        eq("keep gap: a rival keep two chunks from the footprint is refused", "keep_gap", w.f.as(ZED, new PlaceNexus(w.brine, ch(5, 0))).reasonKey());
        eq("keep gap: three chunks is still too close", "keep_gap", w.f.as(ZED, new PlaceNexus(w.brine, ch(6, 0))).reasonKey());
        eq("keep gap: diagonal counts the same", "keep_gap", w.f.as(ZED, new PlaceNexus(w.brine, ch(6, 6))).reasonKey());
        check("keep gap: four free chunks is enough", w.f.as(ZED, new PlaceNexus(w.brine, ch(7, 0))).done());
        eq("one keep: a second keep for the same nation is refused, gap or no gap", "one_keep", keep(w, 0, 3).reasonKey());

        // paying
        World poor = world();
        poor.f.admin(new charter.treasury.actions.Withdraw(poor.ashfall, 450, KRIS));
        eq("price: setup left the treasury short", 50L, poor.f.marks(poor.ashfall));
        eq("price: a keep the treasury cannot pay for is refused", "no_funds", keep(poor, 0, 0).reasonKey());

        // authority
        World plain = world();
        eq("power: a plain member cannot place a nexus", "needs_vote", plain.f.as(BOB, new PlaceNexus(plain.ashfall, ch(0, 0))).reasonKey());
        check("power: nothing was claimed by the refusal", plain.f.state.claims().isEmpty());
        eq("power: a plain member cannot claim", "needs_vote", plain.f.as(BOB, new ClaimLand(plain.ashfall, ch(0, 0))).reasonKey());
        eq("power: a plain member cannot plant a camp", "needs_vote", plain.f.as(BOB, new PlantCamp(plain.ashfall, ch(0, 0))).reasonKey());
        eq("power: an outsider is refused outright", "no_authority", plain.f.as(ZED, new PlaceNexus(plain.ashfall, ch(0, 0))).reasonKey());
        eq("power: only the rules or an operator lose a core", "operator_only",
                w.f.as(KRIS, new LoseCore(coreOf(w, w.ashfall, ch(0, 0)).id)).reasonKey());

        // giving up land
        eq("unclaim: a keep chunk cannot be given up alone", "part_of_core", w.f.as(KRIS, new Unclaim(w.ashfall, ch(1, 1))).reasonKey());
        eq("unclaim: a rival's chunk is not yours to give up", "not_your_claim", w.f.as(KRIS, new Unclaim(w.ashfall, ch(-2, 0))).reasonKey());
        eq("unclaim: an unclaimed chunk is not yours", "not_your_claim", w.f.as(KRIS, new Unclaim(w.ashfall, ch(30, 30))).reasonKey());
    }

    static void rangeCapacityAndMemberCap() {
        // range: keep range is 8 hops, so the ninth chunk out is too far
        World w = world();
        keep(w, 0, 0);
        claimRow(w, 2, 8);
        eq("range: a chunk eight hops out is held", 8, at(w, 8, 0).hops());
        eq("range: it is assigned to the keep", ClaimKind.OUTLYING, at(w, 8, 0).kind());
        eq("range: the ninth hop is refused", "out_of_range", claim(w, 9, 0).reasonKey());

        // camp range is 2 hops
        World c = world();
        c.f.as(KRIS, new PlantCamp(c.ashfall, ch(30, 30)));
        check("camp range: one hop out is held", claim(c, 31, 30).done());
        check("camp range: two hops out is held", claim(c, 32, 30).done());
        eq("camp range: three hops is refused", "out_of_range", claim(c, 33, 30).reasonKey());

        // capacity
        World cap = world();
        cap.f.knobs.keepCapacityClaims = 3;
        keep(cap, 0, 0);
        claimRow(cap, 2, 4);
        eq("capacity: a full keep takes no more", "core_full", claim(cap, 5, 0).reasonKey());
        check("capacity: the refusal changed nothing", at(cap, 5, 0) == null && cap.f.state.claimsOf(cap.ashfall).size() == 12);
        legacyKeep(cap, 8, 0);
        check("capacity: a second keep in reach takes the overflow", cap.f.state.coresOf(cap.ashfall).size() == 2);
        check("capacity: its side of the gap is claimable", claim(cap, 6, 0).done());
        check("capacity: and so is the chunk the first keep could not take", claim(cap, 5, 0).done());

        // camp capacity: 4 claims beside the banner
        World cc = world();
        cc.f.as(KRIS, new PlantCamp(cc.ashfall, ch(30, 30)));
        for (int[] p : new int[][]{{31, 30}, {29, 30}, {30, 31}, {30, 29}}) claim(cc, p[0], p[1]);
        eq("camp capacity: four claims are held", 4, cc.f.state.claimsOf(cc.ashfall).size() - 1);
        eq("camp capacity: a fifth is refused", "core_full", claim(cc, 31, 31).reasonKey());

        // member cap: six per active member seen in the last 14 days
        World m = world();
        keep(m, 0, 0);
        eq("member cap: four active members hold 24", 24, new LandGraph(m.f.state, m.f.knobs).landCap(m.ashfall, m.f.clock.now()));
        eq("member cap: the keep's own nine do not count", 0, new LandGraph(m.f.state, m.f.knobs).countedClaims(m.ashfall));
        m.f.passDays(15, KRIS);
        eq("member cap: members unseen for 14 days stop counting", 6, new LandGraph(m.f.state, m.f.knobs).landCap(m.ashfall, m.f.clock.now()));
        claimRow(m, 2, 7);
        eq("member cap: six claims reach it", "member_cap", claim(m, 8, 0).reasonKey());
        m.f.seen(BOB);
        check("member cap: a member seen again raises it", claim(m, 8, 0).done());
        int before = new LandGraph(m.f.state, m.f.knobs).landCap(m.ashfall, m.f.clock.now());
        m.f.state.org(m.ashfall).orElseThrow().claimBonus = 10;
        eq("member cap: an operator bonus adds to the allowance", before + 10, new LandGraph(m.f.state, m.f.knobs).landCap(m.ashfall, m.f.clock.now()));
        m.f.state.org(m.ashfall).orElseThrow().claimBonus = -1000;
        eq("member cap: a bonus never drives the cap below zero", 0, new LandGraph(m.f.state, m.f.knobs).landCap(m.ashfall, m.f.clock.now()));
        m.f.state.org(m.ashfall).orElseThrow().claimBonus = 0;
        m.f.state.org(m.ashfall).orElseThrow().adminKingdom = true;
        eq("member cap: an admin kingdom has no cap", LandGraph.UNLIMITED, new LandGraph(m.f.state, m.f.knobs).landCap(m.ashfall, m.f.clock.now()));
        Core ashKeep = m.f.state.coresOf(m.ashfall).stream().filter(Core::isKeep).findFirst().orElseThrow();
        eq("admin kingdom: no range limit", LandGraph.UNLIMITED, new LandGraph(m.f.state, m.f.knobs).range(ashKeep));
        PlayerId walker = player("Walker");
        eq("admin kingdom: nobody can ask to join", charter.org.OrgReasons.CLOSED.key(), m.f.as(walker, new charter.org.actions.Apply(walker, m.ashfall)).reasonKey());
        eq("admin kingdom: nobody is invited", charter.org.OrgReasons.CLOSED.key(), m.f.admin(new charter.org.actions.InviteMember(m.ashfall, walker)).reasonKey());
        m.f.state.org(m.ashfall).orElseThrow().adminKingdom = false;
        check("admin kingdom: an ordinary kingdom takes applications again", m.f.as(walker, new charter.org.actions.Apply(walker, m.ashfall)).done());

        // camp claims count toward the cap, the banner chunk does not
        World cm = world();
        cm.f.knobs.claimsPerActiveMember = 1;
        cm.f.as(KRIS, new PlantCamp(cm.ashfall, ch(30, 30)));
        eq("member cap: a banner chunk is free", 0, new LandGraph(cm.f.state, cm.f.knobs).countedClaims(cm.ashfall));
        for (int[] p : new int[][]{{31, 30}, {29, 30}, {30, 31}, {30, 29}}) {
            if (!claim(cm, p[0], p[1]).done()) break;
        }
        eq("member cap: camp claims count, so four members hold four", 4, new LandGraph(cm.f.state, cm.f.knobs).countedClaims(cm.ashfall));
        check("member cap: a camp claim over the cap is refused", !claim(cm, 31, 31).done());
    }

    static void hopAssignmentOlderCoreWinsTies() {
        World w = world();
        w.f.knobs.keepCapacityClaims = 40;
        keep(w, 0, 0);
        legacyKeep(w, 10, 0);
        claimRow(w, 2, 8);
        CoreId a = coreOf(w, w.ashfall, ch(0, 0)).id;
        CoreId b = coreOf(w, w.ashfall, ch(10, 0)).id;
        eq("hops: two chunks from the first keep belong to it", a, at(w, 2, 0).core());
        eq("hops: the hop count is kept", 2, at(w, 2, 0).hops());
        eq("hops: five from each is a tie, and the older keep wins", a, at(w, 5, 0).core());
        eq("hops: four from the second keep belongs to it", b, at(w, 6, 0).core());
        eq("hops: its hop count is four", 4, at(w, 6, 0).hops());
        check("hops: the older keep really is older", coreOf(w, w.ashfall, ch(0, 0)).order < coreOf(w, w.ashfall, ch(10, 0)).order);
    }

    /** Two linked keeps; one falls; connected claims move within capacity, farthest drop, the rest orphan; a camp saves them. */
    static World twoLinkedKeeps() {
        World w = world();
        w.f.knobs.keepCapacityClaims = 5;
        keep(w, 0, 0);
        legacyKeep(w, 10, 0);
        // land is built from both ends so each chunk is linked to a keep with room when it is claimed
        for (int x : new int[]{2, 3, 4, 5, 8, 7, 6}) {
            Outcome out = claim(w, x, 0);
            if (!out.done()) throw new IllegalStateException("claim " + x + " failed: " + out);
        }
        return w;
    }

    static void testPKeepLoss() {
        World w = twoLinkedKeeps();
        CoreId a = coreOf(w, w.ashfall, ch(0, 0)).id;
        CoreId b = coreOf(w, w.ashfall, ch(10, 0)).id;
        check("P: before the fall x=2..5 belong to the first keep", at(w, 5, 0).core().equals(a) && at(w, 2, 0).core().equals(a));
        check("P: before the fall x=6..8 belong to the second", at(w, 6, 0).core().equals(b) && at(w, 8, 0).core().equals(b));

        long siegeBefore = w.f.state.siegeClock.now();
        Outcome fell = w.f.admin(new LoseCore(b));
        check("P: the fall is recorded", has(fell, LandEvents.CoreLost.class));
        check("P: a claim moved to the surviving keep", has(fell, LandEvents.Reassigned.class));
        check("P: the rest went contested", has(fell, LandEvents.Contested.class));
        check("P: the lost keep is gone", w.f.state.core(b).isEmpty());
        check("P: its nine chunks are no longer claimed", at(w, 10, 0) == null && at(w, 9, 1) == null && at(w, 11, -1) == null);

        eq("P: the connected claim within capacity moved to the survivor", a, at(w, 6, 0).core());
        eq("P: the survivor now holds its full five", 5L, w.f.state.claims().stream().filter(c -> a.equals(c.core()) && !c.fixed()).count());
        check("P: the nearest of the rest stay put", !at(w, 2, 0).contested() && !at(w, 5, 0).contested());
        check("P: the farthest claims drop first", at(w, 7, 0).contested() && at(w, 8, 0).contested());
        check("P: orphans stay claimed and protected while contested", at(w, 7, 0) != null && at(w, 8, 0) != null);
        check("P: orphans belong to no core", at(w, 7, 0).core() == null);
        eq("P: the grace is thirty minutes of siege time", siegeBefore + Durations.minutes(30), at(w, 7, 0).contestedUntil());

        // a camp planted to link them saves them
        Outcome camp = w.f.as(KRIS, new PlantCamp(w.ashfall, ch(7, 1)));
        check("P: the camp is planted", camp.done());
        check("P: the rescue is recorded", has(camp, LandEvents.Rescued.class));
        CoreId campId = coreOf(w, w.ashfall, ch(7, 1)).id;
        check("P: the orphans are no longer contested", !at(w, 7, 0).contested() && !at(w, 8, 0).contested());
        eq("P: they belong to the camp", campId, at(w, 7, 0).core());
        eq("P: and take the camp's kind", ClaimKind.CAMP, at(w, 8, 0).kind());
        w.f.state.siegeClock.advanceSiege(Durations.hours(2));
        eq("P: nothing lapses after the grace would have ended", 0, new LandGraph(w.f.state, w.f.knobs).expireGrace(w.f.clock.now()).size());
        check("P: the saved land is still held", at(w, 8, 0) != null);
    }

    static void graceLapses() {
        World w = twoLinkedKeeps();
        w.f.admin(new LoseCore(coreOf(w, w.ashfall, ch(10, 0)).id));
        w.f.state.siegeClock.advanceSiege(Durations.minutes(29));
        eq("grace: nothing lapses at twenty nine minutes", 0, new LandGraph(w.f.state, w.f.knobs).expireGrace(w.f.clock.now()).size());
        check("grace: the orphans are still claimed", at(w, 7, 0) != null && at(w, 8, 0) != null);
        w.f.state.siegeClock.advanceSiege(Durations.minutes(2));
        List<HistoryEvent> lapsed = new LandGraph(w.f.state, w.f.knobs).expireGrace(w.f.clock.now());
        check("grace: at thirty one minutes they lapse", lapsed.size() == 1 && lapsed.get(0) instanceof LandEvents.Lapsed l && l.count() == 2);
        check("grace: the orphans are no longer claims", at(w, 7, 0) == null && at(w, 8, 0) == null);
        check("grace: the survivor's land is untouched", at(w, 6, 0) != null && !at(w, 6, 0).contested());
        check("grace: the chunks can be claimed by anyone again", w.f.state.claimAt(ch(8, 0)).isEmpty());
    }

    static void unclaimingContestsAndReclaimingRescues() {
        World w = world();
        keep(w, 0, 0);
        claimRow(w, 2, 4);
        Outcome gave = w.f.as(KRIS, new Unclaim(w.ashfall, ch(3, 0)));
        check("unclaim: the claim is given up", gave.done() && at(w, 3, 0) == null);
        check("unclaim: land linked only through it goes contested", at(w, 4, 0).contested());
        check("unclaim: land still linked does not", !at(w, 2, 0).contested());
        Outcome again = claim(w, 3, 0);
        check("unclaim: claiming the gap again rescues the land beyond", has(again, LandEvents.Rescued.class) && !at(w, 4, 0).contested());
    }

    static void testLEncirclementGraph() {
        World w = world();
        keep(w, 0, 0);
        Core keep = coreOf(w, w.ashfall, ch(0, 0));
        LandGraph graph = new LandGraph(w.f.state, w.f.knobs);

        // four corner camps of Brinewatch cover all twelve perimeter chunks
        int[][][] camps = {
                {{2, -2}, {1, -2}, {0, -2}, {2, -1}, {2, 0}},
                {{-2, -2}, {-1, -2}, {-2, -1}, {-2, 0}},
                {{-2, 2}, {-2, 1}, {-1, 2}, {0, 2}},
                {{2, 2}, {1, 2}, {2, 1}},
        };
        for (int[][] camp : camps) {
            legacyCamp(w, w.brine, camp[0][0], camp[0][1]);
            check("L: a camp is planted at " + camp[0][0] + "," + camp[0][1], coreOf(w, w.brine, ch(camp[0][0], camp[0][1])) != null);
            for (int i = 1; i < camp.length; i++) {
                Outcome out = w.f.as(ZED, new ClaimLand(w.brine, ch(camp[i][0], camp[i][1])));
                if (!out.done()) check("L: claim " + camp[i][0] + "," + camp[i][1] + " failed: " + out, false);
            }
        }
        eq("L: the besiegers hold twelve perimeter chunks", 12L, graph.perimeter(keep).chunks().stream().filter(c -> w.f.state.claimAt(c).isPresent()).count());
        eq("L: camps still raising close nothing", 12, graph.perimeter(keep).open().size());

        for (Core core : w.f.state.coresOf(w.brine)) core.setPhase(CampPhase.ACTIVE, w.f.state.siegeClock.now());
        Perimeter closed = graph.perimeter(keep);
        check("L: all twelve held by active besiegers reads as fully closed", closed.fullyClosed());
        eq("L: no side is open", 0, closed.open().size());

        // breaking the ring: destroy the camp at (2,2); exactly its two sides reopen
        Core southeast = coreOf(w, w.brine, ch(2, 2));
        w.f.admin(new LoseCore(southeast.id));
        Perimeter broken = graph.perimeter(keep);
        check("L: no longer fully closed", !broken.fullyClosed());
        eq("L: exactly the lost camp's sides reopen", Set.of(ch(1, 2), ch(2, 1)), chunksOf(broken.open()));
        eq("L: the other ten stay closed", 10, broken.closed().size());

        // taking back a perimeter chunk also reopens that side: a neutral third party's claim never closes one
        World n = world();
        keep(n, 0, 0);
        n.f.as(ZED, new PlantCamp(n.brine, ch(2, 1)));
        Perimeter withRaising = new LandGraph(n.f.state, n.f.knobs).perimeter(coreOf(n, n.ashfall, ch(0, 0)));
        check("L: a camp still raising leaves its side open", !withRaising.isClosed(ch(2, 1)));
        coreOf(n, n.brine, ch(2, 1)).setPhase(CampPhase.ACTIVE, 0);
        check("L: once active it closes the chunk it holds", new LandGraph(n.f.state, n.f.knobs).perimeter(coreOf(n, n.ashfall, ch(0, 0))).isClosed(ch(2, 1)));
        check("L: and a chunk it does not hold stays open", !new LandGraph(n.f.state, n.f.knobs).perimeter(coreOf(n, n.ashfall, ch(0, 0))).isClosed(ch(2, 0)));
    }

    static void campPerimeterFollowsHostility() {
        World w = world();
        w.f.as(KRIS, new PlantCamp(w.ashfall, ch(50, 50)));
        int[][] around = {{51, 50}, {49, 50}, {50, 51}, {50, 49}};
        for (int[] p : around) legacyCamp(w, w.brine, p[0], p[1]);
        Core mine = coreOf(w, w.ashfall, ch(50, 50));
        LandGraph graph = new LandGraph(w.f.state, w.f.knobs);

        eq("camp: its perimeter is every chunk beside its claims", 4, graph.perimeter(mine).chunks().size());
        eq("camp: with no quarrel a neighbour's claims are open", 4, graph.perimeter(mine).open().size());

        LandGraph.Hostility mineAttacksBrine = camp -> camp.owner.equals(w.ashfall) ? Set.of(w.brine) : Set.of();
        Perimeter byTarget = graph.perimeter(mine, mineAttacksBrine);
        check("camp: chunks held by the faction it besieges are closed", byTarget.fullyClosed());

        LandGraph.Hostility brineAttacksMe = camp -> camp.owner.equals(w.brine) ? Set.of(w.ashfall) : Set.of();
        check("camp: a rival camp still raising against it closes nothing", graph.perimeter(mine, brineAttacksMe).open().size() == 4);
        for (Core core : w.f.state.coresOf(w.brine)) core.setPhase(CampPhase.ACTIVE, 0);
        check("camp: active camps against its owner close their chunks", graph.perimeter(mine, brineAttacksMe).fullyClosed());
        check("camp: and with no quarrel they stay open", graph.perimeter(mine).open().size() == 4);

        // a neutral third party's claim stays open
        World t = world();
        t.f.as(KRIS, new PlantCamp(t.ashfall, ch(50, 50)));
        t.f.as(ZED, new PlantCamp(t.brine, ch(51, 50)));
        Core camp = coreOf(t, t.ashfall, ch(50, 50));
        LandGraph.Hostility aimsElsewhere = c -> c.owner.equals(t.ashfall) ? Set.of(new OrgId(java.util.UUID.nameUUIDFromBytes("other".getBytes()))) : Set.of();
        check("camp: a neutral neighbour's claim is open", !new LandGraph(t.f.state, t.f.knobs).perimeter(camp, aimsElsewhere).isClosed(ch(51, 50)));
    }
}
