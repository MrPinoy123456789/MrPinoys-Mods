package charter.siege;

import charter.engine.Outcome;
import charter.land.Core;
import charter.land.LandGraph;
import charter.land.RenownLand;
import charter.land.actions.PlantCamp;
import charter.org.Organization;
import charter.siege.actions.DeclareWar;
import charter.time.Durations;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.siege.SiegeTest.KRIS;
import static charter.siege.SiegeTest.ZED;
import static charter.siege.SiegeTest.ch;

/** Renown hooks: war immunity (WarImmunity) and more land (RenownLand), the owner's catalogue of 2026-11-11. */
public final class WarImmunityTest {

    private WarImmunityTest() {
    }

    public static void run() {
        immunityStopsWarsOnTheKingdom();
        immunityRestsFourteenDaysFromItsEnd();
        declaringYourselfEndsItAndStartsTheRest();
        noPeaceMidWarOrJustAfterBeingDeclaredOn();
        immunityStopsBeefWarsAndABeefEndsIt();
        landStepsAddSixteenEachUpToFour();
    }

    /** Ashfall and Brinewatch each with a raised outpost, touching. */
    private static final class Pair {
        final SiegeTest.World w = SiegeTest.world();
        Core theirs;

        Pair() {
            w.f.as(KRIS, new PlantCamp(w.ashfall, ch(40, 0)));
            w.f.as(ZED, new PlantCamp(w.brine, ch(41, 0)));
            w.raise();
            theirs = w.f.state.coresOf(w.brine).stream().filter(c -> !c.isKeep()).findFirst().orElseThrow();
        }

        long now() {
            return w.f.clock.now();
        }

        charter.engine.Reason buy(charter.id.OrgId org) {
            return WarImmunity.buyProblem(w.f.state, w.f.knobs, now(), org);
        }

        void start(charter.id.OrgId org) {
            WarImmunity.start(w.f.state, w.f.knobs, now(), org);
        }

        Organization org(charter.id.OrgId id) {
            return w.f.state.org(id).orElseThrow();
        }

        Outcome declare() {
            return w.f.as(KRIS, new DeclareWar(w.ashfall, theirs.id));
        }
    }

    private static String key(charter.engine.Reason r) {
        return r == null ? "none" : r.key();
    }

    static void immunityStopsWarsOnTheKingdom() {
        Pair p = new Pair();
        check("immunity: a kingdom at peace may buy it", p.buy(p.w.brine) == null);
        p.start(p.w.brine);
        check("immunity: it runs", WarImmunity.active(p.w.f.state, p.w.brine, p.now()));
        eq("immunity: it lasts 48 hours", p.now() + Durations.hours(48), p.org(p.w.brine).immuneUntil);
        eq("immunity: nobody may declare war on it", WarImmunity.TARGET_IMMUNE.key(), p.declare().reasonKey());
        eq("immunity: nothing was declared", 0, p.w.f.state.wars.goals.size());
        eq("immunity: twice is refused", WarImmunity.ALREADY.key(), key(p.buy(p.w.brine)));
        p.w.f.clock.advance(Durations.hours(48));
        check("immunity: it ends after 48 hours", !WarImmunity.active(p.w.f.state, p.w.brine, p.now()));
        Outcome again = p.declare();
        check("immunity: war may be declared again: " + again, again.done());
    }

    static void immunityRestsFourteenDaysFromItsEnd() {
        Pair p = new Pair();
        p.start(p.w.ashfall);
        p.w.f.clock.advance(Durations.hours(48));
        eq("immunity: just after it ends it rests", WarImmunity.COOLDOWN.key(), key(p.buy(p.w.ashfall)));
        p.w.f.clock.advance(Durations.days(14) - 1);
        eq("immunity: still resting a moment before 14 days", WarImmunity.COOLDOWN.key(), key(p.buy(p.w.ashfall)));
        p.w.f.clock.advance(1);
        check("immunity: 14 days after its end it may be bought again", p.buy(p.w.ashfall) == null);
    }

    static void declaringYourselfEndsItAndStartsTheRest() {
        Pair p = new Pair();
        p.start(p.w.ashfall);
        p.w.f.clock.advance(Durations.hours(5));
        long declaredAt = p.now();
        Outcome done = p.declare();
        check("immunity: the immune kingdom may still declare: " + done, done.done());
        check("immunity: declaring ends it at once", !WarImmunity.active(p.w.f.state, p.w.ashfall, p.now()));
        eq("immunity: it ended at the declaration", declaredAt, p.org(p.w.ashfall).immuneUntil);
        eq("immunity: the rest counts from then", declaredAt + Durations.days(14),
                WarImmunity.cooldownEnds(p.org(p.w.ashfall), p.w.f.knobs));
    }

