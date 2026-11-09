package charter.siege;

import charter.FakePort;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.guild.Assignment;
import charter.guild.Guild;
import charter.guild.GuildBook;
import charter.guild.GuildEvents;
import charter.guild.GuildReasons;
import charter.guild.HireContract;
import charter.guild.actions.AcceptContract;
import charter.guild.actions.CancelContract;
import charter.guild.actions.PostContract;
import charter.history.History;
import charter.history.HistoryEvent;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.land.actions.PlantCamp;
import charter.org.actions.AcceptInvite;
import charter.org.actions.ChooseMercenaryRace;
import charter.org.actions.InviteMember;
import charter.org.actions.Leave;
import charter.siege.actions.DeclareWar;
import charter.time.Durations;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.siege.SiegeTest.KRIS;
import static charter.siege.SiegeTest.ZED;
import static charter.siege.SiegeTest.ch;

/** The Mercenary Guild, phase 1: escrow conservation, verified results, the caps and abuse rules, Honour. */
public final class GuildTest {

    private GuildTest() {
    }

    public static void run() {
        postingMovesCoinFromTheTreasuryIntoEscrow();
        postingRefusals();
        withNoProviderNothingCanBeHeld();
        theSpendLimitAppliesToTheWholeAmount();
        acceptRules();
        aNewMercenaryWaitsOutTheirClocks();
        aFormerMemberCannotTakeTheirOldKingdomsCoin();
        aKillPaysPartOfTheShareAndOnlyOncePerVictim();
        killsThatDoNotCount();
        honourComesOnlyWithTheWholeShare();
        theDailyCapHoldsTheRestBack();
        captureCreditGoesToThoseWhoHeld();
        walkingInAtTheEndEarnsNothing();
        aDefenderBreakingTheHoldClearsTheTimeHeld();
        expiryRefundsTheRest();
        theWarEndingRefundsTheRest();
        aGoalGoneFromTheBookEndsItsContracts();
        cancelBeforeAnyoneSignsRefundsEverything();
        cancelAfterSigningLeavesTheirSharesRunning();
        aCancelFeeIsTakenFromTheRefundAndAccounted();
        joiningThePostersKingdomForfeits();
        joiningAnotherKingdomStopsTheContract();
        aRefusedWalletKeepsTheCoinInEscrowAndTriesAgain();
        switchedOffNoResultPaysButCoinStillComesHome();
        everyCoinMovementIsInHistory();
        anEscrowChangeAsksToBeSaved();
        fuzzedEscrowIsConserved();
        anOutpostContractIgnoresTheWar();
    }

    /** An outpost contract on the book has no target: war holds, captures and kills pass it by. */
    static void anOutpostContractIgnoresTheWar() {
        War t = new War();
        PlayerId m = t.merc();
        HireContract c = new HireContract();
        c.id = t.book().nextId++;
        c.kind = HireContract.Kind.OUTPOST;
        c.kingdom = t.w.ashfall;
        c.share = 64;
        c.slots = 1;
        c.total = 64;
        c.escrow = 64;
        c.expiresAtSiege = Long.MAX_VALUE;
        c.assignments.add(new Assignment(m, 0));
        t.book().contracts.add(c);
        t.book().posted += 64;
        WarBook.Goal goal = t.w.f.state.wars.goals.getFirst();
        Guild.held(t.w.f.state, goal, Set.of(m), Durations.minutes(60));
        eq("outpost contract: a war hold is not counted", 0, c.assignments.getFirst().held.size());
        eq("outpost contract: a capture pays nothing", List.of(), Guild.captured(t.w.f.state, t.w.f.knobs, goal, t.w.f.engine.now()));
        eq("outpost contract: a kill pays nothing", List.of(), Guild.kill(t.w.f.state, t.w.f.knobs, t.w.f.engine.now(), m, ZED));
        eq("outpost contract: no season, no side", null, Guild.outpostSide(t.w.f.state, m));
        Guild.pass(t.w.f.state, t.w.f.knobs, t.w.f.engine.now(), 0);
        check("outpost contract: closed with no season running", c.closed && Guild.balanced(t.book()));
    }

