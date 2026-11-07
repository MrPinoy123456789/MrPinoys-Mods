package charter.siege;

import charter.engine.Outcome;
import charter.engine.Reason;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AcceptInvite;
import charter.org.actions.ChooseMercenaryRace;
import charter.org.actions.InviteMember;
import charter.org.actions.Leave;
import charter.raid.Raid;
import charter.raid.RaidBook;
import charter.raid.RaidEvents;
import charter.raid.RaidLoot;
import charter.raid.RaidReasons;
import charter.raid.Raids;
import charter.raid.actions.StartRaid;
import charter.time.Durations;

import java.util.LinkedHashMap;
import java.util.Map;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.siege.SiegeTest.KRIS;
import static charter.siege.SiegeTest.ZED;

/** Mercenary raids: who may blow the horn on whom, the Writ, the caps, the shields and cooldowns, and how a raid ends. */
public final class RaidTest {

    private RaidTest() {
    }

    public static void run() {
        everyRefusal();
        theWritMovesAndComesBack();
        aRefusedRefundIsKeptAndTriedAgain();
        withNoProviderTheWritIsWaived();
        theCapsHold();
        coinIsToldApartFromANugget();
        aNoticeHoldsTheChestsShut();
        shieldsAndCooldowns();
        aStaleRaidEndsOnItsOwn();
        honourMovesOnlyWhenTheKnobSaysSo();
        everyRaidIsInHistoryAndAsksToBeSaved();
        lootWeights();
    }

    /** Ashfall holds a keep; a funded mercenary of Brinewatch's race stands ready. All clocks are off unless a test sets them. */
    static final class Stage {
        final SiegeTest.World w = SiegeTest.world();
        final OrgId ashfall = w.ashfall;
        int mercs;

        Stage() {
            var k = w.f.knobs;
            k.raidEnabled = true;
            k.raidMinMercHours = 0;
            k.raidNewKeepGraceDays = 0;
        }

        PlayerId merc() {
            PlayerId id = charter.Fixture.player("raider" + mercs++);
            w.f.seen(id);
            check("raid test: chose a race", w.f.as(id, new ChooseMercenaryRace(id, w.brine)).done());
            w.f.seen(id);
            w.f.port.wallets.put(id.value(), 10_000L);
            return id;
        }

        Outcome start(PlayerId raider) {
            return w.f.as(raider, new StartRaid(raider, ashfall, "minecraft:overworld"));
        }

        Raid raid(PlayerId raider) {
            return w.f.state.raids.of(raider).orElseThrow();
        }

        long wallet(PlayerId p) {
            return w.f.port.wallets.getOrDefault(p.value(), 0L);
        }

        long now() {
            return w.f.clock.now();
        }

        void end(PlayerId raider, Raids.End how) {
            w.f.engine.recordSystem(Raids.end(w.f.state, w.f.knobs, raid(raider), how, now()));
        }
    }

    private static boolean refused(Outcome outcome, Reason reason) {
        return outcome instanceof Outcome.Refused r && r.reason().key().equals(reason.key());
    }

    static void everyRefusal() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.w.f.knobs.raidEnabled = false;
        check("refuse: raiding shut", refused(s.start(merc), RaidReasons.SHUT));
        s.w.f.knobs.raidEnabled = true;
        check("refuse: someone else's horn", refused(s.w.f.as(KRIS, new StartRaid(merc, s.ashfall, "minecraft:overworld")), RaidReasons.NOT_YOU));
        check("refuse: a kingdom member is no mercenary", refused(s.w.f.as(ZED, new StartRaid(ZED, s.ashfall, "minecraft:overworld")), RaidReasons.NOT_A_MERC));
        check("refuse: no kingdom", refused(s.w.f.as(merc, new StartRaid(merc, null, "minecraft:overworld")), RaidReasons.NOT_RAIDABLE));
        s.w.f.org(s.ashfall).adminKingdom = true;
        check("refuse: an admin kingdom", refused(s.start(merc), RaidReasons.NOT_RAIDABLE));
        s.w.f.org(s.ashfall).adminKingdom = false;
        s.w.f.org(s.ashfall).npc = true;
        check("refuse: the raiders' own", refused(s.start(merc), RaidReasons.NOT_RAIDABLE));
        s.w.f.org(s.ashfall).npc = false;

