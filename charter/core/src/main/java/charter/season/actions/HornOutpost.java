package charter.season.actions;

import charter.engine.Action;
import charter.engine.ActionContext;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.grant.Power;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.SeasonReasons;
import charter.season.WarWeek;
import charter.season.Roster;
import charter.season.Seasons;
import charter.time.Durations;

import java.util.List;
import java.util.Optional;

/**
 * A kingdom's member blows a horn just outside a held outpost (outpost season, build spec). The stake leaves their wallet
 * now; the defenders are told at once and the gate opens for the attackers after {@code outpostAssaultNoticeMinutes}.
 * {@code at} is the chunk the horn was blown in.
 */
public record HornOutpost(PlayerId player, long spot, ChunkKey at) implements Action {

    @Override
    public OrgId actingFor() {
        return null;
    }

    @Override
    public Optional<Power> power() {
        return Optional.empty();
    }

    @Override
    public Outcome check(ActionContext ctx) {
        Reason problem = problem(ctx);
        return problem == null ? Outcome.OK : Outcome.refuse(problem);
    }

    private Reason problem(ActionContext ctx) {
        if (!ctx.admin() && !player.equals(ctx.player())) return SeasonReasons.NOT_YOU;
        return problem(ctx.state, ctx.knobs, ctx.now, player, spot, at);
    }

    /** Why this horn would be refused now, or null. The host asks before the confirm blow. */
    public static Reason problem(charter.state.CharterState state, charter.config.Knobs knobs, long now, PlayerId player, long spot, ChunkKey at) {
        var book = state.season;
        if (!knobs.seasonEnabled || !book.running) return SeasonReasons.SHUT;
        OrgId side = Seasons.sideOf(state, player);
        if (side == null) return SeasonReasons.NO_SIDE;
        if (Roster.fighterSide(state, knobs, now, player) == null) {
            Reason tooNew = Roster.refusal(state, knobs, now, player);
            return tooNew != null ? tooNew : Roster.BENCHED;
        }
        SeasonBook.Standing s = book.standingOn(spot).orElse(null);
        SeasonBook.Spot where = book.spot(spot).orElse(null);
        if (s == null || where == null) return SeasonReasons.NO_OUTPOST;
        if (!s.awake) return SeasonReasons.ASLEEP;
        if (WarWeek.frozen(knobs, now)) return SeasonReasons.FROZEN;
        if (s.holder == null) return SeasonReasons.NEUTRAL;
        if (s.holder.equals(side)) return SeasonReasons.YOURS;
        Reason young = Roster.newKingdomRefusal(state, knobs, now, s.holder);
        if (young != null) return young;
        if (book.assaultOn(spot).isPresent()) return SeasonReasons.BUSY;
        if (book.assaultAgainst(s.holder).isPresent()) return SeasonReasons.DEFENDER_BUSY;
        if (hornsLeft(state, knobs, side) == 0) return NO_HORNS;
        if (now < s.hornLockUntil) return SeasonReasons.LOCKED;
        if (finale(knobs, now)) {
            if (now + Durations.minutes(knobs.finaleAssaultNoticeMinutes) >= WarWeek.bellAt(knobs, now)) return SeasonReasons.FINALE_LATE;
        } else if (now >= book.nextCountAt - Durations.minutes(knobs.outpostQuietMinutesBeforeCount)) return SeasonReasons.QUIET;
        if (at == null || !at.dimension().equals(where.chunk.dimension())) return SeasonReasons.TOO_FAR;
        int d = Math.max(Math.abs(at.x() - where.chunk.x()), Math.abs(at.z() - where.chunk.z()));
        if (d <= knobs.seasonPlotRadius) return SeasonReasons.INSIDE;
        if (d > knobs.seasonPlotRadius + knobs.outpostHornReachChunks) return SeasonReasons.TOO_FAR;
        long stake = stake(state, knobs, now);
        if (stake > 0 && state.payment.balanceOfPlayer(player.value()) < stake) return SeasonReasons.NO_STAKE;
        return null;
    }

