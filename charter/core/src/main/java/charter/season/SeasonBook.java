package charter.season;

import charter.id.ChunkKey;
import charter.id.CoreId;
import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The outpost season's side of the state (docs/2026-11-08-outpost-season-design.md, build spec): the operators' spots,
 * the outposts standing today, open assaults, the day's hours and the season table. Saved as its own block, so an old
 * save reads as an empty book with no season running. Times are wall time. Insertion ordered collections only
 * (INVARIANTS 21). The rules live in {@link Seasons}.
 */
public final class SeasonBook {

    /** A place an outpost may stand. Its id never changes, so history and the pool survive every capture. */
    public static final class Spot {
        public long id;
        public ChunkKey chunk;
        public String name;
        /** True when the flag stands on the block the operator stood on ({@code x, y, z}); false for the chunk's middle. */
        public boolean stood;
        public int x;
        public int y;
        public int z;
    }

    /** A capture of an outpost: who took it from whom, and when. Null {@code from} is a neutral cap. */
    public record Capture(OrgId by, OrgId from, long at) {
    }

    /** A flag turning: the side that capped it, from whom (null for neutral), and how long it has turned. */
    public static final class Turn {
        public OrgId by;
        public OrgId from;
        public long startedAt;
        public long doneMillis;
        /** The assault this turn belongs to, 0 for a neutral cap. */
        public long assault;
        /** How long it must turn; 0 (a turn from the ring, or an old save) is {@code outpostTurnMinutes}. */
        public long needMillis;
        /** True when a broken flag started it ({@code seasonBreakHoldSeconds}): the flag hangs grey while it runs. */
        public boolean byBreak;
        /** Wall time it last moved on; 0 (an old save) starts that clock at the next pass. */
        public long movedAt;
    }

    /** An outpost standing on a spot today. Its core is owned by the season's wilds faction; {@link #holder} is who holds it. */
    public static final class Standing {
        public long spot;
        public CoreId core;
        /** The kingdom holding it, or null while neutral. */
        public OrgId holder;
        public long holderSince;
        /** Wall time the garrison wakes; before that the outpost cannot be capped. */
        public long wakesAt;
        public boolean warned;
        public boolean awake;
        /** Null when the flag is not turning. */
        public Turn turn;
        /** Nobody may horn it before this. */
        public long hornLockUntil;
        /** Whether today's neutral cap crate was given. */
        public boolean crateGiven;
        /**
         * Garrison guards killed since the outpost last went neutral: it has {@code seasonGarrisonTotal} less this left. A
         * count up, so an old save (no field, 0) reads as a full garrison and a changed knob applies at once.
         */
        public int garrisonKilled;
        public List<Capture> captures = new ArrayList<>();
        /** Set by the host once the flag platform is built: where the flag stands, and the blocks the build replaced. */
        public boolean stamped;
        public int flagX;
        public int flagY;
        public int flagZ;
        public charter.npc.NpcBook.Snapshot snapshot;
    }

    /** Ground to put back after an outpost came down; the host restores it and clears the list. */
    public static final class Restore {
        public String dimension;
        public long spot;
        public charter.id.CoreId core;
        public charter.npc.NpcBook.Snapshot snapshot;
        public int flagX;
        public int flagY;
        public int flagZ;
    }

    /** A player's Discord alerts for horns on their kingdom: opt in, quiet hours (UTC, -1 for none), and the last one sent. */
    public static final class Alerts {
        public boolean on;
        public int quietFrom = -1;
        public int quietTo = -1;
        public long lastSent;
    }

    /** A horn blown on a held outpost. The gate opens for the attacker at {@code opensAt} and closes at {@code closesAt}. */
    public static final class Assault {
        public long id;
        public long spot;
        public OrgId attacker;
        public OrgId defender;
        public PlayerId blower;
        /** Marks staked at the horn; 0 once settled or when no payment provider was installed. */
        public long stakeMarks;
        public long hornAt;
        public long opensAt;
        public long closesAt;
        public boolean opened;
        /** Blown with fewer than {@code outpostAssaultHomeDefenders} defenders online: the long notice. */
        public boolean away;
        /** When enough defenders came online during a long notice, 0 until then: the gate opens a short notice after. */
        public long homeAt;
        /** True once the attackers capped the ring at least once: the stake is theirs again. */
        public boolean capped;
        /** Attackers who were inside the plot before the gate opened: they may not cap in this assault. */
        public Set<PlayerId> early = new LinkedHashSet<>();
        /** True once the attackers took the outpost in this assault: they won it. */
        public boolean taken;
        /** Pay the Turnout: milliseconds each player stood in the plot since the gate opened, and the side they stood for. */
        public Map<PlayerId, Long> presentMillis = new LinkedHashMap<>();
        public Map<PlayerId, OrgId> presentSide = new LinkedHashMap<>();
    }