        s.w.f.knobs.raidMinMercHours = 72;
        check("refuse: too new a mercenary", refused(s.start(merc), RaidReasons.TOO_NEW));
        s.w.f.knobs.raidMinMercHours = 0;

        s.w.f.knobs.raidNewKeepGraceDays = 400;
        check("refuse: a new keep", refused(s.start(merc), RaidReasons.NEW_KEEP));
        s.w.f.knobs.raidNewKeepGraceDays = 0;

        s.w.f.port.wallets.put(merc.value(), 639L);
        check("refuse: cannot cover the Writ", refused(s.start(merc), RaidReasons.NO_WRIT));
        s.w.f.port.wallets.put(merc.value(), 10_000L);

        s.w.f.state.raids.shield(s.ashfall, s.now() + Durations.HOUR);
        check("refuse: shielded", refused(s.start(merc), RaidReasons.SHIELDED));
        s.w.f.state.raids.shields.clear();

        PlayerId other = s.merc();
        check("start: a clean horn", s.start(merc).done());
        check("refuse: already raiding", refused(s.start(merc), RaidReasons.ALREADY));
        check("refuse: someone is already raiding the kingdom", refused(s.start(other), RaidReasons.BUSY_TARGET));
        s.end(merc, Raids.End.ESCAPED);
        s.w.f.state.raids.shields.clear();
        check("refuse: one raid a day", refused(s.start(merc), RaidReasons.RESTING));
        s.w.f.clock.advance(Durations.hours(s.w.f.knobs.raidPerRaiderHours) + 1);
        check("refuse: same kingdom within the week", refused(s.start(merc), RaidReasons.SAME_TARGET));
        s.w.f.clock.advance(Durations.days(s.w.f.knobs.raidSameTargetDays));
        check("start: a week later is fine", s.start(merc).done());

