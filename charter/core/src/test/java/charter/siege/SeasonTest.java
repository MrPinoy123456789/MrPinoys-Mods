package charter.siege;

import charter.engine.Outcome;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.land.actions.PlantCamp;
import charter.season.SeasonBook;
import charter.season.crown.CrownMaces;
import charter.season.SeasonEvents;
import charter.season.SeasonInputs;
import charter.season.SeasonReasons;
import charter.season.SeasonRewards;
import charter.season.Seasons;
import charter.season.actions.HornOutpost;
import charter.siege.actions.DeclareWar;
import charter.guild.Guild;
import charter.guild.GuildEvents;
import charter.guild.GuildReasons;
import charter.guild.HireContract;
import charter.guild.actions.AcceptContract;
import charter.guild.actions.PostOutpostContract;
import charter.history.HistoryEvent;
import charter.org.actions.ChooseMercenaryRace;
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
import static charter.siege.SiegeTest.ANN;
import static charter.siege.SiegeTest.GIL;
import static charter.siege.SiegeTest.KRIS;
import static charter.siege.SiegeTest.ZED;
import static charter.siege.SiegeTest.CY;
import static charter.siege.SiegeTest.DEN;

/** The outpost season: spots, the neutral cap and the turn, the horn and the gate, pay by the hour, the count and the prizes. */
public final class SeasonTest {

    private SeasonTest() {
    }

    public static void run() {
        spotRules();
        startConvertsPlantedOutposts();
        aNeutralCapTurnsAndPays();
        theTurnPausesWithNobodyInThePlot();
        hornRefusals();
        theAssaultFromHornToCapture();
        holdingPaysByTheMinute();
        twoOutpostsLeaveOnlyTheirOwnPlots();
        theDailyCountPlacesAndReshuffles();
        theSeasonEndPaysTheTopThree();
        plantingAndWarsAreShutInASeason();
        valorHasADailyCapAndSwapsDoNotCount();
        anOutpostContractPutsAMercenaryOnTheSide();
        theSeasonEndCrownsTheWinnersMembers();
        theHoldersNodeFollowsTheFlag();
        breakingTheFlagTakesIt();
        aBrokenFlagMustBeHeld();
        theHoldersBreakTheGreyFlagBack();
        aSnapBackInOvertimeEndsTheAssault();
        anotherSideBreaksTheGreyFlagAndStartsAgain();
        aCaptureNobodyHoldsFades();
        theWheelFillsWithTheCapture();
        aSpotKeepsTheOperatorsBlock();
        theCountKeepsTheHolder();
        theGarrisonCountsDown();
        theGarrisonFillsOnlyWhenNeutralAnew();
        noGarrisonAtTotalZero();
        aCaptureBarTakesTheNearestHue();
        aPlotsEdgeIsItsOuterSides();
        theCrownMaceStaysWithItsHolder();
        theWarHourCountsKillsAndPays();
        theWarHourPaysTheTurnout();
        anAssaultPaysTheTurnoutToTheDefenders();
        anAssaultPaysTheTurnoutToTheAttackers();
        noPortalLinksIntoAPlot();
    }

    /** Ashfall (Kris, Gil, Cy) holds a keep at 0,0; Brinewatch (Zed, Ann, Den) has no keep. The season knobs are on. */
    static final class Stage {
        final SiegeTest.World w = SiegeTest.world();
        final SeasonBook book = w.f.state.season;
        final Map<Long, Map<OrgId, Set<PlayerId>>> present = new HashMap<>();
        final List<String> paid = new ArrayList<>();
        final Random rng = new Random(7);
        long now;

        Stage(int outposts) {
            var k = w.f.knobs;
            k.seasonEnabled = true;
            k.seasonOutposts = outposts;
            k.seasonWaveHours = 4;
            // These tests play the first build's daily reshuffle; theCountKeepsTheHolder plays the default.
            k.seasonDailyNeutral = true;
            book.inputs = (SeasonInputs) (s, side) -> present.getOrDefault(s.spot, Map.of()).getOrDefault(side, Set.of());
            book.rewards = new SeasonRewards() {
                @Override
                public void valor(PlayerId player, int amount, String why) {
                    paid.add("valor " + player.value() + " " + amount + " " + why);
                }

                @Override
                public void renown(OrgId kingdom, int amount, String why) {
                    paid.add("renown " + kingdom + " " + amount + " " + why);
                }
            };
            w.f.port.wallets.put(KRIS.value(), 10_000L);
            w.f.port.wallets.put(ZED.value(), 10_000L);
            now = w.f.engine.now();
        }

        Stage() {
            this(1);
        }

        void spots(int... xz) {
            for (int i = 0; i + 1 < xz.length; i += 2) {
                var problem = Seasons.addSpot(w.f.state, w.f.knobs, ch(xz[i], xz[i + 1]), "Spot " + xz[i] + "," + xz[i + 1]);
                check("season: spot " + xz[i] + "," + xz[i + 1] + " added (" + problem + ")", problem == null);
            }
        }

        List<HistoryEvent> start() {
            return Seasons.start(w.f.state, w.f.knobs, now, rng);
        }

        List<HistoryEvent> pass(long millis) {
            List<HistoryEvent> out = new ArrayList<>();
            long left = millis;
            while (left > 0) {
                long step = Math.min(left, Durations.MINUTE);
                now += step;
                left -= step;
                out.addAll(Seasons.pass(w.f.state, w.f.knobs, now, rng));
            }
            return out;
        }

        SeasonBook.Standing first() {
            return book.standing.getFirst();
        }

        void stand(SeasonBook.Standing s, OrgId side, PlayerId... players) {
            present.computeIfAbsent(s.spot, k -> new HashMap<>()).put(side, new LinkedHashSet<>(List.of(players)));
        }

        void leave(SeasonBook.Standing s) {
            present.remove(s.spot);
        }

        Seasons.CapResult cap(SeasonBook.Standing s, OrgId side, PlayerId capper) {
            return Seasons.cap(w.f.state, w.f.knobs, now, s, side, capper);
        }

        /** Takes the first outpost for a side: cap, then stand through the turn. */
        void take(SeasonBook.Standing s, OrgId side, PlayerId... players) {
            stand(s, side, players);
            check("season: cap accepted", cap(s, side, players[0]).refused() == null);
            pass(Durations.minutes(w.f.knobs.outpostTurnMinutes));
            eq("season: taken", side, s.holder);
        }

        ChunkKey hornAt(SeasonBook.Standing s, int dx) {
            ChunkKey c = book.spot(s.spot).orElseThrow().chunk;
            return c.offset(dx, 0);
        }

        Outcome horn(PlayerId p, SeasonBook.Standing s, ChunkKey at) {
            w.f.clock.advance(Math.max(0, now - w.f.clock.now()));
            return w.f.as(p, new HornOutpost(p, s.spot, at));
        }

        long wallet(PlayerId p) {
            return w.f.port.wallets.getOrDefault(p.value(), 0L);
        }
    }

    static ChunkKey ch(int x, int z) {
        return new ChunkKey("minecraft:overworld", x, z);
    }

    static boolean any(List<HistoryEvent> events, Class<?> kind) {
        return events.stream().anyMatch(kind::isInstance);
    }