    /** The day's tally for one kingdom: milliseconds held, and Marks accrued but not yet paid. */
    public static final class Day {
        public long heldMillis;
        public double coinDebt;
    }

    /** A season's standing for one kingdom. */
    public static final class Entry {
        public long points;
        public long caps;
        /** Season points from war effort ({@code charter admin season effort}), counted in {@link #points} too. */
        public int effort;
        /** Wall time the points last rose, for the tie break. */
        public long reachedAt;
    }

    /**
     * The War Table at spawn: a block plate mapping the spot pool's area, with a banner per held outpost. Built and
     * cleared by an operator; it outlives every season. Cell (i, j) shows the world at centre + (i, j) * scale.
     */
    public static final class WarTable {
        public String dimension;
        /** The block under the plate's middle cell. */
        public int x;
        public int y;
        public int z;
        /** World blocks per cell. */
        public int scale;
        /** Cells each side of the middle: the plate is 2 * half + 1 cells wide. */
        public int half;
        /** The world spot the middle cell shows. */
        public int centreX;
        public int centreZ;
        /** What the plate replaced, put back by a clear. */
        public charter.npc.NpcBook.Snapshot snapshot;
        /** The banners standing now. */
        public List<Mark> marks = new ArrayList<>();
    }

    /** One banner on the War Table: its cell and its dye name. */
    public record Mark(int i, int j, String dye) {
    }

    /**
     * A Crown Mace, one minted for each won season (owner, 2026-11-09; rules in {@link charter.season.crown.CrownMaces}).
     * Only the copy whose custom data carries this mace's {@code mark} is the real one; every hand over, recall, stash
     * and death bumps it, so any other copy, wherever it turns up, is stale and is taken away.
     */
    public static final class CrownMace {
        public int season;
        public OrgId kingdom;
        /** Who carries it: the ruler at first, then whoever the ruler hands it to. Null while the kingdom has no ruler. */
        public PlayerId holder;
        public int mark;
        /** The holder put it away (the command or the book): it is in no inventory until they take it out. */
        public boolean stashed;
        /** The holder is due a fresh copy the next time the server sees them. */
        public boolean owed;
        /** An old season's mace, or one whose kingdom fell: a plain trophy, free to go anywhere. */
        public boolean retired;
    }

    /** Every Crown Mace minted, oldest first. At most one is not retired. */
    public final List<CrownMace> maces = new ArrayList<>();

    /**
     * The war hour (owner, 2026-11-09): an operator starts it, kingdoms meet on one marked field and fight; kills are
     * counted per kingdom and the most wins glory and Valor. Rules in {@link charter.season.battle.Battles}.
     */
    public static final class Battle {
        /** The field: a circle of {@code radius} blocks round x, z in this dimension. Null dimension: no field set. */
        public String dimension;
        public int x;
        public int z;
        public int radius;
        /** Where each kingdom arrives by /battle. Kingdoms are dealt to them in the order they first join. */
        public final List<Camp> camps = new ArrayList<>();
        public boolean running;
        public int number;
        public long startedAt;
        public long endsAt;
        public final Map<OrgId, Integer> sides = new LinkedHashMap<>();
        public final Map<OrgId, Integer> kills = new LinkedHashMap<>();
        public final Map<PlayerId, Integer> playerKills = new LinkedHashMap<>();
        /** Members seen on the field while it ran, with their kingdom: they are paid for turning up. */
        public final Map<PlayerId, OrgId> fought = new LinkedHashMap<>();
    }

    public record Camp(int x, int y, int z) {
    }

    public Battle battle = new Battle();

    /** Null until an operator sets a War Table. */
    public WarTable warTable;