    static void noPeaceMidWarOrJustAfterBeingDeclaredOn() {
        Pair p = new Pair();
        Outcome done = p.declare();
        check("immunity: war declared: " + done, done.done());
        eq("immunity: the attacker cannot buy it mid war", WarImmunity.AT_WAR.key(), key(p.buy(p.w.ashfall)));
        eq("immunity: the defender cannot buy it mid war", WarImmunity.AT_WAR.key(), key(p.buy(p.w.brine)));
        p.w.f.state.wars.goals.clear();
        eq("immunity: within 24 hours of being declared on it is refused", WarImmunity.RECENT.key(), key(p.buy(p.w.brine)));
        check("immunity: the attacker is not held off by its own declaration", p.buy(p.w.ashfall) == null);
        p.w.f.clock.advance(Durations.hours(24));
        check("immunity: 24 hours later the defender may buy it", p.buy(p.w.brine) == null);
        p.org(p.w.ashfall).adminKingdom = true;
        eq("immunity: an admin kingdom has nothing to buy", WarImmunity.NOT_A_KINGDOM.key(), key(p.buy(p.w.ashfall)));
    }

    static void immunityStopsBeefWarsAndABeefEndsIt() {
        WarWeekTest.Beef t = new WarWeekTest.Beef(WarWeekTest.STAKE * 2, WarWeekTest.STAKE * 2);
        t.to("THU 10:00");
        WarImmunity.start(t.w.f.state, t.w.f.knobs, t.now(), t.w.brine);
        eq("immunity: no beef war on an immune kingdom", WarImmunity.TARGET_IMMUNE.key(), t.declare(0).reasonKey());
        eq("immunity: no beef recorded", 0, t.w.f.state.season.beefs.size());
        t.w.f.state.org(t.w.brine).orElseThrow().immuneUntil = 0;
        WarImmunity.start(t.w.f.state, t.w.f.knobs, t.now(), t.w.ashfall);
        Outcome done = t.declare(0);
        check("immunity: the immune side may declare a beef: " + done, done.done());
        check("immunity: and that ends its own immunity", !WarImmunity.active(t.w.f.state, t.w.ashfall, t.now()));
        eq("immunity: an open beef is a war", WarImmunity.AT_WAR.key(),
                key(WarImmunity.buyProblem(t.w.f.state, t.w.f.knobs, t.now(), t.w.brine)));
    }

    static void landStepsAddSixteenEachUpToFour() {
        SiegeTest.World w = SiegeTest.world();
        Organization org = w.f.state.org(w.ashfall).orElseThrow();
        LandGraph land = new LandGraph(w.f.state, w.f.knobs);
        int base = land.landCap(w.ashfall, w.f.clock.now());
        eq("land: more than 64 at once is refused", RenownLand.TOO_MANY.key(),
                key(RenownLand.grantProblem(w.f.state, w.f.knobs, w.ashfall, 65)));
        for (int buy = 1; buy <= 4; buy++) {
            check("land: buy " + buy + " may be granted", RenownLand.grantProblem(w.f.state, w.f.knobs, w.ashfall, 16) == null);
            RenownLand.grant(w.f.state, w.ashfall, 16);
            eq("land: buy " + buy + " adds 16 claims", base + 16 * buy, land.landCap(w.ashfall, w.f.clock.now()));
        }
        eq("land: past 64 in all is refused", RenownLand.MAXED.key(), key(RenownLand.grantProblem(w.f.state, w.f.knobs, w.ashfall, 16)));
        org.renownLandClaims = 60;
        eq("land: a buy that would pass 64 is refused", RenownLand.TOO_MANY.key(), key(RenownLand.grantProblem(w.f.state, w.f.knobs, w.ashfall, 16)));
        check("land: what is left still fits", RenownLand.grantProblem(w.f.state, w.f.knobs, w.ashfall, 4) == null);
        org.renownLandClaims = 64;
        org.claimBonus = 10;
        eq("land: a staff bonus stacks on top and never wipes it", base + 64 + 10, land.landCap(w.ashfall, w.f.clock.now()));
    }
}