    /** The Crown Mace (owner, 2026-11-09): minted for the winner's ruler, handed on, recalled, stashed, retired. */
    private static void theCrownMaceStaysWithItsHolder() {
        Stage s = new Stage(1);
        var st = s.w.f.state;
        s.w.f.knobs.seasonDays = 1;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        s.take(s.first(), s.w.ashfall, KRIS);
        s.leave(s.first());
        var ended = s.pass(s.book.endsAt - s.now + Durations.DAY);
        check("crown: off by default, none minted", s.book.maces.isEmpty() && !any(ended, SeasonEvents.CrownMaceWon.class));

        s.w.f.knobs.crownMaceEnabled = true;
        s.start();
        s.pass(Durations.MINUTE);
        s.take(s.first(), s.w.ashfall, KRIS);
        s.leave(s.first());
        ended = s.pass(s.book.endsAt - s.now + Durations.DAY);
        check("crown: the winner gets one", any(ended, SeasonEvents.CrownMaceWon.class) && s.book.maces.size() == 1);
        SeasonBook.CrownMace m = s.book.maces.getFirst();
        PlayerId ruler = CrownMaces.ruler(st, s.w.ashfall);
        eq("crown: Kris rules Ashfall", KRIS, ruler);
        check("crown: owed to the ruler", KRIS.equals(m.holder) && m.owed && !m.retired && m.season == s.book.number);
        eq("crown: delivered once", m, CrownMaces.deliver(st, KRIS).orElse(null));
        check("crown: not twice", CrownMaces.deliver(st, KRIS).isEmpty());
        int mark = m.mark;
        eq("crown: the ruler's copy is real", CrownMaces.Seen.KEEP, CrownMaces.seen(st, m.season, mark, KRIS));
        eq("crown: on anyone else it is taken", CrownMaces.Seen.TAKE_AWAY, CrownMaces.seen(st, m.season, mark, ZED));

        eq("crown: an outsider cannot hand it out", CrownMaces.NOT_RULER, CrownMaces.give(st, ZED, false, GIL, s.now).refused());
        eq("crown: never outside the kingdom", CrownMaces.NOT_MEMBER, CrownMaces.give(st, KRIS, false, ZED, s.now).refused());
        var given = CrownMaces.give(st, KRIS, false, GIL, s.now);
        check("crown: handed to Gil", given.refused() == null && GIL.equals(m.holder) && m.owed && given.event() instanceof SeasonEvents.CrownMaceGiven);
        eq("crown: Kris's old copy is stale", CrownMaces.Seen.TAKE_AWAY, CrownMaces.seen(st, m.season, mark, KRIS));
        CrownMaces.deliver(st, GIL);
        eq("crown: a member cannot hand it on", CrownMaces.NOT_RULER, CrownMaces.give(st, GIL, false, CY, s.now).refused());

        CrownMaces.died(st, GIL);
        check("crown: a death owes a fresh copy", m.owed && CrownMaces.seen(st, m.season, m.mark - 1, GIL) == CrownMaces.Seen.TAKE_AWAY);
        CrownMaces.deliver(st, GIL);

        check("crown: Gil stashes it", CrownMaces.stash(st, GIL).refused() == null && m.stashed && !m.owed);
        eq("crown: no copy while stashed", CrownMaces.Seen.TAKE_AWAY, CrownMaces.seen(st, m.season, m.mark, GIL));
        eq("crown: not twice", CrownMaces.ALREADY_STASHED, CrownMaces.stash(st, GIL).refused());
        eq("crown: only the holder stashes", CrownMaces.NOT_HOLDER, CrownMaces.stash(st, KRIS).refused());
        check("crown: and takes it out", CrownMaces.take(st, GIL).refused() == null && !m.stashed && m.owed);
        CrownMaces.deliver(st, GIL);

        var back = CrownMaces.recall(st, KRIS, false, s.now);
        check("crown: the ruler recalls it", back.refused() == null && KRIS.equals(m.holder) && m.owed
                && back.event() instanceof SeasonEvents.CrownMaceRecalled);
        CrownMaces.give(st, KRIS, false, GIL, s.now);
        eq("crown: Gil leaves Ashfall", null, s.w.f.as(GIL, new charter.org.actions.Leave(GIL)).reasonKey());
        var kept = CrownMaces.keepUp(st, s.now);
        check("crown: a holder who left loses it to the ruler", KRIS.equals(m.holder) && m.owed && any(kept, SeasonEvents.CrownMaceRecalled.class));

        // The next season, won again: the old mace retires and a new one is minted.
        s.start();
        s.pass(Durations.MINUTE);
        s.take(s.first(), s.w.ashfall, KRIS);
        s.leave(s.first());
        CrownMaces.deliver(st, KRIS);
        int oldMark = m.mark;
        ended = s.pass(s.book.endsAt - s.now + Durations.DAY);
        check("crown: the old one retires", m.retired && any(ended, SeasonEvents.CrownMaceRetired.class));
        eq("crown: a retired copy is made a trophy", CrownMaces.Seen.MAKE_RETIRED, CrownMaces.seen(st, m.season, oldMark, KRIS));
        check("crown: two maces, one live", s.book.maces.size() == 2 && CrownMaces.live(st).orElseThrow() != m);

        // A season nobody wins retires the live one and mints none.
        s.start();
        ended = s.pass(s.book.endsAt - s.now + Durations.DAY);
        check("crown: no winner, no live mace", CrownMaces.live(st).isEmpty() && s.book.maces.size() == 2);
    }

    /** The war hour (owner, 2026-11-09): an operator starts it, kills on the field score, the most wins Valor. */
    private static void theWarHourCountsKillsAndPays() {
        Stage s = new Stage();
        var st = s.w.f.state;
        var k = s.w.f.knobs;
        String ow = "minecraft:overworld";
        eq("battle: no field, no start", charter.season.battle.Battles.NO_FIELD, charter.season.battle.Battles.startProblem(st));
        charter.season.battle.Battles.setField(st, ow, 1000, 1000, 100);
        eq("battle: no camps, no start", charter.season.battle.Battles.NO_CAMPS, charter.season.battle.Battles.startProblem(st));
        charter.season.battle.Battles.addCamp(st, 950, 64, 1000);
        charter.season.battle.Battles.addCamp(st, 1050, 64, 1000);
        check("battle: no camp before it starts", charter.season.battle.Battles.campFor(st, KRIS) == null);
        var started = charter.season.battle.Battles.start(st, k, s.now, 30);
        check("battle: started", st.season.battle.running && started.getFirst() instanceof SeasonEvents.BattleStarted);
        eq("battle: one at a time", charter.season.battle.Battles.RUNNING, charter.season.battle.Battles.startProblem(st));
        var kris = charter.season.battle.Battles.campFor(st, KRIS);
        var zed = charter.season.battle.Battles.campFor(st, ZED);
        check("battle: each kingdom its own camp", kris != null && zed != null && !kris.equals(zed));
        eq("battle: the same camp for a kingdom", kris, charter.season.battle.Battles.campFor(st, GIL));
        check("battle: on the field", charter.season.battle.Battles.onField(st, ow, 1010, 990)
                && !charter.season.battle.Battles.onField(st, ow, 1200, 1000) && !charter.season.battle.Battles.onField(st, "minecraft:the_nether", 1000, 1000));
        charter.season.battle.Battles.seen(st, CY);
        eq("battle: a kill scores", s.w.ashfall, charter.season.battle.Battles.killed(st, KRIS, ZED));
        charter.season.battle.Battles.killed(st, GIL, ZED);
        eq("battle: Brinewatch strikes back", s.w.brine, charter.season.battle.Battles.killed(st, ZED, KRIS));
        eq("battle: a kill in the family scores nothing", null, charter.season.battle.Battles.killed(st, KRIS, GIL));
        eq("battle: Ashfall leads", s.w.ashfall, charter.season.battle.Battles.leader(st));
        s.paid.clear();
        var ended = charter.season.battle.Battles.pass(st, k, s.now + Durations.minutes(30));
        check("battle: over at the time", !st.season.battle.running && ended.getFirst() instanceof SeasonEvents.BattleEnded e
                && s.w.ashfall.equals(e.winner()) && e.kills() == 2);
        check("battle: everyone who fought gets Valor", s.paid.contains("valor " + CY.value() + " " + k.battleValorFought + " battle_fought")
                && s.paid.contains("valor " + ZED.value() + " " + k.battleValorFought + " battle_fought"));
        check("battle: the winners get more", s.paid.contains("valor " + KRIS.value() + " " + k.battleValorWon + " battle_won")
                && s.paid.contains("valor " + CY.value() + " " + k.battleValorWon + " battle_won")
                && s.paid.stream().noneMatch(p -> p.equals("valor " + ZED.value() + " " + k.battleValorWon + " battle_won")));
        check("battle: no kill after the end", charter.season.battle.Battles.killed(st, KRIS, ZED) == null);
        charter.season.battle.Battles.start(st, k, s.now, 0);
        charter.season.battle.Battles.killed(st, KRIS, ZED);
        charter.season.battle.Battles.killed(st, ZED, KRIS);
        var draw = charter.season.battle.Battles.end(st, k, s.now);
        check("battle: a draw names nobody", draw.getFirst() instanceof SeasonEvents.BattleEnded e && e.winner() == null);
    }

    /** Review 2026-11-08, finding 5: no nether portal is built in or near a plot, and none inside one is used. */
    private static void noPortalLinksIntoAPlot() {
        Stage s = new Stage();
        s.spots(40, 0);
        var st = s.w.f.state;
        var k = s.w.f.knobs;
        String ow = "minecraft:overworld";
        check("portal: nothing barred before the season", !Seasons.portalBarred(st, k, ow, 40 * 16, 0, 16));
        s.start();
        int r = k.seasonPlotRadius;
        int west = (40 - r) * 16;
        int east = (40 + r) * 16 + 15;
        check("portal: the flag chunk is barred", Seasons.portalBarred(st, k, ow, 40 * 16 + 8, 8, 0));
        check("portal: the plot's west edge is barred", Seasons.portalBarred(st, k, ow, west, 8, 0));
        check("portal: one block outside, an old portal is fine", !Seasons.portalBarred(st, k, ow, west - 1, 8, 0));
        check("portal: but no new frame within 16", Seasons.portalBarred(st, k, ow, west - 16, 8, 16));
        check("portal: 17 out, a new frame is fine", !Seasons.portalBarred(st, k, ow, west - 17, 8, 16));
        check("portal: east edge plus 16 is barred", Seasons.portalBarred(st, k, ow, east + 16, 8, 16));
        check("portal: the Nether at the same spot is not", !Seasons.portalBarred(st, k, "minecraft:the_nether", 40 * 16 + 8, 8, 16));
        k.seasonNoPortalsInPlots = false;
        check("portal: the knob off lets it be", !Seasons.portalBarred(st, k, ow, 40 * 16 + 8, 8, 16));
        k.seasonNoPortalsInPlots = true;
        Seasons.end(st, k, s.now);
        check("portal: nothing barred after the season", !Seasons.portalBarred(st, k, ow, 40 * 16 + 8, 8, 16));
    }