    public boolean running;
    public int number;
    public long startedAt;
    public long endsAt;
    /** Wall time of the next daily count. */
    public long nextCountAt;
    public long lastPassAt;
    /** The NPC faction that owns every outpost plot; the holder is kept apart, in {@link Standing#holder}. */
    public OrgId wilds;

    public final List<Spot> spots = new ArrayList<>();
    public long nextSpotId = 1;
    public final List<Standing> standing = new ArrayList<>();
    /** Spots used by the last reshuffle: the next one avoids them. */
    public final List<Long> lastSpots = new ArrayList<>();
    public final List<Assault> assaults = new ArrayList<>();
    public long nextAssaultId = 1;
    public final Map<OrgId, Day> today = new LinkedHashMap<>();
    public final Map<OrgId, Entry> table = new LinkedHashMap<>();
    /** Counted caps per player this season, for the member Valor. */
    public final Map<PlayerId, Integer> playerCaps = new LinkedHashMap<>();
    /** Cap Valor paid per player on {@link #valorDay}. */
    public final Map<PlayerId, Integer> valorToday = new LinkedHashMap<>();
    public final List<Restore> restores = new ArrayList<>();
    public final Map<PlayerId, Alerts> alerts = new LinkedHashMap<>();
    public long valorDay;
    public int day;
    /**
     * A Saturday beef war (owner, 2026-11-10): two kingdoms, one fight on the war hour field, last kingdom standing.
     * {@code stage} is asked (waiting for the defender), set (accepted), muster, fight or done.
     */
    public static final class Beef {
        public long id;
        public OrgId attacker;
        public OrgId defender;
        public long declaredAt;
        /** Wall time the fight starts; the muster opens {@code beefMusterMinutes} before. */
        public long slotAt;
        /** Wall time by which the defender must answer, or it counts as backing down. */
        public long answerBy;
        public String stage = "asked";
        /** Marks each side stakes, and what is held now in escrow from each. */
        public long stakeMarks;
        public long heldAttacker;
        public long heldDefender;
        /** Everyone who mustered, and their side. */
        public final Map<PlayerId, OrgId> fighters = new LinkedHashMap<>();
        /** Fighters who died, left the field or logged out once the fight began. */
        public final Set<PlayerId> out = new LinkedHashSet<>();
        public final Set<Integer> warned = new LinkedHashSet<>();
        public OrgId winner;
        /** won, draw, forfeit, void, backed_down or ended (stopped by staff). */
        public String result;
        /** Started by staff ({@code /charter admin battle beef}): runs any day, with or without the war week, and leaves no truce. */
        public boolean admin;
        /** A staff beef war's allied kingdom for each side, or null: its members fight as that side (throne challenges). */
        public OrgId allyAttacker;
        public OrgId allyDefender;
    }

    /**
     * A throne challenge (owner, 2026-11-11): a rebel kingdom split from a kingdom to take its throne, settled by a
     * staff beef war. While it runs, every member of the rebels is under the item lock (Thrones).
     */
    public static final class Throne {
        public OrgId kingdom;
        public OrgId rebels;
        public long startedAt;
        /** 0 while it runs. */
        public long endedAt;
        /** Why it ended: staff, or the beef war's result (won, forfeit, draw, void). */
        public String endedBy;
        /** Everyone put under the lock while it ran, members or not since. */
        public final Set<PlayerId> locked = new LinkedHashSet<>();
        /**
         * Containers a locked player placed while it ran ("dimension x y z"): the only ones, with unopened loot
         * chests, a locked player may open or break (owner, 2026-11-11). Older ones stay shut even on their own land.
         */
        public final Set<String> placed = new LinkedHashSet<>();
        /**
         * Who may fight its beef war (the war roster, owner 2026-11-12): taken when it starts, from both sides' members
         * with the roster's days in the kingdom, the rebels counted by their time in it before the split. Empty with
         * {@code rosterTaken} false on a challenge started before the rule, which then uses the plain roster.
         */
        public final Set<PlayerId> roster = new LinkedHashSet<>();
        public boolean rosterTaken;
    }

    public final List<Throne> thrones = new ArrayList<>();

