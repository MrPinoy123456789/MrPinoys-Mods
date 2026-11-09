package charter.bounty;

import charter.Fixture;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.bounty.actions.CancelBounty;
import charter.bounty.actions.PostBounty;
import charter.history.HistoryEvent;
import charter.id.PlayerId;
import charter.time.Durations;

import java.util.List;
import java.util.Random;
import java.util.Set;

import static charter.Check.check;
import static charter.Check.eq;

/** The bounty board: the cap, the fee, a claim paid by the target, survival, running out, the cooldown and the ledger. */
public final class BountyTest {

    private BountyTest() {
    }

    static final PlayerId POSTER = Fixture.player("poster");
    static final PlayerId TARGET = Fixture.player("target");
    static final PlayerId HUNTER = Fixture.player("hunter");

    public static void run() {
        theCapIsAQuarterOfTheBankInWholeSovereigns();
        theFeeRoundsUp();
        postingMovesCoinIntoEscrowAndBurnsTheFee();
        postingRefusals();
        aNewcomerCannotCarryABounty();
        aClaimIsPaidByTheTargetAndThePosterGetsTheEscrowBack();
        aClaimTakesNoMoreThanAQuarterOfWhatTheTargetHoldsThen();
        aTargetWithNoCoinPaysNothingAndTheBountyStays();
        killsThatDoNotClaim();
        aClaimStartsTheCooldown();
        survivingKeepsHalf();
        onlyActiveTimeCounts();
        theWindowClosingRefundsThePoster();
        anOperatorCancelRefundsTheEscrowNotTheFee();
        aRefusedBankKeepsTheCoinOwedAndTriesAgain();
        switchedOffNothingNewButCoinStillComesHome();
        theCompassRoundsToTheMiddleOfItsSquare();
        anEscrowChangeAsksToBeSaved();
        fuzzedLedgerIsConserved();
    }

    /** A board with three known players, the poster and the target with coin in the bank. */
    static final class Board {
        final Fixture f = new Fixture();

        Board() {
            f.knobs.bountyEnabled = true;
            f.knobs.bountyMinKnownHours = 0;
            f.seen(POSTER, TARGET, HUNTER);
            bank(POSTER, 100_000);
            bank(TARGET, 64 * 40);
        }

        void bank(PlayerId p, long marks) {
            f.port.wallets.put(p.value(), marks);
        }

        long wallet(PlayerId p) {
            return f.port.wallets.getOrDefault(p.value(), 0L);
        }

        BountyBook book() {
            return f.state.bounties;
        }

        Outcome post(long marks) {
            return f.as(POSTER, new PostBounty(POSTER, TARGET, marks));
        }

        Bounty posted(long marks) {
            check("bounty test: posted " + marks, post(marks).done());
            return book().on(TARGET).orElseThrow();
        }

        List<HistoryEvent> kill(PlayerId killer, PlayerId victim) {
            List<HistoryEvent> events = Bounties.kill(f.state, f.knobs, f.clock.now(), killer, victim);
            f.engine.recordSystem(events);
            return events;
        }

        List<HistoryEvent> tick(Set<PlayerId> active, long dt) {
            f.clock.advance(dt);
            List<HistoryEvent> events = Bounties.tick(f.state, f.knobs, f.clock.now(), active, dt);
            f.engine.recordSystem(events);
            return events;
        }
    }

    static Reason reason(Outcome o) {
        return o instanceof Outcome.Refused(Reason r) ? r : null;
    }

    static boolean refused(Outcome o, Reason expected) {
        Reason r = reason(o);
        return r != null && r.key().equals(expected.key());
    }