    private static void spotRules() {
        Stage s = new Stage();
        eq("season: too close to the keep", SeasonReasons.SPOT_NEAR_KEEP, Seasons.addSpot(s.w.f.state, s.w.f.knobs, ch(10, 0), "Near"));
        s.spots(40, 0);
        eq("season: too close to another spot", SeasonReasons.SPOT_NEAR_SPOT, Seasons.addSpot(s.w.f.state, s.w.f.knobs, ch(50, 0), "Close"));
        eq("season: names are unique", SeasonReasons.SPOT_NAME, Seasons.addSpot(s.w.f.state, s.w.f.knobs, ch(0, 80), "spot 40,0"));
        eq("season: the nether is no claim dimension", SeasonReasons.SPOT_DIMENSION,
                Seasons.addSpot(s.w.f.state, s.w.f.knobs, new ChunkKey("minecraft:the_nether", 0, 90), "Hot"));
        eq("season: regions", "the east", Seasons.region(ch(40, 0)));
        eq("season: north is negative z", "the north", Seasons.region(ch(0, -40)));
    }

    private static void startConvertsPlantedOutposts() {
        Stage s = new Stage(2);
        Core camp = s.w.brineCamp(60, 60, 0);
        long deposit = camp.depositMarks;
        long before = s.w.f.marks(s.w.brine);
        s.spots(40, 0, 0, 40);
        var events = s.start();
        check("season: started", s.book.running && any(events, SeasonEvents.SeasonStarted.class));
        check("season: the planted outpost came down", s.w.f.state.core(camp.id).isEmpty());
        eq("season: its deposit went back", before + deposit, s.w.f.marks(s.w.brine));
        eq("season: its place joined the pool", 3, s.book.spots.size());
        eq("season: two stand", 2, s.book.standing.size());
        check("season: the wilds own the plots", s.w.f.state.org(s.book.wilds).map(o -> o.npc).orElse(false));
        SeasonBook.Standing a = s.book.standing.get(0);
        SeasonBook.Standing b = s.book.standing.get(1);
        eq("season: a 3 by 3 plot", 9L, s.w.f.state.claimsOf(s.book.wilds).stream().filter(c -> a.core.equals(c.core())).count());
        check("season: the plot chunks are fixed", s.w.f.state.claimsOf(s.book.wilds).stream().allMatch(c -> c.fixed()));
        eq("season: the second wakes a wave later", s.now + Durations.hours(4), b.wakesAt);
        var woke = s.pass(Durations.MINUTE);
        check("season: the first is awake", a.awake && !b.awake && any(woke, SeasonEvents.OutpostAwake.class));
        eq("season: a sleeping outpost cannot be taken", SeasonReasons.ASLEEP, s.cap(b, s.w.ashfall, KRIS).refused());
        var warned = s.pass(Durations.hours(4) - Durations.minutes(30));
        check("season: the Herald warns half an hour ahead", b.warned && any(warned, SeasonEvents.OutpostWaking.class));
        boolean leaks = warned.stream().filter(e -> e instanceof SeasonEvents.OutpostWaking).anyMatch(e -> e.toString().contains("Spot"));
        check("season: the warning names no spot", !leaks);
        s.pass(Durations.minutes(31));
        check("season: the second woke", b.awake);
    }

    private static void aNeutralCapTurnsAndPays() {
        Stage s = new Stage();
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.stand(o, s.w.ashfall, KRIS, GIL);
        var capped = s.cap(o, s.w.ashfall, KRIS);
        check("season: a neutral cap turns", capped.refused() == null && o.turn != null && any(capped.events(), SeasonEvents.OutpostTurning.class));
        s.stand(o, s.w.brine, ZED);
        var stolen = s.cap(o, s.w.brine, ZED);
        check("season: another side takes over the turn", stolen.refused() == null && o.turn.by.equals(s.w.brine));
        s.leave(o);
        s.stand(o, s.w.ashfall, KRIS, GIL);
        s.cap(o, s.w.ashfall, KRIS);
        var done = s.pass(Durations.minutes(3));
        eq("season: the flag is Ashfall's", s.w.ashfall, o.holder);
        SeasonEvents.OutpostTaken taken = (SeasonEvents.OutpostTaken) done.stream().filter(e -> e instanceof SeasonEvents.OutpostTaken).findFirst().orElseThrow();
        check("season: a neutral cap is counted and earns the crate", taken.counted() && taken.crate());
        eq("season: half Valor each for a neutral cap", List.of("valor " + KRIS.value() + " 5 outpost_cap", "valor " + GIL.value() + " 5 outpost_cap"), s.paid);
        eq("season: the cap counts for the kingdom", 1L, s.book.entry(s.w.ashfall).caps);
    }

    private static void theTurnPausesWithNobodyInThePlot() {
        Stage s = new Stage();
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.stand(o, s.w.ashfall, KRIS);
        s.cap(o, s.w.ashfall, KRIS);
        s.pass(Durations.MINUTE);
        s.leave(o);
        // Under ten idle minutes: at ten a stalled turn gives up (Seasons.STALL_MILLIS, aCaptureNobodyHoldsFades).
        s.pass(Durations.minutes(9));
        check("season: an empty plot does not turn", o.holder == null && o.turn != null && o.turn.doneMillis == Durations.MINUTE);
    }

    private static void hornRefusals() {
        Stage s = new Stage();
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        eq("season: no horn on a neutral", SeasonReasons.NEUTRAL.key(), s.horn(ZED, o, s.hornAt(o, 2)).reasonKey());
        s.take(o, s.w.ashfall, KRIS);
        eq("season: no horn on your own", SeasonReasons.YOURS.key(), s.horn(KRIS, o, s.hornAt(o, 2)).reasonKey());
        eq("season: inside the plot", SeasonReasons.INSIDE.key(), s.horn(ZED, o, s.hornAt(o, 1)).reasonKey());
        eq("season: too far out", SeasonReasons.TOO_FAR.key(), s.horn(ZED, o, s.hornAt(o, 4)).reasonKey());
        s.w.f.port.wallets.put(ANN.value(), 1L);
        eq("season: the stake must be there", SeasonReasons.NO_STAKE.key(), s.horn(ANN, o, s.hornAt(o, 2)).reasonKey());
        PlayerId stranger = charter.Fixture.player("Stranger");
        s.w.f.seen(stranger);
        eq("season: only kingdom members", SeasonReasons.NO_SIDE.key(), s.horn(stranger, o, s.hornAt(o, 2)).reasonKey());
        s.now = s.book.nextCountAt - Durations.minutes(39);
        eq("season: quiet before the count", SeasonReasons.QUIET.key(), s.horn(ZED, o, s.hornAt(o, 2)).reasonKey());
    }

    /** Pay the Turnout (owner, 2026-11-10): both sides of a war hour are paid, the losers too, and the kingdoms Renown. */
    private static void theWarHourPaysTheTurnout() {
        Stage s = new Stage();
        var st = s.w.f.state;
        var k = s.w.f.knobs;
        k.turnoutMemberDays = 0;
        charter.season.battle.Battles.setField(st, "minecraft:overworld", 1000, 1000, 100);
        charter.season.battle.Battles.addCamp(st, 950, 64, 1000);
        charter.season.battle.Battles.addCamp(st, 1050, 64, 1000);
        eq("turnout: show up Valor is 10", 10, k.battleValorFought);

        charter.season.battle.Battles.start(st, k, s.now, 30);
        charter.season.battle.Battles.seen(st, KRIS);
        s.paid.clear();
        charter.season.battle.Battles.end(st, k, s.now);
        check("turnout: one kingdom alone is paid nothing", s.paid.isEmpty());

        charter.season.battle.Battles.start(st, k, s.now, 30);
        charter.season.battle.Battles.killed(st, KRIS, ZED);
        charter.season.battle.Battles.killed(st, GIL, ZED);
        charter.season.battle.Battles.killed(st, ZED, KRIS);
        charter.season.battle.Battles.seen(st, CY);
        s.paid.clear();
        charter.season.battle.Battles.end(st, k, s.now);
        check("turnout: the losers get the show up Valor", s.paid.contains("valor " + ZED.value() + " 10 battle_fought")
                && s.paid.stream().noneMatch(p -> p.startsWith("valor " + ZED.value() + " ") && p.endsWith("battle_won")));
        check("turnout: the winners get 20", s.paid.contains("valor " + CY.value() + " 10 battle_fought")
                && s.paid.contains("valor " + CY.value() + " 10 battle_won"));
        check("turnout: Renown 5 a member, 25 more for the win " + s.paid,
                s.paid.contains("renown " + s.w.ashfall + " 40 battle_turnout") && s.paid.contains("renown " + s.w.brine + " 5 battle_turnout"));

        k.turnoutRenownCap = 10;
        charter.season.battle.Battles.start(st, k, s.now, 30);
        charter.season.battle.Battles.killed(st, KRIS, ZED);
        charter.season.battle.Battles.seen(st, GIL);
        charter.season.battle.Battles.seen(st, CY);
        s.paid.clear();
        charter.season.battle.Battles.end(st, k, s.now);
        check("turnout: the member Renown stops at the cap, the win on top " + s.paid, s.paid.contains("renown " + s.w.ashfall + " 35 battle_turnout"));
        k.turnoutRenownCap = 50;

        k.turnoutMemberDays = 7;
        charter.season.battle.Battles.start(st, k, s.now, 30);
        charter.season.battle.Battles.killed(st, KRIS, ZED);
        s.paid.clear();
        charter.season.battle.Battles.end(st, k, s.now);
        check("turnout: members under 7 days bring no Renown, still Valor " + s.paid,
                s.paid.stream().noneMatch(p -> p.startsWith("renown")) && s.paid.contains("valor " + KRIS.value() + " 10 battle_fought"));
        var later = charter.season.battle.Battles.start(st, k, s.now + Durations.days(8), 30);
        check("turnout: a later war hour starts", !later.isEmpty());
        charter.season.battle.Battles.killed(st, KRIS, ZED);
        s.paid.clear();
        charter.season.battle.Battles.end(st, k, s.now + Durations.days(8));
        check("turnout: after 7 days they count " + s.paid, s.paid.contains("renown " + s.w.ashfall + " 30 battle_turnout"));

        PlayerId merc = charter.Fixture.player("Sellsword");
        s.w.f.seen(merc);
        k.turnoutMemberDays = 0;
        Map<PlayerId, OrgId> fought = new java.util.LinkedHashMap<>();
        fought.put(KRIS, s.w.ashfall);
        fought.put(merc, s.w.ashfall);
        fought.put(ZED, s.w.brine);
        s.paid.clear();
        var paid = charter.season.Turnout.pay(st, k, s.now, fought, null, 10, 10, "test");
        eq("turnout: a mercenary brings no Renown", 5, paid.renown().get(s.w.ashfall));
        eq("turnout: but gets the Valor", 10, paid.valor().get(merc));
        check("turnout: a fight nobody won pays no win", s.paid.stream().noneMatch(p -> p.endsWith("battle_won")));
    }

