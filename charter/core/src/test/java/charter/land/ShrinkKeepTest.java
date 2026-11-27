package charter.land;

import charter.Fixture;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.land.actions.GrowKeep;
import charter.land.actions.MoveKeep;
import charter.land.actions.ShrinkKeep;
import charter.org.actions.CreateKingdom;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

import java.util.List;

/** An operator shrinks one keep (owner, 2026-11-26: the spawn keep): the edge is given up, and the size stays shrunk. */
public final class ShrinkKeepTest {

    private ShrinkKeepTest() {
    }

    public static void run() {
        shrinksOneKeepAndKeepsTheSize();
        refusesWhatIsNotSmaller();
        refusesToCutOffLand();
        refusesToStrandTheNexus();
    }

    private static ChunkKey ch(int x, int z) {
        return new ChunkKey("minecraft:overworld", x, z);
    }

    private static OrgId kingdom(Fixture f, String name, int x) {
        check("setup: " + name, f.admin(new CreateKingdom(name, ch(x, 0))).done());
        return f.state.orgNamed(name).orElseThrow().id;
    }

    private static long fixedChunks(Fixture f, OrgId org) {
        return f.state.claimsOf(org).stream().filter(Claim::fixed).count();
    }

    static void shrinksOneKeepAndKeepsTheSize() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 6;
        OrgId moss = kingdom(f, "Mossbeard", 0);
        OrgId azrak = kingdom(f, "Azrak", 100);
        eq("1: a 13 by 13 keep to begin with", 169L, fixedChunks(f, moss));
        check("1: an operator shrinks it by 2", f.admin(new ShrinkKeep(moss, 4)).done());
        eq("1: now 9 by 9", 81L, fixedChunks(f, moss));
        check("1: the old edge is nobody's", f.state.claimAt(ch(6, 6)).isEmpty() && f.state.claimAt(ch(-5, 0)).isEmpty());
        check("1: the new edge is still the keep's", f.state.claimAt(ch(4, 4)).map(Claim::fixed).orElse(false)
                && f.state.claimAt(ch(-4, -4)).isPresent());
        check("1: the core chunk is untouched", f.state.claimAt(ch(0, 0)).map(c -> c.kind() == ClaimKind.KEEP_CORE).orElse(false));
        eq("1: the other keep is untouched", 169L, fixedChunks(f, azrak));
        eq("1: the kingdom keeps the radius", 4, new LandGraph(f.state, f.knobs).radiusOf(moss));
        eq("1: one Chronicle line", 1L, f.state.history.entries().stream().filter(e -> e.event() instanceof LandEvents.KeepShrunk).count());
        check("1: growing again does not undo it", f.admin(new GrowKeep(moss)).done());
        eq("1: still 9 by 9", 81L, fixedChunks(f, moss));
        check("1: moving the keep keeps the size", f.admin(new MoveKeep(moss, ch(0, 40))).done());
        eq("1: 9 by 9 at the new place", 81L, fixedChunks(f, moss));
    }

    static void refusesWhatIsNotSmaller() {
        Fixture f = new Fixture();
        f.knobs.keepRadiusChunks = 2;
        OrgId a = kingdom(f, "Azrak", 0);
        eq("2: the same size is refused", "keep_not_smaller", f.admin(new ShrinkKeep(a, 2)).reasonKey());
        eq("2: a bigger size is refused", "keep_not_smaller", f.admin(new ShrinkKeep(a, 3)).reasonKey());
        eq("2: nothing below 3 by 3", "keep_not_smaller", f.admin(new ShrinkKeep(a, 0)).reasonKey());
        eq("2: players cannot", "operator_only", f.as(player("Ria"), new ShrinkKeep(a, 1)).reasonKey());
        eq("2: nothing changed", 25L, fixedChunks(f, a));
        check("2: a 3 by 3 is allowed", f.admin(new ShrinkKeep(a, 1)).done());
        eq("2: 9 chunks", 9L, fixedChunks(f, a));
    }

    /** 3: with keep claims off, reach runs through held land only; a shrink that orphans land is refused (review 2026-11-26). */
    static void refusesToCutOffLand() {
        Fixture f = new Fixture();
        f.knobs.keepClaims = false;
        f.knobs.freeKeepClaims = 10;
        f.knobs.keepRadiusChunks = 3;
        OrgId a = kingdom(f, "Azrak", 0);
        Core keep = f.state.coresOf(a).stream().filter(Core::isKeep).findFirst().orElseThrow();
        f.state.addClaim(new Claim(f.state.ids.claim(), ch(4, 0), a, ClaimKind.OUTLYING, keep.id, 1, 0));
        f.state.addClaim(new Claim(f.state.ids.claim(), ch(5, 0), a, ClaimKind.OUTLYING, keep.id, 2, 0));
        var plan = new LandGraph(f.state, f.knobs).shrinkPlan(keep, 1);
        eq("3: the dry plan counts both claims cut off", 2, plan.cutOff());
        eq("3: the shrink is refused", "keep_shrink_cuts_off", f.admin(new ShrinkKeep(a, 1)).reasonKey());
        eq("3: nothing was given up", 49L, fixedChunks(f, a));
        check("3: the outlying land is not contested", f.state.claimAt(ch(4, 0)).map(c -> !c.contested()).orElse(false)
                && f.state.claimAt(ch(5, 0)).map(c -> !c.contested()).orElse(false));
        // An admin kingdom's land hangs on its keep whatever the distance, so it may shrink.
        f.org(a).adminKingdom = true;
        eq("3: nothing is cut off for an admin kingdom", 0, new LandGraph(f.state, f.knobs).shrinkPlan(keep, 1).cutOff());
        check("3: so its keep shrinks", f.admin(new ShrinkKeep(a, 1)).done());
        eq("3: to 3 by 3", 9L, fixedChunks(f, a));
        check("3: and its land is still held, not contested", f.state.claimAt(ch(5, 0)).map(c -> !c.contested()).orElse(false));
    }

    /** 4: the keep's Nexus or Primer lectern must stay inside the smaller square (review 2026-11-26). */
    static void refusesToStrandTheNexus() {
        var was = LandGraph.fixtureChunks;
        try {
            Fixture f = new Fixture();
            f.knobs.keepRadiusChunks = 3;
            OrgId a = kingdom(f, "Azrak", 0);
            Core keep = f.state.coresOf(a).stream().filter(Core::isKeep).findFirst().orElseThrow();
            LandGraph.fixtureChunks = (s, c) -> c.equals(keep.id) ? List.of(ch(3, 2)) : List.of();
            eq("4: a Nexus at the edge is counted", 1, new LandGraph(f.state, f.knobs).shrinkPlan(keep, 2).fixturesOutside());
            eq("4: the shrink is refused", "keep_shrink_strands", f.admin(new ShrinkKeep(a, 2)).reasonKey());
            eq("4: nothing was given up", 49L, fixedChunks(f, a));
            LandGraph.fixtureChunks = (s, c) -> c.equals(keep.id) ? List.of(ch(0, 0)) : List.of();
            check("4: with it in the middle the shrink runs", f.admin(new ShrinkKeep(a, 2)).done());
            eq("4: to 5 by 5", 25L, fixedChunks(f, a));
        } finally {
            LandGraph.fixtureChunks = was;
        }
    }
}
