package charter.season;

import charter.config.Knobs;
import charter.engine.Reason;
import charter.gov.Governance;
import charter.gov.Preset;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.CampPhase;
import charter.land.Claim;
import charter.land.ClaimKind;
import charter.land.Core;
import charter.land.LandGraph;
import charter.npc.NpcBook;
import charter.org.OrgEvents;
import charter.org.OrgStatus;
import charter.org.Organization;
import charter.state.CharterState;
import charter.time.Durations;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The rules of the outpost season (docs/2026-11-08-outpost-season-design.md, build spec). Pure bookkeeping on the
 * {@link SeasonBook}; the host reports who stands where through {@link SeasonInputs} and calls {@link #cap} when a side
 * has stood in the ring long enough. Every time is wall time.
 *
 * <p>Each standing outpost is a camp core of the season's wilds faction with a square plot of fixed claims, so the land
 * rules protect it from building and nobody's land can grow into it. Who holds it is kept in the book, never in the
 * core, so a capture changes nothing in the land.
 */
public final class Seasons {

    /** Reasons passed to the payment port. */
    public static final String STAKE_REASON = "outpost_horn_stake";
    public static final String STAKE_BACK_REASON = "outpost_horn_stake_back";
    public static final String STAKE_FORFEIT_REASON = "outpost_horn_stake_forfeit";
    public static final String HOLD_REASON = "outpost_hold";
    public static final String PRIZE_REASON = "season_prize";
    public static final String BELL_REASON = "outpost_finale_bell";
    /** The bell waits this long at most for assaults in overtime. */
    public static final long BELL_OVERTIME_MILLIS = 30 * 60_000L;

    public static final String WILDS_NAME = "The Wilds";
    /** Charter Currency earn sources the Valor goes through: one for caps, one per season place. */
    public static final String VALOR_CAP_SOURCE = "outpost_cap";
    public static final String VALOR_PLACE_SOURCE = "season_place_";
    /** A turn that has not moved on for this long gives up, so a grey flag nobody stands at never hangs for ever. */
    public static final long STALL_MILLIS = 10 * 60_000L;

    private Seasons() {
    }

    // ---- sides ----

    /**
     * The kingdom this player takes outposts for, or null: a member of a player kingdom, or a mercenary working an outpost
     * contract for one ({@link charter.guild.Guild#outpostSide}).
     */
    public static OrgId sideOf(CharterState state, PlayerId player) {
        OrgId kingdom = kingdomOf(state, player);
        return kingdom != null ? kingdom : charter.guild.Guild.outpostSide(state, player);
    }

    /** The player kingdom this player is a member of, or null. A contracted mercenary is on a side but in no kingdom. */
    public static OrgId kingdomOf(CharterState state, PlayerId player) {
        var membership = state.membership(player);
        if (membership.isEmpty()) return null;
        OrgId root = state.root(membership.get().org());
        Organization org = state.org(root).orElse(null);
        if (org == null || org.npc || org.adminKingdom) return null;
        return root;
    }

    /**
     * The kingdom whose season outpost earns this player the holder's node ({@code seasonHolderNode}), or null. A member
     * of a kingdom (a sub-faction's included) or a mercenary on an outpost contract, while their side holds a flag that is
     * not turning, in a running season with the system on.
     */
    public static OrgId holderSide(CharterState state, Knobs knobs, PlayerId player) {
        if (!knobs.seasonEnabled || !state.season.running) return null;
        OrgId side = sideOf(state, player);
        if (side == null) return null;
        for (SeasonBook.Standing s : state.season.standing) {
            if (side.equals(s.holder) && s.turn == null) return side;
        }
        return null;
    }

    /** Player kingdoms that can take part: top level, not the raiders, not the server's. */
    public static List<OrgId> kingdoms(CharterState state) {
        List<OrgId> out = new ArrayList<>();
        for (Organization org : state.orgs()) {
            if (org.isTopLevel() && !org.npc && !org.adminKingdom) out.add(org.id);
        }
        return out;
    }

    // ---- spots ----

    /** Why an outpost may not stand here, or null. {@code ignore} is a spot not to measure against (the one being moved). */
    public static Reason spotProblem(CharterState state, Knobs knobs, ChunkKey chunk, long ignore) {
        if (!knobs.claimDimensions.contains(chunk.dimension())) return SeasonReasons.SPOT_DIMENSION;
        for (Core core : state.cores()) {
            if (!core.isKeep() || !core.center.dimension().equals(chunk.dimension())) continue;
            if (blocks(core.center, chunk) < knobs.seasonSpotKeepGapBlocks) return SeasonReasons.SPOT_NEAR_KEEP;
        }
        for (SeasonBook.Spot spot : state.season.spots) {
            if (spot.id == ignore || !spot.chunk.dimension().equals(chunk.dimension())) continue;
            if (blocks(spot.chunk, chunk) < knobs.seasonSpotGapBlocks) return SeasonReasons.SPOT_NEAR_SPOT;
        }
        return null;
    }

    static double blocks(ChunkKey a, ChunkKey b) {
        double dx = (a.x() - b.x()) * 16.0;
        double dz = (a.z() - b.z()) * 16.0;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Adds a spot to the pool, or says why not. Its flag stands at the chunk's middle, on the ground. */
    public static Reason addSpot(CharterState state, Knobs knobs, ChunkKey chunk, String name) {
        return addSpot(state, knobs, chunk, name, null);
    }

    /**
     * Adds a spot whose flag stands on the block {@code stood} ({x, y, z}, where the operator stood), or at the chunk's
     * middle when it is null. The block must lie in that chunk.
     */
    public static Reason addSpot(CharterState state, Knobs knobs, ChunkKey chunk, String name, int[] stood) {
        String clean = name == null ? "" : name.strip();
        if (clean.isEmpty() || state.season.spots.stream().anyMatch(s -> s.name.equalsIgnoreCase(clean))) return SeasonReasons.SPOT_NAME;
        Reason problem = spotProblem(state, knobs, chunk, -1);
        if (problem != null) return problem;
        SeasonBook.Spot spot = new SeasonBook.Spot();
        spot.id = state.season.nextSpotId++;
        spot.chunk = chunk;
        spot.name = clean;
        if (stood != null && stood.length == 3 && stood[0] >> 4 == chunk.x() && stood[2] >> 4 == chunk.z()) {
            spot.stood = true;
            spot.x = stood[0];
            spot.y = stood[1];
            spot.z = stood[2];
        }
        state.season.spots.add(spot);
        return null;
    }

    /** Removes a spot from the pool. One standing today stays until the reshuffle. */
    public static boolean removeSpot(CharterState state, long id) {
        return state.season.spots.removeIf(s -> s.id == id);
    }

    /** Words for where a chunk lies from the world's centre: "the north", "the south east". */
    public static String region(ChunkKey chunk) {
        double angle = Math.toDegrees(Math.atan2(-chunk.z(), chunk.x()));
        String[] names = {"the east", "the north east", "the north", "the north west", "the west", "the south west", "the south", "the south east"};
        int i = (int) Math.round(((angle % 360) + 360) % 360 / 45.0) % 8;
        return names[i];
    }

    // ---- the plot ----

    /** The chunks of an outpost's plot: the flag chunk and the square round it. */
    public static List<ChunkKey> plot(ChunkKey center, int radius) {
        List<ChunkKey> out = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) out.add(center.offset(dx, dz));
        }
        return out;
    }

    /** Whether a chunk is inside the plot round this flag chunk. */
    public static boolean inPlot(ChunkKey center, ChunkKey chunk, int radius) {
        return center.dimension().equals(chunk.dimension()) && Math.abs(chunk.x() - center.x()) <= radius
                && Math.abs(chunk.z() - center.z()) <= radius;
    }

    /**
     * Whether a nether portal at this block may not be built or come out of: it is inside a standing outpost's plot, or
     * within {@code reach} blocks of one. The game builds a new frame up to 16 blocks from the spot it asks about, so
     * building asks with a reach of 16 and an existing portal with 0. Only while a season runs, and only with
     * {@code seasonNoPortalsInPlots}.
     */
    public static boolean portalBarred(CharterState state, Knobs knobs, String dimension, int x, int z, int reach) {
        SeasonBook book = state.season;
        if (!knobs.seasonEnabled || !knobs.seasonNoPortalsInPlots || !book.running) return false;
        int r = knobs.seasonPlotRadius;
        for (SeasonBook.Standing s : book.standing) {
            ChunkKey c = book.spot(s.spot).map(p -> p.chunk).orElse(null);
            if (c == null || !c.dimension().equals(dimension)) continue;
            int minX = (c.x() - r) * 16 - reach;
            int maxX = (c.x() + r) * 16 + 15 + reach;
            int minZ = (c.z() - r) * 16 - reach;
            int maxZ = (c.z() + r) * 16 + 15 + reach;
            if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) return true;
        }
        return false;
    }

    /** One outer side of a plot: the chunk, and which side of it (0 west, 1 east, 2 north, 3 south). */
    public record Edge(ChunkKey chunk, int side) {
    }

    /**
     * The plot's outer edge only, never the lines between its own chunks: each chunk's sides that face out of the
     * square, west, east, north and south in that order. A plot of radius 1 (3 by 3) has 12.
     */
    public static List<Edge> plotEdges(ChunkKey center, int radius) {
        List<Edge> out = new ArrayList<>();
        int r = Math.max(0, radius);
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                ChunkKey chunk = center.offset(dx, dz);
                if (dx == -r) out.add(new Edge(chunk, 0));
                if (dx == r) out.add(new Edge(chunk, 1));
                if (dz == -r) out.add(new Edge(chunk, 2));
                if (dz == r) out.add(new Edge(chunk, 3));
            }
        }
        return out;
    }

    // ---- the garrison ----

    /**
     * Guards this outpost's garrison has left, alive ones included: {@code seasonGarrisonTotal} less those killed since
     * it last went neutral. 0 for a held outpost.
     */
    public static int garrisonLeft(Knobs knobs, SeasonBook.Standing s) {
        if (s.holder != null) return 0;
        return Math.max(0, knobs.seasonGarrisonTotal - s.garrisonKilled);
    }

    /**
     * A garrison guard of this outpost died: one fewer left. Only while it is neutral and has guards left; returns how
     * many are left after it, or -1 when the death did not count.
     */
    public static int guardKilled(CharterState state, Knobs knobs, SeasonBook.Standing s) {
        if (s.holder != null || garrisonLeft(knobs, s) <= 0) return -1;
        // No touched(): that saves at once and is for coin. The world save keeps the count; a crash loses a kill or two.
        s.garrisonKilled++;
        return garrisonLeft(knobs, s);
    }

    /** The outpost went neutral anew: its garrison is whole again. */
    static void refillGarrison(SeasonBook.Standing s) {
        s.garrisonKilled = 0;
    }

    // ---- the season ----

    /** Why a season cannot start now, or null. */
    public static Reason startProblem(CharterState state, Knobs knobs) {
        if (!knobs.seasonEnabled) return SeasonReasons.OFF;
        if (state.season.running) return SeasonReasons.RUNNING;
        return null;
    }

    /**
     * Starts a season. The kingdoms' planted outposts come down (their deposits back to the treasury) and those that keep
     * the spot rules join the pool. Then the first day's outposts stand. The caller checked {@link #startProblem}.
     */
    public static List<HistoryEvent> start(CharterState state, Knobs knobs, long now, Random rng) {
        return start(state, knobs, now, rng, knobs.seasonConvertPlanted);
    }

    /** As {@link #start}; {@code convertPlanted} false leaves the kingdoms' planted outposts alone (tests in a shared world). */
    public static List<HistoryEvent> start(CharterState state, Knobs knobs, long now, Random rng, boolean convertPlanted) {
        SeasonBook book = state.season;
        List<HistoryEvent> events = new ArrayList<>();
        LandGraph land = new LandGraph(state, knobs);
        int converted = 0;
        for (Core core : convertPlanted ? List.copyOf(state.cores()) : List.<Core>of()) {
            if (core.isKeep()) continue;
            Organization owner = state.org(state.root(core.owner)).orElse(null);
            if (owner == null || owner.npc || owner.adminKingdom) continue;
            ChunkKey center = core.center;
            events.addAll(land.loseCore(core.id, now));
            state.siege.stores.remove(core.id);
            if (addSpot(state, knobs, center, unique(book, "Old " + owner.name() + " Outpost")) == null) converted++;
        }
        book.running = true;
        book.number++;
        book.startedAt = now;
        book.endsAt = now + Durations.days(knobs.seasonDays);
        book.nextCountAt = nextCount(now, knobs);
        book.lastPassAt = now;
        book.day = 1;
        book.table.clear();
        book.today.clear();
        book.playerCaps.clear();
        book.valorToday.clear();
        book.lastSpots.clear();
        if (book.wilds == null || state.org(book.wilds).isEmpty()) book.wilds = foundWilds(state, knobs, now, events);
        events.add(new SeasonEvents.SeasonStarted(now, book.number, book.endsAt, book.spots.size(), converted));
        events.addAll(reshuffle(state, knobs, now, rng));
        book.touched();
        return events;
    }

    private static String unique(SeasonBook book, String name) {
        String out = name;
        for (int n = 2; taken(book, out); n++) out = name + " " + n;
        return out;
    }

    private static boolean taken(SeasonBook book, String name) {
        return book.spots.stream().anyMatch(s -> s.name.equalsIgnoreCase(name));
    }

    /** The faction that owns every outpost plot: an NPC faction, so no war, upkeep or member counts touch it. */
    private static OrgId foundWilds(CharterState state, Knobs knobs, long now, List<HistoryEvent> events) {
        String name = WILDS_NAME;
        for (int n = 2; state.orgNamed(name).isPresent(); n++) name = WILDS_NAME + " " + n;
        Organization org = new Organization(state.ids.org(), name, null, new Governance(Preset.LORDSHIP), OrgStatus.ACTIVE, now);
        org.npc = true;
        org.people.name = name;
        org.people.banner = "";
        state.addOrg(org);
        state.touch(NpcBook.LORD, name, now);
        state.join(NpcBook.LORD, org.id, now);
        events.add(new OrgEvents.Founded(now, org.id, org.name(), Preset.LORDSHIP, NpcBook.LORD));
        events.addAll(Preset.LORDSHIP.apply(state, org, NpcBook.LORD, knobs, now));
        return org.id;
    }

    /** The next daily count after {@code now}: today's at the count hour, or tomorrow's once it has passed. */
    public static long nextCount(long now, Knobs knobs) {
        if (WarWeek.on(knobs)) return WarWeek.nextCount(knobs, now);
        ZonedDateTime t = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC);
        ZonedDateTime count = t.toLocalDate().atStartOfDay(ZoneOffset.UTC).plusHours(knobs.seasonCountHourUtc);
        if (!count.isAfter(t)) count = count.plusDays(1);
        return count.toInstant().toEpochMilli();
    }

    /**
     * Every outpost comes down and the day's stand neutral on fresh spots, never yesterday's while others are free. The
     * garrisons wake one every {@code seasonWaveHours}. Turns and assaults still running are voided.
     */
    public static List<HistoryEvent> reshuffle(CharterState state, Knobs knobs, long now, Random rng) {
        SeasonBook book = state.season;
        List<HistoryEvent> events = new ArrayList<>();
        events.addAll(closeAll(state, knobs, now));
        events.addAll(clearStanding(state, knobs, now));
        List<SeasonBook.Spot> fresh = new ArrayList<>();
        List<SeasonBook.Spot> stale = new ArrayList<>();
        for (SeasonBook.Spot spot : book.spots) (book.lastSpots.contains(spot.id) ? stale : fresh).add(spot);
        java.util.Collections.shuffle(fresh, rng);
        java.util.Collections.shuffle(stale, rng);
        List<SeasonBook.Spot> order = new ArrayList<>(fresh);
        order.addAll(stale);
        book.lastSpots.clear();
        int placed = 0;
        for (SeasonBook.Spot spot : order) {
            if (placed >= knobs.seasonOutposts) break;
            if (!free(state, knobs, spot.chunk)) continue;
            SeasonBook.Standing s = new SeasonBook.Standing();
            s.spot = spot.id;
            s.core = plant(state, knobs, book.wilds, spot.chunk, now);
            s.wakesAt = now + Durations.hours(knobs.seasonWaveHours) * placed;
            s.hornLockUntil = 0;
            book.standing.add(s);
            book.lastSpots.add(spot.id);
            placed++;
        }
        book.today.clear();
        events.add(new SeasonEvents.Reshuffled(now, book.number, book.day, placed));
        book.touched();
        return events;
    }

    /** Whether a plot round this chunk is all unclaimed land in a claim dimension. */
    static boolean free(CharterState state, Knobs knobs, ChunkKey center) {
        if (!knobs.claimDimensions.contains(center.dimension())) return false;
        for (ChunkKey chunk : plot(center, knobs.seasonPlotRadius)) {
            if (state.claimAt(chunk).isPresent() || charter.land.LandGraph.buildArea.test(chunk)) return false;
        }
        return true;
    }

    /** Plants the plot. The land's events are dropped on purpose: they would name where a hidden outpost stands. */
    private static charter.id.CoreId plant(CharterState state, Knobs knobs, OrgId wilds, ChunkKey center, long now) {
        new LandGraph(state, knobs).plantCamp(wilds, center, now, CampPhase.ACTIVE);
        Core core = state.cores().stream().filter(c -> !c.isKeep() && c.center.equals(center) && c.owner.equals(wilds))
                .reduce((a, b) -> b).orElseThrow();
        for (ChunkKey chunk : plot(center, knobs.seasonPlotRadius)) {
            if (chunk.equals(center)) continue;
            state.addClaim(new Claim(state.ids.claim(), chunk, wilds, ClaimKind.CAMP, core.id, 0, now));
        }
        return core.id;
    }

    private static List<HistoryEvent> clearStanding(CharterState state, Knobs knobs, long now) {
        List<HistoryEvent> events = new ArrayList<>();
        LandGraph land = new LandGraph(state, knobs);
        for (SeasonBook.Standing s : List.copyOf(state.season.standing)) {
            if (s.snapshot != null || s.stamped) {
                SeasonBook.Restore r = new SeasonBook.Restore();
                r.dimension = state.season.spot(s.spot).map(p -> p.chunk.dimension()).orElse("minecraft:overworld");
                r.spot = s.spot;
                r.core = s.core;
                r.flagX = s.flagX;
                r.flagY = s.flagY;
                r.flagZ = s.flagZ;
                r.snapshot = s.snapshot;
                state.season.restores.add(r);
            }
            if (s.core != null && state.core(s.core).isPresent()) {
                state.core(s.core).get().depositMarks = 0;
                // The land's own events would tell the Chronicle where the outpost stood; the season tells its own story.
                land.loseCore(s.core, now);
                state.siege.stores.remove(s.core);
            }
        }
        state.season.standing.clear();
        return events;
    }

    // ---- one pass ----

    /** Wakes outposts, turns flags, pays the hour, opens and closes gates, counts the day and ends the season. */
    public static List<HistoryEvent> pass(CharterState state, Knobs knobs, long now) {
        return pass(state, knobs, now, new Random());
    }

    public static List<HistoryEvent> pass(CharterState state, Knobs knobs, long now, Random rng) {
        SeasonBook book = state.season;
        List<HistoryEvent> events = new ArrayList<>();
        if (!book.running) return events;
        long dt = book.lastPassAt <= 0 ? 0 : Math.max(0, Math.min(now - book.lastPassAt, Durations.minutes(5)));
        book.lastPassAt = now;
        long warn = Durations.minutes(knobs.seasonWakeWarnMinutes);
        for (SeasonBook.Standing s : List.copyOf(book.standing)) {
            SeasonBook.Spot spot = book.spot(s.spot).orElse(null);
            String region = spot == null ? "the wilds" : region(spot.chunk);
            if (!s.awake && !s.warned && warn > 0 && now >= s.wakesAt - warn && now < s.wakesAt) {
                s.warned = true;
                events.add(new SeasonEvents.OutpostWaking(now, region, s.wakesAt));
            }
            if (!s.awake && now >= s.wakesAt) {
                s.awake = true;
                refillGarrison(s);
                events.add(new SeasonEvents.OutpostAwake(now, s.spot, region));
            }
            if (s.turn != null) {
                SeasonBook.Turn t = s.turn;
                if (t.movedAt <= 0) t.movedAt = now;
                if (!book.inputs.inPlot(s, t.by).isEmpty()) {
                    t.doneMillis += dt;
                    t.movedAt = now;
                }
                if (t.doneMillis >= turnMillis(knobs, t)) events.addAll(complete(state, knobs, s, now));
                else if (now - t.movedAt >= STALL_MILLIS) events.addAll(fade(state, s, now));
            } else if (s.holder != null && dt > 0) {
                hold(state, knobs, s.holder, dt, now);
            }
        }
        for (SeasonBook.Assault a : List.copyOf(book.assaults)) {
            if (!a.opened && a.away && a.homeAt == 0 && book.inputs.online(a.defender) >= knobs.outpostAssaultHomeDefenders) {
                a.homeAt = now;
                long sooner = now + Durations.minutes(knobs.outpostAssaultNoticeMinutes);
                if (sooner < a.opensAt) {
                    long window = a.closesAt - a.opensAt;
                    a.opensAt = sooner;
                    a.closesAt = sooner + window;
                    events.add(new SeasonEvents.AssaultHurried(now, a.id, a.spot, nameOf(book, a.spot), a.attacker, a.defender, a.opensAt));
                }
                book.touched();
            }
            if (!a.opened && now >= a.opensAt) {
                a.opened = true;
                events.add(new SeasonEvents.GateOpened(now, a.id, a.spot, nameOf(book, a.spot), a.attacker, a.defender, a.closesAt));
            }
            if (a.opened && dt > 0) book.standingOn(a.spot).ifPresent(s -> present(book, a, s, dt));
            boolean turning = book.standingOn(a.spot).map(s -> s.turn != null && s.turn.assault == a.id).orElse(false);
            if (now >= a.closesAt && !turning) events.addAll(close(state, knobs, a, now));
        }
        if (WarWeek.on(knobs)) events.addAll(finale(state, knobs, now));
        if (now >= book.nextCountAt) events.addAll(count(state, knobs, now, rng));
        return events;
    }

    // ---- the finale (the war week) ----

    /** Calls the finale, opens it, and rings the bell once its window has closed and no assault is still running. */
    private static List<HistoryEvent> finale(CharterState state, Knobs knobs, long now) {
        SeasonBook book = state.season;
        List<HistoryEvent> events = new ArrayList<>();
        long week = WarWeek.weekOf(knobs, now);
        if (WarWeek.finaleSoon(knobs, now) && book.finaleWarnedWeek != week) {
            book.finaleWarnedWeek = week;
            book.touched();
            events.add(new SeasonEvents.FinaleSoon(now, WarWeek.bellAt(knobs, now)));
        }
        if (WarWeek.finale(knobs, now) && book.finaleStartedWeek != week) {
            book.finaleStartedWeek = week;
            book.finaleMillis.clear();
            book.touched();
            events.add(new SeasonEvents.FinaleStarted(now, WarWeek.bellAt(knobs, now)));
        }
        if (book.finaleStartedWeek != 0 && book.finaleBellWeek != book.finaleStartedWeek && !WarWeek.finale(knobs, now)) {
            boolean overtime = !book.assaults.isEmpty();
            long rang = WarWeek.next(knobs, Math.max(0, now - Durations.DAY), WarWeek.window(knobs.finaleWindow)[1]);
            if (!overtime || now - rang >= BELL_OVERTIME_MILLIS) events.addAll(bell(state, knobs, now));
        }
        return events;
    }

    /**
     * The bell: the finale's places by hours held in the window, points for each outpost held, a purse for each, and
     * earned Renown to the night's top three. Whoever holds an outpost now keeps it, frozen, until the week starts again.
     */
    static List<HistoryEvent> bell(CharterState state, Knobs knobs, long now) {
        SeasonBook book = state.season;
        book.finaleBellWeek = book.finaleStartedWeek;
        Map<OrgId, Integer> night = new LinkedHashMap<>();
        List<Map.Entry<OrgId, Long>> held = new ArrayList<>(book.finaleMillis.entrySet());
        held.removeIf(e -> e.getValue() <= 0);
        held.sort(Comparator.comparingLong(e -> -e.getValue()));
        int place = 0;
        long lastMillis = -1;
        int lastPoints = 0;
        for (int i = 0; i < held.size(); i++) {
            long ms = held.get(i).getValue();
            int points;
            if (ms == lastMillis) points = lastPoints;
            else {
                place = i;
                points = place < knobs.finalePlacePoints.length ? knobs.finalePlacePoints[place] : 0;
            }
            lastMillis = ms;
            lastPoints = points;
            night.merge(held.get(i).getKey(), points, Integer::sum);
        }
        StringBuilder holders = new StringBuilder();
        for (SeasonBook.Standing s : book.standing) {
            if (s.holder == null) continue;
            night.merge(s.holder, Math.max(0, knobs.finaleBellPoints), Integer::sum);
            long purse = Math.max(0, knobs.finaleBellSovereigns) * 64L;
            if (purse > 0 && !(state.payment instanceof charter.api.NoPayment)) state.payment.credit(s.holder.toString(), purse, BELL_REASON);
            if (holders.length() > 0) holders.append(", ");
            holders.append(nameOf(book, s.spot)).append(": ").append(nameOf(state, s.holder));
        }
        List<OrgId> ranked = new ArrayList<>(night.keySet());
        ranked.removeIf(k -> night.get(k) <= 0);
        ranked.sort(Comparator.comparingInt(k -> -night.get(k)));
        StringBuilder standings = new StringBuilder();
        for (int i = 0; i < ranked.size(); i++) {
            OrgId k = ranked.get(i);
            int points = night.get(k);
            SeasonBook.Entry entry = book.entry(k);
            entry.points += points;
            entry.reachedAt = now;
            if (i < 3 && state.org(k).isPresent()) {
                int renown = at(knobs.finaleRenown, i);
                if (renown > 0) book.rewards.earnedRenown(k, renown, "finale_place_" + (i + 1));
            }
            if (standings.length() > 0) standings.append(", ");
            standings.append(nameOf(state, k)).append(" +").append(points);
        }
        book.finaleMillis.clear();
        book.touched();
        return List.of(new SeasonEvents.FinaleBell(now, book.number, standings.length() == 0 ? "nobody held an outpost" : standings.toString(),
                holders.length() == 0 ? "none" : holders.toString(), table(state)));
    }

    /**
     * The holder earns the time: hours for the day's places, and coin by the minute. The coin is paid in one credit for
     * each full hour accrued (and the rest on {@link #payOut}), so the treasury's ledger and the saves are not flooded.
     */
    private static void hold(CharterState state, Knobs knobs, OrgId holder, long dt, long now) {
        if (WarWeek.on(knobs)) {
            // The finale counts its own hours and pays no coin; a frozen outpost earns nothing. The pass covers the
            // minutes just gone, so it is read where they began.
            long from = now - dt;
            if (WarWeek.finale(knobs, from)) {
                state.season.finaleMillis.merge(holder, dt, Long::sum);
                return;
            }
            if (!WarWeek.outpostGame(knobs, from)) return;
        }
        SeasonBook.Day day = state.season.today.computeIfAbsent(holder, k -> new SeasonBook.Day());
        day.heldMillis += dt;
        day.coinDebt += dt * (knobs.outpostHourlySovereigns * 64.0) / Durations.HOUR;
        if (day.coinDebt >= knobs.outpostHourlySovereigns * 64.0 && knobs.outpostHourlySovereigns > 0) payOut(state, holder);
    }

    /** Pays a kingdom the whole Marks its outposts have accrued and not yet been paid. */
    static void payOut(CharterState state, OrgId kingdom) {
        SeasonBook.Day day = state.season.today.get(kingdom);
        if (day == null) return;
        long whole = (long) Math.floor(day.coinDebt + 1e-9);
        if (whole <= 0) return;
        day.coinDebt = Math.max(0, day.coinDebt - whole);
        if (state.payment instanceof charter.api.NoPayment) return;
        state.payment.credit(kingdom.toString(), whole, HOLD_REASON);
        state.season.touched();
    }

    private static void payAll(CharterState state) {
        for (OrgId k : List.copyOf(state.season.today.keySet())) payOut(state, k);
    }

    // ---- the cap ----

    /** What a cap did: refused for a reason, or the events it made (empty when it changed nothing). */
    public record CapResult(Reason refused, List<HistoryEvent> events) {
        static CapResult no(Reason reason) {
            return new CapResult(reason, List.of());
        }
    }

    /** Whether this side may stand in this outpost's plot now: its holders, anyone at a neutral one, an attacker after the gate. */
    public static boolean mayEnter(CharterState state, SeasonBook.Standing s, OrgId side) {
        if (s.holder == null) return true;
        if (side == null) return false;
        if (side.equals(s.holder)) return true;
        return state.season.assaultOn(s.spot).map(a -> a.attacker.equals(side) && a.opened).orElse(false);
    }

    /** The open assault this player is early for: an attacker in the plot before the gate. The host calls it while they stand there. */
    public static void markEarly(CharterState state, SeasonBook.Standing s, PlayerId player, OrgId side) {
        state.season.assaultOn(s.spot).ifPresent(a -> {
            if (!a.opened && a.attacker.equals(side)) a.early.add(player);
        });
    }

    /**
     * A side stood in the ring for the cap time. A neutral flag starts turning for them, or changes hands if another side
     * had it turning. A held flag starts turning only for an assault's attackers once the gate is open; its holders cap
     * it back while it turns.
     */
    public static CapResult cap(CharterState state, Knobs knobs, long now, SeasonBook.Standing s, OrgId side, PlayerId capper) {
        SeasonBook book = state.season;
        if (!book.running) return CapResult.no(SeasonReasons.SHUT);
        if (side == null) return CapResult.no(SeasonReasons.NO_SIDE);
        if (!s.awake) return CapResult.no(SeasonReasons.ASLEEP);
        // Frozen (the war week's rest): only the holders may still snap back a flag left turning.
        if (WarWeek.frozen(knobs, now) && !(side.equals(s.holder) && s.turn != null)) return CapResult.no(SeasonReasons.FROZEN);
        String name = nameOf(book, s.spot);
        String region = book.spot(s.spot).map(p -> region(p.chunk)).orElse("the wilds");
        List<HistoryEvent> events = new ArrayList<>();
        if (s.holder == null) {
            if (s.turn != null && s.turn.by.equals(side)) return new CapResult(null, List.of());
            s.turn = turn(side, null, now, 0);
            events.add(new SeasonEvents.OutpostTurning(now, s.spot, name, region, side, null, capper));
            book.touched();
            return new CapResult(null, events);
        }
        if (side.equals(s.holder)) {
            if (s.turn == null) return new CapResult(null, List.of());
            OrgId attacker = s.turn.by;
            s.turn = null;
            events.add(new SeasonEvents.OutpostSnappedBack(now, s.spot, name, s.holder, attacker, capper));
            book.touched();
            return new CapResult(null, events);
        }
        SeasonBook.Assault a = book.assaultOn(s.spot).orElse(null);
        if (a == null || !a.attacker.equals(side) || !a.opened || now >= a.closesAt) return CapResult.no(SeasonReasons.GATE_SHUT);
        if (a.early.contains(capper)) return CapResult.no(SeasonReasons.EARLY);
        if (s.turn != null) return new CapResult(null, List.of());
        s.turn = turn(side, s.holder, now, a.id);
        if (!a.capped) {
            a.capped = true;
            settleStake(state, a, true);
        }
        events.add(new SeasonEvents.OutpostTurning(now, s.spot, name, region, side, s.holder, capper));
        book.touched();
        return new CapResult(null, events);
    }

    /** How long this turn must run: its own hold for a broken flag, else {@code outpostTurnMinutes}. */
    public static long turnMillis(Knobs knobs, SeasonBook.Turn t) {
        return t.needMillis > 0 ? t.needMillis : Durations.minutes(knobs.outpostTurnMinutes);
    }

    /**
     * A side broke the flag ({@code outpostCaptureByBreak}). A neutral flag is anyone's with a side once it is awake. A
     * held flag never breaks for its holders, and for anyone else only as an attacker whose gate is open and who was not
     * inside before it opened.
     *
     * <p>With {@code seasonBreakHoldSeconds} above 0 the break starts a capture (a turn of that long, counted only while
     * the breakers are in the plot) and the flag hangs grey. A grey flag broken by its holders snaps back; broken by any
     * other side it starts again for them from nothing. At 0 the outpost is the breakers' at once, with the same pay as
     * a finished turn and the breaker counted in the plot.
     */
    public static CapResult breakFlag(CharterState state, Knobs knobs, long now, SeasonBook.Standing s, OrgId side, PlayerId breaker) {
        Reason refused = breakRefusal(state, knobs, now, s, side, breaker);
        if (refused != null) return CapResult.no(refused);
        SeasonBook book = state.season;
        String name = nameOf(book, s.spot);
        String region = book.spot(s.spot).map(p -> region(p.chunk)).orElse("the wilds");
        if (s.turn != null && side.equals(s.holder)) {
            OrgId attacker = s.turn.by;
            s.turn = null;
            book.touched();
            return new CapResult(null, List.of(new SeasonEvents.OutpostSnappedBack(now, s.spot, name, s.holder, attacker, breaker)));
        }
        long assault = 0;
        if (s.holder != null) {
            SeasonBook.Assault a = book.assaultOn(s.spot).orElseThrow();
            a.capped = true;
            assault = a.id;
        }
        s.turn = turn(side, s.holder, now, assault);
        if (knobs.seasonBreakHoldSeconds <= 0) return new CapResult(null, complete(state, knobs, s, now, breaker));
        s.turn.needMillis = knobs.seasonBreakHoldSeconds * 1000L;
        s.turn.byBreak = true;
        book.touched();
        return new CapResult(null, List.of(new SeasonEvents.OutpostFlagBroken(now, s.spot, name, region, side, s.holder, breaker,
                s.turn.needMillis)));
    }

    /** A capture that made no progress for {@link #STALL_MILLIS} gives up: the flag goes back to its holder, or to nobody. */
    private static List<HistoryEvent> fade(CharterState state, SeasonBook.Standing s, long now) {
        SeasonBook book = state.season;
        SeasonBook.Turn t = s.turn;
        s.turn = null;
        // A neutral capture that gave up: the outpost is neutral anew, so its garrison stands full again.
        if (s.holder == null) refillGarrison(s);
        book.touched();
        String region = book.spot(s.spot).map(p -> region(p.chunk)).orElse("the wilds");
        return List.of(new SeasonEvents.OutpostCaptureFaded(now, s.spot, nameOf(book, s.spot), region, t.by, t.from));
    }

    /**
     * Why this side may not break this flag now, or null when it may. Changes nothing, so the host asks it at the first
     * hit of a dig as well as at the break.
     */
    public static Reason breakRefusal(CharterState state, Knobs knobs, long now, SeasonBook.Standing s, OrgId side, PlayerId breaker) {
        SeasonBook book = state.season;
        if (!book.running) return SeasonReasons.SHUT;
        if (!knobs.outpostCaptureByBreak) return SeasonReasons.NO_BREAK;
        if (side == null) return SeasonReasons.NO_SIDE;
        if (WarWeek.frozen(knobs, now) && !(side.equals(s.holder) && s.turn != null)) return SeasonReasons.FROZEN;
        // A grey flag (a capture running): never for the capturers, always for the holders (they snap it back), for anyone
        // at a neutral outpost, and at a held one only through the gate rules below.
        if (s.turn != null) {
            if (side.equals(s.turn.by)) return SeasonReasons.CAPTURING;
            if (side.equals(s.holder) || s.holder == null) return null;
        }
        if (side.equals(s.holder)) return SeasonReasons.OWN_FLAG;
        if (!s.awake) return SeasonReasons.ASLEEP;
        if (s.holder == null) return null;
        SeasonBook.Assault a = book.assaultOn(s.spot).orElse(null);
        if (a == null || !a.attacker.equals(side) || !a.opened || now >= a.closesAt) return SeasonReasons.GATE_SHUT;
        if (a.early.contains(breaker)) return SeasonReasons.EARLY;
        return null;
    }

    private static SeasonBook.Turn turn(OrgId by, OrgId from, long now, long assault) {
        SeasonBook.Turn t = new SeasonBook.Turn();
        t.by = by;
        t.from = from;
        t.startedAt = now;
        t.movedAt = now;
        t.assault = assault;
        return t;
    }

    /** The flag finished turning: the outpost is the capturers', and those of them in the plot are paid Valor. */
    private static List<HistoryEvent> complete(CharterState state, Knobs knobs, SeasonBook.Standing s, long now) {
        return complete(state, knobs, s, now, null);
    }

    /** As {@link #complete}, with {@code capper} (who broke the flag) counted among the capturers in the plot. */
    private static List<HistoryEvent> complete(CharterState state, Knobs knobs, SeasonBook.Standing s, long now, PlayerId capper) {
        SeasonBook book = state.season;
        SeasonBook.Turn t = s.turn;
        List<HistoryEvent> events = new ArrayList<>();
        boolean counted = t.from == null || (t.startedAt - s.holderSince >= Durations.minutes(knobs.outpostCapMinHeldMinutes)
                && s.captures.stream().noneMatch(c -> c.by().equals(t.by) && t.from.equals(c.from())
                        && now - c.at() < Durations.hours(knobs.outpostRetakeLockHours)));
        boolean crate = t.from == null && !s.crateGiven;
        if (crate) s.crateGiven = true;
        s.captures.add(new SeasonBook.Capture(t.by, t.from, now));
        if (t.from != null) payOut(state, t.from);
        s.holder = t.by;
        s.holderSince = now;
        s.turn = null;
        LinkedHashSet<PlayerId> inPlot = new LinkedHashSet<>(book.inputs.inPlot(s, t.by));
        if (capper != null) inPlot.add(capper);
        List<PlayerId> players = new ArrayList<>(inPlot);
        String name = nameOf(book, s.spot);
        String region = book.spot(s.spot).map(p -> region(p.chunk)).orElse("the wilds");
        events.add(new SeasonEvents.OutpostTaken(now, s.spot, name, region, t.by, t.from, List.copyOf(players), counted, crate));
        if (counted) {
            SeasonBook.Entry entry = book.entry(t.by);
            entry.caps++;
            int base = t.from != null || underdog(state, knobs, t.by) ? knobs.outpostCapValor : knobs.outpostCapValor / 2;
            long today = now / Durations.DAY;
            if (book.valorDay != today) {
                book.valorDay = today;
                book.valorToday.clear();
            }
            for (PlayerId p : players) {
                book.playerCaps.merge(p, 1, Integer::sum);
                int room = Math.max(0, knobs.outpostCapValorDaily - book.valorToday.getOrDefault(p, 0));
                int pay = Math.min(base, room);
                if (pay <= 0) continue;
                book.valorToday.merge(p, pay, Integer::sum);
                book.rewards.valor(p, pay, VALOR_CAP_SOURCE);
                events.add(new SeasonEvents.CapValorPaid(now, p, t.by, pay));
            }
            // Mercenaries on an outpost contract with the capturers are paid from its escrow for being there.
            events.addAll(charter.guild.Guild.outpostCap(state, knobs, t.by, players, now));
        }
        if (t.assault != 0) book.assaults.stream().filter(a -> a.id == t.assault).findFirst().ifPresent(a -> {
            a.taken = true;
            book.hornsToday.computeIfPresent(a.attacker, (k, v) -> v <= 1 ? null : v - 1);
            events.addAll(close(state, knobs, a, now));
        });
        book.touched();
        return events;
    }

    /** Whether this kingdom is one of the {@code seasonUnderdogs} at the bottom of the table, with more kingdoms than that playing. */
    public static boolean underdog(CharterState state, Knobs knobs, OrgId kingdom) {
        List<OrgId> all = kingdoms(state);
        if (all.size() <= knobs.seasonUnderdogs) return false;
        List<OrgId> ranked = ranked(state, all);
        int at = ranked.indexOf(kingdom);
        return at >= 0 && at >= ranked.size() - knobs.seasonUnderdogs;
    }

    /** Kingdoms best first: points, then counted caps, then whoever reached their points first. */
    static List<OrgId> ranked(CharterState state, List<OrgId> kingdoms) {
        SeasonBook book = state.season;
        List<OrgId> out = new ArrayList<>(kingdoms);
        out.sort(Comparator.<OrgId>comparingLong(k -> -entryOrZero(book, k).points)
                .thenComparingLong(k -> -entryOrZero(book, k).caps)
                .thenComparingLong(k -> entryOrZero(book, k).points > 0 ? entryOrZero(book, k).reachedAt : Long.MAX_VALUE));
        return out;
    }

    private static SeasonBook.Entry entryOrZero(SeasonBook book, OrgId k) {
        SeasonBook.Entry e = book.table.get(k);
        return e == null ? new SeasonBook.Entry() : e;
    }

    // ---- assaults ----

    /** The window closed (or the turn it opened finished): the stake is settled and nobody may horn here for a while. */
    private static List<HistoryEvent> close(CharterState state, Knobs knobs, SeasonBook.Assault a, long now) {
        return close(state, knobs, a, now, false);
    }

    /**
     * As {@link #close}; {@code voided} for an assault cut short by the reshuffle or the season's end, which nobody won.
     * Either way the turnout is paid: the attackers won if they took the outpost, else the defenders.
     */
    private static List<HistoryEvent> close(CharterState state, Knobs knobs, SeasonBook.Assault a, long now, boolean voided) {
        SeasonBook book = state.season;
        if (!book.assaults.remove(a)) return List.of();
        payTurnout(state, knobs, a, now, voided);
        settleStake(state, a, a.capped);
        int lock = WarWeek.on(knobs) && WarWeek.finale(knobs, now) ? knobs.finaleHornLockMinutes : knobs.outpostHornLockMinutes;
        book.standingOn(a.spot).ifPresent(s -> s.hornLockUntil = now + Durations.minutes(lock));
        book.touched();
        return List.of(new SeasonEvents.AssaultClosed(now, a.id, a.spot, nameOf(book, a.spot), a.attacker, a.defender, a.capped));
    }

    /** Players of either side standing in the plot of an open assault: their time counts toward the turnout. */
    private static void present(SeasonBook book, SeasonBook.Assault a, SeasonBook.Standing s, long dt) {
        for (OrgId side : List.of(a.attacker, a.defender)) {
            for (PlayerId p : book.inputs.inPlot(s, side)) {
                OrgId was = a.presentSide.get(p);
                if (was != null && !was.equals(side)) continue;
                a.presentSide.put(p, side);
                a.presentMillis.merge(p, dt, Long::sum);
            }
        }
        book.touched();
    }

    /** Pay the Turnout for an assault: everyone who stood in the plot long enough, the winners more. */
    static Turnout.Paid payTurnout(CharterState state, Knobs knobs, SeasonBook.Assault a, long now, boolean voided) {
        long need = Durations.seconds(Math.max(0, knobs.turnoutMinSeconds));
        Map<PlayerId, OrgId> fought = new LinkedHashMap<>();
        for (Map.Entry<PlayerId, Long> e : a.presentMillis.entrySet()) {
            OrgId side = a.presentSide.get(e.getKey());
            if (side != null && e.getValue() >= need) fought.put(e.getKey(), side);
        }
        OrgId winner = voided ? null : a.taken ? a.attacker : a.defender;
        return Turnout.pay(state, knobs, now, fought, winner, knobs.assaultValorFought, knobs.assaultValorWon, Turnout.RENOWN_ASSAULT);
    }

    /** The stake goes back to the blower on a cap (their kingdom's treasury if their wallet refuses), else to the defenders. */
    private static void settleStake(CharterState state, SeasonBook.Assault a, boolean back) {
        if (a.stakeMarks <= 0) return;
        long marks = a.stakeMarks;
        a.stakeMarks = 0;
        if (back) {
            if (!state.payment.creditPlayer(a.blower.value(), marks, STAKE_BACK_REASON)) state.payment.credit(a.attacker.toString(), marks, STAKE_BACK_REASON);
        } else {
            state.payment.credit(a.defender.toString(), marks, STAKE_FORFEIT_REASON);
        }
        state.season.touched();
    }

    private static List<HistoryEvent> closeAll(CharterState state, Knobs knobs, long now) {
        List<HistoryEvent> events = new ArrayList<>();
        for (SeasonBook.Assault a : List.copyOf(state.season.assaults)) events.addAll(close(state, knobs, a, now, true));
        return events;
    }

    // ---- the count and the season's end ----

    /** The day's places by hours held, then the reshuffle; on or after the season's end, the prizes instead. */
    public static List<HistoryEvent> count(CharterState state, Knobs knobs, long now, Random rng) {
        SeasonBook book = state.season;
        List<HistoryEvent> events = new ArrayList<>();
        payAll(state);
        book.hornsToday.clear();
        long at = book.nextCountAt > 0 ? book.nextCountAt : now;
        if (WarWeek.on(knobs) && !WarWeek.scoringCount(knobs, at)) {
            // A count outside the outpost game: nothing was held for hours, so nothing is told. Monday's reshuffles.
            book.nextCountAt = nextCount(now, knobs);
            if (now >= book.endsAt) {
                events.addAll(end(state, knobs, now));
                return events;
            }
            book.today.clear();
            if (knobs.seasonDailyNeutral && WarWeek.reshuffleCount(knobs, at)) events.addAll(reshuffle(state, knobs, now, rng));
            book.touched();
            return events;
        }
        List<Map.Entry<OrgId, SeasonBook.Day>> days = new ArrayList<>(book.today.entrySet());
        days.removeIf(e -> e.getValue().heldMillis <= 0);
        days.sort(Comparator.comparingLong(e -> -e.getValue().heldMillis));
        StringBuilder standings = new StringBuilder();
        int place = 0;
        long lastMillis = -1;
        int lastPoints = 0;
        for (int i = 0; i < days.size(); i++) {
            var e = days.get(i);
            long ms = e.getValue().heldMillis;
            int points;
            if (ms == lastMillis) points = lastPoints;
            else {
                place = i;
                points = place < knobs.seasonPlacePoints.length ? knobs.seasonPlacePoints[place] : 0;
            }
            lastMillis = ms;
            lastPoints = points;
            SeasonBook.Entry entry = book.entry(e.getKey());
            entry.points += points;
            if (points > 0) entry.reachedAt = now;
            if (standings.length() > 0) standings.append(", ");
            standings.append(nameOf(state, e.getKey())).append(' ').append(hours(ms)).append(" (+").append(points).append(')');
        }
        if (standings.length() == 0) standings.append("nobody held an outpost");
        events.add(new SeasonEvents.DayCounted(now, book.number, book.day, standings.toString(), table(state)));
        book.nextCountAt = nextCount(now, knobs);
        if (now >= book.endsAt) {
            events.addAll(end(state, knobs, now));
            return events;
        }
        book.day++;
        if (knobs.seasonDailyNeutral && (!WarWeek.on(knobs) || WarWeek.reshuffleCount(knobs, at))) {
            events.addAll(reshuffle(state, knobs, now, rng));
        } else {
            // Every outpost stays where it stands, with its holder: only the day's tally starts again.
            book.today.clear();
            book.touched();
        }
        return events;
    }

    private static String hours(long ms) {
        double h = ms / (double) Durations.HOUR;
        return h >= 10 ? Math.round(h) + "h" : String.format(java.util.Locale.ROOT, "%.1fh", h);
    }

    /** The season table in words, best first: "Everdelle 21, Azrak 18". */
    public static String table(CharterState state) {
        return table(state, null);
    }

    /** The table, with each kingdom's war effort "(war effort 4 of 6)" when it has any. */
    public static String table(CharterState state, Knobs knobs) {
        List<OrgId> ranked = ranked(state, new ArrayList<>(state.season.table.keySet()));
        StringBuilder out = new StringBuilder();
        for (OrgId k : ranked) {
            if (out.length() > 0) out.append(", ");
            SeasonBook.Entry e = state.season.table.get(k);
            out.append(nameOf(state, k)).append(' ').append(e.points);
            if (e.effort > 0) out.append(" (war effort ").append(e.effort).append(knobs == null ? "" : " of " + knobs.seasonEffortPointsCap).append(')');
        }
        return out.length() == 0 ? "no points yet" : out.toString();
    }

    /**
     * War effort (owner, 2026-11-12): season points for a kingdom, run by Charter Currency when it fills a Kingdom
     * Order. Returns the points added: 0 with no season running, a kingdom that is not one, or the cap reached.
     */
    public static int addEffort(CharterState state, Knobs knobs, long now, OrgId kingdom, int points, String source, List<HistoryEvent> events) {
        SeasonBook book = state.season;
        if (!knobs.seasonEnabled || !book.running || kingdom == null || points <= 0) return 0;
        if (!kingdoms(state).contains(state.root(kingdom))) return 0;
        SeasonBook.Entry entry = book.entry(state.root(kingdom));
        int add = Math.min(points, Math.max(0, knobs.seasonEffortPointsCap - entry.effort));
        if (add <= 0) return 0;
        entry.effort += add;
        entry.points += add;
        entry.reachedAt = now;
        book.touched();
        events.add(new SeasonEvents.EffortPoints(now, state.root(kingdom), add, source));
        return add;
    }

    /** Ends the season: the outposts come down and the top three are paid. */
    public static List<HistoryEvent> end(CharterState state, Knobs knobs, long now) {
        SeasonBook book = state.season;
        List<HistoryEvent> events = new ArrayList<>();
        payAll(state);
        events.addAll(closeAll(state, knobs, now));
        events.addAll(clearStanding(state, knobs, now));
        List<OrgId> ranked = ranked(state, new ArrayList<>(book.table.keySet()));
        ranked.removeIf(k -> book.table.get(k).points <= 0 || state.org(k).isEmpty());
        for (int place = 0; place < ranked.size() && place < 3; place++) {
            OrgId k = ranked.get(place);
            int renown = at(knobs.seasonRenown, place);
            if (renown > 0) book.rewards.renown(k, renown, "season_place_" + (place + 1));
            long coin = at(knobs.seasonCoinSovereigns, place) * 64L;
            if (coin > 0 && !(state.payment instanceof charter.api.NoPayment)) state.payment.credit(k.toString(), coin, PRIZE_REASON);
            int valor = at(knobs.seasonMemberValor, place);
            if (valor > 0) {
                for (Map.Entry<PlayerId, Integer> e : book.playerCaps.entrySet()) {
                    if (e.getValue() < knobs.seasonMemberMinCaps) continue;
                    // Members only: a mercenary was paid by their contract, and the prize is the kingdom's.
                    if (!k.equals(kingdomOf(state, e.getKey()))) continue;
                    book.rewards.valor(e.getKey(), valor, VALOR_PLACE_SOURCE + (place + 1));
                }
            }
        }
        crown(state, ranked.isEmpty() ? null : ranked.get(0));
        if (knobs.crownMaceEnabled) events.addAll(charter.season.crown.CrownMaces.seasonWon(state, ranked.isEmpty() ? null : ranked.get(0), book.number, now));
        events.add(new SeasonEvents.SeasonEnded(now, book.number, ranked.size() > 0 ? ranked.get(0) : null,
                ranked.size() > 1 ? ranked.get(1) : null, ranked.size() > 2 ? ranked.get(2) : null, table(state)));
        book.running = false;
        book.touched();
        return events;
    }

    /** The winner's members at the end carry the title; a season with no winner leaves no champion. */
    private static void crown(CharterState state, OrgId winner) {
        SeasonBook book = state.season;
        book.champions.clear();
        book.champion = winner;
        book.championSeason = winner == null ? 0 : book.number;
        if (winner == null) return;
        for (Organization org : state.orgs()) {
            if (!state.root(org.id).equals(winner)) continue;
            for (var m : state.members(org.id)) book.champions.add(m.player());
        }
    }

    /**
     * Staff take the title away (owner, 2026-11-20: "remove/ invalidate the Champion next to everdelle. we were just
     * testing"): no kingdom is champion and nobody carries the title, as after a season with no winner. Nothing else in
     * the season changes. Returns the kingdom that held it, or null when none did.
     */
    public static OrgId clearChampion(CharterState state) {
        SeasonBook book = state.season;
        OrgId was = book.champion;
        if (was == null && book.champions.isEmpty()) return null;
        book.champion = null;
        book.championSeason = 0;
        book.champions.clear();
        book.touched();
        return was;
    }

    /** Whether this player carries the season title: a member of the last winner when it won, and still one of it. */
    public static boolean champion(CharterState state, PlayerId player) {
        SeasonBook book = state.season;
        return book.champion != null && book.champions.contains(player) && book.champion.equals(kingdomOf(state, player));
    }

    private static int at(int[] values, int i) {
        return values == null || i >= values.length ? 0 : values[i];
    }

    // ---- names ----

    static String nameOf(SeasonBook book, long spot) {
        return book.spot(spot).map(s -> s.name).orElse("an outpost");
    }

    static String nameOf(CharterState state, OrgId org) {
        return state.orgIncludingDissolved(org).map(Organization::name).orElse("a kingdom");
    }

    /** The season's winner so far, or null. For the title and the banner at spawn. */
    public static OrgId leader(CharterState state) {
        List<OrgId> ranked = ranked(state, new ArrayList<>(state.season.table.keySet()));
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    /** Players of a side who stand in a set, for hosts that only know positions. */
    public static Set<PlayerId> ofSide(CharterState state, Iterable<PlayerId> players, OrgId side) {
        Set<PlayerId> out = new LinkedHashSet<>();
        for (PlayerId p : players) if (side != null && side.equals(sideOf(state, p))) out.add(p);
        return out;
    }
}