    /** Ashfall at war with Brinewatch: one raised outpost each, a goal declared, and a full Ashfall treasury. */
    static final class War implements WarInputs {
        final SiegeTest.World w = SiegeTest.world();
        final Map<CoreId, Integer> attackers = new HashMap<>();
        final Map<CoreId, Integer> defenders = new HashMap<>();
        final Set<PlayerId> contracted = new LinkedHashSet<>();
        final Core theirs;
        int mercs;

        War() {
            w.f.knobs.guildEnabled = true;
            w.f.knobs.guildMinMercHours = 0;
            w.f.knobs.presenceMinMemberSeconds = 0;
            w.sim.inputs(this);
            w.f.as(KRIS, new PlantCamp(w.ashfall, ch(40, 0)));
            w.f.as(ZED, new PlantCamp(w.brine, ch(41, 0)));
            w.raise();
            theirs = w.f.state.coresOf(w.brine).stream().filter(c -> !c.isKeep()).findFirst().orElseThrow();
            w.f.port.balances.put(w.ashfall.toString(), 100_000L);
            check("guild test: war declared", w.f.as(KRIS, new DeclareWar(w.ashfall, theirs.id)).done());
        }

        public int attackers(WarBook.Goal goal, Core outpost) {
            return attackers.getOrDefault(outpost.id, 0);
        }

        public int defenders(Core outpost) {
            return defenders.getOrDefault(outpost.id, 0);
        }

        @Override
        public Set<PlayerId> contracted(WarBook.Goal goal, Core outpost) {
            return contracted;
        }

        PlayerId merc() {
            PlayerId id = charter.Fixture.player("merc" + mercs++);
            w.f.seen(id);
            check("guild test: chose a race", w.f.as(id, new ChooseMercenaryRace(id, w.brine)).done());
            w.f.seen(id);
            return id;
        }

        long treasury() {
            return w.f.marks(w.ashfall);
        }

        long wallet(PlayerId p) {
            return w.f.port.wallets.getOrDefault(p.value(), 0L);
        }

        GuildBook book() {
            return w.f.state.guild;
        }

        Outcome post(long share, int slots, int hours) {
            return w.f.as(KRIS, new PostContract(w.ashfall, KRIS, w.brine, share, slots, hours));
        }

        HireContract posted(long share, int slots, int hours) {
            check("guild test: posted", post(share, slots, hours).done());
            return book().contracts.get(book().contracts.size() - 1);
        }

        Outcome accept(PlayerId merc, HireContract c) {
            return w.f.as(merc, new AcceptContract(merc, c.id));
        }

        /** Past the notice: the war's goal is open. */
        void open() {
            w.advance(Durations.hours(w.f.knobs.warGoalNoticeHours) + Durations.minutes(1));
            check("guild test: goal opened", Guild.opened(w.f.state, w.ashfall, w.brine));
        }

        void kill(PlayerId merc, PlayerId victim) {
            w.f.engine.recordSystem(Guild.kill(w.f.state, w.f.knobs, w.f.clock.now(), merc, victim));
        }

        void pass() {
            w.advance(Durations.seconds(5));
        }

        void balanced(String what) {
            check(what + ": the ledger adds up", Guild.balanced(book()));
        }
    }

    private static boolean refused(Outcome outcome, Reason reason) {
        return reason.key().equals(outcome.reasonKey());
    }

    static void postingMovesCoinFromTheTreasuryIntoEscrow() {
        War t = new War();
        long before = t.treasury();
        HireContract c = t.posted(10, 3, 24);
        eq("post: the treasury paid the whole amount", before - 30, t.treasury());
        eq("post: escrow holds it", 30L, c.escrow);
        eq("post: the ledger saw it", 30L, t.book().posted);
        eq("post: one charge for it", 1, t.w.f.port.calls("charge", Guild.CHARGE_REASON).size());
        t.balanced("post");
    }