        // A former member: joins Ashfall, leaves, and waits out raidFormerMemberDays.
        Stage t = new Stage();
        PlayerId friend = charter.Fixture.player("friend");
        t.w.f.seen(friend);
        check("former: invited", t.w.f.as(KRIS, new InviteMember(t.ashfall, friend)).done());
        check("former: joined", t.w.f.as(friend, new AcceptInvite(friend, t.ashfall)).done());
        check("former: left", t.w.f.as(friend, new Leave(friend)).done());
        t.w.f.as(friend, new ChooseMercenaryRace(friend, t.w.brine));
        t.w.f.seen(friend);
        t.w.f.port.wallets.put(friend.value(), 10_000L);
        check("refuse: left too recently", refused(t.start(friend), RaidReasons.FORMER_MEMBER));
        t.w.f.clock.advance(Durations.days(t.w.f.knobs.raidFormerMemberDays) + 1);
        check("former: long gone is fine", t.start(friend).done());
    }

    static void theWritMovesAndComesBack() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        long kingdom = s.w.f.marks(s.ashfall);
        check("writ: started", s.start(merc).done());
        eq("writ: out of the wallet", 10_000L - 640, s.wallet(merc));
        eq("writ: held by the raid", 640L, s.raid(merc).writ);
        eq("writ: held in the book", 640L, s.w.f.state.raids.held());
        s.end(merc, Raids.End.ESCAPED);
        eq("writ: back on a clean escape", 10_000L, s.wallet(merc));
        eq("writ: the kingdom gets nothing", kingdom, s.w.f.marks(s.ashfall));

        Stage t = new Stage();
        PlayerId caught = t.merc();
        long before = t.w.f.marks(t.ashfall);
        t.start(caught);
        t.end(caught, Raids.End.CAUGHT);
        eq("writ: a caught raider's goes to the kingdom", before + 640, t.w.f.marks(t.ashfall));
        eq("writ: and not back to them", 10_000L - 640, t.wallet(caught));
        eq("writ: none held after", 0L, t.w.f.state.raids.held());
        for (Raids.End how : Raids.End.values()) {
            check("end: " + how + " keeps exactly when it does not drop", how.keeps != how.dropsLoot());
        }
    }

    static void aRefusedRefundIsKeptAndTriedAgain() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.start(merc);
        s.w.f.port.refuseWallets = true;
        s.end(merc, Raids.End.ESCAPED);
        eq("owed: kept", 1, s.w.f.state.raids.owed.size());
        eq("owed: still held", 640L, s.w.f.state.raids.held());
        Raids.pass(s.w.f.state, s.w.f.knobs, s.now());
        eq("owed: still owed while the wallet refuses", 1, s.w.f.state.raids.owed.size());
        s.w.f.port.refuseWallets = false;
        Raids.pass(s.w.f.state, s.w.f.knobs, s.now());
        eq("owed: paid on the next pass", 0, s.w.f.state.raids.owed.size());
        eq("owed: the whole Writ back", 10_000L, s.wallet(merc));
    }

    static void withNoProviderTheWritIsWaived() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.w.f.state.payment = new charter.api.NoPayment();
        check("waived: starts with no coin", s.start(merc).done());
        eq("waived: no Writ held", 0L, s.raid(merc).writ);
    }

    private static Map<String, Long> n(Object... pairs) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], ((Number) pairs[i + 1]).longValue());
        return out;
    }

    private static Map<String, Integer> sizes(Object... pairs) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], (Integer) pairs[i + 1]);
        return out;
    }

    static void theCapsHold() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.start(merc);
        Raid raid = s.raid(merc);
        var k = s.w.f.knobs;
        long now = s.now();
        Map<String, Integer> st = sizes("minecraft:cobblestone", 64, "minecraft:oak_log", 64, "minecraft:iron_sword", 1);
        check("cap: nine stacks fit", Raids.wouldBreak(raid, k, now, n("minecraft:cobblestone", 9 * 64), st) == null);
        check("cap: ten do not", Raids.wouldBreak(raid, k, now, n("minecraft:cobblestone", 9 * 64 + 1), st) == RaidReasons.FULL_SLOTS);
        Raids.take(raid, n("minecraft:cobblestone", 8 * 64), st);
        check("cap: the ledger counts toward it", Raids.wouldBreak(raid, k, now, n("minecraft:oak_log", 65), st) == RaidReasons.FULL_SLOTS);
        check("cap: one more stack fits", Raids.wouldBreak(raid, k, now, n("minecraft:oak_log", 64), st) == null);
        check("cap: unstackables count one each", Raids.wouldBreak(raid, k, now, n("minecraft:iron_sword", 2), st) == RaidReasons.FULL_SLOTS);
        eq("cap: slots read from the ledger", 8, raid.slots());

        check("cap: three ingots of gold fit", Raids.wouldBreak(raid, k, now, n("minecraft:gold_ingot", 3), sizes()) == null);
        check("cap: a fourth does not", Raids.wouldBreak(raid, k, now, n("minecraft:gold_ingot", 4), sizes()) == RaidReasons.FULL_COIN);
        check("cap: a gold block never fits", Raids.wouldBreak(raid, k, now, n("minecraft:gold_block", 1), sizes()) == RaidReasons.FULL_COIN);
        check("cap: four diamonds fit", Raids.wouldBreak(raid, k, now, n("minecraft:diamond", 4), sizes()) == null);
        check("cap: five do not", Raids.wouldBreak(raid, k, now, n("minecraft:diamond", 5), sizes()) == RaidReasons.FULL_POWER);
        check("cap: a diamond block weighs nine", Raids.wouldBreak(raid, k, now, n("minecraft:diamond_block", 1), sizes()) == RaidReasons.FULL_POWER);
        check("cap: netherite gear counts", Raids.wouldBreak(raid, k, now, n("minecraft:netherite_sword", 5), sizes()) == RaidReasons.FULL_POWER);
        check("cap: a shulker box stays put", Raids.wouldBreak(raid, k, now, n("minecraft:red_shulker_box", 1), sizes()) == RaidReasons.BOXED);
        check("cap: so does a bundle", Raids.wouldBreak(raid, k, now, n("minecraft:bundle", 1), sizes()) == RaidReasons.BOXED);
        check("cap: and a dyed bundle", Raids.wouldBreak(raid, k, now, n("minecraft:red_bundle", 1), sizes()) == RaidReasons.BOXED);
        Raids.take(raid, n("minecraft:diamond", 4), sizes("minecraft:diamond", 64));
        check("cap: power taken counts", Raids.wouldBreak(raid, k, now, n("minecraft:diamond", 1), sizes()) == RaidReasons.FULL_POWER);
        check("cap: the window closed", Raids.wouldBreak(raid, k, raid.endsAt, n("minecraft:dirt", 1), sizes()) == RaidReasons.NOT_OPEN);
    }

    static void coinIsToldApartFromANugget() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.start(merc);
        Raid raid = s.raid(merc);
        var k = s.w.f.knobs;
        String sovereign = Raids.keyOf("minecraft:gold_nugget", "gold");
        eq("coin: key", "minecraft:gold_nugget#gold", sovereign);
        eq("coin: item of key", "minecraft:gold_nugget", Raids.itemOf(sovereign));
        eq("coin: denomination of key", "gold", Raids.coinOf(sovereign));
        check("coin: thirty Sovereigns fit", Raids.wouldBreak(raid, k, s.now(), n(sovereign, 30), sizes()) == null);
        check("coin: thirty one do not", Raids.wouldBreak(raid, k, s.now(), n(sovereign, 31), sizes()) == RaidReasons.FULL_COIN);
        Raids.take(raid, n(sovereign, 10, "minecraft:gold_nugget", 9), sizes());
        eq("coin: marks counted, coin plus nine plain nuggets", 10 * 64L + 9 * (640 / 9), raid.coinMarks);
        eq("coin: two kinds on the ledger", 2, raid.taken.size());
    }

    static void aNoticeHoldsTheChestsShut() {
        Stage s = new Stage();
        s.w.f.knobs.raidNoticeMinutes = 10;
        PlayerId merc = s.merc();
        s.start(merc);
        Raid raid = s.raid(merc);
        eq("notice: opens after the notice", raid.startedAt + Durations.minutes(10), raid.opensAt);
        eq("notice: the window follows it", raid.opensAt + Durations.minutes(15), raid.endsAt);
        check("notice: shut during the notice", Raids.wouldBreak(raid, s.w.f.knobs, s.now(), n("minecraft:dirt", 1), sizes()) == RaidReasons.NOT_OPEN);
        check("notice: open after", Raids.wouldBreak(raid, s.w.f.knobs, raid.opensAt, n("minecraft:dirt", 1), sizes()) == null);
        Stage t = new Stage();
        PlayerId now = t.merc();
        t.start(now);
        check("no notice by default: open at the horn", t.raid(now).open(t.now()));
    }

    static void shieldsAndCooldowns() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.start(merc);
        long at = s.now();
        Raids.take(s.raid(merc), n("minecraft:dirt", 1), sizes());
        s.end(merc, Raids.End.ESCAPED);
        eq("shield: 72 hours after a raid that took something", at + Durations.hours(72), s.w.f.state.raids.shieldUntil(s.ashfall));
        eq("cooldown: the raider's day starts at the horn", at, s.w.f.state.raids.lastRaid.get(merc));
        eq("cooldown: the pair is remembered", at, s.w.f.state.raids.lastStruck(merc, s.ashfall));

        Stage t = new Stage();
        PlayerId empty = t.merc();
        t.start(empty);
        long started = t.now();
        t.end(empty, Raids.End.CAUGHT);
        eq("shield: 24 hours after an empty raid", started + Durations.hours(24), t.w.f.state.raids.shieldUntil(t.ashfall));
        t.w.f.clock.advance(Durations.hours(24) + 1);
        PlayerId next = t.merc();
        check("shield: over, the next raider may go", t.start(next).done());
        t.end(next, Raids.End.ESCAPED);
        t.w.f.state.raids.shield(t.ashfall, t.now() + Durations.hours(72));
        Raid ghost = new Raid();
        ghost.id = 99;
        ghost.raider = next;
        ghost.kingdom = t.ashfall;
        Raids.end(t.w.f.state, t.w.f.knobs, ghost, Raids.End.ESCAPED, t.now());
        eq("shield: a raid not in the book changes nothing", t.now() + Durations.hours(72), t.w.f.state.raids.shieldUntil(t.ashfall));
    }

    static void aStaleRaidEndsOnItsOwn() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.start(merc);
        Raid raid = s.raid(merc);
        Raids.pass(s.w.f.state, s.w.f.knobs, raid.endsAt);
        check("stale: a raid at its window's end waits for the host", s.w.f.state.raids.of(merc).isPresent());
        var events = Raids.pass(s.w.f.state, s.w.f.knobs, raid.endsAt + Durations.minutes(5));
        check("stale: five minutes later it ends", s.w.f.state.raids.of(merc).isEmpty());
        check("stale: as run out of time", events.size() == 1 && events.getFirst() instanceof RaidEvents.RaidEnded e && e.how().equals(Raids.End.TRAPPED.words));
    }

    static void honourMovesOnlyWhenTheKnobSaysSo() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        s.w.f.state.player(merc).honour = 3;
        s.start(merc);
        s.end(merc, Raids.End.CAUGHT);
        eq("honour: 0 by default, nothing moves", 3L, s.w.f.state.player(merc).honour);
        s.w.f.knobs.raidHonourOnCapture = -1;
        s.w.f.clock.advance(Durations.days(30));
        s.w.f.state.raids.shields.clear();
        s.start(merc);
        s.end(merc, Raids.End.TRAPPED);
        eq("honour: knob at -1 takes one", 2L, s.w.f.state.player(merc).honour);
        s.w.f.clock.advance(Durations.days(30));
        s.w.f.state.raids.shields.clear();
        s.start(merc);
        s.end(merc, Raids.End.ESCAPED);
        eq("honour: a clean escape takes none", 2L, s.w.f.state.player(merc).honour);
    }

    static void everyRaidIsInHistoryAndAsksToBeSaved() {
        Stage s = new Stage();
        PlayerId merc = s.merc();
        RaidBook book = s.w.f.state.raids;
        book.takeDirty();
        s.start(merc);
        check("history: the horn", s.w.f.state.history.has(RaidEvents.RaidStarted.class));
        check("save: a Writ held asks to be saved", book.takeDirty());
        Raids.take(s.raid(merc), n("minecraft:dirt", 3), sizes());
        check("save: a take does not", !book.takeDirty());
        s.end(merc, Raids.End.ESCAPED);
        var ended = s.w.f.state.history.of(RaidEvents.RaidEnded.class);
        check("history: the end", ended.size() == 1 && ended.getFirst().escaped() && ended.getFirst().slots() == 1);
        check("save: an end asks to be saved", book.takeDirty());
    }

    static void lootWeights() {
        eq("loot: an ingot is ten Sovereigns", 640L, RaidLoot.marksEach("minecraft:gold_ingot", null));
        eq("loot: raw gold too", 640L, RaidLoot.marksEach("minecraft:raw_gold", null));
        eq("loot: an Iron Crown", 8L, RaidLoot.marksEach("minecraft:iron_nugget", "iron"));
        eq("loot: a plain iron nugget is nothing", 0L, RaidLoot.marksEach("minecraft:iron_nugget", null));
        eq("loot: dirt weighs nothing", 0, RaidLoot.powerEach("minecraft:dirt"));
        eq("loot: a modded diamond is not ours to weigh", 0, RaidLoot.powerEach("othermod:diamond_thing"));
        eq("loot: slots round up", 2, RaidLoot.slots(Map.of("a", 65L), Map.of("a", 64)));
    }
}
