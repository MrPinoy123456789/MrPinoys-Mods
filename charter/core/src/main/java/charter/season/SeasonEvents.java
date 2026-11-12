package charter.season;

import charter.history.HistoryEvent;
import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.List;

/**
 * History events of the outpost season. Nothing here says where a neutral outpost stands: a waking or a neutral cap
 * names only its region ({@code region}, "the north"), so outposts stay hidden until a kingdom holds one.
 */
public final class SeasonEvents {

    private SeasonEvents() {
    }

    public record SeasonStarted(long at, int season, long endsAt, int spots, int converted) implements HistoryEvent {
    }

    /** Enough defenders came online during a long notice: the gate now opens at {@code opensAt}. */
    public record AssaultHurried(long at, long assault, long spot, String name, OrgId attacker, OrgId defender, long opensAt) implements HistoryEvent {
    }

    /** War effort (Kingdom Orders): season points for a kingdom from {@code source}. */
    public record EffortPoints(long at, OrgId kingdom, int points, String source) implements HistoryEvent {
    }

    /** The outposts moved: the day's count is done and every one stands neutral somewhere new. */
    public record Reshuffled(long at, int season, int day, int outposts) implements HistoryEvent {
    }

    /** The Herald's warning: an outpost wakes soon somewhere in {@code region}. */
    public record OutpostWaking(long at, String region, long wakesAt) implements HistoryEvent {
    }

    public record OutpostAwake(long at, long spot, String region) implements HistoryEvent {
    }

    /** A side capped the flag and it is turning. {@code from} is the holder, null for a neutral outpost. */
    public record OutpostTurning(long at, long spot, String name, String region, OrgId by, OrgId from, PlayerId capper) implements HistoryEvent {
    }

    /**
     * A side broke the flag and must now hold the outpost ({@code seasonBreakHoldSeconds}); it hangs grey until then.
     * {@code from} is the holder, null for a neutral outpost. Also when another side breaks a grey flag and starts again.
     */
    public record OutpostFlagBroken(long at, long spot, String name, String region, OrgId by, OrgId from, PlayerId breaker,
            long holdMillis) implements HistoryEvent {
    }

    /** A capture made no progress for {@link Seasons#STALL_MILLIS} and gave up. {@code from} is the holder, who keeps it. */
    public record OutpostCaptureFaded(long at, long spot, String name, String region, OrgId by, OrgId from) implements HistoryEvent {
    }

    /** The holders capped their flag back while it turned. */
    public record OutpostSnappedBack(long at, long spot, String name, OrgId holder, OrgId attacker, PlayerId capper) implements HistoryEvent {
    }

    /** The flag finished turning. {@code crate} says the neutral cap crate is due at the flag. */
    public record OutpostTaken(long at, long spot, String name, String region, OrgId by, OrgId from, List<PlayerId> players,
            boolean counted, boolean crate) implements HistoryEvent {
    }

    /** A horn was blown on a held outpost; the gate opens for the attackers at {@code opensAt}. */
    public record OutpostHorned(long at, long assault, long spot, String name, OrgId attacker, OrgId defender, PlayerId blower,
            long stakeMarks, long opensAt) implements HistoryEvent {
    }

    public record GateOpened(long at, long assault, long spot, String name, OrgId attacker, OrgId defender, long closesAt) implements HistoryEvent {
    }

    public record AssaultClosed(long at, long assault, long spot, String name, OrgId attacker, OrgId defender, boolean capped) implements HistoryEvent {
    }

    /** Cap Valor went to a player. Kept out of the books by an empty template; the payout runs from it. */
    public record CapValorPaid(long at, PlayerId player, OrgId kingdom, int valor) implements HistoryEvent {
    }

    /** The day's count. {@code standings} and {@code table} are already in words. */
    public record DayCounted(long at, int season, int day, String standings, String table) implements HistoryEvent {
    }

    public record SeasonEnded(long at, int season, OrgId first, OrgId second, OrgId third, String table) implements HistoryEvent {
    }

    /** A season's winner was given its Crown Mace, for {@code holder} (null when the kingdom has no ruler yet). */
    public record CrownMaceWon(long at, int season, OrgId kingdom, PlayerId holder) implements HistoryEvent {
    }

    public record CrownMaceGiven(long at, int season, OrgId kingdom, PlayerId by, PlayerId to) implements HistoryEvent {
    }

    public record CrownMaceRecalled(long at, int season, OrgId kingdom, PlayerId by, PlayerId from) implements HistoryEvent {
    }

    /** An old mace went dark: its season was beaten, or its kingdom fell. */
    public record CrownMaceRetired(long at, int season, OrgId kingdom) implements HistoryEvent {
    }

    /** A live Crown Mace felled a player. */
    public record CrownMaceKill(long at, int season, OrgId kingdom, PlayerId holder, PlayerId victim) implements HistoryEvent {
    }

    /** Beef wars. {@code slotAt} is the fight's start, wall time; {@code stake} each side's, in Marks. */
    public record BeefDeclared(long at, long beef, OrgId attacker, OrgId defender, long slotAt, long stake) implements HistoryEvent {
    }

    public record BeefAccepted(long at, long beef, OrgId attacker, OrgId defender, long slotAt, long stake) implements HistoryEvent {
    }

    /** The defender backed down, or did not answer in time ({@code silent}); {@code fee} Marks went to the attacker. */
    public record BeefBackedDown(long at, long beef, OrgId attacker, OrgId defender, long fee, boolean silent) implements HistoryEvent {
    }

    public record BeefSoon(long at, long beef, OrgId attacker, OrgId defender, int minutes) implements HistoryEvent {
    }

    public record BeefMuster(long at, long beef, OrgId attacker, OrgId defender, int minutes) implements HistoryEvent {
    }

    public record BeefStarted(long at, long beef, OrgId attacker, OrgId defender, int attackers, int defenders) implements HistoryEvent {
    }

    /** A fighter is out: died, left the field or logged out. */
    public record BeefOut(long at, long beef, PlayerId player, OrgId side, int left) implements HistoryEvent {
    }

    /** {@code result}: won, draw, forfeit or void. {@code pot} is what the winner took, in Marks. */
    public record BeefEnded(long at, long beef, OrgId attacker, OrgId defender, OrgId winner, String result, int attackersLeft,
            int defendersLeft, long pot) implements HistoryEvent {
    }

    /** The war week: the outpost finale is about to start; {@code bellAt} is when its bell rings. */
    public record FinaleSoon(long at, long bellAt) implements HistoryEvent {
    }

    public record FinaleStarted(long at, long bellAt) implements HistoryEvent {
    }

    /** The finale's bell. {@code standings}, {@code holders} and {@code table} are already in words. */
    public record FinaleBell(long at, int season, String standings, String holders, String table) implements HistoryEvent {
    }

    /** A war hour began: {@code minutes} long, on the field the operator marked. */
    public record BattleStarted(long at, int battle, int minutes) implements HistoryEvent {
    }

    /** A war hour ended. {@code winner} null for a draw or no kills; {@code table} already in words. */
    public record BattleEnded(long at, int battle, OrgId winner, int kills, String table) implements HistoryEvent {
    }
}