    static void postingRefusals() {
        War t = new War();
        check("post: no war, no contract", refused(t.w.f.as(KRIS, new PostContract(t.w.ashfall, KRIS, t.w.ashfall, 10, 1, 24)), GuildReasons.NO_WAR));
        check("post: a share above nothing", refused(t.post(0, 1, 24), GuildReasons.BAD_SHARE));
        check("post: at least one slot", refused(t.post(10, 0, 24), GuildReasons.BAD_SLOTS));
        check("post: not too many slots", refused(t.post(1, t.w.f.knobs.guildMaxSlots + 1, 24), GuildReasons.BAD_SLOTS));
        check("post: a term", refused(t.post(10, 1, 0), GuildReasons.BAD_TERM));
        check("post: not longer than the knob", refused(t.post(10, 1, t.w.f.knobs.guildMaxTermHours + 1), GuildReasons.BAD_TERM));
        t.w.f.knobs.guildMaxContractMarks = 20;
        check("post: not above the most a contract may hold", refused(t.post(7, 3, 24), GuildReasons.TOO_MUCH));
        t.w.f.knobs.guildMaxContractMarks = 4096;
        t.w.f.knobs.guildMaxEarnPerDayMarks = 5;
        check("post: a share nobody could earn in a day", refused(t.post(6, 1, 24), GuildReasons.SHARE_TOO_BIG));
        t.w.f.knobs.guildMaxEarnPerDayMarks = 2048;
        t.w.f.knobs.guildMaxOpenContractsPerKingdom = 1;
        t.posted(1, 1, 24);
        check("post: only so many at once", refused(t.post(1, 1, 24), GuildReasons.TOO_MANY));
        t.w.f.knobs.guildMaxOpenContractsPerKingdom = 3;
        t.w.f.port.balances.put(t.w.ashfall.toString(), 3L);
        check("post: the treasury must hold it", refused(t.post(2, 2, 24), GuildReasons.SHORT));
        eq("post: a short treasury lost nothing", 3L, t.treasury());
        t.w.f.knobs.guildEnabled = false;
        check("post: shut means shut", refused(t.post(1, 1, 24), GuildReasons.SHUT));
        t.w.f.knobs.guildEnabled = true;
        t.w.f.port.balances.put(t.w.ashfall.toString(), 100L);
        check("post: nobody posts as someone else", refused(t.w.f.as(KRIS, new PostContract(t.w.ashfall, ZED, t.w.brine, 1, 1, 24)), GuildReasons.NOT_YOU));
    }

    static void withNoProviderNothingCanBeHeld() {
        War t = new War();
        t.w.f.state.payment = new charter.api.NoPayment(message -> { });
        check("provider: escrow would hold coin nobody paid", refused(t.post(10, 1, 24), GuildReasons.NO_COIN));
        War old = new War();
        old.w.f.port.paysPlayers = false;
        check("provider: an old jar that cannot pay players is refused too", refused(old.post(10, 1, 24), GuildReasons.NO_COIN));
    }

    static void theSpendLimitAppliesToTheWholeAmount() {
        War t = new War();
        // The fixture's Lord may spend 32 Marks without a vote.
        check("spend: at the limit is fine", t.post(16, 2, 24).done());
        Outcome over = t.post(11, 3, 24);
        check("spend: over the limit is the engine's refusal, not ours", over.refused() && !over.reasonKey().startsWith("guild"));
        eq("spend: nothing moved for the refused one", 1, t.book().contracts.size());
    }

    static void acceptRules() {
        War t = new War();
        HireContract c = t.posted(5, 2, 24);
        check("accept: a member of a kingdom is no mercenary", refused(t.accept(ZED, c), GuildReasons.NOT_A_MERC));
        PlayerId nobody = charter.Fixture.player("nobody");
        t.w.f.seen(nobody);
        check("accept: no race, no mercenary", refused(t.accept(nobody, c), GuildReasons.NOT_A_MERC));
        PlayerId a = t.merc();
        check("accept: someone else cannot sign for you", refused(t.w.f.as(KRIS, new AcceptContract(a, c.id)), GuildReasons.NOT_YOU));
        check("accept: a mercenary signs", t.accept(a, c).done());
        check("accept: once", refused(t.accept(a, c), GuildReasons.ALREADY_ON));
        HireContract other = t.posted(5, 1, 24);
        check("accept: one contract at a time", refused(t.accept(a, other), GuildReasons.BUSY));
        check("accept: a second mercenary", t.accept(t.merc(), c).done());
        check("accept: no slot left", refused(t.accept(t.merc(), c), GuildReasons.FULL));
        check("accept: no such contract", refused(t.w.f.as(a, new AcceptContract(a, 999)), GuildReasons.NO_CONTRACT));
        eq("accept: signing moves no coin", 10L, c.escrow);
        t.balanced("accept");
    }

