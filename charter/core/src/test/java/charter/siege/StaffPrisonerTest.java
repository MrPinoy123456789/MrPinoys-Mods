package charter.siege;

import charter.Fixture;
import charter.contract.ContractReasons;
import charter.contract.Justice;
import charter.contract.Term;
import charter.contract.actions.AdminFree;
import charter.contract.actions.AdminImprison;
import charter.id.PlayerId;
import charter.land.Core;
import charter.org.OrgReasons;
import charter.time.Durations;

import java.util.List;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** Staff set and clear prisoner and bonded status (owner, 2026-11-12; the war rules' words, 2026-11-10). */
public final class StaffPrisonerTest {

    private StaffPrisonerTest() {
    }

    public static void run() {
        SiegeTest.World w = SiegeTest.world();
        Fixture f = w.f;
        f.knobs.labourTerms = true;
        Core keep = w.keep;
        PlayerId held = player("HeldOne");
        f.state.touch(held, "HeldOne", f.clock.now());
        List<Term> bond = List.of(new Term.Tether(Durations.hours(2), keep.id));
        eq("staff: a player cannot do this", OrgReasons.NOT_YOU.key(), f.as(SiegeTest.KRIS, new AdminImprison(held, w.ashfall, bond)).reasonKey());
        check("staff: bond a player to Ashfall's keep", f.admin(new AdminImprison(held, w.ashfall, bond)).done());
        check("staff: they are held", Justice.holding(f.state, f.knobs, held, f.clock.now()).isPresent());
        eq("staff: not twice", ContractReasons.ALREADY_HELD.key(),
                f.admin(new AdminImprison(held, w.ashfall, List.of(new Term.Confinement(Durations.hours(1), keep.id, "Cell")))).reasonKey());
        check("staff: free them", f.admin(new AdminFree(held)).done() && Justice.holding(f.state, f.knobs, held, f.clock.now()).isEmpty());
        eq("staff: nothing left to free", ContractReasons.NOT_HELD.key(), f.admin(new AdminFree(held)).reasonKey());
        check("staff: right away again, no cooldown for staff", f.admin(new AdminImprison(held, w.ashfall,
                List.of(new Term.Confinement(Durations.hours(1), keep.id, "Cell")))).done());
        f.knobs.labourTerms = false;
        f.admin(new AdminFree(held));
        check("staff: no bond while labourTerms is off", !f.admin(new AdminImprison(held, w.ashfall, bond)).done());
    }
}