    /** King of the Hill: one flag, its own clock, apart from the season ({@link charter.season.hill.Hill}). */
    public charter.season.hill.HillBook hill = new charter.season.hill.HillBook();
    /** Juggernaut: one title passed by kills, its own clock, apart from the season ({@link charter.season.juggernaut.Juggernaut}). */
    public charter.season.juggernaut.JuggernautBook juggernaut = new charter.season.juggernaut.JuggernautBook();

    /** Horns each kingdom has blown since the last daily count ({@code outpostHornsPerDay}). */
    public final Map<OrgId, Integer> hornsToday = new LinkedHashMap<>();

    /** Staff exceptions to the war roster: allowed fight whatever their days, denied never fight. */
    public final Set<PlayerId> rosterAllow = new LinkedHashSet<>();
    public final Set<PlayerId> rosterDeny = new LinkedHashSet<>();

    /** No beef between these two kingdoms until {@code until} (wall time). */
    public static final class BeefTruce {
        public OrgId a;
        public OrgId b;
        public long until;
    }

    public final List<Beef> beefs = new ArrayList<>();
    public long nextBeefId = 1;
    public final List<BeefTruce> beefTruces = new ArrayList<>();
    /** The last beef's winner holds the War Drum node until {@code drumUntil} (wall time). */
    public OrgId drumWinner;
    public long drumUntil;

    /** The war week's finale: hours each kingdom has held in tonight's window, and which week each step last ran for. */
    public final Map<OrgId, Long> finaleMillis = new LinkedHashMap<>();
    public long finaleWarnedWeek;
    public long finaleStartedWeek;
    public long finaleBellWeek;
    /**
     * The kingdom that won the last season with a winner, its season number, and the members it had when it won: they
     * carry the title, and its banner stands at spawn, until the next season ends. Null when none has.
     */
    public OrgId champion;
    public int championSeason;
    public final Set<PlayerId> champions = new LinkedHashSet<>();
    /** Where the champion's banner stands, set by an operator; null until one is. */
    public BannerSpot bannerSpot;
    /** The kingdom whose banner the host last stood there, so it knows when to change it. Null when none stands. */
    public OrgId bannerShown;

    /** A block position at spawn for the champion's banner. */
    public record BannerSpot(String dimension, int x, int y, int z) {
    }

    /** Never saved: set by any change that holds or moves coin, so the host saves at once. */
    private transient boolean dirty;
    /** Never saved: the host installs these at server start. */
    public transient SeasonRewards rewards = SeasonRewards.NONE;
    public transient SeasonInputs inputs = SeasonInputs.NONE;

    public void touched() {
        dirty = true;
    }

    public boolean takeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    public Optional<Spot> spot(long id) {
        return spots.stream().filter(s -> s.id == id).findFirst();
    }

    public Optional<Standing> standingOn(long spot) {
        return standing.stream().filter(s -> s.spot == spot).findFirst();
    }

    public Optional<Standing> standingFor(CoreId core) {
        return core == null ? Optional.empty() : standing.stream().filter(s -> core.equals(s.core)).findFirst();
    }

    public Optional<Assault> assaultOn(long spot) {
        return assaults.stream().filter(a -> a.spot == spot).findFirst();
    }

    public Optional<Assault> assaultAgainst(OrgId defender) {
        return assaults.stream().filter(a -> a.defender.equals(defender)).findFirst();
    }

    public Entry entry(OrgId kingdom) {
        return table.computeIfAbsent(kingdom, k -> new Entry());
    }

    /**
     * Whether a horn's Discord alert goes to this player now: they opted in, it is not their quiet hours, and none was
     * sent in the last half hour. Sending is the caller's; this records it.
     */
    public boolean alertNow(PlayerId player, long now) {
        Alerts a = alerts.get(player);
        if (a == null || !a.on) return false;
        if (now - a.lastSent < 30L * 60_000) return false;
        if (a.quietFrom >= 0 && a.quietTo >= 0) {
            int hour = (int) ((now / 3_600_000L) % 24);
            boolean quiet = a.quietFrom <= a.quietTo ? hour >= a.quietFrom && hour < a.quietTo : hour >= a.quietFrom || hour < a.quietTo;
            if (quiet) return false;
        }
        a.lastSent = now;
        return true;
    }

    /** Marks held by open assaults: every stake not yet settled. */
    public long held() {
        return assaults.stream().mapToLong(a -> a.stakeMarks).sum();
    }
}