    static void aNewMercenaryWaitsOutTheirClocks() {
        War t = new War();
        t.w.f.knobs.guildMinMercHours = 72;
        HireContract c = t.posted(5, 1, 24);
        PlayerId merc = t.merc();
        check("tenure: too new", refused(t.accept(merc, c), GuildReasons.TOO_NEW));
        t.w.f.clock.advance(Durations.hours(71));
        check("tenure: still too new", refused(t.accept(merc, c), GuildReasons.TOO_NEW));
        t.w.f.clock.advance(Durations.hours(2));
        check("tenure: three days on", t.accept(merc, c).done());

        // An old save: the fields read as zero until the first look, and then the clock starts.
        var record = new charter.org.PlayerRecord(merc, "old", 0);
        check("tenure: an unseen clock waits the whole time", Guild.tenureLeft(record, t.w.f.knobs, t.w.f.clock.now()) > 0);
    }

    static void aFormerMemberCannotTakeTheirOldKingdomsCoin() {
        War t = new War();
        PlayerId friend = charter.Fixture.player("friend");
        t.w.f.seen(friend);
        check("former: invited", t.w.f.as(KRIS, new InviteMember(t.w.ashfall, friend)).done());
        check("former: joined", t.w.f.as(friend, new AcceptInvite(friend, t.w.ashfall)).done());
        check("former: left", t.w.f.as(friend, new Leave(friend)).done());
        t.w.f.seen(friend);
        HireContract c = t.posted(5, 1, 24);
        check("former: a friend who stepped out cannot take the coin", refused(t.accept(friend, c), GuildReasons.FORMER_MEMBER));
        t.w.f.clock.advance(Durations.days(t.w.f.knobs.guildFormerMemberDays) + 1);
        check("former: long gone is fine", t.accept(friend, c).done());
    }