    public static final Reason NO_HORNS = new Reason("season_no_horns", "No horns left today. They come back at the daily count.");

    /** Horns this kingdom may still blow today; -1 with no limit. */
    public static int hornsLeft(charter.state.CharterState state, charter.config.Knobs knobs, OrgId side) {
        if (knobs.outpostHornsPerDay <= 0) return -1;
        return Math.max(0, knobs.outpostHornsPerDay - state.season.hornsToday.getOrDefault(side, 0));
    }

    /** Whether a horn now would give the long notice: too few of the defenders are home. */
    public static boolean away(charter.state.CharterState state, charter.config.Knobs knobs, OrgId defender) {
        return defender != null && knobs.outpostAssaultNoticeAwayMinutes > 0
                && state.season.inputs.online(defender) < knobs.outpostAssaultHomeDefenders;
    }

    private static long stake(charter.state.CharterState state, charter.config.Knobs knobs, long now) {
        int sovereigns = finale(knobs, now) ? knobs.finaleHornStakeSovereigns : knobs.outpostHornStakeSovereigns;
        return state.payment instanceof charter.api.NoPayment ? 0 : sovereigns * 64L;
    }

    /** Sovereigns a horn stakes now: dearer in the war week's finale. */
    public static int stakeSovereigns(charter.config.Knobs knobs, long now) {
        return finale(knobs, now) ? knobs.finaleHornStakeSovereigns : knobs.outpostHornStakeSovereigns;
    }

    /** Minutes from a horn now to its gate: faster in the war week's finale. */
    public static int noticeMinutes(charter.config.Knobs knobs, long now) {
        return finale(knobs, now) ? knobs.finaleAssaultNoticeMinutes : knobs.outpostAssaultNoticeMinutes;
    }

    /** The war week's finale is on: dearer horns, a faster gate, a shorter lock. */
    static boolean finale(charter.config.Knobs knobs, long now) {
        return WarWeek.on(knobs) && WarWeek.finale(knobs, now);
    }

    @Override
    public List<HistoryEvent> apply(ActionContext ctx) {
        var book = ctx.state.season;
        SeasonBook.Standing s = book.standingOn(spot).orElseThrow();
        long stake = stake(ctx.state, ctx.knobs, ctx.now);
        if (stake > 0 && !ctx.state.payment.chargePlayer(player.value(), stake, Seasons.STAKE_REASON)) {
            throw new IllegalStateException("The horn stake was refused after the check passed");
        }
        SeasonBook.Assault a = new SeasonBook.Assault();
        a.id = book.nextAssaultId++;
        a.spot = spot;
        a.attacker = Seasons.sideOf(ctx.state, player);
        a.defender = s.holder;
        a.blower = player;
        a.stakeMarks = stake;
        a.hornAt = ctx.now;
        // Warning by who is home: with too few defenders online the notice is long, until enough come home.
        a.away = away(ctx.state, ctx.knobs, s.holder);
        int notice = noticeMinutes(ctx.knobs, ctx.now);
        a.opensAt = ctx.now + Durations.minutes(a.away ? Math.max(notice, ctx.knobs.outpostAssaultNoticeAwayMinutes) : notice);
        if (ctx.knobs.outpostHornsPerDay > 0) book.hornsToday.merge(a.attacker == null ? Seasons.sideOf(ctx.state, player) : a.attacker, 1, Integer::sum);
        a.closesAt = a.opensAt + Durations.minutes(ctx.knobs.outpostAssaultWindowMinutes);
        a.opened = a.opensAt <= ctx.now;
        book.assaults.add(a);
        book.touched();
        String name = book.spot(spot).map(p -> p.name).orElse("an outpost");
        return List.of(new SeasonEvents.OutpostHorned(ctx.now, a.id, spot, name, a.attacker, a.defender, player, stake, a.opensAt));
    }
}