    /** Both sides stood in the plot through the window and the defenders kept it: they are paid the win. */
    private static void anAssaultPaysTheTurnoutToTheDefenders() {
        Stage s = new Stage();
        s.w.f.knobs.turnoutMemberDays = 0;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        s.pass(Durations.minutes(70));
        check("turnout: the horn is blown", s.horn(ZED, o, s.hornAt(o, 2)).done());
        s.pass(Durations.minutes(10));
        check("turnout: the gate is open", s.book.assaultOn(o.spot).orElseThrow().opened);
        s.stand(o, s.w.ashfall, KRIS, GIL);
        s.stand(o, s.w.brine, ZED, DEN);
        s.pass(Durations.MINUTE);
        s.stand(o, s.w.brine, ZED);
        s.paid.clear();
        var closed = s.pass(Durations.minutes(10));
        check("turnout: the window closed with Ashfall holding", any(closed, SeasonEvents.AssaultClosed.class) && s.w.ashfall.equals(o.holder));
        check("turnout: the defenders get 20 " + s.paid, s.paid.contains("valor " + KRIS.value() + " 10 battle_fought")
                && s.paid.contains("valor " + KRIS.value() + " 10 battle_won") && s.paid.contains("valor " + GIL.value() + " 10 battle_won"));
        check("turnout: the attackers who stayed get 10", s.paid.contains("valor " + ZED.value() + " 10 battle_fought")
                && s.paid.stream().noneMatch(p -> p.equals("valor " + ZED.value() + " 10 battle_won")));
        check("turnout: a minute in the plot is not turning up", s.paid.stream().noneMatch(p -> p.startsWith("valor " + DEN.value() + " ")));
        check("turnout: Renown to both kingdoms " + s.paid, s.paid.contains("renown " + s.w.ashfall + " 35 assault_turnout")
                && s.paid.contains("renown " + s.w.brine + " 5 assault_turnout"));
    }

    /** The attackers took it with the defenders there: they are paid the win on top of the cap Valor. */
    private static void anAssaultPaysTheTurnoutToTheAttackers() {
        Stage s = new Stage();
        s.w.f.knobs.turnoutMemberDays = 0;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        s.pass(Durations.minutes(70));
        check("turnout: the horn is blown", s.horn(ZED, o, s.hornAt(o, 2)).done());
        s.pass(Durations.minutes(10));
        s.stand(o, s.w.ashfall, KRIS);
        s.stand(o, s.w.brine, ZED);
        check("turnout: the attackers cap", s.cap(o, s.w.brine, ZED).refused() == null);
        s.paid.clear();
        s.pass(Durations.minutes(s.w.f.knobs.outpostTurnMinutes + 1));
        eq("turnout: Brinewatch took it", s.w.brine, o.holder);
        check("turnout: the attackers get cap Valor and 20 " + s.paid, s.paid.contains("valor " + ZED.value() + " 10 outpost_cap")
                && s.paid.contains("valor " + ZED.value() + " 10 battle_fought") && s.paid.contains("valor " + ZED.value() + " 10 battle_won"));
        check("turnout: the defenders get 10", s.paid.contains("valor " + KRIS.value() + " 10 battle_fought")
                && s.paid.stream().noneMatch(p -> p.equals("valor " + KRIS.value() + " 10 battle_won")));
        check("turnout: Renown, the winners more " + s.paid, s.paid.contains("renown " + s.w.brine + " 30 assault_turnout")
                && s.paid.contains("renown " + s.w.ashfall + " 5 assault_turnout"));
    }

    private static void theAssaultFromHornToCapture() {
        Stage s = new Stage();
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        s.pass(Durations.minutes(70));
        long before = s.wallet(ZED);
        Outcome horn = s.horn(ZED, o, s.hornAt(o, 2));
        check("season: the horn is blown", horn.done());
        eq("season: the stake left the wallet", before - 640, s.wallet(ZED));
        SeasonBook.Assault a = s.book.assaultOn(o.spot).orElseThrow();
        eq("season: one horn at a time", SeasonReasons.BUSY.key(), s.horn(ANN, o, s.hornAt(o, 2)).reasonKey());
        eq("season: the gate is shut during the notice", SeasonReasons.GATE_SHUT, s.cap(o, s.w.brine, ZED).refused());
        Seasons.markEarly(s.w.f.state, o, ANN, s.w.brine);
        var opened = s.pass(Durations.minutes(10));
        check("season: the gate opened", a.opened && any(opened, SeasonEvents.GateOpened.class));
        check("season: the brine may enter now", Seasons.mayEnter(s.w.f.state, o, s.w.brine));
        eq("season: an early entrant cannot cap", SeasonReasons.EARLY, s.cap(o, s.w.brine, ANN).refused());
        s.stand(o, s.w.brine, ZED);
        check("season: the attackers cap", s.cap(o, s.w.brine, ZED).refused() == null && o.turn != null);
        eq("season: the stake came back on the cap", before, s.wallet(ZED));
        s.pass(Durations.MINUTE);
        var back = s.cap(o, s.w.ashfall, GIL);
        check("season: the holders snap it back", back.refused() == null && o.turn == null && any(back.events(), SeasonEvents.OutpostSnappedBack.class));
        eq("season: still Ashfall's", s.w.ashfall, o.holder);
        check("season: the attackers recap inside the window", s.cap(o, s.w.brine, ZED).refused() == null);
        s.paid.clear();
        var done = s.pass(Durations.minutes(3));
        eq("season: Brinewatch took it", s.w.brine, o.holder);
        check("season: the assault closed", s.book.assaults.isEmpty() && any(done, SeasonEvents.AssaultClosed.class));
        check("season: the outpost is locked to horns", o.hornLockUntil > s.now);
        eq("season: a held cap pays full Valor", List.of("valor " + ZED.value() + " 10 outpost_cap"), s.paid);
    }

    private static void holdingPaysByTheMinute() {
        Stage s = new Stage();
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        long before = s.w.f.marks(s.w.ashfall);
        int calls = s.w.f.port.calls.size();
        s.pass(Durations.minutes(30));
        eq("season: half an hour is counted", Durations.minutes(30), s.book.today.get(s.w.ashfall).heldMillis);
        eq("season: and paid with the hour, not before", before, s.w.f.marks(s.w.ashfall));
        s.pass(Durations.minutes(90));
        long got = s.w.f.marks(s.w.ashfall) - before;
        check("season: each full hour is paid as it comes (" + got + ")", got >= 20 * 64 && got <= 2 * 20 * 64);
        long holds = s.w.f.port.calls.stream().skip(calls).filter(c -> c.reason().equals(Seasons.HOLD_REASON)).count();
        check("season: two hours held make at most two credits (" + holds + ")", holds >= 1 && holds <= 2);
        s.book.nextCountAt = s.now + Durations.MINUTE;
        s.pass(Durations.MINUTE);
        long all = s.w.f.marks(s.w.ashfall) - before;
        check("season: the count pays what is left (" + all + ")", Math.abs(all - 2 * 20 * 64 - 20 * 64 / 60) <= 2);
    }

    private static void twoOutpostsLeaveOnlyTheirOwnPlots() {
        Stage s = new Stage(2);
        s.spots(40, 0, 0, 40, -40, 0, 0, -40);
        s.start();
        s.book.nextCountAt = s.now + Durations.MINUTE;
        s.pass(Durations.MINUTE);
        var claims = s.w.f.state.claimsOf(s.book.wilds);
        eq("season: two plots of nine", 18, claims.size());
        check("season: every plot chunk is fixed and assigned", claims.stream().allMatch(c -> c.fixed() && c.core() != null));
        check("season: none is outlying", claims.stream().noneMatch(c -> c.kind() == charter.land.ClaimKind.OUTLYING));
    }

    private static void theDailyCountPlacesAndReshuffles() {
        Stage s = new Stage(1);
        s.spots(40, 0, 0, 40);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        long firstSpot = o.spot;
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        long toCount = s.book.nextCountAt - s.now;
        var counted = s.pass(toCount);
        check("season: the day was counted", any(counted, SeasonEvents.DayCounted.class) && any(counted, SeasonEvents.Reshuffled.class));
        eq("season: first place scores five", 5L, s.book.entry(s.w.ashfall).points);
        eq("season: day two", 2, s.book.day);
        check("season: it moved to the other spot", s.book.standing.size() == 1 && s.first().spot != firstSpot);
        check("season: and stands neutral", s.first().holder == null);
        check("season: the old plot is gone", s.w.f.state.claimsOf(s.book.wilds).size() == 9);
    }