    static void aKillPaysPartOfTheShareAndOnlyOncePerVictim() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.kill(merc, ZED);
        eq("kill: a fifth of the share", 2L, t.wallet(merc));
        eq("kill: out of escrow", 8L, c.escrow);
        t.kill(merc, ZED);
        eq("kill: the same victim again counts for nothing", 2L, t.wallet(merc));
        t.w.f.clock.advance(Durations.minutes(t.w.f.knobs.guildKillCooldownMinutes) + 1);
        t.kill(merc, ZED);
        eq("kill: after the cooldown it counts", 4L, t.wallet(merc));
        t.balanced("kill");
    }

    static void killsThatDoNotCount() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.kill(merc, ZED);
        eq("kill: not before the notice is over", 0L, t.wallet(merc));
        t.open();
        t.kill(merc, KRIS);
        eq("kill: not a member of the named kingdom", 0L, t.wallet(merc));
        t.kill(merc, merc);
        eq("kill: not themselves", 0L, t.wallet(merc));
        PlayerId outsider = t.merc();
        t.kill(outsider, ZED);
        eq("kill: not someone off the contract", 0L, t.wallet(outsider));
        t.w.f.knobs.presenceMinMemberSeconds = Integer.MAX_VALUE;
        t.kill(merc, ZED);
        eq("kill: not a recruit made for the purpose", 0L, t.wallet(merc));
    }

    static void honourComesOnlyWithTheWholeShare() {
        War t = new War();
        HireContract c = t.posted(5, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.w.f.knobs.guildKillCooldownMinutes = 0;
        for (int i = 0; i < 4; i++) t.kill(merc, ZED);
        eq("honour: not yet", 0L, t.w.f.state.player(merc).honour);
        t.kill(merc, ZED);
        eq("honour: the whole share is paid", 5L, t.wallet(merc));
        eq("honour: and earned", 1L, t.w.f.state.player(merc).honour);
        t.kill(merc, ZED);
        eq("honour: nothing beyond the share", 5L, t.wallet(merc));
        eq("honour: nor more honour", 1L, t.w.f.state.player(merc).honour);
        check("honour: free to take another", t.book().activeFor(merc).isEmpty());
        t.pass();
        check("honour: a finished contract goes off the book", t.book().contracts.isEmpty());
        t.balanced("honour");
    }

    static void theDailyCapHoldsTheRestBack() {
        War t = new War();
        t.w.f.knobs.guildMaxEarnPerDayMarks = 4;
        t.w.f.knobs.guildKillSharePercent = 100;
        HireContract c = t.posted(4, 2, 24);
        PlayerId a = t.merc();
        t.accept(a, c);
        t.open();
        t.w.f.knobs.guildMaxEarnPerDayMarks = 3;
        t.kill(a, ZED);
        eq("cap: stops at the day's limit", 3L, t.wallet(a));
        t.w.f.clock.advance(Durations.minutes(31));
        t.kill(a, ZED);
        eq("cap: nothing more today", 3L, t.wallet(a));
        t.w.f.clock.advance(Durations.DAY);
        t.kill(a, ZED);
        eq("cap: a new day", 4L, t.wallet(a));
        t.balanced("cap");
    }

    static void captureCreditGoesToThoseWhoHeld() {
        War t = new War();
        HireContract c = t.posted(10, 2, 24);
        PlayerId there = t.merc();
        PlayerId away = t.merc();
        t.accept(there, c);
        t.accept(away, c);
        t.open();
        t.attackers.put(t.theirs.id, 1);
        t.contracted.add(there);
        t.w.advance(Durations.minutes(t.w.f.knobs.outpostCaptureMinutes) + Durations.minutes(1));
        check("capture: the outpost fell", t.w.f.state.core(t.theirs.id).isEmpty());
        eq("capture: who held is paid the whole share", 10L, t.wallet(there));
        eq("capture: who was not is paid nothing", 0L, t.wallet(away));
        eq("capture: and earns Honour", 1L, t.w.f.state.player(there).honour);
        eq("capture: the rest goes home", 10L, t.book().refunded);
        check("capture: the war is over, so the contract is", t.book().contracts.isEmpty());
        t.balanced("capture");
    }

    static void walkingInAtTheEndEarnsNothing() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId late = t.merc();
        t.accept(late, c);
        t.open();
        t.attackers.put(t.theirs.id, 1);
        long capture = Durations.minutes(t.w.f.knobs.outpostCaptureMinutes);
        t.w.advance(capture * 9 / 10);
        t.contracted.add(late);
        t.w.advance(capture / 5);
        check("late: the outpost fell", t.w.f.state.core(t.theirs.id).isEmpty());
        eq("late: a tenth of the hold is not enough", 0L, t.wallet(late));
    }

    static void aDefenderBreakingTheHoldClearsTheTimeHeld() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.attackers.put(t.theirs.id, 1);
        t.contracted.add(merc);
        t.w.advance(Durations.minutes(t.w.f.knobs.outpostCaptureMinutes) / 2);
        check("hold: time counted", !c.assignment(merc).orElseThrow().held.isEmpty());
        t.defenders.put(t.theirs.id, 1);
        t.w.advance(Durations.minutes(1));
        check("hold: a defender cleared it", c.assignment(merc).orElseThrow().held.isEmpty());
    }

    static void expiryRefundsTheRest() {
        War t = new War();
        long before = t.treasury();
        HireContract c = t.posted(10, 2, 2);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.w.advance(Durations.hours(2) + Durations.minutes(1));
        eq("expiry: all of it home", before, t.treasury());
        check("expiry: off the book", t.book().contracts.isEmpty());
        check("expiry: nobody is left working it", t.book().activeFor(merc).isEmpty());
        eq("expiry: no Honour", 0L, t.w.f.state.player(merc).honour);
        t.balanced("expiry");
    }

    static void theWarEndingRefundsTheRest() {
        War t = new War();
        long posted = 20;
        HireContract c = t.posted(10, 2, 48);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        long before = t.treasury();
        t.w.advance(Durations.hours(t.w.f.knobs.warGoalHours) - Durations.minutes(1));
        check("war over: still open just before", !t.book().contracts.isEmpty());
        // The term equals the war: end the war first by shortening what is left.
        t.w.f.state.wars.goals.get(0).expiresAt = t.w.f.state.siegeClock.now();
        t.w.advance(Durations.minutes(1));
        check("war over: closed", t.book().contracts.isEmpty());
        eq("war over: the escrow came back", before + posted, t.treasury());
        t.balanced("war over");
    }

    static void aGoalGoneFromTheBookEndsItsContracts() {
        War t = new War();
        long before = t.treasury();
        t.posted(10, 1, 24);
        // As a repair on load does it: no event, no war step, the goal is just not there.
        t.w.f.state.wars.goals.clear();
        t.pass();
        check("stale goal: closed from the state", t.book().contracts.isEmpty());
        eq("stale goal: the coin came back", before, t.treasury());
    }

    static void cancelBeforeAnyoneSignsRefundsEverything() {
        War t = new War();
        long before = t.treasury();
        HireContract c = t.posted(10, 2, 24);
        check("cancel: a member without the spend right may not", t.w.f.as(ZED, new CancelContract(t.w.ashfall, c.id)).refused());
        check("cancel: another kingdom's is not yours", refused(t.w.f.as(ZED, new CancelContract(t.w.brine, c.id)), GuildReasons.NOT_YOURS));
        check("cancel: the Lord may", t.w.f.as(KRIS, new CancelContract(t.w.ashfall, c.id)).done());
        eq("cancel: all of it home", before, t.treasury());
        check("cancel: off the book", t.book().contracts.isEmpty());
        check("cancel: gone means gone", refused(t.w.f.as(KRIS, new CancelContract(t.w.ashfall, c.id)), GuildReasons.NO_CONTRACT));
        t.balanced("cancel");
    }

    static void cancelAfterSigningLeavesTheirSharesRunning() {
        War t = new War();
        long before = t.treasury();
        HireContract c = t.posted(10, 3, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        check("cancel late: done", t.w.f.as(KRIS, new CancelContract(t.w.ashfall, c.id)).done());
        eq("cancel late: the two unfilled slots came back", before - 10, t.treasury());
        eq("cancel late: the signed share stays held", 10L, c.escrow);
        check("cancel late: once", refused(t.w.f.as(KRIS, new CancelContract(t.w.ashfall, c.id)), GuildReasons.ALREADY_CANCELLED));
        check("cancel late: nobody new", refused(t.accept(t.merc(), c), GuildReasons.NO_CONTRACT));
        t.open();
        t.kill(merc, ZED);
        eq("cancel late: the mercenary can still earn", 2L, t.wallet(merc));
        t.balanced("cancel late");
    }

    static void aCancelFeeIsTakenFromTheRefundAndAccounted() {
        War t = new War();
        t.w.f.knobs.guildCancelFeePercent = 25;
        long before = t.treasury();
        HireContract c = t.posted(8, 2, 24);
        t.w.f.as(KRIS, new CancelContract(t.w.ashfall, c.id));
        eq("fee: a quarter stays out", before - 4, t.treasury());
        eq("fee: in its own column", 4L, t.book().fees);
        t.balanced("fee");
    }

    static void joiningThePostersKingdomForfeits() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.kill(merc, ZED);
        t.w.f.as(KRIS, new InviteMember(t.w.ashfall, merc));
        check("forfeit: joined", t.w.f.as(merc, new AcceptInvite(merc, t.w.ashfall)).done());
        t.pass();
        eq("forfeit: state", Assignment.State.FORFEIT, c.assignment(merc).orElseThrow().state);
        t.w.f.clock.advance(Durations.hours(1));
        t.kill(merc, ZED);
        eq("forfeit: no more pay", 2L, t.wallet(merc));
        t.balanced("forfeit");
    }

    static void joiningAnotherKingdomStopsTheContract() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.w.f.as(ZED, new InviteMember(t.w.brine, merc));
        check("left: joined", t.w.f.as(merc, new AcceptInvite(merc, t.w.brine)).done());
        t.pass();
        eq("left: ended, with the side switch hook left for phase 2", Assignment.State.ENDED, c.assignment(merc).orElseThrow().state);
        eq("left: Honour untouched in phase 1", 0L, t.w.f.state.player(merc).honour);
    }

    static void aRefusedWalletKeepsTheCoinInEscrowAndTriesAgain() {
        War t = new War();
        HireContract c = t.posted(10, 1, 24);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.w.f.port.refuseWallets = true;
        t.kill(merc, ZED);
        eq("wallet: nothing arrived", 0L, t.wallet(merc));
        eq("wallet: still in escrow", 10L, c.escrow);
        eq("wallet: remembered", 2L, c.assignment(merc).orElseThrow().owed);
        t.balanced("wallet");
        t.pass();
        eq("wallet: still waiting", 2L, c.assignment(merc).orElseThrow().owed);
        t.w.f.port.refuseWallets = false;
        t.pass();
        eq("wallet: delivered on the next pass", 2L, t.wallet(merc));
        eq("wallet: exactly once", 8L, c.escrow);
        t.pass();
        eq("wallet: not twice", 2L, t.wallet(merc));

        // Owed coin outlives the contract: the refund leaves it held until the wallet takes it.
        War e = new War();
        long before = e.treasury();
        HireContract closing = e.posted(10, 1, 13);
        PlayerId m = e.merc();
        e.accept(m, closing);
        e.open();
        e.w.f.port.refuseWallets = true;
        e.kill(m, ZED);
        e.w.advance(Durations.hours(2));
        check("wallet: closed but kept", closing.closed && e.book().contracts.contains(closing));
        eq("wallet: the rest went home", before - 2, e.treasury());
        e.w.f.port.refuseWallets = false;
        e.pass();
        eq("wallet: paid after closing", 2L, e.wallet(m));
        check("wallet: then off the book", e.book().contracts.isEmpty());
        e.balanced("wallet after close");
    }

    static void switchedOffNoResultPaysButCoinStillComesHome() {
        War t = new War();
        long before = t.treasury();
        HireContract c = t.posted(10, 1, 13);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.w.f.knobs.guildEnabled = false;
        t.kill(merc, ZED);
        eq("off: no pay", 0L, t.wallet(merc));
        check("off: no signing", refused(t.accept(t.merc(), c), GuildReasons.SHUT));
        t.w.advance(Durations.hours(2));
        eq("off: the coin still came home", before, t.treasury());
        check("off: and the book is empty", t.book().contracts.isEmpty());
    }

    static void everyCoinMovementIsInHistory() {
        War t = new War();
        long seenBefore = t.w.f.state.history.entries().size();
        HireContract c = t.posted(10, 2, 13);
        PlayerId merc = t.merc();
        t.accept(merc, c);
        t.open();
        t.w.f.knobs.guildKillSharePercent = 100;
        t.kill(merc, ZED);
        t.w.advance(Durations.hours(2));
        List<String> told = new ArrayList<>();
        List<History.Entry> entries = t.w.f.state.history.entries();
        for (History.Entry entry : entries.subList((int) seenBefore, entries.size())) {
            HistoryEvent event = entry.event();
            if (event.getClass().getEnclosingClass() == GuildEvents.class) told.add(event.getClass().getSimpleName());
        }
        eq("history: post, sign, pay, honour, refund in order",
                List.of("ContractPosted", "ContractAccepted", "ContractPaid", "ContractHonoured", "ContractRefunded"), told);
    }

    static void anEscrowChangeAsksToBeSaved() {
        War t = new War();
        t.book().takeDirty();
        HireContract c = t.posted(10, 1, 24);
        check("dirty: a post asks", t.book().takeDirty());
        check("dirty: once", !t.book().takeDirty());
        t.accept(t.merc(), c);
        check("dirty: a signature asks", t.book().takeDirty());
        t.w.f.as(KRIS, new CancelContract(t.w.ashfall, c.id));
        check("dirty: a cancel asks", t.book().takeDirty());
    }

    // ---- the fuzz: whatever happens, coin is only ever moved ----

    static void fuzzedEscrowIsConserved() {
        long[] seen = new long[4];
        for (long seed = 1; seed <= 8; seed++) fuzz(seed, seen);
        // A fuzz that moved no coin proves nothing.
        check("fuzz: contracts were posted (" + seen[0] + ")", seen[0] > 50);
        check("fuzz: mercenaries were paid (" + seen[1] + ")", seen[1] > 50);
        check("fuzz: coin was refunded (" + seen[2] + ")", seen[2] > 50);
        check("fuzz: fees were taken (" + seen[3] + ")", seen[3] > 0);
    }

    private static long worldCoin(War t) {
        long coin = t.book().held() + t.book().fees;
        for (long v : t.w.f.port.balances.values()) coin += v;
        for (long v : t.w.f.port.wallets.values()) coin += v;
        return coin;
    }

    /** Coin the world gained or lost through the port for reasons that are not the Guild's. */
    private static long outsideFlow(FakePort port) {
        long flow = 0;
        for (FakePort.Call c : port.calls) {
            if (!c.ok() || c.reason().startsWith("guild_")) continue;
            if (c.kind().equals("credit")) flow += c.marks();
            if (c.kind().equals("charge")) flow -= c.marks();
        }
        return flow;
    }

    private static void fuzz(long seed, long[] seen) {
        War t = new War();
        Random random = new Random(seed);
        FakePort port = t.w.f.port;
        t.w.f.knobs.guildCancelFeePercent = seed % 2 == 0 ? 0 : 10;
        t.w.f.knobs.guildMaxEarnPerDayMarks = 40;
        t.w.f.knobs.guildKillCooldownMinutes = 1;
        // Most seeds keep the war going to the end of its term; the rest see it end early in a capture.
        if (seed % 4 != 0) t.w.f.knobs.outpostCaptureMinutes = 100_000;
        t.open();
        List<PlayerId> mercs = new ArrayList<>();
        for (int i = 0; i < 6; i++) mercs.add(t.merc());
        long start = worldCoin(t) - outsideFlow(port);
        OrgId ashfall = t.w.ashfall;
        for (int step = 0; step < 600; step++) {
            PlayerId merc = mercs.get(random.nextInt(mercs.size()));
            List<HireContract> open = t.book().contracts;
            HireContract c = open.isEmpty() ? null : open.get(random.nextInt(open.size()));
            switch (random.nextInt(9)) {
                case 0 -> t.post(1 + random.nextInt(10), 1 + random.nextInt(3), 1 + random.nextInt(20));
                case 1, 2 -> {
                    if (c != null) t.accept(merc, c);
                }
                case 3 -> {
                    if (c != null) t.w.f.as(KRIS, new CancelContract(ashfall, c.id));
                }
                case 4, 5 -> t.kill(merc, ZED);
                case 6 -> port.refuseWallets = random.nextBoolean();
                case 7 -> {
                    t.attackers.put(t.theirs.id, random.nextInt(2));
                    t.contracted.clear();
                    if (random.nextBoolean()) t.contracted.add(merc);
                    t.defenders.put(t.theirs.id, random.nextInt(8) == 0 ? 1 : 0);
                }
                default -> {
                    t.w.f.clock.advance(Durations.minutes(1 + random.nextInt(90)));
                    t.w.advance(Durations.minutes(1 + random.nextInt(20)));
                }
            }
            String at = "fuzz seed " + seed + " step " + step;
            if (!Guild.balanced(t.book())) {
                check(at + ": the ledger adds up", false);
                return;
            }
            long now = worldCoin(t) - outsideFlow(port);
            if (now != start) {
                eq(at + ": coin was only moved", start, now);
                return;
            }
        }
        port.refuseWallets = false;
        t.w.advance(Durations.hours(60));
        check("fuzz seed " + seed + ": every contract ends and the book empties", t.book().contracts.isEmpty());
        check("fuzz seed " + seed + ": nothing is left in escrow", t.book().held() == 0);
        eq("fuzz seed " + seed + ": still conserved", start, worldCoin(t) - outsideFlow(port));
        seen[0] += t.book().posted;
        seen[1] += t.book().paidOut;
        seen[2] += t.book().refunded;
        seen[3] += t.book().fees;
    }
}