    static void theCapIsAQuarterOfTheBankInWholeSovereigns() {
        Board b = new Board();
        eq("bounty: a quarter of 40 Sovereigns is 10", 64L * 10, Bounties.most(b.f.state, b.f.knobs, TARGET));
        b.bank(TARGET, 64 * 41);
        eq("bounty: a quarter of 41 rounds down to 10 Sovereigns", 64L * 10, Bounties.most(b.f.state, b.f.knobs, TARGET));
        eq("bounty: a claim may take the quarter to the Mark", 64L * 41 / 4, Bounties.claimable(b.f.state, b.f.knobs, TARGET));
        b.bank(TARGET, 64 * 3);
        eq("bounty: a poor player carries nothing", 0L, Bounties.most(b.f.state, b.f.knobs, TARGET));
        b.bank(TARGET, 0);
        eq("bounty: an empty bank carries nothing", 0L, Bounties.most(b.f.state, b.f.knobs, TARGET));
        b.bank(TARGET, Long.MAX_VALUE);
        check("bounty: a huge bank does not wrap", Bounties.most(b.f.state, b.f.knobs, TARGET) > 0);
    }

    static void theFeeRoundsUp() {
        Board b = new Board();
        eq("bounty: a tenth of 640 is 64", 64L, Bounties.fee(b.f.knobs, 640));
        eq("bounty: a tenth of 641 rounds up to 65", 65L, Bounties.fee(b.f.knobs, 641));
        eq("bounty: a tenth of 1 rounds up to 1", 1L, Bounties.fee(b.f.knobs, 1));
        b.f.knobs.bountyFeePercent = 0;
        eq("bounty: no fee when the knob is 0", 0L, Bounties.fee(b.f.knobs, 640));
    }

    static void postingMovesCoinIntoEscrowAndBurnsTheFee() {
        Board b = new Board();
        Bounty bounty = b.posted(640);
        eq("bounty: the poster paid the bounty and the fee", 100_000L - 640 - 64, b.wallet(POSTER));
        eq("bounty: escrow holds the bounty", 640L, b.book().held());
        eq("bounty: the fee is counted", 64L, b.book().fees);
        eq("bounty: the target's bank is untouched", 64L * 40, b.wallet(TARGET));
        eq("bounty: the poster is on it", POSTER, bounty.poster);
        check("bounty: the post is in history", b.f.state.history.has(BountyEvents.BountyPosted.class));
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
    }

    static void postingRefusals() {
        Board b = new Board();
        check("bounty: below the minimum is refused", refused(b.post(63), BountyReasons.TOO_SMALL));
        Outcome tooBig = b.post(64 * 11);
        check("bounty: above the cap is refused", refused(tooBig, BountyReasons.TOO_BIG));
        check("bounty: the refusal names the most", reason(tooBig).text().contains("10 Sovereigns"));
        check("bounty: on yourself is refused", refused(b.f.as(POSTER, new PostBounty(POSTER, POSTER, 64)), BountyReasons.SELF));
        check("bounty: for somebody else is refused", refused(b.f.as(HUNTER, new PostBounty(POSTER, TARGET, 64)), BountyReasons.NOT_YOU));
        check("bounty: an operator cannot post", refused(b.f.admin(new PostBounty(POSTER, TARGET, 64)), BountyReasons.NOT_YOU));
        check("bounty: on a stranger is refused", refused(b.f.as(POSTER, new PostBounty(POSTER, Fixture.player("nobody"), 64)), BountyReasons.UNKNOWN));
        // a mercenary: a race and no kingdom (2026-11-09)
        var kingdom = b.f.found("Merc Home", charter.gov.Preset.LORDSHIP, Fixture.player("lord"));
        b.f.state.knownPlayer(TARGET).orElseThrow().race = kingdom;
        check("bounty: on a mercenary is refused", refused(b.post(64), BountyReasons.MERCENARY));
        b.f.state.knownPlayer(TARGET).orElseThrow().race = null;
        b.bank(POSTER, 64 + 6);
        check("bounty: a short bank is refused, the fee counted", refused(b.post(64), BountyReasons.SHORT));
        b.bank(POSTER, 64 + 7);
        check("bounty: the bounty and the fee exactly is enough", b.post(64).done());
        check("bounty: a second bounty on the same head is refused", refused(b.post(64), BountyReasons.TAKEN));

        Board poor = new Board();
        poor.bank(TARGET, 64);
        Outcome nothing = poor.post(64);
        check("bounty: a target who can carry nothing is refused", refused(nothing, BountyReasons.TOO_BIG) && reason(nothing).text().contains("enough coin"));

        Board shut = new Board();
        shut.f.knobs.bountyEnabled = false;
        check("bounty: a shut board refuses", refused(shut.post(64), BountyReasons.SHUT));

        Board noBank = new Board();
        noBank.f.port.paysPlayers = false;
        check("bounty: no bank that pays players refuses", refused(noBank.post(64), BountyReasons.NO_COIN));
        noBank.f.state.payment = new charter.api.NoPayment();
        check("bounty: no provider refuses", refused(noBank.post(64), BountyReasons.NO_COIN));
    }