    private static void theSeasonEndPaysTheTopThree() {
        Stage s = new Stage(1);
        s.w.f.knobs.seasonDays = 1;
        s.w.f.knobs.seasonMemberMinCaps = 1;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        s.take(s.first(), s.w.ashfall, KRIS);
        s.leave(s.first());
        s.paid.clear();
        long before = s.w.f.marks(s.w.ashfall);
        s.pass(s.book.endsAt - s.now + Durations.DAY);
        check("season: over", !s.book.running && s.book.standing.isEmpty());
        check("season: Renown to the winner", s.paid.contains("renown " + s.w.ashfall + " 1000 season_place_1"));
        check("season: Valor to a member with caps", s.paid.contains("valor " + KRIS.value() + " 100 season_place_1"));
        check("season: and not to one without", s.paid.stream().noneMatch(p -> p.contains(GIL.value().toString())));
        check("season: the coin prize", s.w.f.marks(s.w.ashfall) >= before + 5000L * 64);
    }

    private static void plantingAndWarsAreShutInASeason() {
        Stage s = new Stage();
        s.spots(40, 0);
        s.start();
        Outcome plant = s.w.f.as(ZED, new PlantCamp(s.w.brine, ch(70, 70)));
        eq("season: no planting", SeasonReasons.NO_PLANTING.key(), plant.reasonKey());
        Outcome war = s.w.f.as(ZED, new DeclareWar(s.w.brine, s.first().core));
        eq("season: no wars", SeasonReasons.NO_WARS.key(), war.reasonKey());
    }

    private static void valorHasADailyCapAndSwapsDoNotCount() {
        Stage s = new Stage();
        s.w.f.knobs.outpostCapValorDaily = 12;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        s.pass(Durations.minutes(61));
                s.horn(ZED, o, s.hornAt(o, 2));
        s.pass(Durations.minutes(10));
        s.paid.clear();
        s.take(o, s.w.brine, ZED);
        s.leave(o);
        eq("season: the first held cap pays", 1, s.paid.size());
        // Straight back: Ashfall held it under an hour, so the swap pays nothing and is not counted.
        o.hornLockUntil = 0;
                s.w.f.port.wallets.put(KRIS.value(), 10_000L);
        check("season: the horn back", s.horn(KRIS, o, s.hornAt(o, 2)).done());
        s.pass(Durations.minutes(10));
        s.paid.clear();
        long caps = s.book.entry(s.w.ashfall).caps;
        s.take(o, s.w.ashfall, KRIS);
        eq("season: a quick swap pays no Valor", List.of(), s.paid);
        eq("season: and is not counted", caps, s.book.entry(s.w.ashfall).caps);
        // The daily cap: 5 already paid to Kris today, 12 allowed, so a 10 is clipped to 7.
        s.book.valorToday.put(KRIS, 5);
        o.captures.clear();
        o.holderSince = s.now - Durations.hours(2);
        o.holder = s.w.brine;
        o.hornLockUntil = 0;
        s.leave(o);
                check("season: another horn", s.horn(KRIS, o, s.hornAt(o, 2)).done());
        s.pass(Durations.minutes(10));
        s.paid.clear();
        s.take(o, s.w.ashfall, KRIS);
        eq("season: clipped to the daily cap", List.of("valor " + KRIS.value() + " 7 outpost_cap"), s.paid);
    }

    /** A mercenary with a race, seen by the rules, who may sign at once. */
    static PlayerId merc(Stage s, String name) {
        s.w.f.knobs.guildEnabled = true;
        s.w.f.knobs.guildMinMercHours = 0;
        PlayerId id = charter.Fixture.player(name);
        s.w.f.seen(id);
        check("season: " + name + " chose a race", s.w.f.as(id, new ChooseMercenaryRace(id, s.w.brine)).done());
        s.w.f.seen(id);
        return id;
    }

    private static void anOutpostContractPutsAMercenaryOnTheSide() {
        Stage s = new Stage();
        PlayerId m = merc(s, "sellsword");
        s.w.f.port.balances.put(s.w.ashfall.toString(), 100_000L);
        PostOutpostContract post = new PostOutpostContract(s.w.ashfall, KRIS, 32, 1, 24);
        eq("season contract: none before a season", GuildReasons.NO_SEASON.key(), s.w.f.as(KRIS, post).reasonKey());
        eq("season contract: a mercenary alone is on no side", null, Seasons.sideOf(s.w.f.state, m));
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        long treasury = s.w.f.marks(s.w.ashfall);
        eq("season contract: posted with no war", null, s.w.f.as(KRIS, post).reasonKey());
        HireContract c = s.w.f.state.guild.contracts.getLast();
        check("season contract: an outpost contract", c.outposts() && c.target == null);
        eq("season contract: the whole amount into escrow", treasury - 32, s.w.f.marks(s.w.ashfall));
        eq("season contract: not on a side until signed", null, Seasons.sideOf(s.w.f.state, m));
        check("season contract: signed", s.w.f.as(m, new AcceptContract(m, c.id)).done());
        eq("season contract: signed, on the poster's side", s.w.ashfall, Seasons.sideOf(s.w.f.state, m));
        eq("season contract: still in no kingdom", null, Seasons.kingdomOf(s.w.f.state, m));
        // A kill pays nothing on an outpost contract, and nothing reads the missing target.
        eq("season contract: kills do not pay", List.of(), Guild.kill(s.w.f.state, s.w.f.knobs, s.now, m, ZED));

        SeasonBook.Standing o = s.first();
        long before = s.wallet(m);
        s.stand(o, s.w.ashfall, KRIS, m);
        check("season contract: the mercenary may cap", s.cap(o, s.w.ashfall, m).refused() == null);
        var done = s.pass(Durations.minutes(3));
        eq("season contract: the flag is Ashfall's", s.w.ashfall, o.holder);
        SeasonEvents.OutpostTaken taken = (SeasonEvents.OutpostTaken) done.stream().filter(e -> e instanceof SeasonEvents.OutpostTaken).findFirst().orElseThrow();
        check("season contract: the mercenary is among the capturers", taken.players().contains(m));
        eq("season contract: a quarter of the share for the cap", before + 8, s.wallet(m));
        check("season contract: the pay is told", done.stream().anyMatch(e -> e instanceof GuildEvents.ContractPaid p && p.mercenary().equals(m)));
        check("season contract: cap Valor too", s.paid.contains("valor " + m.value() + " 5 outpost_cap"));
        check("season contract: the escrow balances", Guild.balanced(s.w.f.state.guild));

        // A cap the mercenary was not in the plot for pays them nothing.
        long after = s.wallet(m);
        Guild.outpostCap(s.w.f.state, s.w.f.knobs, s.w.ashfall, List.of(KRIS), s.now);
        eq("season contract: absent, unpaid", after, s.wallet(m));
        // Another kingdom's cap pays nothing either.
        Guild.outpostCap(s.w.f.state, s.w.f.knobs, s.w.brine, List.of(m), s.now);
        eq("season contract: the wrong kingdom, unpaid", after, s.wallet(m));

        // The season ends: the contract closes, the rest goes home, and the mercenary is on no side.
        s.leave(o);
        Seasons.end(s.w.f.state, s.w.f.knobs, s.now);
        long home = s.w.f.marks(s.w.ashfall);
        var closed = Guild.pass(s.w.f.state, s.w.f.knobs, s.now, s.w.f.state.siegeClock.now());
        check("season contract: closed when the season ended", c.closed
                && closed.stream().anyMatch(e -> e instanceof GuildEvents.ContractRefunded r && r.why().equals(Guild.WHY_SEASON_OVER)));
        eq("season contract: the unearned three quarters went home", home + 24, s.w.f.marks(s.w.ashfall));
        eq("season contract: off the side", null, Seasons.sideOf(s.w.f.state, m));
        check("season contract: escrow still balances", Guild.balanced(s.w.f.state.guild));
    }

    /**
     * The holder's node (seasonHolderNode, the War Drum): every member of the holding kingdom, a sub-faction's included,
     * and its contracted mercenary; nobody while the flag turns; the new holders once it has; nobody when the season or
     * the system is off.
     */
    private static void theHoldersNodeFollowsTheFlag() {
        Stage s = new Stage();
        PlayerId m = merc(s, "drummer");
        s.w.f.port.balances.put(s.w.ashfall.toString(), 100_000L);
        check("node: a sub-faction", s.w.f.as(KRIS, new charter.org.actions.CreateSubOrg(s.w.ashfall, "Ashfall Drums",
                charter.gov.Preset.LORDSHIP, GIL)).done());
        eq("node: nobody before a season", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        check("node: the contract is posted", s.w.f.as(KRIS, new PostOutpostContract(s.w.ashfall, KRIS, 32, 1, 24)).done());
        check("node: and signed", s.w.f.as(m, new AcceptContract(m, s.w.f.state.guild.contracts.getLast().id)).done());
        SeasonBook.Standing o = s.first();
        eq("node: a neutral flag gives nobody the node", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        s.take(o, s.w.ashfall, KRIS);
        eq("node: the holders' member holds it", s.w.ashfall, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        eq("node: and a sub-faction's", s.w.ashfall, Seasons.holderSide(s.w.f.state, s.w.f.knobs, GIL));
        eq("node: and the contracted mercenary", s.w.ashfall, Seasons.holderSide(s.w.f.state, s.w.f.knobs, m));
        eq("node: not a rival", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, ZED));
        eq("node: not a stranger", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, charter.Fixture.player("nobody")));
        o.turn = new SeasonBook.Turn();
        o.turn.by = s.w.brine;
        o.turn.from = s.w.ashfall;
        eq("node: silent while the flag turns", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        o.turn = null;
        o.holder = s.w.brine;
        eq("node: lost the moment it is taken", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        eq("node: and the takers have it", s.w.brine, Seasons.holderSide(s.w.f.state, s.w.f.knobs, ZED));
        eq("node: the mercenary goes with their employer", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, m));
        s.w.f.knobs.seasonEnabled = false;
        eq("node: nobody with the system off", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, ZED));
        s.w.f.knobs.seasonEnabled = true;
        Seasons.end(s.w.f.state, s.w.f.knobs, s.now);
        eq("node: nobody once the season ends", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, ZED));
    }

