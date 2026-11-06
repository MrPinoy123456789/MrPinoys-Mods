package charter.land;

import charter.Fixture;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.land.actions.GrowKeep;
import charter.org.actions.CreateKingdom;

import java.util.ArrayList;
import java.util.List;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** The one-time grow step: existing keeps lay down the chunks a larger keepRadiusChunks asks for, and nothing else moves. */
public final class GrowKeepTest {

    private GrowKeepTest() {
    }

    public static void run() {
        growsAndIsIdempotent();
        raidersStaySmall();
        refusesOnForeignClaim();
        refusesOnGap();
        dryPlanChangesNothing();
    }

    private static ChunkKey ch(int x, int z) {
        return new ChunkKey("minecraft:overworld", x, z);
    }

    private static OrgId kingdom(Fixture f, String name, int x) {
        check("setup: " + name, f.admin(new CreateKingdom(name, ch(x, 0))).done());
        return f.state.orgNamed(name).orElseThrow().id;
    }

    private static Core keepOf(Fixture f, OrgId org) {
        return f.state.coresOf(org).stream().filter(Core::isKeep).findFirst().orElseThrow();
    }

    /** Every claim as a comparable line, so two snapshots can be checked equal. */
    private static List<String> snapshot(Fixture f, OrgId org) {
        List<String> out = new ArrayList<>();
        for (Claim c : f.state.claimsOf(org)) out.add(c.id + "|" + c.chunk + "|" + c.kind() + "|" + c.core());
        out.sort(null);
        return out;
    }

    private static long grownLines(Fixture f) {
        return f.state.history.entries().stream().filter(e -> e.event() instanceof LandEvents.KeepGrown).count();
    }

    static void growsAndIsIdempotent() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 2;
        OrgId a = kingdom(f, "Azrak", 0);
        OrgId b = kingdom(f, "Aurelia", 60);
        eq("1: 25 chunks to begin with", 25, f.state.claimsOf(a).size());
        List<String> bBefore = snapshot(f, b);
        f.knobs.keepRadiusChunks = 4;
        check("1: an operator grows it", f.admin(new GrowKeep(a)).done());
        eq("1: now 81 chunks", 81, f.state.claimsOf(a).size());
        check("1: the corners are held as keep ring of the same keep",
                f.state.claimAt(ch(4, 4)).map(c -> c.kind() == ClaimKind.KEEP_RING && c.core().equals(keepOf(f, a).id)).orElse(false)
                        && f.state.claimAt(ch(-4, -4)).isPresent());
        check("1: the core claim is untouched", f.state.claimAt(ch(0, 0)).map(c -> c.kind() == ClaimKind.KEEP_CORE).orElse(false));
        eq("1: one Chronicle line", 1L, grownLines(f));
        List<String> aAfter = snapshot(f, a);
        check("1: running it again is allowed", f.admin(new GrowKeep(a)).done());
        eq("1: and changes nothing", aAfter, snapshot(f, a));
        eq("1: and tells nothing more", 1L, grownLines(f));
        eq("1: another kingdom's claims were not touched", bBefore, snapshot(f, b));
        eq("1: the plan after growing is empty", 0, new LandGraph(f.state, f.knobs).growPlan(keepOf(f, a)).missing().size());
        // Never shrink: a smaller knob afterwards takes nothing away.
        f.knobs.keepRadiusChunks = 2;
        check("1: a smaller knob still grows nothing", f.admin(new GrowKeep(a)).done());
        eq("1: and never shrinks", 81, f.state.claimsOf(a).size());
    }

    static void raidersStaySmall() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 1;
        OrgId raiders = kingdom(f, "Ashfall", 100);
        f.state.org(raiders).orElseThrow().npc = true;
        f.knobs.keepRadiusChunks = 2;
        OrgId a = kingdom(f, "Azrak", 0);
        f.knobs.keepRadiusChunks = 4;
        eq("2: a raider stronghold is 9 chunks", 9, f.state.claimsOf(raiders).size());
        var plans = new LandGraph(f.state, f.knobs).growPlans();
        eq("2: only the player keep is planned", 1, plans.size());
        check("2: and it is Azrak's", plans.get(0).owner().equals(a));
        check("2: the raiders cannot be grown", !f.admin(new GrowKeep(raiders)).done());
        f.admin(new GrowKeep(a));
        eq("2: the stronghold is still 3 by 3", 9, f.state.claimsOf(raiders).size());
        eq("2: the player keep grew", 81, f.state.claimsOf(a).size());
    }

    static void refusesOnForeignClaim() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 2;
        OrgId a = kingdom(f, "Azrak", 0);
        OrgId b = kingdom(f, "Aurelia", 60);
        Core bKeep = keepOf(f, b);
        // A foreign outlying claim sits inside the grown square but outside the old one.
        f.state.addClaim(new Claim(f.state.ids.claim(), ch(3, 3), b, ClaimKind.OUTLYING, bKeep.id, 1, 0));
        f.knobs.keepRadiusChunks = 4;
        List<String> aBefore = snapshot(f, a);
        List<String> bBefore = snapshot(f, b);
        var plan = new LandGraph(f.state, f.knobs).growPlan(keepOf(f, a));
        check("3: the plan is refused for room", plan.refusal().isPresent() && plan.refusal().get().key().equals("keep_needs_room"));
        eq("3: and lists nothing to add", 0, plan.missing().size());
        eq("3: the command refuses", "keep_needs_room", f.admin(new GrowKeep(a)).reasonKey());
        eq("3: nothing partial was laid", aBefore, snapshot(f, a));
        eq("3: the other claims are untouched", bBefore, snapshot(f, b));
        eq("3: no Chronicle line", 0L, grownLines(f));
    }

    static void refusesOnGap() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 2;
        OrgId a = kingdom(f, "Azrak", 0);
        kingdom(f, "Aurelia", 12);
        f.knobs.keepRadiusChunks = 3;
        List<String> aBefore = snapshot(f, a);
        // Radius 3 each: 12 - 7 = 5 free chunks, fine. Radius 4 each: 12 - 9 = 3 < 4, refused.
        check("4: radius 3 still leaves the gap", f.admin(new GrowKeep(a)).done());
        f.knobs.keepRadiusChunks = 4;
        int mid = f.state.claimsOf(a).size();
        eq("4: the gap breaks at radius 4", "keep_gap", f.admin(new GrowKeep(a)).reasonKey());
        eq("4: nothing partial was laid", mid, f.state.claimsOf(a).size());
        check("4: the earlier step did lay land", mid > aBefore.size());
    }

    static void dryPlanChangesNothing() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 2;
        OrgId a = kingdom(f, "Azrak", 0);
        f.knobs.keepRadiusChunks = 6;
        List<String> before = snapshot(f, a);
        var plan = new LandGraph(f.state, f.knobs).growPlan(keepOf(f, a));
        eq("5: a 5 by 5 grows to 13 by 13: 144 chunks to add", 144, plan.missing().size());
        check("5: the plan reports growth", plan.grows());
        eq("5: planning changed nothing", before, snapshot(f, a));
        eq("5: and told nothing", 0L, grownLines(f));
        check("5: a player cannot grow a keep", !f.as(player("Nobody"), new GrowKeep(a)).done());
    }
}