    static void aNewcomerCannotCarryABounty() {
        Board b = new Board();
        b.f.knobs.bountyMinKnownHours = 48;
        check("bounty: a player known an hour is refused", refused(b.post(64), BountyReasons.TOO_NEW));
        b.f.clock.advance(Durations.hours(48));
        check("bounty: after two days they can carry one", b.post(64).done());
    }

    static void aClaimIsPaidByTheTargetAndThePosterGetsTheEscrowBack() {
        Board b = new Board();
        b.posted(640);
        long poster = b.wallet(POSTER);
        List<HistoryEvent> events = b.kill(HUNTER, TARGET);
        eq("bounty: the hunter got the bounty", 640L, b.wallet(HUNTER));
        eq("bounty: the target paid exactly that", 64L * 40 - 640, b.wallet(TARGET));
        eq("bounty: the poster got the whole escrow back", poster + 640, b.wallet(POSTER));
        check("bounty: the bounty is off the board", b.book().on(TARGET).isEmpty());
        check("bounty: the claim is an event", events.size() == 1 && events.get(0) instanceof BountyEvents.BountyClaimed c
                && c.paid() == 640 && c.back() == 640 && c.hunter().equals(HUNTER));
        check("bounty: the claim is in history", b.f.state.history.has(BountyEvents.BountyClaimed.class));
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
        eq("bounty: escrow is empty", 0L, b.book().held());
    }

    static void aClaimTakesNoMoreThanAQuarterOfWhatTheTargetHoldsThen() {
        Board b = new Board();
        b.posted(640);
        b.bank(TARGET, 1000);
        b.kill(HUNTER, TARGET);
        eq("bounty: the hunter got a quarter of the 1000 Marks left", 250L, b.wallet(HUNTER));
        eq("bounty: the target kept three quarters", 750L, b.wallet(TARGET));
        check("bounty: a partial claim still ends it", b.book().on(TARGET).isEmpty());
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
    }

    static void aTargetWithNoCoinPaysNothingAndTheBountyStays() {
        Board b = new Board();
        b.posted(640);
        b.bank(TARGET, 3);
        List<HistoryEvent> events = b.kill(HUNTER, TARGET);
        check("bounty: no claim from a pauper", events.isEmpty());
        eq("bounty: the hunter got nothing", 0L, b.wallet(HUNTER));
        check("bounty: the bounty stays up", b.book().on(TARGET).isPresent());
        check("bounty: no cooldown started", b.book().claimedAt.isEmpty());
    }

    static void killsThatDoNotClaim() {
        Board b = new Board();
        b.posted(640);
        check("bounty: dying by your own hand claims nothing", b.kill(TARGET, TARGET).isEmpty());
        check("bounty: no killer claims nothing", b.kill(null, TARGET).isEmpty());
        check("bounty: killing someone without a bounty claims nothing", b.kill(TARGET, HUNTER).isEmpty());
        b.f.knobs.bountyEnabled = false;
        check("bounty: a shut board claims nothing", b.kill(HUNTER, TARGET).isEmpty());
        b.f.knobs.bountyEnabled = true;
        check("bounty: the bounty is still up", b.book().on(TARGET).isPresent());
        check("bounty: the poster may claim it too", !b.kill(POSTER, TARGET).isEmpty());
    }

    static void aClaimStartsTheCooldown() {
        Board b = new Board();
        b.posted(64);
        b.kill(HUNTER, TARGET);
        check("bounty: a new post right after a claim is refused", refused(b.post(64), BountyReasons.COOLING));
        b.tick(Set.of(), Durations.days(3) - 1);
        check("bounty: still cooling a moment before three days", refused(b.post(64), BountyReasons.COOLING));
        b.tick(Set.of(), 1);
        check("bounty: the cooldown is forgotten after three days", b.book().claimedAt.isEmpty());
        check("bounty: after three days they can carry one again", b.post(64).done());
    }