    /**
     * Breaking the flag (outpostCaptureByBreak): anyone with a side takes a neutral one at once; a held one breaks only
     * for an attacker whose gate is open and who was not inside early; the holders never break their own.
     */
    private static void breakingTheFlagTakesIt() {
        Stage s = new Stage();
        // seasonBreakHoldSeconds 0: the first rule, taken at the break. The hold has its own tests below.
        s.w.f.knobs.seasonBreakHoldSeconds = 0;
        s.spots(40, 0);
        s.start();
        SeasonBook.Standing o = s.first();
        eq("break: no side, no break", SeasonReasons.NO_SIDE, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, null, charter.Fixture.player("x")).refused());
        o.awake = false;
        eq("break: not before it wakes", SeasonReasons.ASLEEP, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.ashfall, KRIS).refused());
        s.pass(Durations.MINUTE);
        check("break: awake", o.awake);
        s.paid.clear();
        var took = Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.ashfall, KRIS);
        check("break: a neutral flag is taken at once", took.refused() == null && s.w.ashfall.equals(o.holder) && o.turn == null);
        check("break: the take is told", any(took.events(), SeasonEvents.OutpostTaken.class));
        check("break: the breaker is paid as a capturer", s.paid.contains("valor " + KRIS.value() + " 5 outpost_cap"));
        eq("break: never the holders' own", SeasonReasons.OWN_FLAG, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.ashfall, GIL).refused());
        eq("break: not by a rival with no horn", SeasonReasons.GATE_SHUT, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.brine, ZED).refused());
        s.pass(Durations.minutes(70));
        check("break: the horn is blown", s.horn(ZED, o, s.hornAt(o, 2)).done());
        eq("break: not during the notice", SeasonReasons.GATE_SHUT, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.brine, ZED).refused());
        Seasons.markEarly(s.w.f.state, o, ANN, s.w.brine);
        s.pass(Durations.minutes(10));
        eq("break: an early entrant cannot", SeasonReasons.EARLY, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.brine, ANN).refused());
        long before = s.wallet(ZED);
        var won = Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.brine, ZED);
        check("break: the attackers take it in the window", won.refused() == null && s.w.brine.equals(o.holder));
        check("break: the assault closes", s.book.assaults.isEmpty() && any(won.events(), SeasonEvents.AssaultClosed.class));
        eq("break: the stake came back", before + 640, s.wallet(ZED));
        s.w.f.knobs.outpostCaptureByBreak = false;
        eq("break: off with the ring rule", SeasonReasons.NO_BREAK, Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, s.w.ashfall, KRIS).refused());
    }

    static Seasons.CapResult breakAs(Stage s, SeasonBook.Standing o, OrgId side, PlayerId breaker) {
        return Seasons.breakFlag(s.w.f.state, s.w.f.knobs, s.now, o, side, breaker);
    }

    /**
     * seasonBreakHoldSeconds (60 by default): a break starts a capture that counts only while the breakers are in the
     * plot, and finishes as a finished turn does, with the same pay. The capturers never break their own grey flag.
     */
    private static void aBrokenFlagMustBeHeld() {
        Stage s = new Stage();
        eq("hold: the knob defaults to a minute", 60, s.w.f.knobs.seasonBreakHoldSeconds);
        s.w.f.knobs.seasonBreakHoldSeconds = 90;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.paid.clear();
        var broke = breakAs(s, o, s.w.ashfall, KRIS);
        check("hold: a break starts a turn, not a take", broke.refused() == null && o.turn != null && o.turn.byBreak
                && s.w.ashfall.equals(o.turn.by) && o.holder == null);
        check("hold: the break is told, the take is not", any(broke.events(), SeasonEvents.OutpostFlagBroken.class)
                && !any(broke.events(), SeasonEvents.OutpostTaken.class));
        eq("hold: the turn lasts the knob", 90_000L, Seasons.turnMillis(s.w.f.knobs, o.turn));
        check("hold: nothing paid at the break", s.paid.isEmpty());
        eq("hold: the capturers cannot break their own grey flag", SeasonReasons.CAPTURING, breakAs(s, o, s.w.ashfall, GIL).refused());
        eq("hold: nor ask to", SeasonReasons.CAPTURING, Seasons.breakRefusal(s.w.f.state, s.w.f.knobs, s.now, o, s.w.ashfall, GIL));
        s.pass(Durations.minutes(2));
        check("hold: nobody in the plot, no progress", o.turn != null && o.turn.doneMillis == 0 && o.holder == null);
        s.stand(o, s.w.ashfall, KRIS);
        s.pass(Durations.MINUTE);
        check("hold: a minute in the plot counts", o.turn != null && o.turn.doneMillis == Durations.MINUTE && o.holder == null);
        s.leave(o);
        s.pass(Durations.MINUTE);
        check("hold: leaving pauses it", o.turn != null && o.turn.doneMillis == Durations.MINUTE);
        s.stand(o, s.w.ashfall, KRIS);
        var done = s.pass(Durations.MINUTE);
        check("hold: held out, the outpost is taken", s.w.ashfall.equals(o.holder) && o.turn == null && any(done, SeasonEvents.OutpostTaken.class));
        check("hold: the capturer in the plot is paid as for a turn", s.paid.contains("valor " + KRIS.value() + " 5 outpost_cap"));
    }

    /**
     * A held outpost: the attackers break it in their open gate and must hold it; the holders break the grey flag to snap
     * it back. The assault does not close while the capture runs, even past its window.
     */
    private static void theHoldersBreakTheGreyFlagBack() {
        Stage s = new Stage();
        s.w.f.knobs.seasonBreakHoldSeconds = 300;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        s.pass(Durations.minutes(70));
        check("grey: the horn is blown", s.horn(ZED, o, s.hornAt(o, 2)).done());
        eq("grey: not before the gate", SeasonReasons.GATE_SHUT, breakAs(s, o, s.w.brine, ZED).refused());
        s.pass(Durations.minutes(10));
        SeasonBook.Assault a = s.book.assaultOn(o.spot).orElseThrow();
        check("grey: the gate is open", a.opened);
        check("grey: the attackers break it", breakAs(s, o, s.w.brine, ZED).refused() == null && o.turn != null
                && s.w.brine.equals(o.turn.by) && s.w.ashfall.equals(o.holder));
        eq("grey: the holders lose the node while it turns", null, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        s.stand(o, s.w.brine, ZED);
        s.pass(Durations.minutes(4));
        check("grey: four minutes held", o.turn != null && o.turn.doneMillis == Durations.minutes(4));
        var back = breakAs(s, o, s.w.ashfall, GIL);
        check("grey: the holders break it back", back.refused() == null && o.turn == null && s.w.ashfall.equals(o.holder)
                && any(back.events(), SeasonEvents.OutpostSnappedBack.class));
        eq("grey: and have the node again", s.w.ashfall, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        eq("grey: a plain flag is still their own", SeasonReasons.OWN_FLAG, breakAs(s, o, s.w.ashfall, GIL).refused());
        check("grey: the assault is still open", s.book.assaultOn(o.spot).isPresent());
        check("grey: the attackers break it again in the window", breakAs(s, o, s.w.brine, ZED).refused() == null && o.turn != null
                && o.turn.doneMillis == 0);
        s.leave(o);
        s.pass(Durations.minutes(7));
        check("grey: past the window, the assault waits for the capture", s.now >= a.closesAt && s.book.assaultOn(o.spot).isPresent());
        s.stand(o, s.w.brine, ZED);
        s.paid.clear();
        var done = s.pass(Durations.minutes(5));
        eq("grey: held out, Brinewatch took it", s.w.brine, o.holder);
        check("grey: the assault closed", s.book.assaultOn(o.spot).isEmpty() && any(done, SeasonEvents.AssaultClosed.class));
        eq("grey: a held cap pays full Valor", List.of("valor " + ZED.value() + " 10 outpost_cap"), s.paid);
    }

    /**
     * Owner, 2026-11-09: a capture running when the window ends is the attackers' last attempt. It goes on past the window
     * until it is finished or snapped back; a snap back then ends the assault, and the attackers cannot break again.
     */
    private static void aSnapBackInOvertimeEndsTheAssault() {
        Stage s = new Stage();
        s.w.f.knobs.seasonBreakHoldSeconds = 300;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        s.pass(Durations.minutes(70));
        check("overtime: the horn is blown", s.horn(ZED, o, s.hornAt(o, 2)).done());
        s.pass(Durations.minutes(10));
        SeasonBook.Assault a = s.book.assaultOn(o.spot).orElseThrow();
        s.pass(Durations.minutes(9));
        check("overtime: broken in the last minute", breakAs(s, o, s.w.brine, ZED).refused() == null && o.turn != null);
        s.stand(o, s.w.brine, ZED);
        s.pass(Durations.minutes(2));
        check("overtime: past the window, still capturing", s.now >= a.closesAt && o.turn != null && s.book.assaultOn(o.spot).isPresent());
        var back = breakAs(s, o, s.w.ashfall, GIL);
        check("overtime: the holders snap it back", back.refused() == null && o.turn == null && s.w.ashfall.equals(o.holder));
        eq("overtime: no second try after the window", SeasonReasons.GATE_SHUT, breakAs(s, o, s.w.brine, ZED).refused());
        var closed = s.pass(Durations.MINUTE);
        check("overtime: the assault is over", s.book.assaultOn(o.spot).isEmpty() && any(closed, SeasonEvents.AssaultClosed.class));
        eq("overtime: the outpost stays with its holders", s.w.ashfall, o.holder);
    }

    /**
     * At a neutral outpost there is no holder: any other side that breaks the grey flag starts the capture again for
     * itself, from nothing. At a held one a third side needs a gate of its own, which a fought outpost never has.
     */
    private static void anotherSideBreaksTheGreyFlagAndStartsAgain() {
        Stage s = new Stage();
        s.w.f.knobs.seasonBreakHoldSeconds = 120;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        check("restart: awake", o.awake);
        breakAs(s, o, s.w.ashfall, KRIS);
        s.stand(o, s.w.ashfall, KRIS);
        s.pass(Durations.MINUTE);
        check("restart: Ashfall a minute in", o.turn.doneMillis == Durations.MINUTE);
        var stolen = breakAs(s, o, s.w.brine, ZED);
        check("restart: Brinewatch breaks the grey flag", stolen.refused() == null && o.turn != null && s.w.brine.equals(o.turn.by)
                && o.turn.doneMillis == 0 && o.holder == null && any(stolen.events(), SeasonEvents.OutpostFlagBroken.class));
        check("restart: and Ashfall may break it back", breakAs(s, o, s.w.ashfall, GIL).refused() == null && s.w.ashfall.equals(o.turn.by)
                && o.turn.doneMillis == 0);
        // A third kingdom at a held outpost under assault: no gate is open for it.
        PlayerId vex = charter.Fixture.player("vex");
        s.w.f.seen(vex);
        OrgId third = s.w.f.found("Thornwick", charter.gov.Preset.LORDSHIP, vex);
        s.leave(o);
        o.turn = null;
        o.holder = s.w.ashfall;
        SeasonBook.Assault a = new SeasonBook.Assault();
        a.id = s.book.nextAssaultId++;
        a.spot = o.spot;
        a.attacker = s.w.brine;
        a.defender = s.w.ashfall;
        a.blower = ZED;
        a.opened = true;
        a.opensAt = s.now;
        a.closesAt = s.now + Durations.minutes(10);
        s.book.assaults.add(a);
        check("restart: the attackers break the held flag", breakAs(s, o, s.w.brine, ZED).refused() == null && o.turn != null);
        eq("restart: a third kingdom has no gate here", SeasonReasons.GATE_SHUT, breakAs(s, o, third, vex).refused());
        check("restart: the capture is still the attackers'", s.w.brine.equals(o.turn.by));
    }

    /** A capture that makes no progress for ten minutes gives up: the grey flag goes back to its holder or to nobody. */
    private static void aCaptureNobodyHoldsFades() {
        Stage s = new Stage();
        s.w.f.knobs.seasonBreakHoldSeconds = 60;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        breakAs(s, o, s.w.ashfall, KRIS);
        s.pass(Durations.minutes(9));
        check("fade: still turning after nine idle minutes", o.turn != null);
        var faded = s.pass(Durations.MINUTE);
        check("fade: gone at ten", o.turn == null && o.holder == null && any(faded, SeasonEvents.OutpostCaptureFaded.class));
        // An old save's turn has no clock yet: it starts at the next pass, not at zero.
        breakAs(s, o, s.w.ashfall, KRIS);
        o.turn.movedAt = 0;
        s.pass(Durations.MINUTE);
        check("fade: an old turn is not dropped at once", o.turn != null && o.turn.movedAt == s.now);
        // Progress resets the clock.
        s.pass(Durations.minutes(8));
        s.stand(o, s.w.ashfall, KRIS);
        o.turn.needMillis = Durations.minutes(30);
        s.pass(Durations.MINUTE);
        s.leave(o);
        s.pass(Durations.minutes(9));
        check("fade: a capture that moved lately stays", o.turn != null);
    }

    /** The loading wheel round a grey flag: how many of its points are lit as the capture runs. */
    private static void theWheelFillsWithTheCapture() {
        eq("wheel: empty at the start", 0, charter.season.Wheel.lit(24, 0));
        eq("wheel: half at half", 12, charter.season.Wheel.lit(24, 0.5));
        eq("wheel: full at the end", 24, charter.season.Wheel.lit(24, 1.0));
        eq("wheel: a hair short is not full", 23, charter.season.Wheel.lit(24, 0.999));
        eq("wheel: below nothing is nothing", 0, charter.season.Wheel.lit(24, -0.5));
        eq("wheel: past the end is full", 24, charter.season.Wheel.lit(24, 1.7));
        eq("wheel: not a number is nothing", 0, charter.season.Wheel.lit(24, Double.NaN));
        eq("wheel: the head goes round", 1, charter.season.Wheel.head(25, 24));
        check("wheel: the first point is north", Math.abs(charter.season.Wheel.dx(0, 24, 1.5)) < 1e-9
                && Math.abs(charter.season.Wheel.dz(0, 24, 1.5) + 1.5) < 1e-9);
        check("wheel: a quarter round is east", Math.abs(charter.season.Wheel.dx(6, 24, 1.5) - 1.5) < 1e-9);
    }

    /**
     * seasonDailyNeutral false (the default): the count scores and pays the day, and the outpost stays where it stands
     * with its holder, so the holder's node never drops. True: the first build's neutral reshuffle.
     */
    private static void theCountKeepsTheHolder() {
        Stage s = new Stage();
        s.w.f.knobs.seasonDailyNeutral = false;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        s.take(o, s.w.ashfall, KRIS);
        s.leave(o);
        int day = s.book.day;
        var counted = s.pass(s.book.nextCountAt - s.now);
        check("count: the day was counted", any(counted, SeasonEvents.DayCounted.class) && s.book.day == day + 1);
        check("count: the same outpost still stands", s.book.standing.size() == 1 && s.book.standing.getFirst() == o);
        eq("count: still the holder's", s.w.ashfall, o.holder);
        check("count: no reshuffle", !any(counted, SeasonEvents.Reshuffled.class));
        check("count: the day's points went to the holder", s.book.entry(s.w.ashfall).points > 0);
        check("count: today starts again", s.book.today.getOrDefault(s.w.ashfall, new SeasonBook.Day()).heldMillis < Durations.minutes(2));
        eq("count: the node never dropped", s.w.ashfall, Seasons.holderSide(s.w.f.state, s.w.f.knobs, KRIS));
        eq("count: a refusal changes nothing", SeasonReasons.OWN_FLAG,
                Seasons.breakRefusal(s.w.f.state, s.w.f.knobs, s.now, o, s.w.ashfall, GIL));
        eq("count: still the holder's after asking", s.w.ashfall, o.holder);
        s.w.f.knobs.seasonDailyNeutral = true;
        s.pass(s.book.nextCountAt - s.now);
        check("count: with the knob on the outpost goes neutral", s.book.standing.size() == 1 && s.book.standing.getFirst().holder == null);
    }

    /** A spot remembers the block the operator stood on, inside its chunk only. */
    private static void aSpotKeepsTheOperatorsBlock() {
        Stage s = new Stage();
        check("spot: added with the block", Seasons.addSpot(s.w.f.state, s.w.f.knobs, ch(40, 0), "Old Ruin", new int[]{645, 71, 3}) == null);
        SeasonBook.Spot spot = s.book.spots.getLast();
        check("spot: the block is kept", spot.stood && spot.x == 645 && spot.y == 71 && spot.z == 3);
        check("spot: a block outside the chunk is not", Seasons.addSpot(s.w.f.state, s.w.f.knobs, ch(80, 0), "Far", new int[]{0, 64, 0}) == null
                && !s.book.spots.getLast().stood);
    }

    private static void theSeasonEndCrownsTheWinnersMembers() {
        Stage s = new Stage(1);
        s.w.f.knobs.seasonDays = 1;
        s.w.f.knobs.seasonMemberMinCaps = 1;
        PlayerId m = merc(s, "hired");
        s.w.f.port.balances.put(s.w.ashfall.toString(), 100_000L);
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        eq("season crown: contract posted", null, s.w.f.as(KRIS, new PostOutpostContract(s.w.ashfall, KRIS, 32, 1, 48)).reasonKey());
        long id = s.w.f.state.guild.contracts.getLast().id;
        check("season crown: signed", s.w.f.as(m, new AcceptContract(m, id)).done());
        s.take(s.first(), s.w.ashfall, KRIS, m);
        s.leave(s.first());
        s.paid.clear();
        var ended = s.pass(s.book.endsAt - s.now + Durations.DAY);
        check("season crown: over", !s.book.running && any(ended, SeasonEvents.SeasonEnded.class));
        check("season crown: the member prize is for members only", s.paid.contains("valor " + KRIS.value() + " 100 season_place_1")
                && s.paid.stream().noneMatch(p -> p.contains(m.value().toString())));
        eq("season crown: Ashfall is champion", s.w.ashfall, s.book.champion);
        eq("season crown: of this season", s.book.number, s.book.championSeason);
        check("season crown: its members carry the title", Seasons.champion(s.w.f.state, KRIS) && Seasons.champion(s.w.f.state, GIL));
        check("season crown: not the mercenary, nor the losers", !Seasons.champion(s.w.f.state, m) && !Seasons.champion(s.w.f.state, ZED));
        // The next season with no winner takes the title away.
        s.start();
        s.pass(s.book.endsAt - s.now + Durations.DAY);
        eq("season crown: a season nobody won leaves no champion", null, s.book.champion);
        check("season crown: and no title", !Seasons.champion(s.w.f.state, KRIS));
    }

    /** seasonGarrisonTotal (12): each guard killed counts down, a held outpost counts nothing, and an old save is whole. */
    private static void theGarrisonCountsDown() {
        Stage s = new Stage();
        eq("garrison: the knob defaults to twelve", 12, s.w.f.knobs.seasonGarrisonTotal);
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        eq("garrison: whole when it wakes", 12, Seasons.garrisonLeft(s.w.f.knobs, o));
        eq("garrison: a kill counts down", 11, Seasons.guardKilled(s.w.f.state, s.w.f.knobs, o));
        Seasons.guardKilled(s.w.f.state, s.w.f.knobs, o);
        Seasons.guardKilled(s.w.f.state, s.w.f.knobs, o);
        eq("garrison: three down, nine left", 9, Seasons.garrisonLeft(s.w.f.knobs, o));
        eq("garrison: the count is kept on the standing", 3, o.garrisonKilled);
        s.pass(Durations.minutes(5));
        eq("garrison: passes do not refill it", 9, Seasons.garrisonLeft(s.w.f.knobs, o));
        int last = -1;
        for (int i = 0; i < 9; i++) last = Seasons.guardKilled(s.w.f.state, s.w.f.knobs, o);
        eq("garrison: the last kill leaves none", 0, last);
        eq("garrison: past none nothing counts", -1, Seasons.guardKilled(s.w.f.state, s.w.f.knobs, o));
        eq("garrison: and it stays at none", 0, Seasons.garrisonLeft(s.w.f.knobs, o));
        // An old save's standing has no count: Gson leaves it 0, a whole garrison (Midgard on the live server).
        SeasonBook.Standing old = new SeasonBook.Standing();
        eq("garrison: an old save's outpost is whole", 12, Seasons.garrisonLeft(s.w.f.knobs, old));
        s.w.f.knobs.seasonGarrisonTotal = 5;
        eq("garrison: a smaller total applies at once", 5, Seasons.garrisonLeft(s.w.f.knobs, old));
        s.w.f.knobs.seasonGarrisonTotal = 12;
        // Held: no garrison, and a stray death does not count.
        SeasonBook.Standing held = new SeasonBook.Standing();
        held.holder = s.w.ashfall;
        eq("garrison: a held outpost has none", 0, Seasons.garrisonLeft(s.w.f.knobs, held));
        eq("garrison: a death at a held outpost does not count", -1, Seasons.guardKilled(s.w.f.state, s.w.f.knobs, held));
        eq("garrison: nor is it kept", 0, held.garrisonKilled);
    }

    /** The garrison fills again only when the outpost goes neutral anew: a wake, a reshuffle, or a neutral capture that faded. */
    private static void theGarrisonFillsOnlyWhenNeutralAnew() {
        Stage s = new Stage(2);
        s.spots(40, 0, 0, 40);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing a = s.book.standing.get(0);
        SeasonBook.Standing b = s.book.standing.get(1);
        check("refill: one awake, one asleep", a.awake && !b.awake);
        // No daily count until this test asks for one.
        s.book.nextCountAt = s.now + Durations.DAY;
        b.wakesAt = s.now + Durations.minutes(2);
        b.garrisonKilled = 4;
        s.pass(b.wakesAt - s.now);
        check("refill: the wake fills it", b.awake && b.garrisonKilled == 0);
        for (int i = 0; i < 5; i++) Seasons.guardKilled(s.w.f.state, s.w.f.knobs, a);
        breakAs(s, a, s.w.ashfall, KRIS);
        check("refill: a break is not a refill", a.turn != null && Seasons.garrisonLeft(s.w.f.knobs, a) == 7);
        s.pass(Durations.minutes(10));
        check("refill: a neutral capture that faded fills it", a.turn == null && a.holder == null && Seasons.garrisonLeft(s.w.f.knobs, a) == 12);
        for (int i = 0; i < 5; i++) Seasons.guardKilled(s.w.f.state, s.w.f.knobs, a);
        s.take(a, s.w.ashfall, KRIS);
        eq("refill: held, it has none", 0, Seasons.garrisonLeft(s.w.f.knobs, a));
        // The count with seasonDailyNeutral off keeps every outpost where it stands: a neutral one keeps its count too.
        s.leave(a);
        s.w.f.knobs.seasonDailyNeutral = false;
        for (int i = 0; i < 3; i++) Seasons.guardKilled(s.w.f.state, s.w.f.knobs, b);
        s.pass(s.book.nextCountAt - s.now);
        check("refill: a kept neutral outpost keeps its count", s.book.standing.contains(b) && Seasons.garrisonLeft(s.w.f.knobs, b) == 9);
        // The reshuffle puts fresh outposts out, each with a whole garrison.
        s.w.f.knobs.seasonDailyNeutral = true;
        s.pass(s.book.nextCountAt - s.now);
        check("refill: the reshuffle's outposts are whole", !s.book.standing.isEmpty()
                && s.book.standing.stream().allMatch(o -> o.garrisonKilled == 0 && o.holder == null));
    }

    /** seasonGarrisonTotal 0: no garrison at all, and no death counts. */
    private static void noGarrisonAtTotalZero() {
        Stage s = new Stage();
        s.w.f.knobs.seasonGarrisonTotal = 0;
        s.spots(40, 0);
        s.start();
        s.pass(Durations.MINUTE);
        SeasonBook.Standing o = s.first();
        eq("no garrison: none left at the wake", 0, Seasons.garrisonLeft(s.w.f.knobs, o));
        eq("no garrison: a death does not count", -1, Seasons.guardKilled(s.w.f.state, s.w.f.knobs, o));
        eq("no garrison: nothing kept", 0, o.garrisonKilled);
    }

    /** A capture bar takes the bar colour nearest the capturers' tagColors entry; each default kingdom lands on its own. */
    private static void aCaptureBarTakesTheNearestHue() {
        Map<String, String> want = Map.of("everdelle", "PINK", "azurius", "BLUE", "faeloria", "PURPLE", "azrak", "YELLOW",
                "aurelia", "RED", "mercenary", "RED", "mossbeard's muddle", "GREEN");
        var colours = new charter.config.Knobs().tagColors;
        eq("bar hue: every default kingdom is pinned", want.keySet(), colours.keySet());
        for (var e : colours.entrySet()) {
            int rgb = Integer.parseInt(e.getValue().substring(1), 16);
            eq("bar hue: " + e.getKey() + " " + e.getValue(), want.get(e.getKey()), charter.season.BarHue.nearest(rgb));
        }
        eq("bar hue: grey is white", "WHITE", charter.season.BarHue.nearest(0x808080));
        eq("bar hue: black is white", "WHITE", charter.season.BarHue.nearest(0x000000));
        eq("bar hue: pure blue", "BLUE", charter.season.BarHue.nearest(0x0000FF));
        eq("bar hue: pure green", "GREEN", charter.season.BarHue.nearest(0x00FF00));
        eq("bar hue: a deep red wraps round", "RED", charter.season.BarHue.nearest(0xFF0010));
    }

    /** The plot's outer edge: a 3 by 3 plot has 12 sides facing out, none between its own chunks. */
    private static void aPlotsEdgeIsItsOuterSides() {
        ChunkKey c = ch(10, -4);
        List<Seasons.Edge> edges = Seasons.plotEdges(c, 1);
        eq("edge: twelve outer sides", 12, edges.size());
        eq("edge: no side twice", 12, new LinkedHashSet<>(edges).size());
        check("edge: every side faces out of the square", edges.stream().allMatch(e -> {
            int dx = e.chunk().x() - c.x();
            int dz = e.chunk().z() - c.z();
            return switch (e.side()) {
                case 0 -> dx == -1;
                case 1 -> dx == 1;
                case 2 -> dz == -1;
                default -> dz == 1;
            };
        }));
        check("edge: the middle chunk has none", edges.stream().noneMatch(e -> e.chunk().equals(c)));
        eq("edge: a corner has two", 2L, edges.stream().filter(e -> e.chunk().equals(c.offset(-1, -1))).count());
        eq("edge: a side's middle has one", 1L, edges.stream().filter(e -> e.chunk().equals(c.offset(0, -1))).count());
        eq("edge: three on the north", 3L, edges.stream().filter(e -> e.side() == 2).count());
        eq("edge: a single chunk plot has four", 4, Seasons.plotEdges(c, 0).size());
        eq("edge: a 5 by 5 plot has twenty", 20, Seasons.plotEdges(c, 2).size());
    }
}
