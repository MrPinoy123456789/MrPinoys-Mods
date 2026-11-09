package charter.siege;

import charter.engine.Outcome;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.Core;
import charter.land.actions.PlantCamp;
import charter.season.SeasonBook;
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
        aSpotKeepsTheOperatorsBlock();
        theCountKeepsTheHolder();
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
        s.pass(Durations.minutes(10));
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
}