    static void survivingKeepsHalf() {
        Board b = new Board();
        b.bank(TARGET, 64 * 100);
        b.posted(641);
        long poster = b.wallet(POSTER);
        long target = b.wallet(TARGET);
        b.tick(Set.of(TARGET), Durations.minutes(179));
        check("bounty: not yet survived at 179 minutes", b.book().on(TARGET).isPresent());
        List<HistoryEvent> events = b.tick(Set.of(TARGET), Durations.minutes(1));
        check("bounty: survived at 180 minutes", b.book().on(TARGET).isEmpty() && events.size() == 1
                && events.get(0) instanceof BountyEvents.BountySurvived);
        eq("bounty: the target kept half, rounded down", target + 320, b.wallet(TARGET));
        eq("bounty: the poster got the rest", poster + 321, b.wallet(POSTER));
        check("bounty: no cooldown after survival", b.book().claimedAt.isEmpty());
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
    }

    static void onlyActiveTimeCounts() {
        Board b = new Board();
        Bounty bounty = b.posted(64);
        b.tick(Set.of(HUNTER), Durations.hours(5));
        eq("bounty: time the target is not active does not count", 0L, bounty.activeMillis);
        b.tick(Set.of(TARGET), Durations.hours(1));
        b.tick(Set.of(), Durations.hours(20));
        b.tick(Set.of(TARGET), Durations.hours(1));
        eq("bounty: active time adds up across breaks", Durations.hours(2), bounty.activeMillis);
        eq("bounty: an hour still to survive", Durations.hours(1), Bounties.surviveLeft(bounty, b.f.knobs));
    }

    static void theWindowClosingRefundsThePoster() {
        Board b = new Board();
        b.posted(640);
        long poster = b.wallet(POSTER);
        b.tick(Set.of(TARGET), Durations.hours(2));
        b.tick(Set.of(), Durations.days(7) - Durations.hours(2) - 1);
        check("bounty: still up a moment before seven days", b.book().on(TARGET).isPresent());
        List<HistoryEvent> events = b.tick(Set.of(), 1);
        check("bounty: ran out at seven days", b.book().on(TARGET).isEmpty() && events.get(0) instanceof BountyEvents.BountyExpired);
        eq("bounty: the poster got the whole bounty back", poster + 640, b.wallet(POSTER));
        eq("bounty: the fee stays gone", 64L, b.book().fees);
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
    }

    static void anOperatorCancelRefundsTheEscrowNotTheFee() {
        Board b = new Board();
        b.posted(640);
        long poster = b.wallet(POSTER);
        check("bounty: a player cannot cancel", refused(b.f.as(POSTER, new CancelBounty(TARGET)), BountyReasons.ADMIN_ONLY));
        check("bounty: an operator can", b.f.admin(new CancelBounty(TARGET)).done());
        eq("bounty: the poster got the bounty back, not the fee", poster + 640, b.wallet(POSTER));
        check("bounty: cancelling nothing is refused", refused(b.f.admin(new CancelBounty(TARGET)), BountyReasons.NONE));
        check("bounty: the cancel is in history", b.f.state.history.has(BountyEvents.BountyCancelled.class));
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
    }

    static void aRefusedBankKeepsTheCoinOwedAndTriesAgain() {
        Board b = new Board();
        b.posted(640);
        b.f.port.refuseWallets = true;
        b.kill(HUNTER, TARGET);
        eq("bounty: the hunter and the poster are owed", 2, b.book().owed.size());
        eq("bounty: nothing reached the hunter yet", 0L, b.wallet(HUNTER));
        check("bounty: owed coin still balances", Bounties.balanced(b.book()));
        b.tick(Set.of(), Durations.MINUTE);
        eq("bounty: still owed while the bank refuses", 2, b.book().owed.size());
        b.f.port.refuseWallets = false;
        b.tick(Set.of(), Durations.MINUTE);
        check("bounty: the next pass delivers it", b.book().owed.isEmpty());
        eq("bounty: the hunter got paid once", 640L, b.wallet(HUNTER));
        check("bounty: the ledger adds up", Bounties.balanced(b.book()));
        eq("bounty: delivered to the hunter", 640L, b.book().paid);
        eq("bounty: delivered back to the poster", 640L, b.book().refunded);
    }

    static void switchedOffNothingNewButCoinStillComesHome() {
        Board b = new Board();
        Bounty bounty = b.posted(640);
        long poster = b.wallet(POSTER);
        b.f.knobs.bountyEnabled = false;
        b.tick(Set.of(TARGET), Durations.hours(4));
        eq("bounty: a shut board stops the survival clock", 0L, bounty.activeMillis);
        check("bounty: and nobody survives it", b.book().on(TARGET).isPresent());
        b.tick(Set.of(), Durations.days(7));
        check("bounty: it still runs out", b.book().on(TARGET).isEmpty());
        eq("bounty: and the poster still gets it back", poster + 640, b.wallet(POSTER));
    }

    static void theCompassRoundsToTheMiddleOfItsSquare() {
        eq("compass: 0 is the middle of the first square", 64, Bounties.rough(0, 128));
        eq("compass: 127 is in the same square", 64, Bounties.rough(127, 128));
        eq("compass: 128 is the next square", 192, Bounties.rough(128, 128));
        eq("compass: -1 is the square below zero", -64, Bounties.rough(-1, 128));
        eq("compass: -128 is in that square too", -64, Bounties.rough(-128, 128));
        eq("compass: a grid of 0 is treated as 1", 5, Bounties.rough(5, 0));
    }

    static void anEscrowChangeAsksToBeSaved() {
        Board b = new Board();
        b.book().takeDirty();
        b.posted(64);
        check("bounty: a post asks to be saved", b.book().takeDirty());
        check("bounty: once", !b.book().takeDirty());
        b.kill(HUNTER, TARGET);
        check("bounty: a claim asks to be saved", b.book().takeDirty());
    }

    /** Random posts, kills, ticks and bank refusals: every Mark stays accounted for. */
    static void fuzzedLedgerIsConserved() {
        Random random = new Random(20261108L);
        PlayerId[] people = new PlayerId[6];
        for (int round = 0; round < 40; round++) {
            Fixture f = new Fixture();
            f.knobs.bountyEnabled = true;
            f.knobs.bountyMinKnownHours = 0;
            for (int i = 0; i < people.length; i++) {
                people[i] = Fixture.player("fuzz" + i);
                f.seen(people[i]);
                f.port.wallets.put(people[i].value(), (long) random.nextInt(64 * 200));
            }
            long before = f.port.wallets.values().stream().mapToLong(Long::longValue).sum();
            for (int step = 0; step < 200; step++) {
                PlayerId a = people[random.nextInt(people.length)];
                PlayerId t = people[random.nextInt(people.length)];
                f.port.refuseWallets = random.nextInt(5) == 0;
                switch (random.nextInt(4)) {
                    case 0 -> f.as(a, new PostBounty(a, t, 64L * (1 + random.nextInt(20))));
                    case 1 -> f.engine.recordSystem(Bounties.kill(f.state, f.knobs, f.clock.now(), a, t));
                    case 2 -> {
                        long dt = Durations.minutes(random.nextInt(240));
                        f.clock.advance(dt);
                        f.engine.recordSystem(Bounties.tick(f.state, f.knobs, f.clock.now(), Set.of(t), dt));
                    }
                    default -> {
                        if (random.nextInt(4) == 0) f.state.bounties.on(t).ifPresent(x -> f.admin(new CancelBounty(t)));
                    }
                }
                if (!Bounties.balanced(f.state.bounties)) {
                    check("bounty fuzz: round " + round + " step " + step + " balances", false);
                    return;
                }
            }
            BountyBook book = f.state.bounties;
            long after = f.port.wallets.values().stream().mapToLong(Long::longValue).sum();
            if (before != after + book.held() + book.owedTotal() + book.fees) {
                check("bounty fuzz: round " + round + " wallets, escrow, owed and fees add up", false);
                return;
            }
        }
        check("bounty fuzz: 40 rounds of 200 steps balance", true);
    }
}
